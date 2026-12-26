package com.nova.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.FileOutputStream

/**
 * Custom Background Picture & iPhone Liquid Glass Color Studio:
 * - Pick / replace / remove a custom Gallery background photo (CENTER_CROP + Frost Dim slider)
 * - Choose 8 Liquid Glass color themes OR dial any custom RGB background & button/icon accent color
 */
object LiquidStyleStudio {
    private data class BgPreset(
        val id: String,
        val label: String,
        val bg1: Int,
        val bg2: Int,
        val accent1: Int,
        val accent2: Int,
        val orbMode: String
    )

    private val bgPresets = listOf(
        BgPreset("liquid_ocean", "Liquid Water", Color.parseColor("#031026"), Color.parseColor("#0B254A"), Color.parseColor("#00E5FF"), Color.parseColor("#3B82F6"), "liquid"),
        BgPreset("frosted_ice", "iPhone Ice", Color.parseColor("#0A1D37"), Color.parseColor("#13315C"), Color.parseColor("#60A5FA"), Color.parseColor("#00E5FF"), "ocean"),
        BgPreset("crimson_sapphire", "Crimson Glass", Color.parseColor("#060D20"), Color.parseColor("#2A0918"), Color.parseColor("#FF4D6D"), Color.parseColor("#38BDF8"), "sunset"),
        BgPreset("emerald_aqua", "Emerald Drop", Color.parseColor("#031919"), Color.parseColor("#092D36"), Color.parseColor("#2EE6A6"), Color.parseColor("#00E5FF"), "emerald"),
        BgPreset("royal_amethyst", "Prism Violet", Color.parseColor("#0D0824"), Color.parseColor("#211146"), Color.parseColor("#A855F7"), Color.parseColor("#38BDF8"), "violet"),
        BgPreset("rose_quartz", "Rose Water", Color.parseColor("#1D0A1C"), Color.parseColor("#32132D"), Color.parseColor("#F472B6"), Color.parseColor("#8B5CF6"), "violet"),
        BgPreset("golden_sunset", "Amber Glow", Color.parseColor("#1A0D18"), Color.parseColor("#331416"), Color.parseColor("#FB923C"), Color.parseColor("#FF4D6D"), "sunset"),
        BgPreset("obsidian", "Obsidian", Color.parseColor("#050811"), Color.parseColor("#101726"), Color.parseColor("#38BDF8"), Color.parseColor("#8B5CF6"), "ocean")
    )

    private val accentSwatches = listOf(
        "Cyan" to (Color.parseColor("#00E5FF") to Color.parseColor("#3B82F6")),
        "Sky" to (Color.parseColor("#38BDF8") to Color.parseColor("#6366F1")),
        "Crimson" to (Color.parseColor("#FF4D6D") to Color.parseColor("#38BDF8")),
        "Mint" to (Color.parseColor("#2EE6A6") to Color.parseColor("#00E5FF")),
        "Violet" to (Color.parseColor("#A855F7") to Color.parseColor("#38BDF8")),
        "Pink" to (Color.parseColor("#F472B6") to Color.parseColor("#8B5CF6")),
        "Sunset" to (Color.parseColor("#FB923C") to Color.parseColor("#FF4D6D")),
        "Silver" to (Color.parseColor("#E2E8F0") to Color.parseColor("#38BDF8"))
    )

