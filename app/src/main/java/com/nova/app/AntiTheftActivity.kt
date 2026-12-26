package com.nova.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Stylish Liquid Glass editor for:
 * 1) 24h / 26h Offline Auto-Wallpaper ("YE MOBILE CHORI KA HAI") with live preview & full customization
 * 2) Power-Off Password Guard (encrypted PIN + Power Menu accessibility protection)
 * 3) Auto Wi-Fi / Mobile Data Recovery Helper (with honest Android 10+ notice)
 */
class AntiTheftActivity : Activity() {
    private val REQ_AT_PHOTO = 7101

    private lateinit var previewIv: ImageView
    private lateinit var statusTv: TextView
    private lateinit var hoursEt: EditText
    private lateinit var titleEt: EditText
    private lateinit var msgEt: EditText
    private lateinit var phoneEt: EditText
    private lateinit var ownerEt: EditText
    private lateinit var pinStatusTv: TextView
    private lateinit var accStatusTv: TextView
    private lateinit var removePhotoBtn: Button
    private lateinit var powerSwitch: Switch
    private val hourChips = mutableListOf<Pair<Int, TextView>>()

    private fun dp(x: Int) = SunsetUiHelper.dp(this, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.parseColor("#080D1B")

        val sv = ScrollView(this).apply {
            background = SunsetUiHelper.pageBg(this@AntiTheftActivity)
            isVerticalScrollBarEnabled = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(42))
        }

