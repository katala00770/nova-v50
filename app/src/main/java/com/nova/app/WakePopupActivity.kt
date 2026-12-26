package com.nova.app

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * Translucent lockscreen-compatible bottom-sheet fallback for NovaPopupOverlay.
 * Automatically launched when phone is locked or SYSTEM_ALERT_WINDOW permission is not granted.
 */
class WakePopupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        val dp = resources.displayMetrics.density
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#55000000"))
            fitsSystemWindows = true
            setOnClickListener { NovaPopupOverlay.dismiss() }
        }
        val panel = NovaPopupOverlay.buildPanel(this) { NovaPopupOverlay.dismiss() }
        panel.isClickable = true
        val lp = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = (12 * dp).toInt()
            rightMargin = (12 * dp).toInt()
            bottomMargin = (16 * dp).toInt()
        }
        root.addView(panel, lp)
        setContentView(root)
        NovaPopupOverlay.registerActivity(this)
    }

    fun finishAndRemove() {
        finish()
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        NovaPopupOverlay.registerActivity(null)
        super.onDestroy()
    }
}
