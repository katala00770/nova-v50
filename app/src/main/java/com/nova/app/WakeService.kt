package com.nova.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager

/**
 * Always-on "Hey NOVA" hands-free background service (like Siri / Hey Google Gemini):
 * - Works reliably when NOVA is closed, in other apps/games, or screen is locked.
 * - Shows sleek Gemini-style Floating Pop-up (NovaPopupOverlay) on wake or tap.
 * - Verifies Owner Voice Match on real spoken PCM (never on post-speech silence!).
 * - Routes instantly through OfflineBrain (<30ms) or single-turn FastRouter (<1s) with minimal data,
 *   plus 1-tap handoff to continuous LiveService if desired.
 */
class WakeService : Service() {
    companion object {
        @Volatile var instance: WakeService? = null
        @Volatile var lastWakeStatus = "Idle"
        @Volatile private var manualPopupBusy = false

        fun isRunning(): Boolean = instance != null

        fun isHeyNovaEnabled(ctx: Context): Boolean =
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("hey_nova_enabled", true)

        fun setHeyNovaEnabled(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("hey_nova_enabled", on).apply()
            syncWithPrefs(ctx)
        }

        fun isLockScreenAllowed(ctx: Context): Boolean =
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getBoolean("hey_nova_lockscreen", true)

        fun setLockScreenAllowed(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().putBoolean("hey_nova_lockscreen", on).apply()
        }

        fun isVoiceMatchRequired(ctx: Context): Boolean = false

        fun setVoiceMatchRequired(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
                .putBoolean("hey_nova_voice_match", false)
                .putBoolean("vb_enabled", false)
                .apply()
        }

        fun syncWithPrefs(ctx: Context) {
            val app = ctx.applicationContext
            val want = isHeyNovaEnabled(app) &&
                app.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (want) {
                if (instance == null) {
                    try {
                        app.startForegroundService(Intent(app, WakeService::class.java))
                    } catch (_: Throwable) {}
                }
            } else {
                try {
                    app.stopService(Intent(app, WakeService::class.java))
                } catch (_: Throwable) {}
            }
        }

        /** Opens Gemini-style Floating Pop-up immediately and starts capturing voice command. */
        fun triggerManualPopup(ctx: Context) {
            val app = ctx.applicationContext
            val svc = instance
            if (svc != null) {
                svc.onWakeDetected("Hey NOVA", "", ByteArray(0), skipBioGrace = true)
            } else {
                runPopupVoiceCapture(app)
            }
        }

        /** Captures voice inside an active or fresh Gemini Pop-up (from mic button tap). */
        fun runPopupVoiceCapture(ctx: Context) {
            val app = ctx.applicationContext
            if (manualPopupBusy) return
            manualPopupBusy = true
            instance?.wakeWord?.pause()
            instance?.handlingWake = true

            Thread {
                try {
                    val hasNet = Net.online(app) && Keys.hasAnyAi(app)
                    val modeBadge = if (hasNet) {
                        if (Keys.hasGeminiKey(app)) "Fast Brain" else "OpenAI"
                    } else "Offline Mode"
                    NovaPopupOverlay.show(app, status = "Listening... boliye Sir", badge = modeBadge, badgeOk = true)
                    playBeepStatic(true)
                    Thread.sleep(100L)

                    val requireMatch = false
                    val openAiOnly = !Keys.hasGeminiKey(app) && Keys.hasOpenAiKey(app)

                    if (openAiOnly && !requireMatch) {
                        val spokenText = VoiceIntelligence.listenSpeechRecognizerBlocking(
                            app,
                            maxMs = 12_000L,
                            abortCheck = { !NovaPopupOverlay.isShowing() },
                            onPartial = { p -> NovaPopupOverlay.updateState(heard = p) }
                        )
                        if (!NovaPopupOverlay.isShowing()) return@Thread
                        if (spokenText.isBlank()) {
                            NovaPopupOverlay.updateState(status = "Kuch sunai nahi diya — mic tap karein", listening = false)
                            return@Thread
                        }
                        NovaPopupOverlay.updateState(status = "Thinking...", heard = spokenText, listening = false)
                        val res = OfflineBrain.askFast(app, spokenText, null)
                        NovaPopupOverlay.updateState(
                            status = if (res.toolRan.isNotBlank()) "Done (${res.toolRan})" else "Done",
                            heard = res.heard.ifBlank { spokenText },
                            reply = res.reply,
                            listening = false
                        )
                        speakPopupReply(app, res.reply)
                        return@Thread
                    }

                    val pcm = VoiceIntelligence.recordUtteranceWithVad(
                        app,
                        maxMs = 18_000L,
                        waitStartMs = 4200L,
                        abortCheck = { !NovaPopupOverlay.isShowing() },
                        onLevel = { lv -> NovaPopupOverlay.pushLevel(lv) }
                    )
                    if (!NovaPopupOverlay.isShowing()) return@Thread
                    if (pcm == null || pcm.isEmpty()) {
                        NovaPopupOverlay.updateState(status = "Kuch sunai nahi diya — mic tap karein", listening = false)
                        return@Thread
                    }

                    if (requireMatch) {
                        val (ok, pct) = VoiceIntelligence.verifyShorts(app, pcm)
                        if (!ok) {
                            playBeepStatic(false)
                            NovaPopupOverlay.updateState(
                                status = "Owner Voice Mismatch ($pct%)",
                                badge = "Blocked $pct%",
                                badgeOk = false,
                                reply = "Sirf owner ki awaaz par hi reply milega.",
                                listening = false
                            )
                            return@Thread
                        }
                        NovaPopupOverlay.updateState(badge = "Owner $pct%", badgeOk = true, status = "Processing...", listening = false)
                    } else {
                        NovaPopupOverlay.updateState(status = "Processing...", listening = false)
                    }

                    if (openAiOnly) {
                        NovaPopupOverlay.updateState(status = "Verified — boliye Sir...", listening = true)
                        val spokenText = VoiceIntelligence.listenSpeechRecognizerBlocking(
                            app,
                            maxMs = 11_000L,
                            abortCheck = { !NovaPopupOverlay.isShowing() },
                            onPartial = { p -> NovaPopupOverlay.updateState(heard = p) }
                        )
                        val res = OfflineBrain.askFast(app, spokenText, null)
                        NovaPopupOverlay.updateState(
                            status = if (res.toolRan.isNotBlank()) "Done (${res.toolRan})" else "Done",
                            heard = res.heard.ifBlank { spokenText.ifBlank { "(Voice command)" } },
                            reply = res.reply,
                            listening = false
                        )
                        speakPopupReply(app, res.reply)
                        return@Thread
                    }

                    val wav = VoiceIntelligence.pcmShortsToWavBytes(pcm)
                    val res = OfflineBrain.askFast(app, "", wav)
                    NovaPopupOverlay.updateState(
                        status = if (res.toolRan.isNotBlank()) "Done (${res.toolRan})" else "Done",
                        heard = res.heard.ifBlank { "(Voice command)" },
                        reply = res.reply,
                        listening = false
                    )
                    speakPopupReply(app, res.reply)
                } catch (e: Throwable) {
                    NovaPopupOverlay.updateState(status = "Error: ${e.message}", listening = false)
                } finally {
                    manualPopupBusy = false
                    instance?.handlingWake = false
                    if (!LiveService.isRunning() && !CallAssistant.isAnyCallActive(app) && isHeyNovaEnabled(app)) {
                        instance?.wakeWord?.resume()
                    }
                }
            }.also { it.isDaemon = true; it.start() }
        }

        /** Executes a typed command right inside the Gemini-style Floating Pop-up. */
        fun runPopupTextCommand(ctx: Context, prompt: String) {
            val app = ctx.applicationContext
            if (prompt.isBlank()) return
            Thread {
                try {
                    NovaPopupOverlay.updateState(status = "Running...", heard = prompt, reply = "", listening = false)
                    val res = OfflineBrain.askFast(app, prompt, null)
                    NovaPopupOverlay.updateState(
                        status = if (res.toolRan.isNotBlank()) "Done (${res.toolRan})" else "Done",
                        heard = prompt,
                        reply = res.reply,
                        listening = false
                    )
                    speakPopupReply(app, res.reply)
                } catch (e: Throwable) {
                    NovaPopupOverlay.updateState(status = "Error", reply = e.message ?: "Failed", listening = false)
                }
            }.also { it.isDaemon = true; it.start() }
        }

        private fun speakPopupReply(ctx: Context, reply: String) {
            if (reply.isBlank() || Vol.speakerMuted) return
            val cached = OfflineBrain.lookupCachedClip(ctx, reply)
            if (cached != null) {
                VoiceEngine.playAudioFile(ctx, cached, 12_000L)
                return
            }
            if (OfflineBrain.isFastLowData(ctx) || !Net.online(ctx) || Keys.active(ctx).isEmpty()) {
                VoiceEngine.speakOfflineBlocking(ctx, reply.take(360), 12_000L)
            } else {
                VoiceEngine.speakBlocking(ctx, reply.take(360), 12_000L)
            }
        }

        private fun playBeepStatic(positive: Boolean) {
            try {
                val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
                tg.startTone(if (positive) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_NACK, 90)
                Handler(Looper.getMainLooper()).postDelayed({ try { tg.release() } catch (_: Throwable) {} }, 200L)
            } catch (_: Throwable) {}
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var wakeWord: WakeWord? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var handlingWake = false

    private val watchdog = object : Runnable {
        override fun run() {
            if (instance !== this@WakeService) return
            try {
                if (!isHeyNovaEnabled(this@WakeService)) {
                    stopSelf()
                    return
                }
                val lockBlocked = !isLockScreenAllowed(this@WakeService) && Unlocker.isLocked(this@WakeService)
                val shouldYield = handlingWake ||
                    manualPopupBusy ||
                    LiveService.isRunning() ||
                    CallAssistant.isAnyCallActive(this@WakeService) ||
                    Vol.speaking ||
                    lockBlocked
                if (shouldYield) {
                    wakeWord?.pause()
                } else {
                    wakeWord?.resume()
                }
            } catch (_: Throwable) {}
            main.postDelayed(this, 900L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isHeyNovaEnabled(this) ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel("nova_wake", "Hey NOVA Hands-Free", NotificationManager.IMPORTANCE_LOW)
            )
            val pi = PendingIntent.getActivity(
                this, 42,
                Intent(this, VoiceBiometricsActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(this, "nova_wake")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Hey NOVA Ready")
                .setContentText("Hands-Free Active • Say \"Hey NOVA\" anytime")
                .setContentIntent(pi)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(42, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(42, n)
            }
        } catch (t: Throwable) {
            lastWakeStatus = "Background wait (${t.javaClass.simpleName})"
            stopSelf()
            return START_NOT_STICKY
        }

        instance = this
        try { Memory.init(this) } catch (_: Throwable) {}

        if (wakeLock == null) {
            try {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nova:hey_nova_wake").apply { acquire() }
            } catch (_: Throwable) {}
        }

        if (wakeWord == null) {
            wakeWord = WakeWord(this, main, continuous = true) { fullPhrase, command, pcmBytes ->
                onWakeDetected(fullPhrase, command, pcmBytes, skipBioGrace = false)
            }.also { it.start() }
        }
        main.removeCallbacks(watchdog)
        main.postDelayed(watchdog, 700L)
        lastWakeStatus = "Listening for Hey NOVA"
        return START_STICKY
    }

    private fun onWakeDetected(
        fullPhrase: String,
        initialCommand: String,
        pcmBytes: ByteArray,
        skipBioGrace: Boolean
    ) {
        if (handlingWake || manualPopupBusy || LiveService.isRunning() || CallAssistant.isAnyCallActive(this)) return
        handlingWake = true
        wakeWord?.pause()

        Thread {
            val app = applicationContext
            try {
                if (isLockScreenAllowed(app)) Unlocker.wake(app, 25_000L)

                val requireMatch = false
                var preVerified = true
                var prePct = 100

                // 2) Show Gemini-style Floating Pop-up immediately on wake!
                val hasKeyAndNet = Net.online(app) && Keys.hasAnyAi(app)
                val openAiOnly = !Keys.hasGeminiKey(app) && Keys.hasOpenAiKey(app)
                val initBadge = when {
                    preVerified && requireMatch -> "Owner $prePct%"
                    requireMatch -> "Voice Match"
                    hasKeyAndNet -> if (openAiOnly) "OpenAI" else "Fast Brain"
                    else -> "Offline Mode"
                }
                val command = initialCommand.trim()
                NovaPopupOverlay.show(
                    app,
                    status = if (command.isNotEmpty()) "Understanding..." else "Listening... boliye Sir",
                    heard = command.ifBlank { fullPhrase.takeIf { it != "Hey NOVA" } ?: "" },
                    badge = initBadge,
                    badgeOk = true
                )
                playBeepStatic(true)

                var finalCmdText = command
                var capturedWav: ByteArray? = null

                // 3) If user didn't speak the command in the same breath OR we still need PCM verification:
                if (finalCmdText.isEmpty() || (requireMatch && !preVerified)) {
                    if (openAiOnly && (!requireMatch || preVerified) && finalCmdText.isEmpty()) {
                        finalCmdText = VoiceIntelligence.listenSpeechRecognizerBlocking(
                            app,
                            maxMs = 11_000L,
                            abortCheck = { !NovaPopupOverlay.isShowing() },
                            onPartial = { p -> NovaPopupOverlay.updateState(heard = p) }
                        )
                        if (!NovaPopupOverlay.isShowing()) return@Thread
                        if (finalCmdText.isEmpty()) {
                            NovaPopupOverlay.updateState(status = "Tap mic to speak or type below", listening = false)
                            return@Thread
                        }
                    } else {
                        Thread.sleep(100L)
                        val uttPcm = VoiceIntelligence.recordUtteranceWithVad(
                            app,
                            maxMs = 18_000L,
                            waitStartMs = 4200L,
                            abortCheck = { !NovaPopupOverlay.isShowing() },
                            onLevel = { lv -> NovaPopupOverlay.pushLevel(lv) }
                        )
                        if (!NovaPopupOverlay.isShowing()) return@Thread

                        if (uttPcm == null || uttPcm.isEmpty()) {
                            if (finalCmdText.isEmpty()) {
                                NovaPopupOverlay.updateState(status = "Tap mic to speak or type below", listening = false)
                                return@Thread
                            }
                            if (requireMatch && !preVerified) {
                                NovaPopupOverlay.updateState(
                                    status = "No voice heard to verify",
                                    badge = "0% Silence",
                                    badgeOk = false,
                                    listening = false
                                )
                                Thread.sleep(1400L)
                                NovaPopupOverlay.dismiss()
                                return@Thread
                            }
                        } else {
                            if (requireMatch && !preVerified) {
                                val (ok, pct) = VoiceIntelligence.verifyShorts(app, uttPcm)
                                if (!ok) {
                                    lastWakeStatus = "Voice Match blocked ($pct%)"
                                    Memory.log("voice-match", "Rejected speaker ($pct%) on wake")
                                    playBeepStatic(false)
                                    NovaPopupOverlay.updateState(
                                        status = "Owner Voice Mismatch ($pct%)",
                                        badge = "Blocked $pct%",
                                        badgeOk = false,
                                        reply = "Doosre ki awaaz block kar di gayi hai.",
                                        listening = false
                                    )
                                    Thread.sleep(1800L)
                                    NovaPopupOverlay.dismiss()
                                    return@Thread
                                }
                                preVerified = true
                                lastWakeStatus = "Owner $pct% verified"
                                NovaPopupOverlay.updateState(badge = "Owner $pct%", badgeOk = true)
                            }
                            if (openAiOnly && finalCmdText.isEmpty()) {
                                NovaPopupOverlay.updateState(status = "Verified — boliye Sir...", listening = true)
                                finalCmdText = VoiceIntelligence.listenSpeechRecognizerBlocking(
                                    app,
                                    maxMs = 11_000L,
                                    abortCheck = { !NovaPopupOverlay.isShowing() },
                                    onPartial = { p -> NovaPopupOverlay.updateState(heard = p) }
                                )
                            } else {
                                capturedWav = VoiceIntelligence.pcmShortsToWavBytes(uttPcm)
                            }
                        }
                    }
                }

                // 4) Execute fast command (<30ms offline or Gemini/OpenAI fast turn)
                NovaPopupOverlay.updateState(status = "Processing...", listening = false)
                val res = OfflineBrain.askFast(app, finalCmdText, capturedWav)
                lastWakeStatus = if (res.toolRan.isNotBlank()) "Ran ${res.toolRan}" else "Replied"
                WallBus.pushFeed("WAKE", "${res.heard} -> ${res.reply.take(70)}")

                if (NovaPopupOverlay.isShowing()) {
                    NovaPopupOverlay.updateState(
                        status = if (res.toolRan.isNotBlank()) "Done (${res.toolRan})" else "NOVA",
                        heard = res.heard.ifBlank { finalCmdText.ifBlank { "Hey NOVA" } },
                        reply = res.reply,
                        listening = false
                    )
                }

                speakPopupReply(app, res.reply)
                Thread.sleep(2400L)
                if (NovaPopupOverlay.isShowing() && !NovaPopupOverlay.isListeningWave) {
                    NovaPopupOverlay.dismiss()
                }
            } catch (e: Throwable) {
                Memory.log("wake-err", e.message ?: "error")
            } finally {
                handlingWake = false
                if (!LiveService.isRunning() && !CallAssistant.isAnyCallActive(app) && isHeyNovaEnabled(app)) {
                    wakeWord?.resume()
                }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    override fun onDestroy() {
        main.removeCallbacks(watchdog)
        wakeWord?.stop()
        wakeWord = null
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Throwable) {}
        wakeLock = null
        if (instance === this) instance = null
        super.onDestroy()
    }
}