        // Top Bar
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14))
        }
        val backBtn = SunsetUiHelper.circleIconBtn(this, "back", "Back") { finish() }
        val headCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        headCol.addView(TextView(this).apply {
            text = "Anti-Theft & Power Guard"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        headCol.addView(TextView(this).apply {
            text = "24h / 26h offline auto-wallpaper & shutdown PIN"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        })
        top.addView(backBtn, lp(dp(48), dp(48)))
        top.addView(headCol, lp(0, -2, 1f))
        root.addView(top)

        // Status Card + Live Wallpaper Preview
        val previewCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 22)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        statusTv = TextView(this).apply {
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FF5C7C"))
        }
        previewCard.addView(statusTv, lp(-1, -2).apply { bottomMargin = dp(10) })

        previewIv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Stolen device wallpaper live preview"
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#0A0F1F"))
                setStroke(dp(1), Color.parseColor("#44FFFFFF"))
            }
            clipToOutline = true
        }
        previewCard.addView(previewIv, lp(dp(186), dp(330)).apply { bottomMargin = dp(12) })

        val testRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val applyNowBtn = Button(this).apply {
            text = "Apply Now (Test)"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@AntiTheftActivity, 22)
            setOnClickListener {
                saveFields()
                Thread {
                    val msg = AntiTheftManager.applyStolenWallpaper(applicationContext)
                    runOnUiThread {
                        Toast.makeText(this@AntiTheftActivity, msg, Toast.LENGTH_LONG).show()
                    }
                }.start()
            }
        }
        val resetBtn = Button(this).apply {
            text = "Reset Timer"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@AntiTheftActivity, 22)
            setOnClickListener {
                AntiTheftManager.resetTimer(this@AntiTheftActivity)
                updateStatus()
                Toast.makeText(this@AntiTheftActivity, "Offline timer reset — device marked safe", Toast.LENGTH_SHORT).show()
            }
        }
        testRow.addView(applyNowBtn, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        testRow.addView(resetBtn, lp(-2, dp(48)))
        previewCard.addView(testRow, lp(-1, -2))
        root.addView(previewCard, lp(-1, -2).apply { bottomMargin = dp(18) })

        // Section 1: Dead-Man Switch (Offline Hours)
        root.addView(sectionLabel("OFFLINE AUTO-WALLPAPER TIMER"))
        val timerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 22)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        timerCard.addView(switchRow(
            "Enable Auto-Wallpaper Guard",
            "Net band hone par auto Home + Lock wallpaper lag jayega",
            AntiTheftManager.isEnabled(this)
        ) { on ->
            AntiTheftManager.setEnabled(this, on)
            updateStatus()
        })

        timerCard.addView(View(this).apply { setBackgroundColor(SunsetColors.DIVIDER) }, lp(-1, 1).apply {
            topMargin = dp(10); bottomMargin = dp(10)
        })

        timerCard.addView(TextView(this).apply {
            text = "Kitne ghante offline rehne ke baad wallpaper set ho?"
            textSize = 12.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }, lp(-1, -2).apply { bottomMargin = dp(8) })

        val chipsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val chipsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (hVal in AntiTheftManager.HOUR_PRESETS) {
            val chip = TextView(this).apply {
                text = "${hVal}h"
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                minimumWidth = dp(58)
                minimumHeight = dp(48)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                setTextColor(Color.WHITE)
                setOnClickListener {
                    AntiTheftManager.setThresholdHours(this@AntiTheftActivity, hVal)
                    hoursEt.setText(hVal.toString())
                    refreshHourChips()
                    refreshPreview()
                    updateStatus()
                }
            }
            hourChips.add(hVal to chip)
            chipsRow.addView(chip, lp(-2, dp(48)).apply { rightMargin = dp(8) })
        }
        chipsScroll.addView(chipsRow)
        timerCard.addView(chipsScroll, lp(-1, -2).apply { bottomMargin = dp(10) })

        val customHourRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hoursEt = makeField(AntiTheftManager.thresholdHours(this).toString(), "Custom hours (e.g. 24 or 26)", InputType.TYPE_CLASS_NUMBER)
        val saveHoursBtn = Button(this).apply {
            text = "Set Hours"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@AntiTheftActivity, 20)
            setOnClickListener {
                val parsed = hoursEt.text.toString().trim().toIntOrNull()?.coerceIn(1, 720) ?: 24
                AntiTheftManager.setThresholdHours(this@AntiTheftActivity, parsed)
                hoursEt.setText(parsed.toString())
                refreshHourChips()
                refreshPreview()
                updateStatus()
                Toast.makeText(this@AntiTheftActivity, "Timer set to $parsed hours", Toast.LENGTH_SHORT).show()
            }
        }
        customHourRow.addView(hoursEt, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        customHourRow.addView(saveHoursBtn, lp(-2, dp(48)))
        timerCard.addView(customHourRow, lp(-1, -2).apply { bottomMargin = dp(10) })

        timerCard.addView(switchRow(
            "Auto-Restore on Internet Reconnect",
            "Net wapas aane par normal theme wallpaper lag jayega",
            AntiTheftManager.autoRestoreOnReconnect(this)
        ) { on ->
            AntiTheftManager.setAutoRestoreOnReconnect(this, on)
        })
        root.addView(timerCard, lp(-1, -2).apply { bottomMargin = dp(18) })

        // Section 2: Customize Wallpaper Text, Number, Picture & Color
        root.addView(sectionLabel("CUSTOMIZE STOLEN WALLPAPER"))
        val editCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 22)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        editCard.addView(fieldLabel("Alert Title"))
        titleEt = makeField(AntiTheftManager.title(this), "YE MOBILE CHORI KA HAI")
        editCard.addView(titleEt, lp(-1, -2).apply { bottomMargin = dp(10) })

        editCard.addView(fieldLabel("Recovery Message"))
        msgEt = makeField(AntiTheftManager.message(this), "Message for finder...", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply {
            minLines = 2
            maxLines = 4
        }
        editCard.addView(msgEt, lp(-1, -2).apply { bottomMargin = dp(10) })

        editCard.addView(fieldLabel("Recovery Phone Number(s)"))
        phoneEt = makeField(AntiTheftManager.phone(this), "923141613159", InputType.TYPE_CLASS_TEXT)
        editCard.addView(phoneEt, lp(-1, -2).apply { bottomMargin = dp(10) })

        editCard.addView(fieldLabel("Owner Name"))
        ownerEt = makeField(AntiTheftManager.ownerName(this), "ISHAQ")
        editCard.addView(ownerEt, lp(-1, -2).apply { bottomMargin = dp(12) })

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                saveFields()
                refreshPreview()
            }
        }
        titleEt.addTextChangedListener(watcher)
        msgEt.addTextChangedListener(watcher)
        phoneEt.addTextChangedListener(watcher)
        ownerEt.addTextChangedListener(watcher)

        // Alert Accent Color Swatches
        editCard.addView(fieldLabel("Alert Color Theme"))
        val swatchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        for ((name, hex) in AntiTheftManager.ACCENT_SWATCHES) {
            val col = Color.parseColor(hex)
            val btn = FrameLayout(this).apply {
                minimumWidth = dp(48); minimumHeight = dp(48)
                contentDescription = "$name alert color"
                setOnClickListener {
                    AntiTheftManager.setAccentHex(this@AntiTheftActivity, hex)
                    refreshPreview()
                }
                addView(View(this@AntiTheftActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(col)
                        setStroke(dp(2), Color.WHITE)
                    }
                }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER))
            }
            swatchRow.addView(btn, lp(dp(48), dp(48)).apply { rightMargin = dp(4) })
        }
        editCard.addView(swatchRow, lp(-1, -2).apply { bottomMargin = dp(12) })

        // Background Photo picker + dim slider
        val photoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pickBgBtn = Button(this).apply {
            text = "Pick Background Picture"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@AntiTheftActivity, 22)
            setOnClickListener { pickAntiTheftPhoto() }
        }
        removePhotoBtn = Button(this).apply {
            text = "Clear"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            visibility = if (AntiTheftManager.customBgFile(this@AntiTheftActivity).exists()) View.VISIBLE else View.GONE
            background = SunsetUiHelper.outlinePill(this@AntiTheftActivity, 22)
            setOnClickListener {
                AntiTheftManager.removeCustomBg(this@AntiTheftActivity)
                removePhotoBtn.visibility = View.GONE
                refreshPreview()
            }
        }
        photoRow.addView(pickBgBtn, lp(0, dp(48), 1f).apply { rightMargin = dp(8) })
        photoRow.addView(removePhotoBtn, lp(-2, dp(48)))
        editCard.addView(photoRow, lp(-1, -2).apply { bottomMargin = dp(8) })

        val dimLbl = TextView(this).apply {
            text = "Background Picture Darken / Dim: ${AntiTheftManager.dimPercent(this@AntiTheftActivity)}%"
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }
        val dimSeek = SeekBar(this).apply {
            max = 80
            progress = (AntiTheftManager.dimPercent(this@AntiTheftActivity) - 10).coerceIn(0, 80)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val v = p + 10
                        dimLbl.text = "Background Picture Darken / Dim: $v%"
                        AntiTheftManager.setDimPercent(this@AntiTheftActivity, v)
                        refreshPreview()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        editCard.addView(dimLbl)
        editCard.addView(dimSeek, lp(-1, -2))
        root.addView(editCard, lp(-1, -2).apply { bottomMargin = dp(18) })

        // Section 3: Power-Off Password Guard
        root.addView(sectionLabel("POWER-OFF PASSWORD GUARD"))
        val pwrCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 22)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val pinRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pwrText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        pwrText.addView(TextView(this).apply {
            text = "Ask Password Before Power-Off"
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        pinStatusTv = TextView(this).apply {
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }
        pwrText.addView(pinStatusTv)
        powerSwitch = Switch(this).apply {
            isChecked = AntiTheftManager.isPowerGuardEnabled(this@AntiTheftActivity) && AntiTheftManager.hasPin(this@AntiTheftActivity)
            minimumWidth = dp(48); minimumHeight = dp(48)
            setOnCheckedChangeListener { _, checked ->
                if (checked && !AntiTheftManager.hasPin(this@AntiTheftActivity)) {
                    isChecked = false
                    showSetPinDialog(enableAfter = true)
                } else {
                    AntiTheftManager.setPowerGuardEnabled(this@AntiTheftActivity, checked)
                    updatePowerStatus()
                }
            }
        }
        pinRow.addView(pwrText, lp(0, -2, 1f))
        pinRow.addView(powerSwitch)
        pwrCard.addView(pinRow, lp(-1, -2).apply { bottomMargin = dp(10) })

        val setPinBtn = Button(this).apply {
            text = if (AntiTheftManager.hasPin(this@AntiTheftActivity)) "Change Anti-Theft Password" else "Set Anti-Theft Password (4–16 chars)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.gradientPill(this@AntiTheftActivity, 22)
            setOnClickListener { showSetPinDialog(enableAfter = true) }
        }
        pwrCard.addView(setPinBtn, lp(-1, dp(48)).apply { bottomMargin = dp(8) })

        accStatusTv = TextView(this).apply {
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }
        pwrCard.addView(accStatusTv, lp(-1, -2).apply { bottomMargin = dp(8) })

        val openAccBtn = Button(this).apply {
            text = "Open Accessibility Settings"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@AntiTheftActivity, 22)
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Throwable) {}
            }
        }
        pwrCard.addView(openAccBtn, lp(-1, dp(48)).apply { bottomMargin = dp(8) })

        pwrCard.addView(TextView(this).apply {
            text = "Note: Non-rooted Android par Accessibility system Power Menu (Power Off / Restart dialog) ko block karke password maangta hai. Hardware button forced shutdown OS kernel level par normal apps nahi rok sakte."
            textSize = 11.5f
            setTextColor(SunsetColors.TEXT_MUTED)
        })
        root.addView(pwrCard, lp(-1, -2).apply { bottomMargin = dp(18) })

        // Section 4: Auto Wi-Fi / Mobile Data Recovery Helper
        root.addView(sectionLabel("AUTO WI-FI & DATA RECOVERY"))
        val netCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 22)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        netCard.addView(switchRow(
            "Auto Wi-Fi / Data Helper",
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
                "Android 9 ya purane par Wi-Fi auto ON hoga"
            else
                "Android 10+ par silent toggle blocked hai — Internet Panel alert bhejta hai",
            AntiTheftManager.autoNetHelper(this)
        ) { on ->
            AntiTheftManager.setAutoNetHelper(this, on)
        })
        val openNetBtn = Button(this).apply {
            text = "Turn On Wi-Fi / Mobile Data Now"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(48)
            background = SunsetUiHelper.outlinePill(this@AntiTheftActivity, 22)
            setOnClickListener {
                val msg = AntiTheftManager.tryEnableConnectivity(this@AntiTheftActivity, launchPanel = true)
                Toast.makeText(this@AntiTheftActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
        netCard.addView(openNetBtn, lp(-1, dp(48)).apply { topMargin = dp(10) })
        root.addView(netCard, lp(-1, -2))

        sv.addView(root)
        setContentView(sv)

        refreshHourChips()
        updateStatus()
        updatePowerStatus()
        refreshPreview()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
        updatePowerStatus()
    }

    private fun saveFields() {
        AntiTheftManager.setTitle(this, titleEt.text.toString())
        AntiTheftManager.setMessage(this, msgEt.text.toString())
        AntiTheftManager.setPhone(this, phoneEt.text.toString())
        AntiTheftManager.setOwnerName(this, ownerEt.text.toString())
    }

    private fun refreshHourChips() {
        val current = AntiTheftManager.thresholdHours(this)
        for ((v, tv) in hourChips) {
            tv.background = if (v == current) SunsetUiHelper.gradientPill(this, 18) else SunsetUiHelper.outlinePill(this, 18)
        }
    }

    private fun updateStatus() {
        val online = AntiTheftManager.isInternetConnected(this)
        val elapsed = AntiTheftManager.formatDuration(AntiTheftManager.offlineElapsedMs(this))
        val target = AntiTheftManager.thresholdHours(this)
        val on = AntiTheftManager.isEnabled(this)
        val trig = AntiTheftManager.isTriggered(this)
        statusTv.text = when {
            !on -> "● GUARD OFF • Set timer (${target}h) & turn ON above"
            trig -> "⚠ STOLEN WALLPAPER ACTIVE • Offline $elapsed (limit ${target}h)"
            online -> "✓ ONLINE • Timer safe • Triggers after ${target}h offline"
            else -> "⏳ OFFLINE $elapsed / ${target}h • Will auto-set wallpaper at ${target}h"
        }
        statusTv.setTextColor(
            when {
                trig -> Color.parseColor("#FF3B5C")
                !on -> SunsetColors.TEXT_SECONDARY
                online -> Color.parseColor("#34D399")
                else -> Color.parseColor("#FBBF24")
            }
        )
    }

    private fun updatePowerStatus() {
        val hasPin = AntiTheftManager.hasPin(this)
        val on = AntiTheftManager.isPowerGuardEnabled(this) && hasPin
        pinStatusTv.text = when {
            on -> "✓ Active • PIN encrypted & protecting Power Menu"
            hasPin -> "Paused • PIN saved (toggle ON to activate)"
            else -> "No PIN set yet"
        }
        val accOn = try { SetupActivity.accessibilityOn(this) } catch (_: Throwable) { false }
        accStatusTv.text = if (accOn) "✓ NOVA Accessibility Service is ON" else "⚠ Enable NOVA Accessibility Service so Power Menu can be detected"
        accStatusTv.setTextColor(if (accOn) Color.parseColor("#34D399") else Color.parseColor("#FBBF24"))
    }

    private fun refreshPreview() {
        try {
            val bmp = AntiTheftManager.renderStolenWallpaper(this, 540, 960)
            previewIv.setImageBitmap(bmp)
        } catch (_: Throwable) {}
    }

    private fun showSetPinDialog(enableAfter: Boolean) {
        val input = EditText(this).apply {
            hint = "New PIN / Password (min 4 chars)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE)
            setHintTextColor(SunsetColors.TEXT_MUTED)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Set Anti-Theft Password")
            .setMessage("Yeh password mobile band/restart karne se pehle maanga jayega.")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val raw = input.text.toString().trim()
                if (AntiTheftManager.setPin(this, raw)) {
                    if (enableAfter) {
                        AntiTheftManager.setPowerGuardEnabled(this, true)
                        powerSwitch.isChecked = true
                    }
                    updatePowerStatus()
                    Toast.makeText(this, "Anti-Theft Password saved securely!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Password 4 se 16 characters ka hona chahiye", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickAntiTheftPhoto() {
        try {
            val intent = if (Build.VERSION.SDK_INT >= 33) {
                Intent(MediaStore.ACTION_PICK_IMAGES)
            } else {
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            }
            startActivityForResult(intent, REQ_AT_PHOTO)
        } catch (_: Throwable) {
            try {
                startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_AT_PHOTO)
            } catch (_: Throwable) {
                Toast.makeText(this, "Gallery could not be opened", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("simple")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_AT_PHOTO && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                val ok = AntiTheftManager.saveCustomBg(applicationContext, uri)
                runOnUiThread {
                    if (ok) {
                        removePhotoBtn.visibility = View.VISIBLE
                        refreshPreview()
                        Toast.makeText(this, "Background picture updated!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Failed to load picture", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        setTextColor(SunsetColors.TEXT_SECONDARY)
        setPadding(dp(4), 0, 0, dp(8))
    }

    private fun fieldLabel(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(SunsetColors.TEXT_SECONDARY)
        setPadding(0, 0, 0, dp(4))
    }

    private fun makeField(value: String, hintText: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        setText(value)
        hint = hintText
        inputType = type
        textSize = 13.5f
        setTextColor(Color.WHITE)
        setHintTextColor(SunsetColors.TEXT_MUTED)
        background = SunsetUiHelper.glassCard(this@AntiTheftActivity, 16)
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    private fun switchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(this).apply {
            text = title
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        col.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        })
        val sw = Switch(this).apply {
            isChecked = checked
            minimumWidth = dp(48); minimumHeight = dp(48)
            setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        }
        row.addView(col, lp(0, -2, 1f).apply { rightMargin = dp(8) })
        row.addView(sw)
        return row
    }
}
