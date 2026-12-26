package com.nova.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Live call foreground service:
 * - Gemini Live WebSocket when Gemini key is active (and not OpenAI-preferred).
 * - OpenAI Live Voice Loop (SpeechRecognizer -> OpenAiRest + tools -> VoiceEngine)
 *   whenever ONLY an OpenAI key is configured or user chooses OpenAI first.
 */
class LiveService : Service() {
    companion object {
        @Volatile var instance: LiveService? = null
        @Volatile var lastStatus = "Ready"
        var onStatus: ((String) -> Unit)? = null
        var onSpeaking: ((Boolean) -> Unit)? = null
        var onEnd: (() -> Unit)? = null
        fun isRunning() = instance != null
        @Volatile var liveClient: LiveClient? = null
        @Volatile var oaiSession: OpenAiVoiceSession? = null

        fun sendText(t: String) {
            liveClient?.sendText(t)
                ?: oaiSession?.sendText(t)
                ?: onStatus?.invoke("Pehle NOVA Start karo")
        }

        fun sendPhoto(b: ByteArray) {
            liveClient?.sendPhoto(b)
                ?: onStatus?.invoke("Camera live photo Gemini key ke saath chalta hai")
        }
    }

    private var client: LiveClient? = null
    private var openAiLoop: OpenAiVoiceSession? = null
    private var bubble: Bubble? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var chargingRx: ChargingReceiver? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("nova_live", "NOVA live", NotificationManager.IMPORTANCE_LOW))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "nova_live")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("NOVA live")
            .setContentText("Always listening - screen off ho tab bhi baat jaari rahegi")
            .setContentIntent(pi).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
        instance = this
        Memory.init(this)
        if (wakeLock == null) {
            try {
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nova:live_voice").apply { acquire() }
            } catch (_: Throwable) {}
        }
        if (chargingRx == null) {
            try {
                val rx = ChargingReceiver()
                val f = IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction(Intent.ACTION_BATTERY_CHANGED)
                }
                if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, RECEIVER_EXPORTED) else registerReceiver(rx, f)
                chargingRx = rx
            } catch (_: Throwable) {}
        }

        val wakePhrase = i?.getStringExtra("wake_phrase")?.trim().orEmpty()
        if (client == null && openAiLoop == null) {
            val p = getSharedPreferences("nova", MODE_PRIVATE)
            p.edit().putBoolean("college", false).apply()

            if (!Keys.hasAnyAi(this)) {
                report("Gemini ya OpenAI API key daalo - Setup mein")
                onEnd?.invoke()
                stopSelf()
                return START_NOT_STICKY
            }

            val gemKey = Keys.active(this)
            val useOpenAiLive = OpenAiRest.hasKey(this) &&
                (gemKey.isEmpty() || Keys.aiProviderPref(this) == "openai")

            if (!useOpenAiLive && gemKey.isNotEmpty()) {
                val persona = Personas.current(this)
                val user = Personas.userName(this)
                val c = LiveClient(this, gemKey, persona, user,
                    { s -> lastStatus = s; onStatus?.invoke(s) },
                    { v -> Vol.setSpeaking(v); onSpeaking?.invoke(v) },
                    { Vol.setSpeaking(false); onEnd?.invoke(); stopSelf() },
                    { name, args -> Tools.execute(applicationContext, name, args) })
                client = c
                liveClient = c
                showFloatingBubble(onMicMute = { c.setMicMuted(!Vol.micMuted) }, onStop = { c.stop() })?.let { b ->
                    c.onActive = { a -> b.setActive(a) }
                }
                c.start()
                if (wakePhrase.isNotEmpty()) c.wakeNow(wakePhrase)
            } else {
                val s = OpenAiVoiceSession(
                    appCtx = applicationContext,
                    onStatus = { st -> lastStatus = st; onStatus?.invoke(st) },
                    onSpeaking = { spk -> Vol.setSpeaking(spk); onSpeaking?.invoke(spk) },
                    onEnd = { Vol.setSpeaking(false); onEnd?.invoke(); stopSelf() }
                )
                openAiLoop = s
                oaiSession = s
                showFloatingBubble(
                    onMicMute = {
                        Vol.micMuted = !Vol.micMuted
                        report(if (Vol.micMuted) "Mic MUTED" else "OpenAI Voice Listening...")
                    },
                    onStop = { s.stop() }
                )?.let { b -> b.setActive(true) }
                s.start(wakePhrase)
            }
        } else if (wakePhrase.isNotEmpty()) {
            client?.wakeNow(wakePhrase)
            openAiLoop?.sendText(wakePhrase)
        }
        return START_NOT_STICKY
    }

    private fun showFloatingBubble(onMicMute: () -> Unit, onStop: () -> Unit): Bubble? {
        val p = getSharedPreferences("nova", MODE_PRIVATE)
        if (!p.getBoolean("bubble", true) || !android.provider.Settings.canDrawOverlays(this)) return null
        val items = listOf<Pair<String, () -> Unit>>(
            "🎤 Mic mute / unmute" to onMicMute,
            "🔇 NOVA awaaz mute / unmute" to {
                Vol.speakerMuted = !Vol.speakerMuted
                report(if (Vol.speakerMuted) "NOVA ki awaaz mute - text se baat karo" else "NOVA ki awaaz ON")
            },
            "🔉 Volume kam" to { vol(false) },
            "🔊 Volume zyada" to { vol(true) },
            "⏭ Ads auto-skip ON/OFF" to { toggleAds() },
            "📋 Clipboard save" to { Thread { val r = ClipStore.grabBlocking(applicationContext); Handler(Looper.getMainLooper()).post { report(r) } }.start() },
            "🎵 Music pause / play" to { report(if (MusicPlayer.isPlaying()) MusicPlayer.pause() else MusicPlayer.resume()) },
            "💾 Backup abhi" to { Thread { val r = Backup.backupToDownloads(applicationContext); Handler(Looper.getMainLooper()).post { report(r) } }.start() },
            "⛔ Off NOVA" to onStop
        )
        return Bubble(this, onMicMute, {}, items).also { bubble = it; it.show() }
    }

    private fun toggleAds() {
        val p = getSharedPreferences("nova", MODE_PRIVATE)
        val on = !p.getBoolean("adskip", true)
        p.edit().putBoolean("adskip", on).apply()
        report(if (on) "⏭ Ads auto-skip ON" else "Ads auto-skip OFF")
    }

    private fun vol(up: Boolean) {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val d = if (up) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
        try { am.adjustStreamVolume(android.media.AudioManager.STREAM_VOICE_CALL, d, 0) } catch (_: Exception) {}
        try { am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, d, android.media.AudioManager.FLAG_SHOW_UI) } catch (_: Exception) {}
    }

    private fun report(s: String) { lastStatus = s; onStatus?.invoke(s) }

    override fun onDestroy() {
        try { chargingRx?.let { unregisterReceiver(it) } } catch (_: Throwable) {}
        chargingRx = null
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Throwable) {}
        wakeLock = null
        bubble?.hide(); bubble = null
        client?.stop(); client = null; liveClient = null
        openAiLoop?.stop(); openAiLoop = null; oaiSession = null
        if (instance === this) instance = null
        super.onDestroy()
        Handler(Looper.getMainLooper()).postDelayed({
            try { WakeService.syncWithPrefs(applicationContext) } catch (_: Throwable) {}
        }, 450L)
    }

    /** Continuous hands-free conversational loop for OpenAI when Gemini Live isn't active. */
    class OpenAiVoiceSession(
        private val appCtx: android.content.Context,
        private val onStatus: (String) -> Unit,
        private val onSpeaking: (Boolean) -> Unit,
        private val onEnd: () -> Unit
    ) {
        @Volatile private var running = false
        private val main = Handler(Looper.getMainLooper())
        private val typedQueue = LinkedBlockingQueue<String>()
        private var loopThread: Thread? = null

        fun start(initialText: String = "") {
            if (running) return
            running = true
            if (initialText.isNotBlank()) typedQueue.offer(initialText)
            main.post { onStatus("OpenAI Voice Ready — boliye Sir") }
            loopThread = Thread {
                try {
                    while (running) {
                        if (CallAssistant.isAnyCallActive(appCtx)) {
                            main.post { onStatus("Paused (Call active)") }
                            Thread.sleep(900L)
                            continue
                        }
                        if (Vol.micMuted) {
                            val pendingTyped = typedQueue.poll(600L, TimeUnit.MILLISECONDS)
                            if (pendingTyped != null && running) {
                                handleTurn(pendingTyped)
                            }
                            continue
                        }
                        val typed = typedQueue.poll()
                        if (typed != null) {
                            handleTurn(typed)
                            continue
                        }
                        main.post { onStatus("OpenAI Listening... boliye Sir") }
                        val heard = VoiceIntelligence.listenSpeechRecognizerBlocking(
                            appCtx,
                            maxMs = 9500L,
                            abortCheck = { !running || Vol.micMuted || typedQueue.isNotEmpty() || CallAssistant.isAnyCallActive(appCtx) }
                        )
                        if (!running) break
                        val pendingTyped = typedQueue.poll()
                        val input = pendingTyped ?: heard
                        if (input.isNotBlank()) {
                            handleTurn(input)
                        } else {
                            Thread.sleep(250L)
                        }
                    }
                } catch (_: InterruptedException) {
                } finally {
                    main.post { onSpeaking(false) }
                }
            }.also { it.isDaemon = true; it.start() }
        }

        private fun handleTurn(text: String) {
            main.post { onStatus("OpenAI Thinking...") }
            ChatLog.add("user", text)
            val res = OfflineBrain.askFast(appCtx, text, null)
            val reply = res.reply.ifBlank { "Ho gaya Sir." }
            ChatLog.add("nova", reply)
            WallBus.pushFeed("LIVE", "${text.take(40)} -> ${reply.take(60)}")
            main.post { onStatus(reply.take(80)) }
            if (!Vol.speakerMuted && running && !CallAssistant.isAnyCallActive(appCtx)) {
                main.post { onSpeaking(true) }
                try {
                    VoiceEngine.speakOfflineBlocking(appCtx, reply.take(420), 14_000L)
                } finally {
                    main.post { onSpeaking(false) }
                }
            }
        }

        fun sendText(t: String) {
            if (t.isNotBlank()) typedQueue.offer(t.trim())
        }

        fun stop() {
            if (!running) return
            running = false
            try { loopThread?.interrupt() } catch (_: Throwable) {}
            main.post {
                onSpeaking(false)
                onEnd()
            }
        }
    }
}
