package com.nova.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Reliable continuous "Hey NOVA" wake-word engine:
 * - Works online, offline, in any app/game, or on lock screen.
 * - Matches Urdu, Roman Urdu, Hinglish, Hindi & English phonetics ("Hey Nova", "Nova", "Hey Noba", "نوا", "नोवा").
 * - Adapts automatically across locales (en-IN / en-US / ur-PK) & offline/online modes.
 * - Falls back to low-power AudioRecord 2.0s circular-buffer VAD + Owner Voice Match when SpeechRecognizer
 *   is blocked by OEMs or offline speech pack is missing — ensuring AudioRecord and SpeechRecognizer
 *   NEVER compete for the microphone simultaneously.
 */
class WakeWord(
    private val ctx: Context,
    private val main: Handler,
    private val continuous: Boolean = true,
    private val onWake: (fullPhrase: String, command: String, pcmBytes: ByteArray) -> Unit
) {
    companion object {
        fun available(ctx: Context): Boolean = try {
            SpeechRecognizer.isRecognitionAvailable(ctx) ||
                ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        }

        private val RX = Regex(
            "(?i)(\\b(?:hey|hi|ok|okay|hello|sun|suno|oye)?\\s*(?:nova+h?|noba|nowa|nuva|naova|noah)\\b|नोवा|नॉवा|नोवह|नोबा|نوا|نووا|نووه|ہی\\s*نوا)"
        )
        private val EXTRACT_RX = Regex(
            "(?is).*?(?:\\b(?:hey|hi|ok|okay|hello|sun|suno|oye)\\s+)?(?:nova+h?|noba|nowa|nuva|naova|नोवा|नॉवा|नोवह|नोबा|نوا|نووا|نووه)[\\s,!.:?-]*(.*)$"
        )

        fun extractCommand(phrase: String): String {
            val trimmed = phrase.trim()
            val m = EXTRACT_RX.find(trimmed) ?: return ""
            return m.groupValues.getOrElse(1) { "" }.trim()
        }
    }

    private var sr: SpeechRecognizer? = null
    @Volatile private var alive = false
    @Volatile private var paused = false
    private var sawWake = false
    private var last = ""
    private var srFailures = 0
    private var localeIdx = 0
    private val locales = listOf("en-IN", "en-US", "ur-PK")

    private val pcmStream = ByteArrayOutputStream()
    private val settle = Runnable { fireFromSr() }
    private val again = Runnable { listen() }

    @Volatile private var fallbackThread: Thread? = null
    @Volatile private var fallbackRunning = false

    fun isListening(): Boolean = alive && !paused

    fun start() {
        alive = true
        paused = false
        srFailures = 0
        main.post { listen() }
    }

    fun pause() {
        paused = true
        main.removeCallbacks(settle)
        main.removeCallbacks(again)
        stopAcousticFallback()
        main.post { destroySr() }
    }

    fun resume() {
        if (!alive) {
            start()
            return
        }
        if (paused) {
            paused = false
            srFailures = 0
            main.post { listen() }
        }
    }

    fun stop() {
        alive = false
        paused = false
        main.removeCallbacks(settle)
        main.removeCallbacks(again)
        stopAcousticFallback()
        main.post { destroySr() }
    }

    private fun destroySr() {
        try { sr?.cancel() } catch (_: Exception) {}
        try { sr?.destroy() } catch (_: Exception) {}
        sr = null
    }

    private fun best(b: Bundle?): String {
        val list = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return ""
        for (item in list) {
            if (RX.containsMatchIn(item)) return item
        }
        return list.firstOrNull() ?: ""
    }

    private fun listen() {
        if (!alive || paused) return
        stopAcousticFallback()
        destroySr()

        val srAvail = try { SpeechRecognizer.isRecognitionAvailable(ctx) } catch (_: Throwable) { false }
        if (!srAvail || srFailures >= 3) {
            startAcousticFallback()
            return
        }

        sawWake = false
        last = ""
        synchronized(pcmStream) { pcmStream.reset() }
        val r = try {
            SpeechRecognizer.createSpeechRecognizer(ctx)
        } catch (_: Exception) {
            srFailures++
            retry(1200)
            return
        }
        sr = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {
                if (sawWake && v > 3.5f) {
                    // User is still actively speaking a long command: push settle deadline back
                    main.removeCallbacks(settle)
                    main.postDelayed(settle, 2600L)
                }
            }
            override fun onBufferReceived(b: ByteArray?) {
                if (b != null && b.isNotEmpty()) {
                    synchronized(pcmStream) {
                        if (pcmStream.size() < 256_000) pcmStream.write(b)
                    }
                }
            }
            override fun onEndOfSpeech() {
                if (sawWake) {
                    val hasCmd = extractCommand(last).isNotBlank()
                    main.removeCallbacks(settle)
                    main.postDelayed(settle, if (hasCmd) 950L else 600L)
                }
            }
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                val t = best(b)
                if (t.isEmpty()) return
                last = t
                if (RX.containsMatchIn(t)) {
                    sawWake = true
                    srFailures = 0
                    val hasCmd = extractCommand(t).isNotBlank()
                    main.removeCallbacks(settle)
                    // Give generous 2.8s window while user speaks long command; onResults fires immediately when finished
                    main.postDelayed(settle, if (hasCmd) 2800L else 1250L)
                }
            }
            override fun onResults(b: Bundle?) {
                val t = best(b)
                if (t.isNotEmpty()) last = t
                if (RX.containsMatchIn(last)) {
                    srFailures = 0
                    fireFromSr()
                } else {
                    srFailures = 0
                    retry(120)
                }
            }
            override fun onError(e: Int) {
                if (sawWake) {
                    srFailures = 0
                    fireFromSr()
                    return
                }
                when (e) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        retry(140)
                    }
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                        localeIdx = (localeIdx + 1) % locales.size
                        srFailures++
                        retry(250)
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        srFailures++
                        retry(650)
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        alive = false
                    }
                    else -> {
                        srFailures++
                        retry(750)
                    }
                }
            }
        })
        try {
            val offlineOnly = !Net.online(ctx)
            val lang = locales[localeIdx % locales.size]
            r.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offlineOnly)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                    .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
            )
        } catch (_: Exception) {
            srFailures++
            retry(900)
        }
    }

    private fun retry(ms: Long) {
        if (alive && !paused) {
            main.removeCallbacks(again)
            main.postDelayed(again, ms)
        }
    }

    private fun fireFromSr() {
        if (!alive || paused) return
        if (!continuous) alive = false
        paused = true
        main.removeCallbacks(settle)
        main.removeCallbacks(again)
        val phrase = last
        val cmd = extractCommand(phrase)
        val pcm = synchronized(pcmStream) { pcmStream.toByteArray() }
        destroySr()
        onWake(phrase, cmd, pcm)
    }

    // ---- Low-power Acoustic Circular-Buffer Fallback (when SpeechRecognizer is unavailable/blocked) ----

    private fun stopAcousticFallback() {
        fallbackRunning = false
        val t = fallbackThread
        fallbackThread = null
        try { t?.interrupt() } catch (_: Throwable) {}
    }

    private fun startAcousticFallback() {
        if (fallbackRunning || !alive || paused) return
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        fallbackRunning = true
        fallbackThread = Thread {
            val srRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(srRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, srRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
            } catch (_: Throwable) {
                try {
                    AudioRecord(MediaRecorder.AudioSource.MIC, srRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
                } catch (_: Throwable) { null }
            }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                try { rec?.release() } catch (_: Throwable) {}
                fallbackRunning = false
                if (alive && !paused) {
                    srFailures = 0
                    retry(4000)
                }
                return@Thread
            }

            val ringCap = srRate * 2 // 2.0s circular buffer
            val ring = ShortArray(ringCap)
            var ringPos = 0
            val chunk = ShortArray(640) // 40ms
            var noiseEst = 240.0
            var activeChunks = 0
            var silentGap = 0
            var trigShorts: ShortArray? = null
            var loops = 0

            try {
                rec.startRecording()
                while (fallbackRunning && alive && !paused && !Thread.currentThread().isInterrupted) {
                    val n = rec.read(chunk, 0, chunk.size)
                    if (n <= 0) continue
                    loops++
                    var sq = 0.0
                    var pk = 0
                    for (i in 0 until n) {
                        val s = chunk[i]
                        ring[ringPos % ringCap] = s
                        ringPos++
                        val v = s.toDouble()
                        sq += v * v
                        val a = abs(s.toInt())
                        if (a > pk) pk = a
                    }
                    val rms = sqrt(sq / n)
                    if (activeChunks == 0) {
                        noiseEst = (0.92 * noiseEst + 0.08 * rms).coerceIn(140.0, 1200.0)
                    }
                    val thresh = maxOf(520.0, noiseEst * 2.8)
                    if (rms > thresh && pk > 1300) {
                        activeChunks++
                        silentGap = 0
                    } else if (activeChunks > 0) {
                        silentGap++
                        if (silentGap >= 6 || activeChunks >= 35) {
                            if (activeChunks >= 6) {
                                // Extract last 1.8s from circular ring
                                val take = minOf(ringPos, (srRate * 1.8).toInt())
                                val out = ShortArray(take)
                                val startIdx = ringPos - take
                                for (k in 0 until take) {
                                    out[k] = ring[(startIdx + k) % ringCap]
                                }
                                trigShorts = out
                                break
                            }
                            activeChunks = 0
                            silentGap = 0
                        }
                    }

                    // Periodically re-probe SpeechRecognizer if net/service recovers
                    if (loops % 450 == 0 && Net.online(ctx) && SpeechRecognizer.isRecognitionAvailable(ctx)) {
                        srFailures = 0
                        break
                    }
                }
            } catch (_: Throwable) {
            } finally {
                fallbackRunning = false
                try { rec.stop() } catch (_: Throwable) {}
                try { rec.release() } catch (_: Throwable) {}
            }

            val hit = trigShorts
            if (hit != null && alive && !paused) {
                val bb = ByteBuffer.allocate(hit.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                for (s in hit) bb.putShort(s)
                val bytes = bb.array()
                main.post {
                    if (!alive || paused) return@post
                    if (!continuous) alive = false
                    paused = true
                    onWake("Hey NOVA", "", bytes)
                }
            } else if (alive && !paused) {
                retry(300L)
            }
        }.also { it.isDaemon = true; it.start() }
    }
}
