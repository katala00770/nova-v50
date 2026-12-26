package com.nova.app

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Simplified "Hey NOVA Hands-Free" control screen.
 * Owner Voice Biometrics / Voice Match gating has been completely removed so
 * the microphone streams clear, unchopped audio with zero speaker rejection.
 */
class VoiceBiometricsActivity : Activity() {
    private lateinit var heyNovaSwitch: Switch
    private lateinit var lockScreenSwitch: Switch
    private lateinit var statusTv: TextView

    private fun dp(x: Int) = SunsetUiHelper.dp(this, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = SunsetColors.PEACH_TOP
        window.navigationBarColor = SunsetColors.PEACH_BOTTOM
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        I18n.applyDirection(this)

        // Ensure legacy biometric flags stay permanently off
        VoiceIntelligence.resetBiometrics(this)
        WakeService.setVoiceMatchRequired(this, false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.pageBg()
        }

        // Top Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(14), dp(16), dp(10))
        }
        val backBtn = FrameLayout(this).apply {
            minimumWidth = dp(48)
            minimumHeight = dp(48)
            contentDescription = "Back"
            addView(TextView(this@VoiceBiometricsActivity).apply {
                text = "←"
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(SunsetColors.TEXT_PRIMARY)
                gravity = Gravity.CENTER
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            setOnClickListener { finish() }
        }
        val titleTv = TextView(this).apply {
            text = "HEY NOVA HANDS-FREE"
            textSize = 16.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(SunsetColors.TEXT_PRIMARY)
        }
        header.addView(backBtn, lp(dp(48), dp(48)))
        header.addView(titleTv, lp(0, -2, 1f))
        header.addView(FrameLayout(this), lp(dp(48), dp(48)))
        root.addView(header, lp(-1, -2))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(28))
        }

        // Status Card
        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = SunsetUiHelper.glassCard(this@VoiceBiometricsActivity, 20)
        }
        infoCard.addView(SunsetUiHelper.badge(this, "✓ OPEN MIC ACTIVE", SunsetColors.GREEN_BG, SunsetColors.GREEN_FG), lp(-2, -2))
        infoCard.addView(TextView(this).apply {
            text = "Voice Biometrics & Owner Voice Lock removed"
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
            setPadding(0, dp(10), 0, dp(4))
        })
        statusTv = TextView(this).apply {
            textSize = 13f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            setLineSpacing(dp(2).toFloat(), 1.15f)
        }
        infoCard.addView(statusTv)
        body.addView(infoCard, lp(-1, -2).apply { bottomMargin = dp(14) })

        // Toggles Card
        val toggleCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = SunsetUiHelper.glassCard(this@VoiceBiometricsActivity, 20)
        }

        val wakeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
        }
        val wakeTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        wakeTxt.addView(TextView(this).apply {
            text = "\"Hey NOVA\" Wake Listener"
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        wakeTxt.addView(TextView(this).apply {
            text = "Listens in background even when app is closed"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        })
        heyNovaSwitch = Switch(this).apply {
            minimumWidth = dp(52)
            minimumHeight = dp(48)
            contentDescription = "Enable or disable Hey NOVA wake listener"
            setOnCheckedChangeListener { _, isChecked ->
                if (isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    isChecked.let {
                        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 421)
                        this.isChecked = false
                    }
                    return@setOnCheckedChangeListener
                }
                WakeService.setHeyNovaEnabled(this@VoiceBiometricsActivity, isChecked)
                refreshStatus()
            }
        }
        wakeRow.addView(wakeTxt, lp(0, -2, 1f))
        wakeRow.addView(heyNovaSwitch, lp(-2, -2))
        toggleCard.addView(wakeRow, lp(-1, -2))

        val lockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(0, dp(6), 0, 0)
        }
        val lockTxt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lockTxt.addView(TextView(this).apply {
            text = "Allow on Lock Screen"
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(SunsetColors.TEXT_PRIMARY)
        })
        lockTxt.addView(TextView(this).apply {
            text = "Wake screen and reply while phone is locked"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        })
        lockScreenSwitch = Switch(this).apply {
            minimumWidth = dp(52)
            minimumHeight = dp(48)
            contentDescription = "Allow Hey NOVA on lock screen"
            setOnCheckedChangeListener { _, isChecked ->
                WakeService.setLockScreenAllowed(this@VoiceBiometricsActivity, isChecked)
                refreshStatus()
            }
        }
        lockRow.addView(lockTxt, lp(0, -2, 1f))
        lockRow.addView(lockScreenSwitch, lp(-2, -2))
        toggleCard.addView(lockRow, lp(-1, -2))
        body.addView(toggleCard, lp(-1, -2).apply { bottomMargin = dp(16) })

        val testBtn = Button(this).apply {
            text = "Test Hey NOVA Pop-up Now"
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(50)
            background = SunsetUiHelper.gradientPill(this@VoiceBiometricsActivity, 24)
            contentDescription = "Open Hey NOVA pop-up now to test listening"
            setOnClickListener {
                WakeService.triggerManualPopup(this@VoiceBiometricsActivity)
            }
        }
        body.addView(testBtn, lp(-1, dp(50)))

        root.addView(ScrollView(this).apply { addView(body) }, lp(-1, 0, 1f))
        setContentView(root)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 421 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            WakeService.setHeyNovaEnabled(this, true)
            Toast.makeText(this, "Hey NOVA enabled", Toast.LENGTH_SHORT).show()
            refreshStatus()
        }
    }

    private fun refreshStatus() {
        val wakeOn = WakeService.isHeyNovaEnabled(this)
        val lockOn = WakeService.isLockScreenAllowed(this)
        heyNovaSwitch.setOnCheckedChangeListener(null)
        heyNovaSwitch.isChecked = wakeOn
        heyNovaSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 421)
                heyNovaSwitch.isChecked = false
                return@setOnCheckedChangeListener
            }
            WakeService.setHeyNovaEnabled(this, isChecked)
            refreshStatus()
        }
        lockScreenSwitch.isChecked = lockOn
        statusTv.text = "Aapki awaaz ab seedha bina kisi biometric filter ya cut ke suni jati hai taake commands (WhatsApp, calls, browser, channels) bilkul sahi aur fast kaam karein."
    }
}
