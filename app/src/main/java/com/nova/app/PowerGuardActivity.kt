package com.nova.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Full-screen Liquid Glass PIN lock screen launched by `NovaAccessibilityService`
 * whenever the System Power Menu (Power Off / Restart / Shut Down) appears while
 * Anti-Theft Power-Off Password Guard is enabled.
 */
class PowerGuardActivity : Activity() {
    private var attempts = 0
    private lateinit var errorTv: TextView
    private lateinit var pinInput: EditText

    private fun dp(x: Int) = SunsetUiHelper.dp(this, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.parseColor("#060A14")

        val root = FrameLayout(this).apply {
            background = SunsetUiHelper.pageBg(this@PowerGuardActivity)
            setPadding(dp(22), dp(42), dp(22), dp(28))
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = SunsetUiHelper.glassCard(this@PowerGuardActivity, 26)
            setPadding(dp(22), dp(28), dp(22), dp(24))
        }

        val badge = SunsetUiHelper.iconGlassCircle(this, "lock", Color.parseColor("#FF3B5C"))
        card.addView(badge, lp(dp(64), dp(64)).apply { bottomMargin = dp(14) })

        card.addView(TextView(this).apply {
            text = "POWER-OFF GUARD LOCKED"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.05f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }, lp(-1, -2).apply { bottomMargin = dp(6) })

        card.addView(TextView(this).apply {
            text = "Mobile band ya restart karne se pehle owner ka Anti-Theft Password enter karein."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }, lp(-1, -2).apply { bottomMargin = dp(18) })

        pinInput = EditText(this).apply {
            hint = "Enter Anti-Theft PIN / Password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setHintTextColor(SunsetColors.TEXT_MUTED)
            background = SunsetUiHelper.glassCard(this@PowerGuardActivity, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            contentDescription = "Anti-Theft Password Input"
        }
        card.addView(pinInput, lp(-1, dp(54)).apply { bottomMargin = dp(10) })

        errorTv = TextView(this).apply {
            text = ""
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FF5C7C"))
            visibility = View.GONE
        }
        card.addView(errorTv, lp(-1, -2).apply { bottomMargin = dp(12) })

        val unlockBtn = Button(this).apply {
            text = "Verify Owner Password"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(50)
            background = SunsetUiHelper.gradientPill(this@PowerGuardActivity, 24)
            contentDescription = "Verify Anti-Theft Password"
            setOnClickListener { verifyAndAllow() }
        }
        card.addView(unlockBtn, lp(-1, dp(50)).apply { bottomMargin = dp(10) })

        val netBtn = Button(this).apply {
            text = "Turn On Wi-Fi / Mobile Data"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@PowerGuardActivity, 22)
            setOnClickListener { AntiTheftManager.tryEnableConnectivity(this@PowerGuardActivity, launchPanel = true) }
        }
        card.addView(netBtn, lp(-1, dp(48)).apply { bottomMargin = dp(8) })

        val lockBtn = Button(this).apply {
            text = "Lock Screen Now"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(SunsetColors.TEXT_SECONDARY)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@PowerGuardActivity, 22)
            setOnClickListener {
                try { Unlocker.lockNow() } catch (_: Throwable) {}
                finish()
            }
        }
        card.addView(lockBtn, lp(-1, dp(48)))

        root.addView(card, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        setContentView(root)
    }

    private fun verifyAndAllow() {
        val entered = pinInput.text?.toString() ?: ""
        if (AntiTheftManager.verifyPin(this, entered)) {
            NovaAccessibilityService.allowPowerMenuUntilMs = System.currentTimeMillis() + 15_000L
            finish()
        } else {
            attempts++
            vibrateError()
            errorTv.text = "Galat password! ($attempts attempt${if (attempts > 1) "s" else ""})"
            errorTv.visibility = View.VISIBLE
            pinInput.setText("")
            if (attempts >= 3 && AntiTheftManager.autoNetHelper(this)) {
                AntiTheftManager.showAlertNotification(this, "Wrong Power-Off Password ($attempts×)", "Someone tried to power off your phone.")
                try { startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {}
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateError() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(180L)
            }
        } catch (_: Throwable) {}
    }

    @Deprecated("Simple override")
    override fun onBackPressed() {
        // Keep power guard protected until valid password is entered; lock screen instead of silently bypassing.
        errorTv.text = "Password zaroori hai Power Menu kholne ke liye"
        errorTv.visibility = View.VISIBLE
    }
}
