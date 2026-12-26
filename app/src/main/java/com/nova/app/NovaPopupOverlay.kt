package com.nova.app

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.*
import kotlin.math.sin

/**
 * Gemini-style glowing bottom-anchored Floating Assistant Pop-up.
 * - Shows over ANY app/game (TYPE_APPLICATION_OVERLAY) or automatically falls back to
 *   translucent WakePopupActivity when screen is locked or overlay permission is off.
 * - Features an animated Cyan-Violet-Coral Gemini SweepGradient rim + reactive waveform +
 *   instant voice transcript, NOVA reply, quick typed prompt, and 1-tap Live handoff.
 */
object NovaPopupOverlay {
    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var overlayRoot: View? = null

    @Volatile var isOverlayShowing = false
        private set

    @Volatile var currentStatus: String = "Listening... boliye"
    @Volatile var currentHeard: String = ""
    @Volatile var currentReply: String = ""
    @Volatile var currentBadge: String = "Voice Match"
    @Volatile var currentBadgeOk: Boolean = true
    @Volatile var isListeningWave: Boolean = true

    private var activeWave: GeminiWaveView? = null
    private var activeStatusTv: TextView? = null
    private var activeBadgeTv: TextView? = null
    private var activeHeardTv: TextView? = null
    private var activeReplyTv: TextView? = null
    private var activeActivityRef: WakePopupActivity? = null

    fun isShowing(): Boolean = isOverlayShowing || activeActivityRef != null

    fun registerActivity(act: WakePopupActivity?) {
        activeActivityRef = act
        if (act == null) {
            activeWave = null
            activeStatusTv = null
            activeBadgeTv = null
            activeHeardTv = null
            activeReplyTv = null
        }
    }

