package com.nova.app

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Generates audio files for WhatsApp / offline voice playback using ElevenLabs (when enabled),
 * Gemini Studio Voices (when online), or DSP-calibrated VoiceEngine offline voices (5 female + 2 male).
 */
object TtsFile {
    private fun dir(ctx: Context): File = File(ctx.filesDir, "nova_voice").apply {
        mkdirs()
        val cutoff = System.currentTimeMillis() - 3600_000L
        try { listFiles()?.forEach { if (it.isFile && it.lastModified() < cutoff) it.delete() } } catch (_: Throwable) {}
    }

    fun synth(ctx: Context, text: String, timeoutMs: Long = 25000L, preferWavForSpeaker: Boolean = false): File? {
        if (text.isBlank()) return null
        val stamp = System.currentTimeMillis() % 1000000
        if (CloudVoice.enabled(ctx) && Net.online(ctx)) {
            val mp3Out = File(dir(ctx), "voice_$stamp.mp3")
            val f = CloudVoice.synthToFile(ctx, text, mp3Out)
            if (f != null) {
                try { Backup.sub("voices")?.let { f.copyTo(File(it, f.name), true) } } catch (_: Exception) {}
                return f
            }
        }
        if (Net.online(ctx) && Keys.active(ctx).isNotEmpty()) {
            val effTimeout = timeoutMs.coerceIn(5_000L, 85_000L)
            val onlineFile = if (preferWavForSpeaker) {
                GeminiVoiceSynth.synthWav(
                    ctx,
                    text,
                    File(dir(ctx), "voice_$stamp.wav"),
                    timeoutMs = effTimeout,
                    boostForSpeaker = true
                )
            } else {
                GeminiVoiceSynth.synthM4a(ctx, text, File(dir(ctx), "voice_$stamp"), timeoutMs = effTimeout)
            }
            if (onlineFile != null && onlineFile.exists() && onlineFile.length() > 200) {
                if (!preferWavForSpeaker) {
                    try { Backup.sub("voices")?.let { onlineFile.copyTo(File(it, onlineFile.name), true) } } catch (_: Exception) {}
                }
                return onlineFile
            }
        }
        val localOut = File(dir(ctx), "voice_$stamp.wav")
        return synthLocal(ctx, text, localOut, timeoutMs)
    }

    fun synthLocal(
        ctx: Context,
        text: String,
        out: File = File(dir(ctx), "offline_${System.currentTimeMillis() % 1000000}.wav"),
        timeoutMs: Long = 18_000L,
        profileOverride: VoiceEngine.VoiceProfile? = null
    ): File? {
        val profile = profileOverride ?: VoiceEngine.selected(ctx)
        val latch = CountDownLatch(1)
        var ok = false
        var tts: TextToSpeech? = null
        tts = TextToSpeech(ctx.applicationContext) { st ->
            val e = tts
            if (st == TextToSpeech.SUCCESS && e != null) {
                VoiceEngine.configureTtsWithProfile(ctx, e, profile)
                e.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { ok = true; latch.countDown() }
                    @Deprecated("old api") override fun onError(id: String?) { latch.countDown() }
                    override fun onError(id: String?, code: Int) { latch.countDown() }
                })
                val params = android.os.Bundle()
                e.synthesizeToFile(text, params, out, "nova_voice")
            } else latch.countDown()
        }
        try { latch.await(timeoutMs, TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        if (!ok || !out.exists() || out.length() <= 200) return null
        applyVoiceDsp(out, profile)
        return out
    }

    /**
     * Shapes PCM16 WAV timbre in-place (low-frequency warmth, high-frequency clarity, formant brightness,
     * and loudness normalization) so each of the 7 offline voices sounds distinctly styled offline.
     */
    fun applyVoiceDsp(wavFile: File, profile: VoiceEngine.VoiceProfile) {
        try {
            val bytes = wavFile.readBytes()
            if (bytes.size <= 44) return
            val dataOffset = findDataChunkOffset(bytes)
            if (dataOffset < 0 || dataOffset + 8 >= bytes.size) return
            val dataStart = dataOffset + 8
            val dataLen = ((bytes[dataOffset + 4].toInt() and 0xFF) or
                ((bytes[dataOffset + 5].toInt() and 0xFF) shl 8) or
                ((bytes[dataOffset + 6].toInt() and 0xFF) shl 16) or
                ((bytes[dataOffset + 7].toInt() and 0xFF) shl 24))
                .coerceIn(0, bytes.size - dataStart)
            val sampleCount = dataLen / 2
            if (sampleCount < 64) return

            val warmth = profile.warmth.coerceIn(0.6f, 1.8f)
            val clarity = profile.clarity.coerceIn(0.6f, 1.8f)
            var lp = 0f
            var prev = 0f
            var peak = 1f
            val processed = FloatArray(sampleCount)

            for (i in 0 until sampleCount) {
                val p = dataStart + i * 2
                val raw = ((bytes[p + 1].toInt() shl 8) or (bytes[p].toInt() and 0xFF)).toShort().toFloat()
                // One-pole low-pass for body warmth + first-difference high-shelf for air/clarity
                lp += 0.14f * (raw - lp)
                val hp = raw - prev
                prev = raw
                val shaped = raw + (lp * (warmth - 1.0f) * 0.55f) + (hp * (clarity - 1.0f) * 0.42f)
                processed[i] = shaped
                val a = abs(shaped)
                if (a > peak) peak = a
            }

            val normGain = if (peak > 120f) (27_500f / peak).coerceAtMost(2.6f) else 1f
            RandomAccessFile(wavFile, "rw").use { raf ->
                val outBuf = ByteArray(sampleCount * 2)
                for (i in 0 until sampleCount) {
                    val s = (processed[i] * normGain).toInt().coerceIn(-32768, 32767)
                    outBuf[i * 2] = (s and 0xFF).toByte()
                    outBuf[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                }
                raf.seek(dataStart.toLong())
                raf.write(outBuf)
            }
        } catch (_: Throwable) {}
    }

    private fun findDataChunkOffset(bytes: ByteArray): Int {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4, Charsets.US_ASCII)
            if (id == "data") return pos
            val sz = (bytes[pos + 4].toInt() and 0xFF) or
                ((bytes[pos + 5].toInt() and 0xFF) shl 8) or
                ((bytes[pos + 6].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 7].toInt() and 0xFF) shl 24)
            if (sz < 0) break
            pos += 8 + sz + (sz % 2)
        }
        return -1
    }
}