    private fun dp(ctx: Context, x: Int) = SunsetUiHelper.dp(ctx, x)
    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    /** Copies and scales a user-selected gallery photo to app internal storage cleanly (run on background thread). */
    fun saveCustomBackgroundPhoto(ctx: Context, uri: Uri): Boolean {
        return try {
            val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= 28) {
                val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val sw = info.size.width.coerceAtLeast(1)
                    val sh = info.size.height.coerceAtLeast(1)
                    val maxDim = maxOf(sw, sh)
                    if (maxDim > 1440) {
                        val scale = 1440f / maxDim.toFloat()
                        decoder.setTargetSize((sw * scale).toInt().coerceAtLeast(1), (sh * scale).toInt().coerceAtLeast(1))
                    }
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                var sample = 1
                while (maxOf(o.outWidth, o.outHeight) / sample > 1440) sample *= 2
                val bo = BitmapFactory.Options().apply { inSampleSize = sample }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bo) }
            }
            if (bmp == null) return false
            val outFile = SunsetColors.customBgFile(ctx)
            FileOutputStream(outFile).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
                .putString("app_bg_mode", "image")
                .putLong("app_bg_ver", System.currentTimeMillis())
                .apply()
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun show(
        ctx: Activity,
        onPickBgPhoto: () -> Unit,
        onPickBgVideo: () -> Unit = {},
        onOpenWallpapers: () -> Unit,
        onSetLiveWallpaper: () -> Unit = {},
        onOpenAntiTheft: () -> Unit = {},
        onStyleChanged: () -> Unit
    ) {
        val prefs = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        val hasPhoto = SunsetColors.customBgFile(ctx).exists()
        val hasVideo = VideoWallHelper.hasVideo(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 16))
        }

        // Live Preview Card (shows active backdrop + Liquid Glass sample pill)
        val previewBox = FrameLayout(ctx).apply {
            background = SunsetUiHelper.pageBg(ctx)
            clipToOutline = true
            setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
        }
        val previewOutline = GradientDrawable().apply { cornerRadius = dp(ctx, 20).toFloat() }
        previewBox.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                previewOutline.setBounds(0, 0, view.width, view.height)
                previewOutline.getOutline(outline)
            }
        }
        val previewRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val previewDrop = SunsetUiHelper.iconGlassCircle(ctx, "sparkle", Color.WHITE)
        val previewCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 12), 0, dp(ctx, 8), 0)
        }
        val previewTitle = TextView(ctx).apply {
            text = when (SunsetColors.bgMode(ctx)) {
                "video" -> "Custom Video • Liquid Glass"
                "image" -> "Custom Photo • Liquid Glass"
                else -> "Liquid Glass UI Active"
            }
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        val previewSub = TextView(ctx).apply {
            text = "iPhone water-drop icons & buttons"
            textSize = 11.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }
        previewCol.addView(previewTitle)
        previewCol.addView(previewSub)
        val previewSampleBtn = TextView(ctx).apply {
            text = "Liquid"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8))
            background = SunsetUiHelper.gradientPill(ctx, 20)
        }
        previewRow.addView(previewDrop, lp(dp(ctx, 42), dp(ctx, 42)))
        previewRow.addView(previewCol, lp(0, -2, 1f))
        previewRow.addView(previewSampleBtn, lp(-2, dp(ctx, 36)))
        previewBox.addView(previewRow, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL))
        root.addView(previewBox, lp(-1, dp(ctx, 84)).apply { bottomMargin = dp(ctx, 14) })

        fun syncPreview() {
            previewBox.background = SunsetUiHelper.pageBg(ctx)
            previewDrop.background = SunsetUiHelper.iconGlassCircle(ctx, "sparkle", Color.WHITE).background
            previewSampleBtn.background = SunsetUiHelper.gradientPill(ctx, 20)
            previewTitle.text = when (SunsetColors.bgMode(ctx)) {
                "video" -> "Custom Video • Liquid Glass"
                "image" -> "Custom Photo • Liquid Glass"
                else -> "Liquid Glass UI Active"
            }
            onStyleChanged()
        }

        // Section 1: Background Photo (Gallery)
        root.addView(sectionLabel(ctx, "BACKGROUND PICTURE (GALLERY)"))
        val photoBtnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pickPhotoBtn = Button(ctx).apply {
            text = if (hasPhoto) "🖼 Change Photo" else "🖼 Add Photo from Gallery"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            contentDescription = "Choose a background picture from gallery"
            background = SunsetUiHelper.gradientPill(ctx, 22)
        }
        val removePhotoBtn = Button(ctx).apply {
            text = "Use Color"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            visibility = if (hasPhoto || SunsetColors.bgMode(ctx) == "image") View.VISIBLE else View.GONE
            contentDescription = "Switch back from custom photo to color background"
            background = SunsetUiHelper.outlinePill(ctx, 22)
        }
        photoBtnRow.addView(pickPhotoBtn, lp(0, dp(ctx, 48), 1f).apply { rightMargin = if (removePhotoBtn.visibility == View.VISIBLE) dp(ctx, 8) else 0 })
        photoBtnRow.addView(removePhotoBtn, lp(-2, dp(ctx, 48)))
        root.addView(photoBtnRow, lp(-1, -2).apply { bottomMargin = dp(ctx, 8) })

        // Frost / Dim Slider for Background Photo readability
        val dimLabel = TextView(ctx).apply {
            text = "Photo Glass Frost / Dim: ${SunsetColors.bgDimPercent(ctx)}%"
            textSize = 12.5f
            setTextColor(SunsetColors.TEXT_SECONDARY)
        }
        val dimBar = SeekBar(ctx).apply {
            max = 75
            progress = (SunsetColors.bgDimPercent(ctx) - 10).coerceIn(0, 75)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val pct = p + 10
                        dimLabel.text = "Photo Glass Frost / Dim: $pct%"
                        prefs.edit().putInt("app_bg_dim", pct).apply()
                        SunsetColors.bumpBgVersion(ctx)
                        syncPreview()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(dimLabel)
        root.addView(dimBar, lp(-1, -2).apply { bottomMargin = dp(ctx, 14) })

        // Section 1B: Video Live Wallpaper Background (In-App APK + Mobile System Wallpaper)
        root.addView(sectionLabel(ctx, "VIDEO LIVE BACKGROUND (APK + MOBILE WALLPAPER)"))
        val vidBtnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pickVideoBtn = Button(ctx).apply {
            text = if (hasVideo) "🎬 Change Video (${VideoWallHelper.fileSizeLabel(ctx)})" else "🎬 Add Video from Gallery"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            contentDescription = "Choose a looping video background from gallery"
            background = SunsetUiHelper.gradientPill(ctx, 22)
        }
        val clearVideoBtn = Button(ctx).apply {
            text = "Clear"
            textSize = 12.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            visibility = if (hasVideo) View.VISIBLE else View.GONE
            background = SunsetUiHelper.outlinePill(ctx, 22)
        }
        vidBtnRow.addView(pickVideoBtn, lp(0, dp(ctx, 48), 1f).apply { rightMargin = if (hasVideo) dp(ctx, 8) else 0 })
        vidBtnRow.addView(clearVideoBtn, lp(-2, dp(ctx, 48)))
        root.addView(vidBtnRow, lp(-1, -2).apply { bottomMargin = dp(ctx, 8) })

        val sysVidSwitch = Switch(ctx).apply {
            text = "Use Video as Phone Live Wallpaper"
            textSize = 13f
            setTextColor(Color.WHITE)
            isChecked = VideoWallHelper.isSystemVideoEnabled(ctx)
            isEnabled = hasVideo
            minimumHeight = dp(ctx, 48)
            setOnCheckedChangeListener { _, checked ->
                VideoWallHelper.setSystemVideoEnabled(ctx, checked)
                if (checked) {
                    Toast.makeText(ctx, "Enabled! Tap 'Apply Live Wallpaper' below if not active.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val muteVidSwitch = Switch(ctx).apply {
            text = "Mute Background Video Audio"
            textSize = 13f
            setTextColor(SunsetColors.TEXT_SECONDARY)
            isChecked = VideoWallHelper.isAppVideoMuted(ctx)
            minimumHeight = dp(ctx, 48)
            setOnCheckedChangeListener { _, checked ->
                VideoWallHelper.setAppVideoMuted(ctx, checked)
                VideoWallHelper.setSystemVideoMuted(ctx, checked)
                syncPreview()
            }
        }
        val applySysLiveBtn = Button(ctx).apply {
            text = "📱 Apply NOVA Live Wallpaper to Phone"
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            background = SunsetUiHelper.outlinePill(ctx, 22)
        }
        root.addView(sysVidSwitch, lp(-1, -2))
        root.addView(muteVidSwitch, lp(-1, -2).apply { bottomMargin = dp(ctx, 6) })
        root.addView(applySysLiveBtn, lp(-1, dp(ctx, 48)).apply { bottomMargin = dp(ctx, 14) })

        // Section 2: Liquid Glass Theme Presets
        root.addView(sectionLabel(ctx, "LIQUID GLASS COLOR THEMES"))
        val presetScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val presetRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for (preset in bgPresets) {
            val chip = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(ctx, 74)
                minimumHeight = dp(ctx, 68)
                setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                contentDescription = "${preset.label} theme"
                background = SunsetUiHelper.glassCard(ctx, 18)
                setOnClickListener {
                    prefs.edit()
                        .putString("app_bg_mode", "liquid")
                        .putString("app_bg_theme", preset.id)
                        .remove("app_bg_color1")
                        .remove("app_bg_color2")
                        .putInt("app_accent", preset.accent1)
                        .putInt("app_accent2", preset.accent2)
                        .putString("orb_color", preset.orbMode)
                        .apply()
                    SunsetColors.bumpBgVersion(ctx)
                    syncPreview()
                }
            }
            val swatch = View(ctx).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(preset.accent1, preset.bg2, preset.bg1)
                ).apply {
                    shape = GradientDrawable.OVAL
                    setStroke(dp(ctx, 2), Color.parseColor("#DDFFFFFF"))
                }
            }
            chip.addView(swatch, lp(dp(ctx, 30), dp(ctx, 30)).apply { bottomMargin = dp(ctx, 5) })
            chip.addView(TextView(ctx).apply {
                text = preset.label
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                maxLines = 1
            })
            presetRow.addView(chip, lp(-2, -2).apply { rightMargin = dp(ctx, 8) })
        }
        presetScroll.addView(presetRow)
        root.addView(presetScroll, lp(-1, -2).apply { bottomMargin = dp(ctx, 14) })

        // Section 3: Liquid Icon & Button Accent Colors
        root.addView(sectionLabel(ctx, "LIQUID BUTTON & ICON ACCENT COLOR"))
        val accScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val accRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        for ((name, pair) in accentSwatches) {
            val dropBtn = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(ctx, 54)
                minimumHeight = dp(ctx, 58)
                setPadding(dp(ctx, 6), dp(ctx, 4), dp(ctx, 6), dp(ctx, 4))
                contentDescription = "$name liquid accent color"
                setOnClickListener {
                    prefs.edit()
                        .putInt("app_accent", pair.first)
                        .putInt("app_accent2", pair.second)
                        .putString("orb_color", "custom")
                        .apply()
                    SunsetColors.bumpBgVersion(ctx)
                    syncPreview()
                }
            }
            val droplet = FrameLayout(ctx).apply {
                background = Glass3dDrawable(
                    ctx.resources.displayMetrics.density, 20f, primary = true, oval = true,
                    accentOverride = pair.first, accent2Override = pair.second
                )
            }
            dropBtn.addView(droplet, lp(dp(ctx, 36), dp(ctx, 36)).apply { bottomMargin = dp(ctx, 3) })
            dropBtn.addView(TextView(ctx).apply {
                text = name
                textSize = 10f
                setTextColor(SunsetColors.TEXT_SECONDARY)
            })
            accRow.addView(dropBtn, lp(-2, -2).apply { rightMargin = dp(ctx, 6) })
        }
        accScroll.addView(accRow)
        root.addView(accScroll, lp(-1, -2).apply { bottomMargin = dp(ctx, 14) })

        // Section 4: Custom RGB Background Color Mixer
        root.addView(sectionLabel(ctx, "CUSTOM BACKGROUND COLOR (RGB)"))
        val curBg = SunsetColors.bgColors(ctx).first
        var rVal = Color.red(curBg)
        var gVal = Color.green(curBg)
        var bVal = Color.blue(curBg)

        val customSwatchRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bgSwatchView = View(ctx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(ctx, 12).toFloat()
                setColor(curBg)
                setStroke(dp(ctx, 1), Color.WHITE)
            }
        }
        val hexTv = TextView(ctx).apply {
            text = String.format("#%02X%02X%02X", rVal, gVal, bVal)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0)
        }
        val applyBgColorBtn = Button(ctx).apply {
            text = "Apply Color"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            background = SunsetUiHelper.outlinePill(ctx, 20)
        }
        customSwatchRow.addView(bgSwatchView, lp(dp(ctx, 38), dp(ctx, 32)))
        customSwatchRow.addView(hexTv, lp(0, -2, 1f))
        customSwatchRow.addView(applyBgColorBtn, lp(-2, dp(ctx, 48)))
        root.addView(customSwatchRow, lp(-1, -2).apply { bottomMargin = dp(ctx, 6) })

        fun updateRgbPreview(applyToBg: Boolean) {
            val col = Color.rgb(rVal, gVal, bVal)
            (bgSwatchView.background as? GradientDrawable)?.setColor(col)
            hexTv.text = String.format("#%02X%02X%02X", rVal, gVal, bVal)
            if (applyToBg) {
                val col2 = SunsetColors.lightenColor(col, 0.16f)
                prefs.edit()
                    .putString("app_bg_mode", "liquid")
                    .putString("app_bg_theme", "custom")
                    .putInt("app_bg_color1", col)
                    .putInt("app_bg_color2", col2)
                    .apply()
                SunsetColors.bumpBgVersion(ctx)
                syncPreview()
            }
        }

        fun rgbBar(label: String, tint: Int, initial: Int, onUpdate: (Int) -> Unit): LinearLayout {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(ctx).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(tint)
            }, lp(dp(ctx, 22), -2))
            val sb = SeekBar(ctx).apply {
                max = 255
                progress = initial
                progressTintList = ColorStateList.valueOf(tint)
                thumbTintList = ColorStateList.valueOf(tint)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) {
                            onUpdate(p)
                            updateRgbPreview(false)
                        }
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar?) {}
                })
            }
            row.addView(sb, lp(0, -2, 1f))
            return row
        }

        root.addView(rgbBar("R", Color.parseColor("#FF5C7C"), rVal) { rVal = it }, lp(-1, -2))
        root.addView(rgbBar("G", Color.parseColor("#34D399"), gVal) { gVal = it }, lp(-1, -2))
        root.addView(rgbBar("B", Color.parseColor("#38BDF8"), bVal) { bVal = it }, lp(-1, -2).apply { bottomMargin = dp(ctx, 12) })

        applyBgColorBtn.setOnClickListener { updateRgbPreview(true) }

        // 3D Live Wallpaper Widgets link
        val wallWidgetsBtn = Button(ctx).apply {
            text = "🌌 Open 3D Live Wallpaper Widgets (32)"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            background = SunsetUiHelper.outlinePill(ctx, 22)
        }
        root.addView(wallWidgetsBtn, lp(-1, dp(ctx, 48)).apply { bottomMargin = dp(ctx, 8) })

        val antiTheftBtn = Button(ctx).apply {
            text = "🛡 Anti-Theft Auto-Wallpaper & Power Guard"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
            setTextColor(Color.WHITE)
            minimumHeight = dp(ctx, 48)
            background = SunsetUiHelper.gradientPill(ctx, 22)
        }
        root.addView(antiTheftBtn, lp(-1, dp(ctx, 48)))

        val dialog = AlertDialog.Builder(ctx, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("💦 Background Photo, Video & Liquid Colors")
            .setView(ScrollView(ctx).apply { addView(root) })
            .setPositiveButton("Done", null)
            .create()

        pickPhotoBtn.setOnClickListener {
            dialog.dismiss()
            onPickBgPhoto()
        }
        pickVideoBtn.setOnClickListener {
            dialog.dismiss()
            onPickBgVideo()
        }
        clearVideoBtn.setOnClickListener {
            VideoWallHelper.clearVideo(ctx)
            clearVideoBtn.visibility = View.GONE
            sysVidSwitch.isChecked = false
            sysVidSwitch.isEnabled = false
            pickVideoBtn.text = "🎬 Add Video from Gallery"
            syncPreview()
            Toast.makeText(ctx, "Background video removed", Toast.LENGTH_SHORT).show()
        }
        applySysLiveBtn.setOnClickListener {
            dialog.dismiss()
            onSetLiveWallpaper()
        }
        removePhotoBtn.setOnClickListener {
            prefs.edit().putString("app_bg_mode", "liquid").apply()
            SunsetColors.bumpBgVersion(ctx)
            removePhotoBtn.visibility = View.GONE
            syncPreview()
            Toast.makeText(ctx, "Switched to Liquid Color backdrop", Toast.LENGTH_SHORT).show()
        }
        wallWidgetsBtn.setOnClickListener {
            dialog.dismiss()
            onOpenWallpapers()
        }
        antiTheftBtn.setOnClickListener {
            dialog.dismiss()
            onOpenAntiTheft()
        }

        dialog.show()
    }

    private fun sectionLabel(ctx: Context, title: String) = TextView(ctx).apply {
        text = title
        textSize = 11f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        setTextColor(SunsetColors.TEXT_SECONDARY)
        setPadding(0, 0, 0, dp(ctx, 6))
    }
}