    fun show(
        ctx: Context,
        status: String = "Listening... boliye",
        heard: String = "",
        reply: String = "",
        badge: String = "Hey NOVA",
        badgeOk: Boolean = true
    ) {
        currentStatus = status
        currentHeard = heard
        currentReply = reply
        currentBadge = badge
        currentBadgeOk = badgeOk
        isListeningWave = true

        val app = ctx.applicationContext
        main.post {
            if (isOverlayShowing && overlayRoot != null) {
                syncViews()
                return@post
            }
            if (activeActivityRef != null) {
                syncViews()
                return@post
            }
            val locked = Unlocker.isLocked(app)
            val canDraw = try { Settings.canDrawOverlays(app) } catch (_: Throwable) { false }
            if (!locked && canDraw && attachWindowOverlay(app)) {
                syncViews()
                return@post
            }
            try {
                app.startActivity(
                    Intent(app, WakePopupActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            } catch (_: Throwable) {
                if (canDraw) attachWindowOverlay(app)
            }
        }
    }

    fun updateState(
        status: String? = null,
        heard: String? = null,
        reply: String? = null,
        badge: String? = null,
        badgeOk: Boolean? = null,
        listening: Boolean? = null
    ) {
        if (status != null) currentStatus = status
        if (heard != null) currentHeard = heard
        if (reply != null) currentReply = reply
        if (badge != null) currentBadge = badge
        if (badgeOk != null) currentBadgeOk = badgeOk
        if (listening != null) isListeningWave = listening
        main.post { syncViews() }
    }

    fun pushLevel(level01: Float) {
        main.post {
            activeWave?.pushAmplitude(level01)
        }
    }

    fun dismiss() {
        isListeningWave = false
        main.post {
            detachWindowOverlay()
            try { activeActivityRef?.finishAndRemove() } catch (_: Throwable) {}
            activeActivityRef = null
        }
    }

    private fun syncViews() {
        activeStatusTv?.text = currentStatus
        activeBadgeTv?.let { b ->
            b.text = currentBadge
            b.setTextColor(if (currentBadgeOk) Color.parseColor("#2EE6A6") else Color.parseColor("#FF6B93"))
        }
        activeHeardTv?.let { hv ->
            if (currentHeard.isBlank()) {
                hv.visibility = View.GONE
            } else {
                hv.visibility = View.VISIBLE
                hv.text = "You: \"$currentHeard\""
            }
        }
        activeReplyTv?.let { rv ->
            if (currentReply.isBlank()) {
                rv.visibility = View.GONE
            } else {
                rv.visibility = View.VISIBLE
                rv.text = currentReply
            }
        }
        activeWave?.setListening(isListeningWave)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachWindowOverlay(ctx: Context): Boolean {
        return try {
            val wMgr = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            wm = wMgr
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }

            val container = FrameLayout(ctx).apply {
                setOnTouchListener { _, ev ->
                    if (ev.action == android.view.MotionEvent.ACTION_OUTSIDE) {
                        dismiss()
                        true
                    } else false
                }
            }
            val panel = buildPanel(ctx) { dismiss() }
            val padH = dp(ctx, 12)
            val padB = dp(ctx, 20)
            container.setPadding(padH, dp(ctx, 8), padH, padB)
            if (Build.VERSION.SDK_INT >= 30) {
                container.setOnApplyWindowInsetsListener { v, insets ->
                    val nav = insets.getInsets(WindowInsets.Type.navigationBars() or WindowInsets.Type.ime())
                    v.setPadding(padH, dp(ctx, 8), padH, padB + nav.bottom)
                    insets
                }
            }
            container.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            wMgr.addView(container, lp)
            overlayRoot = container
            isOverlayShowing = true
            true
        } catch (_: Throwable) {
            overlayRoot = null
            isOverlayShowing = false
            false
        }
    }

    private fun detachWindowOverlay() {
        val root = overlayRoot ?: return
        try { wm?.removeViewImmediate(root) } catch (_: Throwable) {
            try { wm?.removeView(root) } catch (_: Throwable) {}
        }
        overlayRoot = null
        isOverlayShowing = false
        if (activeActivityRef == null) {
            activeWave = null
            activeStatusTv = null
            activeBadgeTv = null
            activeHeardTv = null
            activeReplyTv = null
        }
    }

    private fun dp(ctx: Context, x: Int): Int = (x * ctx.resources.displayMetrics.density).toInt()

    /** Builds the glowing Gemini-style assistant sheet view (shared by Overlay and WakePopupActivity). */
    fun buildPanel(ctx: Context, onDismiss: () -> Unit): View {
        val card = GeminiGlowCard(ctx)
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
        }

        // Top Bar: Glowing Spark + NOVA + Badge + Live + Close
        val topRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val spark = IconView(ctx).apply {
            icon = "sparkle"
            tint = Color.parseColor("#38E8FF")
            contentDescription = "NOVA Gemini Pop-up"
        }
        val titleCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 10), 0, dp(ctx, 6), 0)
        }
        val titleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(ctx).apply {
            text = "NOVA"
            textSize = 15.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            setTextColor(Color.WHITE)
        })
        val badgeTv = TextView(ctx).apply {
            text = currentBadge
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (currentBadgeOk) Color.parseColor("#2EE6A6") else Color.parseColor("#FF6B93"))
            setPadding(dp(ctx, 8), dp(ctx, 2), dp(ctx, 8), dp(ctx, 2))
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 10).toFloat()
                setColor(Color.parseColor("#1D2A44"))
            }
        }
        activeBadgeTv = badgeTv
        titleRow.addView(badgeTv, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(ctx, 8) })

        val statusTv = TextView(ctx).apply {
            text = currentStatus
            textSize = 12.5f
            setTextColor(Color.parseColor("#A9B8D4"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        activeStatusTv = statusTv
        titleCol.addView(titleRow)
        titleCol.addView(statusTv)

            val liveBtn = TextView(ctx).apply {
            text = "Live"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = dp(ctx, 56)
            minHeight = dp(ctx, 48)
            setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0)
            contentDescription = "Open full NOVA Live Mode"
            tag = "popup_live_btn"
            background = SunsetUiHelper.gradientPill(ctx, 22)
            setOnClickListener {
                onDismiss()
                try {
                    val li = Intent(ctx, LiveService::class.java).putExtra("wake_phrase", currentHeard.ifBlank { "Hey NOVA" })
                    ctx.startForegroundService(li)
                } catch (_: Throwable) {}
            }
        }

        val closeBtn = TextView(ctx).apply {
            text = "✕"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#B8C6DF"))
            gravity = Gravity.CENTER
            minWidth = dp(ctx, 48)
            minHeight = dp(ctx, 48)
            contentDescription = "Close NOVA pop-up"
            tag = "popup_close_btn"
            setOnClickListener { onDismiss() }
        }

        topRow.addView(spark, LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)))
        topRow.addView(titleCol, LinearLayout.LayoutParams(0, -2, 1f))
        topRow.addView(liveBtn, LinearLayout.LayoutParams(-2, dp(ctx, 48)).apply { rightMargin = dp(ctx, 4) })
        topRow.addView(closeBtn, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        body.addView(topRow)

        // Reactive Gemini Wave Bar
        val wave = GeminiWaveView(ctx)
        activeWave = wave
        wave.setListening(isListeningWave)
        body.addView(wave, LinearLayout.LayoutParams(-1, dp(ctx, 34)).apply {
            topMargin = dp(ctx, 8)
            bottomMargin = dp(ctx, 6)
        })

        // Transcript + Reply Bubble Area
        val heardTv = TextView(ctx).apply {
            text = if (currentHeard.isBlank()) "" else "You: \"$currentHeard\""
            textSize = 13.5f
            setTextColor(Color.parseColor("#8FE8FF"))
            visibility = if (currentHeard.isBlank()) View.GONE else View.VISIBLE
            setPadding(dp(ctx, 4), dp(ctx, 2), dp(ctx, 4), dp(ctx, 4))
        }
        activeHeardTv = heardTv
        body.addView(heardTv)

        val replyTv = TextView(ctx).apply {
            text = currentReply
            textSize = 15f
            setLineSpacing(dp(ctx, 2).toFloat(), 1.08f)
            setTextColor(Color.WHITE)
            visibility = if (currentReply.isBlank()) View.GONE else View.VISIBLE
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 14).toFloat()
                setColor(Color.parseColor("#18233B"))
            }
        }
        activeReplyTv = replyTv
        body.addView(replyTv, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(ctx, 10) })

        // Bottom Controls: Quick Type Input + Mic Button
        val inputRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val et = EditText(ctx).apply {
            hint = "Ask NOVA or say 'WhatsApp par voice karo'..."
            setHintTextColor(Color.parseColor("#7586A8"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEND
            minHeight = dp(ctx, 48)
            setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8))
            tag = "popup_input"
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 24).toFloat()
                setColor(Color.parseColor("#141D31"))
                setStroke(dp(ctx, 1), Color.parseColor("#2E3E63"))
            }
        }
        fun submitTyped() {
            val txt = et.text.toString().trim()
            if (txt.isEmpty()) return
            et.setText("")
            WakeService.runPopupTextCommand(ctx.applicationContext, txt)
        }
        et.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                submitTyped()
                true
            } else false
        }

        val sendBtn = TextView(ctx).apply {
            text = "➤"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minWidth = dp(ctx, 48)
            minHeight = dp(ctx, 48)
            contentDescription = "Send command to NOVA"
            tag = "popup_send_btn"
            background = Glass3dDrawable(
                ctx.resources.displayMetrics.density, 24f, primary = false, oval = true,
                accentOverride = SunsetColors.accent(ctx),
                accent2Override = SunsetColors.accentSecondary(ctx)
            )
            setOnClickListener { submitTyped() }
        }

        val micBtn = FrameLayout(ctx).apply {
            minimumWidth = dp(ctx, 48)
            minimumHeight = dp(ctx, 48)
            contentDescription = "Speak command to NOVA"
            tag = "popup_mic_btn"
            background = Glass3dDrawable(
                ctx.resources.displayMetrics.density, 24f, primary = true, oval = true,
                accentOverride = SunsetColors.accent(ctx),
                accent2Override = SunsetColors.accentSecondary(ctx)
            )
            addView(
                IconView(ctx).apply { icon = "mic"; tint = Color.WHITE },
                FrameLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24), Gravity.CENTER)
            )
            setOnClickListener {
                WakeService.runPopupVoiceCapture(ctx.applicationContext)
            }
        }

        inputRow.addView(et, LinearLayout.LayoutParams(0, dp(ctx, 48), 1f).apply { rightMargin = dp(ctx, 8) })
        inputRow.addView(sendBtn, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)).apply { rightMargin = dp(ctx, 8) })
        inputRow.addView(micBtn, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        body.addView(inputRow)

        card.addView(body)
        return card
    }

    /** Custom glowing Gemini SweepGradient border card. */
    private class GeminiGlowCard(ctx: Context) : FrameLayout(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private var angle = 0f
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#EE0B1020")
        }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * d
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 7f * d
            alpha = 95
        }
        private val colors = intArrayOf(
            Color.parseColor("#38E8FF"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#FF7A59"),
            Color.parseColor("#2EE6A6"),
            Color.parseColor("#38E8FF")
        )
        private val anim = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                angle = it.animatedValue as Float
                invalidate()
            }
        }

        init {
            setWillNotDraw(false)
            setPadding((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!anim.isStarted) anim.start()
        }

        override fun onDetachedFromWindow() {
            anim.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val r = 24f * d
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val rect = RectF(4f * d, 4f * d, w - 4f * d, h - 4f * d)
            val mat = Matrix().apply { postRotate(angle, w / 2f, h / 2f) }
            val sweep = SweepGradient(w / 2f, h / 2f, colors, null).apply { setLocalMatrix(mat) }
            glowPaint.shader = sweep
            rimPaint.shader = sweep
            c.drawRoundRect(rect, r, r, bgPaint)
            c.drawRoundRect(rect, r, r, glowPaint)
            c.drawRoundRect(rect, r, r, rimPaint)
            super.onDraw(c)
        }
    }

    /** Reactive multi-bar Siri/Gemini audio wave. */
    private class GeminiWaveView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private var targetLevel = 0.15f
        private var smoothLevel = 0.15f
        private var phase = 0f
        private var listening = true
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val barColors = intArrayOf(
            Color.parseColor("#38E8FF"),
            Color.parseColor("#5CD4FF"),
            Color.parseColor("#8B5CF6"),
            Color.parseColor("#FF7A59"),
            Color.parseColor("#2EE6A6")
        )
        private val ticker = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase += if (listening) 0.24f else 0.08f
                smoothLevel += (targetLevel - smoothLevel) * 0.25f
                targetLevel *= 0.90f
                invalidate()
            }
        }

        fun setListening(on: Boolean) {
            listening = on
            if (!on) targetLevel = 0.08f
        }

        fun pushAmplitude(amp: Float) {
            if (amp > targetLevel) targetLevel = amp.coerceIn(0.08f, 1f)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!ticker.isStarted) ticker.start()
        }

        override fun onDetachedFromWindow() {
            ticker.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            val count = 18
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val step = w / count
            val barW = (step * 0.45f).coerceAtLeast(3f * d)
            val cy = h / 2f
            for (i in 0 until count) {
                val normPos = (i.toFloat() / (count - 1)) - 0.5f
                val env = (1f - normPos * normPos * 2.1f).coerceIn(0.25f, 1f)
                val wave = 0.5f + 0.5f * sin((phase + i * 0.65f).toDouble()).toFloat()
                val amp = if (listening) (0.20f + 0.80f * maxOf(smoothLevel, 0.22f) * wave) else (0.14f + 0.14f * wave)
                val barH = (h * 0.86f * amp * env).coerceAtLeast(4f * d)
                val cx = step * (i + 0.5f)
                barPaint.color = barColors[i % barColors.size]
                c.drawRoundRect(cx - barW / 2f, cy - barH / 2f, cx + barW / 2f, cy + barH / 2f, barW / 2f, barW / 2f, barPaint)
            }
        }
    }
}
