package com.nova.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.PlaybackParams
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Voice & Audio Intelligence Engine:
 * - Offline conversation & voice commands (including "Nova, show source code")
 * - Consent-gated self-voice profile playback with audio watermark & audit log
 * - Noise suppression & echo cancellation during recording
 * - Real-time pitch/tone/speed/emotion/stress/anomaly analysis
 * - 3-step Voice Biometric enrollment, verification & live speaker gating
 * - Song recognition & musical analysis
 */
object VoiceIntelligence {
    data class AudioMetrics(
        val rmsDb: Double,
        val pitchHz: Double,
        val speechRateEst: Double,
        val moodLabel: String,
        val anomalyNote: String,
        val spectrumBands: DoubleArray
    )

    data class SongAnalysis(
        val songName: String,
        val artist: String,
        val album: String,
        val genre: String,
        val releaseDate: String,
        val details: String
    )

    private const val SAMPLE_RATE = 16000

    fun hasMicPerm(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private val WAKE_PREFIX_RX = Regex("(?i)^\\s*(?:(?:hey|hi|ok|okay|hello|sun|suno|yaar|bhai)[\\s,]+)*(?:nova+h?|noba|nowa|नोवा|नॉवा|نوا)[\\s,!.:?-]*")
    private val WAKE_SUFFIX_RX = Regex("(?i)[\\s,]+(?:nova+h?|noba|nowa)\\s*$")

    private fun cleanCommandText(rawText: String): String {
        var s = repairSttGarble(I18n.normalizeUrduDialect(rawText).trim())
        s = WAKE_PREFIX_RX.replace(s, "").trim()
        s = WAKE_SUFFIX_RX.replace(s, "").trim()
        return s
    }

    private val STT_COMMAND_HINTS = listOf(
        "whatsapp", "youtube", "chrome", "instagram", "facebook", "telegram", "tiktok",
        "voice", "message", "msg", "call", "open", "kholo", "khol", "channel", "group",
        "status", "lock", "unlock", "alarm", "timer", "reminder", "namaz", "battery",
        "volume", "music", "song", "karo", "bhejo", "wallpaper", "video", "theme"
    )

    /** Scores Android SpeechRecognizer hypotheses so real app/command phrasing beats garbled foreign guesses. */
    fun pickBestSpeechCandidate(candidates: List<String>): String {
        if (candidates.isEmpty()) return ""
        return candidates.maxByOrNull { raw ->
            val repaired = repairSttGarble(raw).lowercase()
            var score = 0
            for (hint in STT_COMMAND_HINTS) {
                if (repaired.contains(hint)) score += 12
            }
            if (Regex("[\\u00C0-\\u024F]").containsMatchIn(raw)) score -= 8 // Penalize random accented European words
            score + (candidates.indexOf(raw).let { idx -> (candidates.size - idx) * 2 })
        }?.let { repairSttGarble(it) }.orEmpty()
    }

    /** Repairs common phonetic STT mishearings for Pakistani English/Roman Urdu phone commands. */
    fun repairSttGarble(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        val fixes = listOf(
            Regex("(?i)\\b(?:whats\\s*robek|whatsrobek|what'?s\\s*up|whats\\s*app|whatsap+p?|watsap+|watt?app|what\\s*app|whotsapp|vatsapp|watch\\s*app)\\b") to "whatsapp",
            Regex("(?i)\\b(?:you\\s*tube|utube|yutube|yotube)\\b") to "youtube",
            Regex("(?i)\\b(?:crow\\s*me|krome|crohm)\\b") to "chrome",
            Regex("(?i)\\b(?:chennel|chanel|channal|chinal)\\b") to "channel",
            Regex("(?i)\\b(?:grop|groop|grup)\\b") to "group",
            Regex("(?i)\\b(?:stetus|statas|statis)\\b") to "status"
        )
        for ((rx, rep) in fixes) {
            s = rx.replace(s, rep)
        }
        // Only turn "vice"/"wais"/"voic" into "voice" when in a messaging/WhatsApp context
        if (Regex("(?i)\\b(whatsapp|channel|group|msg|message|bhejo|karo|ko|par|pr|pe|note)\\b").containsMatchIn(s)) {
            s = s.replace(Regex("(?i)\\b(?:vice|voic|wais|woice|voise|vais)\\b"), "voice")
        }
        // Repair "open" misheard around app names
        s = s.replace(Regex("(?i)\\b(whatsapp|youtube|chrome|instagram|facebook|telegram)\\s+(?:o\\s*pen|opan|opn)\\b"), "$1 open")
        s = s.replace(Regex("(?i)\\b(?:o\\s*pen|opan|opn)\\s+(whatsapp|youtube|chrome|instagram|facebook|telegram)\\b"), "open $1")
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** True when the utterance is a deterministic local/offline phone command (works with zero internet). */
    fun isOfflineActionCommand(rawText: String): Boolean {
        val norm = cleanCommandText(rawText).lowercase()
        if (norm.isBlank()) return false
        if (OfflineBrain.canHandleFast(rawText)) return true
        if (NovaCustomizer.isCustomizeCommand(norm)) return true
        return ("source code" in norm || "view source" in norm || "page source" in norm) ||
            ("lock" in norm && ("mobile" in norm || "phone" in norm || "screen" in norm || norm == "lock")) ||
            ("unlock" in norm && ("mobile" in norm || "phone" in norm || "screen" in norm || norm == "unlock")) ||
            norm.startsWith("open ") || norm.endsWith(" open") || norm.contains(" open ") ||
            norm.startsWith("kholo ") || norm.endsWith(" kholo") || norm.startsWith("khol ") || norm.endsWith(" khol") ||
            norm.startsWith("launch ") ||
            "volume" in norm || "mute" in norm || "unmute" in norm || "awaz kam" in norm || "awaz barha" in norm ||
            ("music" in norm || "gaana" in norm || "song" in norm || "next track" in norm) &&
            ("play" in norm || "pause" in norm || "stop" in norm || "next" in norm || "prev" in norm || "chala" in norm || "band" in norm || "rok" in norm) ||
            "time" in norm || "waqt" in norm || "بجے" in rawText ||
            "namaz" in norm || "azan" in norm || "prayer" in norm ||
            "battery" in norm ||
            "hijri" in norm || "islamic date" in norm ||
            "alarm" in norm || "reminder" in norm || "tasks" in norm
    }

    /** Feature 2 + Part 3 Voice Command: Offline conversation & fast local command routing (works even when screen is locked or net is OFF). */
    fun offlineReply(ctx: Context, rawText: String): String {
        OfflineBrain.tryHandle(ctx, rawText)?.let { return it }
        val cleaned = cleanCommandText(rawText)
        val norm = cleaned.lowercase()
        val lang = I18n.detectLanguage(rawText)
        val owner = Personas.userName(ctx)

        return when {
            ("source code" in norm || "view source" in norm || "page source" in norm) -> {
                NovaBrowser.init(ctx)
                val res = NovaBrowser.openViewSource()
                try {
                    ctx.startActivity(
                        Intent(ctx, BrowserActivity::class.java)
                            .putExtra("view_source", true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    )
                } catch (_: Exception) {}
                "Opening page source code in NOVA Browser. $res"
            }
            ("unlock" in norm && ("mobile" in norm || "phone" in norm || "screen" in norm || norm == "unlock")) -> {
                Unlocker.wake(ctx, 25_000L)
                val u = Unlocker.unlock(ctx)
                if (!Unlocker.isLocked(ctx)) "Mobile unlock kar diya hai $owner." else "Unlock attempt: $u"
            }
            ("lock" in norm && ("mobile" in norm || "phone" in norm || "screen" in norm || norm == "lock")) -> {
                val res = Unlocker.lockNow()
                if (res.startsWith("done") || res.startsWith("ok", true)) "Mobile lock kar diya hai." else res
            }
            norm.startsWith("open ") || norm.endsWith(" open") || norm.startsWith("launch ") ||
                norm.startsWith("kholo ") || norm.endsWith(" kholo") || norm.startsWith("khol ") || norm.endsWith(" khol") -> {
                val appName = norm
                    .removePrefix("open ")
                    .removePrefix("launch ")
                    .removePrefix("kholo ")
                    .removePrefix("khol ")
                    .removeSuffix(" open")
                    .removeSuffix(" kholo")
                    .removeSuffix(" khol")
                    .replace(Regex("\\b(karo|kardo|kar do|app|please|plz|zara)\\b"), " ")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                if (appName.isEmpty()) {
                    "Kaun si app open karni hai $owner? Naam batayein."
                } else {
                    Unlocker.wake(ctx, 25_000L)
                    if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
                    val out = Tools.execute(ctx, "open_app", JSONObject().put("name", appName))
                    if (out == "opened") "${appName.replaceFirstChar { it.uppercase() }} open kar diya."
                    else "$appName open nahi ho saka: $out"
                }
            }
            "mute" in norm && "unmute" !in norm -> {
                val am = ctx.getSystemService(android.media.AudioManager::class.java)
                try { am?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, 0) } catch (_: Exception) {}
                "Volume mute kar diya hai."
            }
            "unmute" in norm -> {
                val am = ctx.getSystemService(android.media.AudioManager::class.java)
                try { am?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
                "Volume unmute kar diya hai."
            }
            "volume" in norm || "awaz kam" in norm || "awaz barha" in norm -> {
                val dir = if ("down" in norm || "kam" in norm || "low" in norm) "down" else "up"
                Tools.execute(ctx, "volume", JSONObject().put("direction", dir))
                if (dir == "down") "Awaz kam kar di hai." else "Awaz barha di hai."
            }
            ("music" in norm || "gaana" in norm || "song" in norm || "next track" in norm) &&
                ("play" in norm || "pause" in norm || "stop" in norm || "next" in norm || "prev" in norm || "chala" in norm || "band" in norm || "rok" in norm) -> {
                when {
                    "pause" in norm || "rok" in norm -> MusicPlayer.pause()
                    "stop" in norm || "band" in norm -> MusicPlayer.stop()
                    "next" in norm -> MusicPlayer.next()
                    "prev" in norm -> MusicPlayer.prev()
                    else -> if (MusicPlayer.current != null) MusicPlayer.resume() else MusicPlayer.playQuery(ctx, "", "random")
                }
            }
            norm.startsWith("call ") -> {
                val who = norm.removePrefix("call ").replace(Regex("\\b(karo|kar do|ko|lagao)\\b"), " ").trim()
                if (who.isEmpty()) "Kisko call karni hai?" else {
                    Unlocker.wake(ctx, 25_000L)
                    if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
                    Tools.execute(ctx, "call", JSONObject().put("who", who))
                }
            }
            "reminder" in norm || "tasks" in norm -> {
                val l = TaskStore.all(ctx)
                if (l.isEmpty()) "Koi pending reminder ya task nahi hai." else "Pending tasks:\n" + l.take(4).joinToString("\n") { TaskStore.describe(it) }
            }
            "time" in norm || "waqt" in norm || "بجے" in rawText ->
                "Abhi waqt ${java.text.SimpleDateFormat("hh:mm a", java.util.Locale.US).format(java.util.Date())} hai."
            "namaz" in norm || "azan" in norm || "prayer" in norm -> Prayer.todayText()
            "battery" in norm -> Tools.execute(ctx, "get_battery", JSONObject())
            "salam" in norm || "hello" in norm || "hi" in norm || "kaisa" in norm || norm.isEmpty() ->
                if (lang.contains("Urdu")) "Ji $owner, main NOVA hoon (Offline Mode). Kaise madad karun?"
                else "Yes $owner, NOVA is listening in Offline Mode. How can I help?"
            "hijri" in norm || "islamic date" in norm -> SystemSecurityTools.hijriDateString()
            "joke" in norm -> "Ek developer ne fridge mein code rakha... taake bugs freeze ho jayein!"
            else -> {
                val mem = Memory.search(ctx, cleaned)
                if (mem.isNotEmpty()) "Offline Memory se mila:\n" + mem.take(3).joinToString("\n")
                else "Offline Mode active hai $owner. Aap mobile lock/unlock, app open, music, volume, time, namaz ya battery bol sakte hain."
            }
        }
    }

    /** Feature 3 & 23: Consent-gated self-voice profile directory & audit watermark log. */
    fun hasVoiceConsent(ctx: Context): Boolean =
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("voice_clone_consent", false)

    fun grantVoiceConsent(ctx: Context, ownerName: String) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
            .putBoolean("voice_clone_consent", true)
            .putString("voice_clone_owner", ownerName.ifBlank { "Device Owner" })
            .apply()
        NovaRepo.logConsent(ctx, "voice_clone_and_change", true, "Self-voice verified consent granted by $ownerName")
    }

    fun revokeVoiceConsent(ctx: Context) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("voice_clone_consent", false).apply()
        NovaRepo.logConsent(ctx, "voice_clone_and_change", false, "Voice cloning/changing consent revoked")
    }

    /** Record clean audio with NoiseSuppressor & AcousticEchoCanceler (Feature 18). */
    fun recordWithNoiseSuppression(ctx: Context, outFile: File, durationMs: Long = 3500L): AudioMetrics? {
        if (!hasMicPerm(ctx)) return null
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
        var ns: NoiseSuppressor? = null
        var aec: AcousticEchoCanceler? = null
        val allSamples = ArrayList<Short>()
        return try {
            val useNs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("feat_noise_suppress", true)
            if (useNs && NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            if (useNs && AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            rec.startRecording()
            val buf = ShortArray(minBuf / 2)
            val end = System.currentTimeMillis() + durationMs
            while (System.currentTimeMillis() < end) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) for (i in 0 until n) allSamples.add(buf[i])
            }
            rec.stop()
            val arr = allSamples.toShortArray()
            writeWavWithWatermark(outFile, arr, SAMPLE_RATE, "NOVA-USER-CONSENTED-AUDIO")
            analyzePcm(ctx, arr, SAMPLE_RATE)
        } catch (_: Throwable) {
            null
        } finally {
            try { ns?.release() } catch (_: Throwable) {}
            try { aec?.release() } catch (_: Throwable) {}
            try { rec.release() } catch (_: Throwable) {}
        }
    }

    /** Embeds a readable RIFF INFO watermark chunk ('ICMT') inside the WAV file + audit entry. */
    private fun writeWavWithWatermark(file: File, pcm: ShortArray, sampleRate: Int, watermark: String) {
        val dataBytes = pcm.size * 2
        val wmBytes = watermark.toByteArray(Charsets.UTF_8)
        val wmPad = wmBytes.size + (wmBytes.size % 2)
        val listChunkSize = 4 + 8 + wmPad
        val totalSize = 36 + dataBytes + 8 + listChunkSize
        FileOutputStream(file).use { fos ->
            val hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            hdr.put("RIFF".toByteArray())
            hdr.putInt(totalSize)
            hdr.put("WAVEfmt ".toByteArray())
            hdr.putInt(16)
            hdr.putShort(1)
            hdr.putShort(1)
            hdr.putInt(sampleRate)
            hdr.putInt(sampleRate * 2)
            hdr.putShort(2)
            hdr.putShort(16)
            hdr.put("data".toByteArray())
            hdr.putInt(dataBytes)
            fos.write(hdr.array())
            val dataBuf = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
            for (s in pcm) dataBuf.putShort(s)
            fos.write(dataBuf.array())
            val meta = ByteBuffer.allocate(8 + listChunkSize).order(ByteOrder.LITTLE_ENDIAN)
            meta.put("LIST".toByteArray())
            meta.putInt(listChunkSize)
            meta.put("INFO".toByteArray())
            meta.put("ICMT".toByteArray())
            meta.putInt(wmBytes.size)
            meta.put(wmBytes)
            if (wmBytes.size % 2 == 1) meta.put(0.toByte())
            fos.write(meta.array())
        }
    }

    private data class VoiceFeatures(
        val voicedFrames: Int,
        val totalFrames: Int,
        val peakAbs: Int,
        val rmsDb: Double,
        val pitchHz: Double,
        val melVec20: DoubleArray,
        val spectralCentroidHz: Double,
        val voicedRatio: Double
    )

    private val HANN_256 = DoubleArray(256) { n ->
        0.5 * (1.0 - kotlin.math.cos(2.0 * Math.PI * n / 255.0))
    }

    /** In-place radix-2 Cooley-Tukey FFT on 256 samples. */
    private fun fft256(re: DoubleArray, im: DoubleArray) {
        val n = 256
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wLenR = kotlin.math.cos(ang)
            val wLenI = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var wR = 1.0
                var wI = 0.0
                for (k in 0 until (len shr 1)) {
                    val uR = re[i + k]; val uI = im[i + k]
                    val vR = re[i + k + (len shr 1)] * wR - im[i + k + (len shr 1)] * wI
                    val vI = re[i + k + (len shr 1)] * wI + im[i + k + (len shr 1)] * wR
                    re[i + k] = uR + vR
                    im[i + k] = uI + vI
                    re[i + k + (len shr 1)] = uR - vR
                    im[i + k + (len shr 1)] = uI - vI
                    val nextWR = wR * wLenR - wI * wLenI
                    wI = wR * wLenI + wI * wLenR
                    wR = nextWR
                }
                i += len
            }
            len = len shl 1
        }
    }

    /** Estimates fundamental vocal pitch (75–380 Hz) on a 512-sample voiced window via normalized difference (YIN-style). */
    private fun estimateFramePitchHz(samples: ShortArray, start: Int, sr: Int = SAMPLE_RATE): Double {
        val w = 400
        if (start + w >= samples.size) return 0.0
        val minLag = sr / 380 // ~42
        val maxLag = sr / 75  // ~213
        var bestLag = -1
        var bestDiff = Double.MAX_VALUE
        var runningEnergy = 0.0
        val diffs = DoubleArray(maxLag + 1)
        for (tau in 1..maxLag) {
            var sq = 0.0
            for (i in 0 until (w - maxLag)) {
                val d = samples[start + i].toDouble() - samples[start + i + tau].toDouble()
                sq += d * d
            }
            diffs[tau] = sq
        }
        for (tau in 1..maxLag) {
            runningEnergy += diffs[tau]
            val cmnd = if (runningEnergy > 1e-6) diffs[tau] * tau / runningEnergy else 1.0
            if (tau in minLag..maxLag && cmnd < bestDiff) {
                bestDiff = cmnd
                bestLag = tau
            }
        }
        if (bestLag <= 0 || bestDiff > 0.38) return 0.0
        return sr.toDouble() / bestLag.toDouble()
    }

    /**
     * Extracts genuine acoustic voiceprint features using 20-band Log-Mel spectral envelope + YIN Pitch F0
     * with strict Voiced-Activity Detection (VAD) so silence/background noise yields voicedFrames = 0.
     */
    private fun extractVoiceFeatures(samples: ShortArray, sr: Int = SAMPLE_RATE): VoiceFeatures {
        if (samples.size < 512) {
            return VoiceFeatures(0, 0, 0, -60.0, 0.0, DoubleArray(20), 0.0, 0.0)
        }
        var sumSq = 0.0
        var peakAbs = 0
        for (s in samples) {
            val a = abs(s.toInt())
            if (a > peakAbs) peakAbs = a
            val v = s.toDouble()
            sumSq += v * v
        }
        val overallRms = sqrt(sumSq / samples.size)
        val overallDb = if (overallRms > 1.0) 20.0 * kotlin.math.log10(overallRms / 32768.0) else -60.0

        // Quick energy check to compute adaptive noise floor + strict minimum speech threshold
        val hop = 160 // 10ms @ 16kHz
        val win = 256
        val frameRmsList = ArrayList<Double>()
        var idx = 0
        while (idx + win <= samples.size) {
            var fs = 0.0
            for (k in 0 until win) {
                val v = samples[idx + k].toDouble()
                fs += v * v
            }
            frameRmsList.add(sqrt(fs / win))
            idx += hop
        }
        if (frameRmsList.isEmpty()) {
            return VoiceFeatures(0, 0, peakAbs, overallDb, 0.0, DoubleArray(20), 0.0, 0.0)
        }
        val sortedRms = frameRmsList.sorted()
        val rawFloor = sortedRms[(sortedRms.size * 0.10).toInt().coerceIn(0, sortedRms.lastIndex)]
        // Cap floor so continuous speech chunks without silence gaps don't raise VAD above speech itself
        val noiseFloor = rawFloor.coerceAtMost(550.0)
        val vadThreshold = maxOf(360.0, minOf(noiseFloor * 2.3, 1250.0))

        // Precompute 20 triangular Mel-band center bins on 128-bin FFT spectrum (0..8000Hz -> 62.5Hz/bin)
        fun hzToMel(hz: Double) = 2595.0 * kotlin.math.log10(1.0 + hz / 700.0)
        fun melToHz(mel: Double) = 700.0 * (Math.pow(10.0, mel / 2595.0) - 1.0)
        val melMin = hzToMel(100.0)
        val melMax = hzToMel(7200.0)
        val binCenters = DoubleArray(22) { m ->
            val hz = melToHz(melMin + m * (melMax - melMin) / 21.0)
            (hz * 256.0 / sr).coerceIn(1.0, 126.0)
        }

        val melAccum = DoubleArray(20)
        val pitchSamples = ArrayList<Double>()
        var voicedCount = 0
        var centroidWeightedSum = 0.0
        var magTotalSum = 0.0

        val re = DoubleArray(256)
        val im = DoubleArray(256)
        for (fIdx in frameRmsList.indices) {
            val fRms = frameRmsList[fIdx]
            if (fRms < vadThreshold) continue
            val start = fIdx * hop
            if (start + 256 > samples.size) break

            // Zero-crossing ratio per frame: reject pure broadband hiss/static noise
            var zcr = 0
            for (k in 1 until 256) {
                val a = samples[start + k - 1].toInt()
                val b = samples[start + k].toInt()
                if ((a >= 0 && b < 0) || (a < 0 && b >= 0)) zcr++
            }
            if (zcr > 115) continue // High-frequency noise/hiss rather than voiced vocal tract

            for (k in 0 until 256) {
                re[k] = samples[start + k].toDouble() * HANN_256[k] / 32768.0
                im[k] = 0.0
            }
            fft256(re, im)

            val power = DoubleArray(129)
            for (k in 1..127) {
                val p = re[k] * re[k] + im[k] * im[k]
                power[k] = p
                val freq = k * sr.toDouble() / 256.0
                val m = sqrt(p)
                centroidWeightedSum += freq * m
                magTotalSum += m
            }

            // Aggregate into 20 log-mel bands
            for (m in 0 until 20) {
                val left = binCenters[m]
                val center = binCenters[m + 1]
                val right = binCenters[m + 2]
                var e = 0.0
                val kStart = kotlin.math.floor(left).toInt().coerceIn(1, 126)
                val kEnd = kotlin.math.ceil(right).toInt().coerceIn(1, 127)
                for (k in kStart..kEnd) {
                    val w = when {
                        k < center -> ((k - left) / (center - left).coerceAtLeast(1e-4)).coerceIn(0.0, 1.0)
                        else -> ((right - k) / (right - center).coerceAtLeast(1e-4)).coerceIn(0.0, 1.0)
                    }
                    e += power[k] * w
                }
                melAccum[m] += kotlin.math.ln(e + 1e-7)
            }

            if (fIdx % 2 == 0) {
                val f0 = estimateFramePitchHz(samples, start, sr)
                if (f0 in 70.0..380.0) pitchSamples.add(f0)
            }
            voicedCount++
        }

        if (voicedCount == 0 || peakAbs < 1100) {
            return VoiceFeatures(0, frameRmsList.size, peakAbs, overallDb, 0.0, DoubleArray(20), 0.0, 0.0)
        }

        // Mean-subtracted L2-normalized 20-dim spectral shape vector (removes absolute mic volume gain, keeps vocal tract timbre)
        val melAvg = DoubleArray(20) { melAccum[it] / voicedCount.toDouble() }
        val meanMel = melAvg.average()
        val centered = DoubleArray(20) { melAvg[it] - meanMel }
        var normSq = 0.0
        for (v in centered) normSq += v * v
        val norm = sqrt(normSq).coerceAtLeast(1e-6)
        for (i in 0 until 20) centered[i] /= norm

        val medianPitch = if (pitchSamples.isNotEmpty()) {
            val sp = pitchSamples.sorted()
            sp[sp.size / 2]
        } else 0.0
        val centroid = if (magTotalSum > 1e-6) centroidWeightedSum / magTotalSum else 0.0
        val voicedRatio = voicedCount.toDouble() / frameRmsList.size.coerceAtLeast(1)

        return VoiceFeatures(voicedCount, frameRmsList.size, peakAbs, overallDb, medianPitch, centered, centroid, voicedRatio)
    }

    /** Features 13, 16, 21, 22: Analyze pitch, RMS energy, speaking speed, mood/stress & anomaly. */
    fun analyzePcm(ctx: Context, samples: ShortArray, sampleRate: Int = SAMPLE_RATE): AudioMetrics {
        if (samples.isEmpty()) return AudioMetrics(-60.0, 0.0, 0.0, "Silent", "None", DoubleArray(20))
        val vf = extractVoiceFeatures(samples, sampleRate)
        var bursts = 0
        var inVoice = false
        val win = sampleRate / 20
        var winSum = 0.0
        var winCount = 0
        for (i in samples.indices) {
            winSum += abs(samples[i].toDouble())
            winCount++
            if (winCount >= win) {
                val avg = winSum / winCount
                if (avg > 900 && !inVoice) { bursts++; inVoice = true }
                else if (avg < 450) inVoice = false
                winSum = 0.0; winCount = 0
            }
        }
        val durSec = (samples.size.toDouble() / sampleRate).coerceAtLeast(0.4)
        val pitchHz = if (vf.pitchHz > 0.0) vf.pitchHz else 0.0
        val rate = bursts / durSec
        val mood = when {
            vf.voicedFrames == 0 || vf.rmsDb < -44.0 -> "Quiet / Calm"
            pitchHz > 235 && rate > 3.2 -> "Excited / High Stress"
            pitchHz > 205 -> "Energetic / Alert"
            rate < 1.3 -> "Calm / Thoughtful"
            else -> "Balanced / Normal"
        }
        val basePitch = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getFloat("voice_base_pitch", 0f)
        val anomaly = if (basePitch > 40f && pitchHz > 40.0 && abs(pitchHz - basePitch) > basePitch * 0.45) {
            "Pitch shift detected (${pitchHz.toInt()} Hz vs baseline ${basePitch.toInt()} Hz)"
        } else "Matches baseline profile"
        return AudioMetrics(vf.rmsDb, pitchHz, rate, mood, anomaly, vf.melVec20)
    }

    // ---- Audio Capture Helpers (PCM / VAD Utterance Segmentation) ----

    fun recordPcmFixed(ctx: Context, durationMs: Long = 2400L): ShortArray? {
        if (!hasMicPerm(ctx)) return null
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
        } catch (_: Throwable) {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
        }
        var ns: NoiseSuppressor? = null
        var aec: AcousticEchoCanceler? = null
        val all = ArrayList<Short>((SAMPLE_RATE * durationMs / 1000).toInt())
        return try {
            if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            if (rec.state != AudioRecord.STATE_INITIALIZED) return null
            rec.startRecording()
            val buf = ShortArray(minBuf / 2)
            val end = System.currentTimeMillis() + durationMs
            while (System.currentTimeMillis() < end) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) for (i in 0 until n) all.add(buf[i])
            }
            rec.stop()
            all.toShortArray()
        } catch (_: Throwable) {
            null
        } finally {
            try { ns?.release() } catch (_: Throwable) {}
            try { aec?.release() } catch (_: Throwable) {}
            try { rec.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Captures a short or long spoken user command cleanly with pause-tolerant VAD endpointing
     * (allows natural 1.35s mid-sentence pauses and trims dead leading room noise).
     */
    fun recordUtteranceWithVad(
        ctx: Context,
        maxMs: Long = 18_000L,
        waitStartMs: Long = 4200L,
        abortCheck: () -> Boolean = { false },
        onLevel: (Float) -> Unit = {}
    ): ShortArray? {
        if (!hasMicPerm(ctx)) return null
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(3200)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
        } catch (_: Throwable) {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf)
        }
        var ns: NoiseSuppressor? = null
        var aec: AcousticEchoCanceler? = null
        val captured = ArrayList<Short>(SAMPLE_RATE * 10)
        return try {
            // Leave VOICE_RECOGNITION clean (OEM NoiseSuppressor clips soft Urdu consonants)
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
            if (rec.state != AudioRecord.STATE_INITIALIZED) return null
            rec.startRecording()
            val buf = ShortArray(640) // 40ms frames
            val t0 = System.currentTimeMillis()
            var noiseEst = 210.0
            var heardSpeech = false
            var speechStartMs = 0L
            var speechStartIdx = 0
            var lastVoiceMs = 0L
            var chunkCount = 0

            while (System.currentTimeMillis() - t0 < maxMs) {
                if (abortCheck()) break
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                chunkCount++
                var sq = 0.0
                var pk = 0
                val chunkStartIdx = captured.size
                for (i in 0 until n) {
                    val v = buf[i].toDouble()
                    sq += v * v
                    val a = abs(buf[i].toInt())
                    if (a > pk) pk = a
                    captured.add(buf[i])
                }
                val rms = sqrt(sq / n)
                if (!heardSpeech && chunkCount <= 6) {
                    noiseEst = (0.72 * noiseEst + 0.28 * rms).coerceIn(110.0, 1200.0)
                } else if (rms < noiseEst * 1.7) {
                    noiseEst = (0.94 * noiseEst + 0.06 * rms).coerceIn(110.0, 1200.0)
                }
                val normLvl = ((rms - noiseEst) / 2600.0).toFloat().coerceIn(0f, 1f)
                onLevel(normLvl)

                val now = System.currentTimeMillis()
                val speechThresh = maxOf(340.0, noiseEst * 2.15)
                val isVoice = (rms > speechThresh && pk > 750) || rms > maxOf(460.0, noiseEst * 2.75)
                if (isVoice) {
                    if (!heardSpeech) {
                        speechStartMs = now
                        speechStartIdx = chunkStartIdx
                    }
                    heardSpeech = true
                    lastVoiceMs = now
                }
                if (!heardSpeech && now - t0 > waitStartMs) break
                if (heardSpeech && now - speechStartMs > 700L && now - lastVoiceMs > 1350L) break
            }
            rec.stop()
            if (!heardSpeech || captured.size < SAMPLE_RATE / 4) return null
            // Keep clean 350ms pre-roll before speech onset and trim trailing dead air
            val preRoll = (SAMPLE_RATE * 0.35).toInt()
            val startTrim = (speechStartIdx - preRoll).coerceAtLeast(0)
            val endTrim = captured.size
            val trimmed = ShortArray(endTrim - startTrim)
            for (i in trimmed.indices) trimmed[i] = captured[startTrim + i]
            trimmed
        } catch (_: Throwable) {
            null
        } finally {
            try { ns?.release() } catch (_: Throwable) {}
            try { aec?.release() } catch (_: Throwable) {}
            try { rec.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Captures spoken Urdu / Hinglish / English text via Android SpeechRecognizer (blocking).
     * Uses `en-IN` by default (far more accurate for mixed Roman Urdu + app names like WhatsApp/YouTube/Group/Channel)
     * and scores up to 5 recognition candidates with phonetic command repair.
     */
    fun listenSpeechRecognizerBlocking(
        ctx: Context,
        maxMs: Long = 11_000L,
        localeTag: String = "en-IN",
        abortCheck: () -> Boolean = { false },
        onPartial: (String) -> Unit = {}
    ): String {
        if (!hasMicPerm(ctx)) return ""
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        val latch = CountDownLatch(1)
        var finalResult = ""
        var partialFallback = ""
        var sr: SpeechRecognizer? = null

        main.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(app)) {
                    latch.countDown()
                    return@post
                }
                val rec = SpeechRecognizer.createSpeechRecognizer(app)
                sr = rec
                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                    override fun onError(error: Int) { latch.countDown() }
                    override fun onPartialResults(partialResults: Bundle?) {
                        val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        val t = pickBestSpeechCandidate(list)
                        if (t.isNotEmpty()) {
                            partialFallback = t
                            try { onPartial(t) } catch (_: Throwable) {}
                        }
                    }
                    override fun onResults(results: Bundle?) {
                        val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        val best = pickBestSpeechCandidate(list)
                        if (best.isNotEmpty()) finalResult = best
                        latch.countDown()
                    }
                })
                val ri = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, localeTag)
                    putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1600L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                }
                rec.startListening(ri)
            } catch (_: Throwable) {
                latch.countDown()
            }
        }

        val deadline = System.currentTimeMillis() + maxMs.coerceIn(2500L, 20_000L)
        while (System.currentTimeMillis() < deadline) {
            if (abortCheck()) break
            if (latch.await(200, TimeUnit.MILLISECONDS)) break
        }
        main.post {
            try { sr?.cancel() } catch (_: Throwable) {}
            try { sr?.destroy() } catch (_: Throwable) {}
        }
        return finalResult.ifBlank { partialFallback }.trim()
    }

    fun pcmShortsToWavBytes(pcm: ShortArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val dataBytes = pcm.size * 2
        val out = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray())
        out.putInt(36 + dataBytes)
        out.put("WAVEfmt ".toByteArray())
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(sampleRate)
        out.putInt(sampleRate * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray())
        out.putInt(dataBytes)
        for (s in pcm) out.putShort(s)
        return out.array()
    }

    fun bytesToShorts(pcmBytes: ByteArray, len: Int = pcmBytes.size): ShortArray {
        val count = len / 2
        val shorts = ShortArray(count)
        var i = 0
        var s = 0
        while (s < count && i + 1 < len) {
            shorts[s] = (((pcmBytes[i + 1].toInt() shl 8) or (pcmBytes[i].toInt() and 0xFF))).toShort()
            s++; i += 2
        }
        return shorts
    }

    // ---- Voice Biometrics / Owner Voice Lock REMOVED (open mic for clear, unchopped recognition) ----

    fun isBiometricEnabled(ctx: Context): Boolean = false

    fun setBiometricEnabled(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("vb_enabled", false).apply()
    }

    fun getStrictness(ctx: Context): String = "relaxed"

    fun setStrictness(ctx: Context, mode: String) {}

    fun strictnessThreshold(ctx: Context): Double = 0.0

    fun getSampleCount(ctx: Context): Int = 0

    fun hasLegacyTemplateOnly(ctx: Context): Boolean = false

    fun isVoiceEnrolled(ctx: Context): Boolean = false

    fun resetBiometrics(ctx: Context) {
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
            .putBoolean("vb_enabled", false)
            .putBoolean("vb_v2_ready", false)
            .putInt("vb_sample_count", 0)
            .remove("voice_print_vec")
            .remove("vb_vec_v2")
            .remove("voice_base_pitch")
            .remove("voice_base_centroid")
            .remove("vb_sample_0").remove("vb_sample_1").remove("vb_sample_2")
            .remove("vb_v2_0").remove("vb_v2_1").remove("vb_v2_2")
            .remove("vb_pitch_0").remove("vb_pitch_1").remove("vb_pitch_2")
            .remove("vb_cent_0").remove("vb_cent_1").remove("vb_cent_2")
            .apply()
    }

    fun recordTrainingSample(ctx: Context, stepIndex: Int): Pair<Boolean, String> {
        val idx = stepIndex.coerceIn(0, 2)
        val samples = recordPcmFixed(ctx, 2400L) ?: return false to "Microphone permission required"
        val vf = extractVoiceFeatures(samples, SAMPLE_RATE)
        if (vf.voicedFrames < 7 || vf.peakAbs < 1100 || vf.pitchHz <= 0.0) {
            return false to "Silence/noise detected — speak \"Hey Nova, wake up\" clearly"
        }
        val f = File(ctx.filesDir, "voice_profiles/sample_${idx + 1}.wav").apply { parentFile?.mkdirs() }
        try { writeWavWithWatermark(f, samples, SAMPLE_RATE, "NOVA-USER-CONSENTED-AUDIO") } catch (_: Throwable) {}

        val prefs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("vb_v2_$idx", vf.melVec20.joinToString(","))
            .putFloat("vb_pitch_$idx", vf.pitchHz.toFloat())
            .putFloat("vb_cent_$idx", vf.spectralCentroidHz.toFloat())
            .apply()

        val vecs = (0..2).mapNotNull { i ->
            val raw = prefs.getString("vb_v2_$i", "") ?: ""
            val arr = raw.split(",").mapNotNull { it.toDoubleOrNull() }
            if (arr.size == 20) arr else null
        }
        val avgVec = DoubleArray(20)
        for (v in vecs) for (b in 0 until 20) avgVec[b] += v[b] / vecs.size
        // Re-normalize average template
        var nSq = 0.0
        for (v in avgVec) nSq += v * v
        val norm = sqrt(nSq).coerceAtLeast(1e-6)
        for (b in 0 until 20) avgVec[b] /= norm

        val pitches = (0..2).map { prefs.getFloat("vb_pitch_$it", 0f) }.filter { it > 40f }
        val avgPitch = if (pitches.isNotEmpty()) pitches.average().toFloat() else vf.pitchHz.toFloat()
        val cents = (0..2).map { prefs.getFloat("vb_cent_$it", 0f) }.filter { it > 100f }
        val avgCent = if (cents.isNotEmpty()) cents.average().toFloat() else vf.spectralCentroidHz.toFloat()

        val count = maxOf(getSampleCount(ctx), idx + 1).coerceAtMost(3)
        prefs.edit()
            .putBoolean("vb_v2_ready", true)
            .putInt("vb_sample_count", count)
            .putFloat("voice_base_pitch", avgPitch)
            .putFloat("voice_base_centroid", avgCent)
            .putString("vb_vec_v2", avgVec.joinToString(","))
            .apply()

        if (count >= 3) {
            setBiometricEnabled(ctx, true)
            NovaRepo.logConsent(ctx, "voice_biometric", true, "Completed 3-step 20-band Mel+Pitch voiceprint (${avgPitch.toInt()} Hz)")
        }
        return true to "Sample ${idx + 1} captured (${vf.pitchHz.toInt()} Hz, ${vf.voicedFrames} voiced frames)"
    }

    fun enrollVoicePrint(ctx: Context): String {
        val (ok, msg) = recordTrainingSample(ctx, 0)
        return if (ok) "Voiceprint updated: $msg" else msg
    }

    private fun scoreFeaturesAgainstOwner(
        ctx: Context,
        vf: VoiceFeatures,
        minVoicedFrames: Int = 6,
        thresholdOffset: Double = 0.0
    ): Triple<Boolean, Int, String> {
        // 1) STRICT Silence / Noise Gate — NEVER allow cosine similarity to run on silence or fan hiss!
        if (vf.voicedFrames < minVoicedFrames || vf.peakAbs < 950) {
            return Triple(false, 0, "0% — No speech detected (Silence rejected)")
        }
        if (vf.pitchHz <= 0.0) {
            return Triple(false, 8, "8% — Unvoiced noise rejected")
        }

        val p = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (!isVoiceEnrolled(ctx)) {
            return Triple(false, 0, "Voice Match v2 not trained yet — record Samples 1–3")
        }
        val enrolled = (p.getString("vb_vec_v2", "") ?: "").split(",").mapNotNull { it.toDoubleOrNull() }.toDoubleArray()
        if (enrolled.size != 20) {
            return Triple(false, 0, "Voice template incomplete — re-record Samples 1–3")
        }

        // Mean-centered 20-band Log-Mel cosine similarity (-1..1). Different vocal tracts typically drop to 0.35–0.65; same owner 0.80–0.96
        val melCos = cosineSimilarity(enrolled, vf.melVec20).coerceIn(-1.0, 1.0)
        val spectralScore = ((melCos + 0.1) / 1.1).coerceIn(0.0, 1.0)

        // Normalized F0 pitch proximity (penalizes other voices with higher/lower fundamental frequency)
        val ownerPitch = p.getFloat("voice_base_pitch", 0f).toDouble()
        val pitchScore = if (ownerPitch > 50.0 && vf.pitchHz > 50.0) {
            val ratioDiff = abs(kotlin.math.ln(vf.pitchHz / ownerPitch)) // semitone-invariant log ratio
            kotlin.math.exp(-3.2 * ratioDiff)
        } else 0.72

        // Spectral centroid proximity (vocal tract brightness)
        val ownerCent = p.getFloat("voice_base_centroid", 0f).toDouble()
        val centScore = if (ownerCent > 200.0 && vf.spectralCentroidHz > 200.0) {
            val cDiff = abs(vf.spectralCentroidHz - ownerCent) / ownerCent.coerceAtLeast(400.0)
            kotlin.math.exp(-1.6 * cDiff)
        } else 0.80

        val combined = (0.64 * spectralScore + 0.24 * pitchScore + 0.12 * centScore).coerceIn(0.0, 1.0)
        val thresh = (strictnessThreshold(ctx) + thresholdOffset).coerceIn(0.56, 0.92)
        val pct = (combined * 100.0).toInt().coerceIn(0, 100)
        val ok = combined >= thresh
        val label = if (ok) {
            "OWNER VERIFIED ($pct% match • ${vf.pitchHz.toInt()} Hz)"
        } else {
            "OTHER SPEAKER BLOCKED ($pct% match • need ${(thresh * 100).toInt()}%+)"
        }
        return Triple(ok, pct, label)
    }

    fun verifyVoicePrint(ctx: Context): Pair<Boolean, String> =
        true to "Open Mic Active (Voice Biometrics removed)"

    fun verifyShorts(ctx: Context, shorts: ShortArray): Pair<Boolean, Int> = true to 100

    /** Open mic: always allow streaming PCM16 audio without speaker rejection. */
    fun verifyPcmBuffer(ctx: Context, pcmBytes: ByteArray, len: Int): Pair<Boolean, Int> = true to 100

    /** Open mic: always pass live turns straight through without onset blocking. */
    fun verifyLiveTurnOnset(ctx: Context, pcmBytes: ByteArray, len: Int): Pair<Boolean, Int> = true to 100

    private fun cosineSimilarity(a: DoubleArray, b: DoubleArray): Double {
        var dot = 0.0; var na = 0.0; var nb = 0.0
        for (i in 0 until minOf(a.size, b.size)) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / (sqrt(na) * sqrt(nb)).coerceAtLeast(1e-6)
    }

    /** Feature 3, 15, 20, 23: Play consented self-voice recording with context pitch/speed modulation & watermark audit. */
    fun playModifiedVoice(ctx: Context, wavFile: File, contextPreset: String): String {
        if (!hasVoiceConsent(ctx)) return "Consent required: verify self-voice consent first."
        if (!wavFile.exists()) return "Record your voice sample first."
        val (pitch, speed) = when (contextPreset.lowercase()) {
            "deep", "formal" -> 0.84f to 0.96f
            "bright", "energetic" -> 1.18f to 1.08f
            "soft", "calm" -> 0.94f to 0.90f
            "robot", "persona" -> 0.72f to 1.02f
            else -> 1.0f to 1.0f
        }
        NovaRepo.logConsent(ctx, "voice_playback_modified", true, "Preset=$contextPreset pitch=$pitch speed=$speed file=${wavFile.name}")
        return try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(wavFile.absolutePath)
            mp.prepare()
            if (Build.VERSION.SDK_INT >= 23) {
                mp.playbackParams = PlaybackParams().setPitch(pitch).setSpeed(speed)
            }
            mp.setOnCompletionListener { it.release() }
            mp.start()
            "Playing watermarked voice ($contextPreset)"
        } catch (e: Exception) {
            "Playback error: ${e.message}"
        }
    }

    /** Feature 16 Extra: Analyze currently playing or mic-captured song and search song name + details. */
    fun analyzeAndIdentifySong(ctx: Context, queryHint: String = "", listenMic: Boolean = false): SongAnalysis {
        var detectedTitle = queryHint.trim()
        var audioNote = ""
        val currentTrack = MusicPlayer.current
        if (detectedTitle.isBlank() && currentTrack != null) {
            detectedTitle = currentTrack.title
            audioNote = "Matched active NOVA track (${currentTrack.durMs / 1000}s). "
        }
        if (listenMic && hasMicPerm(ctx)) {
            val snap = File(ctx.cacheDir, "song_snap.wav")
            val m = recordWithNoiseSuppression(ctx, snap, 3000L)
            if (m != null) {
                audioNote += "Captured audio: ${m.rmsDb.toInt()} dBFS, peak freq ~${m.pitchHz.toInt()} Hz, energy ${m.moodLabel}. "
                if (detectedTitle.isBlank() && Keys.active(ctx).isNotBlank() && snap.exists()) {
                    val aiGuess = identifyAudioWithGemini(ctx, snap)
                    if (aiGuess.isNotBlank()) detectedTitle = aiGuess
                }
            }
        }
        val cleanQuery = detectedTitle
            .replace(Regex("\\([^)]*\\)|\\[[^]]*\\]|official|video|audio|mp3|4k|hd", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[_-]+"), " ")
            .trim()
        if (cleanQuery.isBlank()) {
            return SongAnalysis(
                songName = "No song hint captured",
                artist = "Unknown",
                album = "-",
                genre = "-",
                releaseDate = "-",
                details = "${audioNote}Play a song in NOVA Music Player or type/hum lyrics or song keywords to search."
            )
        }
        try {
            val url = "https://itunes.apple.com/search?term=" + Uri.encode(cleanQuery) + "&media=music&limit=1"
            val req = Request.Builder().url(url).build()
            Net.client(readTimeoutSec = 15).newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val arr = JSONObject(resp.body?.string() ?: "{}").optJSONArray("results")
                    if (arr != null && arr.length() > 0) {
                        val r = arr.getJSONObject(0)
                        val track = r.optString("trackName", cleanQuery)
                        val artist = r.optString("artistName", "Unknown Artist")
                        val album = r.optString("collectionName", "Single")
                        val genre = r.optString("primaryGenreName", "Music")
                        val date = r.optString("releaseDate", "").take(10)
                        val durSec = r.optLong("trackTimeMillis", 0L) / 1000L
                        val extraAi = if (Keys.hasAnyAi(ctx)) {
                            val prompt = "Give a short 3-line musical & mood analysis (tempo feel, genre vibe, meaning) for the song '$track' by '$artist'."
                            val g = AiCloud.postGeminiCompatible(ctx, JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))))
                            if (g.ok) extractText(g.text) else ""
                        } else ""
                        return SongAnalysis(
                            songName = track,
                            artist = artist,
                            album = album,
                            genre = genre,
                            releaseDate = date.ifBlank { "-" },
                            details = "${audioNote}Duration: ${durSec / 60}m ${durSec % 60}s\n$extraAi".trim()
                        )
                    }
                }
            }
        } catch (_: Exception) {}
        return SongAnalysis(
            songName = cleanQuery,
            artist = "Local / Unindexed",
            album = "-",
            genre = "-",
            releaseDate = "-",
            details = "${audioNote}No online catalog match found; showing local track analysis."
        )
    }

    private fun identifyAudioWithGemini(ctx: Context, wavFile: File): String {
        return try {
            val b64 = android.util.Base64.encodeToString(wavFile.readBytes().take(512 * 1024).toByteArray(), android.util.Base64.NO_WRAP)
            val body = JSONObject().put("contents", JSONArray().put(
                JSONObject().put("role", "user").put("parts", JSONArray()
                    .put(JSONObject().put("text", "Listen to this audio clip. If you recognize the song name and artist, reply ONLY with 'Song Name - Artist'. If unclear, reply empty."))
                    .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", b64))))
            ))
            val res = GeminiRest.post(ctx, body)
            if (res.ok) extractText(res.text).lines().firstOrNull()?.take(80) ?: "" else ""
        } catch (_: Exception) { "" }
    }

    /** Feature 17 & 30: Summarize voice note / meeting transcript. */
    fun summarizeTranscript(ctx: Context, transcript: String): String {
        if (transcript.isBlank()) return "Empty transcript."
        if (Keys.hasAnyAi(ctx) && Net.online(ctx)) {
            val prompt = "Summarize this voice note / meeting into: 1) Key Points, 2) Action Items, 3) Decisions. Keep it concise:\n\n${transcript.take(10000)}"
            val res = AiCloud.postGeminiCompatible(ctx, JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))))
            if (res.ok) return extractText(res.text)
        }
        val sents = transcript.split(Regex("[.!?\\n]+")).map { it.trim() }.filter { it.length > 15 }
        return if (sents.isEmpty()) transcript.take(280) else "Summary:\n• " + sents.take(4).joinToString("\n• ")
    }

    private fun extractText(raw: String): String = try {
        val parts = JSONObject(raw).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        buildString {
            if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text", "") ?: "")
        }.ifBlank { raw.take(600) }
    } catch (_: Exception) { raw.take(600) }
}
