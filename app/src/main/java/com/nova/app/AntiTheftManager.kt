package com.nova.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Anti-Theft Dead-Man Switch & Power-Off Guard Engine:
 * - Tracks last real internet connection time (`at_last_online_ms`).
 * - When disconnected for >= threshold hours (default 24h; supports 26h or any custom hours),
 *   automatically renders & applies a fully customizable "YE MOBILE CHORI KA HAI" wallpaper
 *   to BOTH Home & Lock screens.
 * - Stores an encrypted PIN (`Crypto.enc`) used by `PowerGuardActivity` when the system Power Menu
 *   is detected by `NovaAccessibilityService`.
 * - Provides honest Wi-Fi / Internet recovery helper (direct toggle pre-Android 10; Connectivity Panel on Android 10+).
 */
object AntiTheftManager {
    private const val PREFS = "nova"
    private const val BG_FILE = "anti_theft_bg.jpg"
    private const val CHANNEL_ID = "nova_antitheft"
    private const val NOTIF_ID = 9411
    private const val ALARM_REQ = 9412

    const val DEFAULT_TITLE = "YE MOBILE CHORI KA HAI"
    const val DEFAULT_MESSAGE = "Agar yeh mobile kisi ko mile to baraye meharbani neeche diye gaye number par call karein. Inam diya jayega."
    const val DEFAULT_PHONE = "923141613159"
    const val DEFAULT_ACCENT = "#FF3B5C"

    val ACCENT_SWATCHES = listOf(
        "Crimson" to "#FF3B5C",
        "Neon Cyan" to "#00E5FF",
        "Amber Gold" to "#FFB020",
        "Violet" to "#A855F7",
        "Ice White" to "#F8FAFC"
    )

    val HOUR_PRESETS = listOf(12, 24, 26, 48, 72)

    @Volatile
    private var monitorRegistered = false

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun customBgFile(ctx: Context): File = File(ctx.applicationContext.filesDir, BG_FILE)

    // ==================== Config Getters / Setters ====================
    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("at_enabled", true)
    fun ensureDefaultEnabled(ctx: Context) {
        val p = prefs(ctx)
        val ed = p.edit()
        var dirty = false
        if (!p.getBoolean("v40_antitheft_default_on", false)) {
            ed.putBoolean("at_enabled", true)
            ed.putBoolean("v40_antitheft_default_on", true)
            dirty = true
        }
        if (p.getLong("at_last_online_ms", 0L) <= 0L) {
            ed.putLong("at_last_online_ms", System.currentTimeMillis())
            dirty = true
        }
        if (dirty) ed.apply()
    }
    fun setEnabled(ctx: Context, on: Boolean) {
        val p = prefs(ctx)
        val ed = p.edit().putBoolean("at_enabled", on)
        if (on && p.getLong("at_last_online_ms", 0L) <= 0L) {
            ed.putLong("at_last_online_ms", System.currentTimeMillis())
        }
        if (!on) ed.putBoolean("at_triggered", false)
        ed.apply()
        if (on) scheduleCheck(ctx)
    }

    fun thresholdHours(ctx: Context): Int = prefs(ctx).getInt("at_hours", 24).coerceIn(1, 720)
    fun setThresholdHours(ctx: Context, hours: Int) {
        prefs(ctx).edit().putInt("at_hours", hours.coerceIn(1, 720)).apply()
    }

    fun lastOnlineMs(ctx: Context): Long {
        val v = prefs(ctx).getLong("at_last_online_ms", 0L)
        return if (v > 0L) v else {
            val now = System.currentTimeMillis()
            prefs(ctx).edit().putLong("at_last_online_ms", now).apply()
            now
        }
    }

    fun setLastOnlineMs(ctx: Context, ms: Long) {
        prefs(ctx).edit().putLong("at_last_online_ms", ms).apply()
    }

    fun isTriggered(ctx: Context): Boolean = prefs(ctx).getBoolean("at_triggered", false)
    fun setTriggered(ctx: Context, triggered: Boolean) {
        prefs(ctx).edit().putBoolean("at_triggered", triggered).apply()
    }

    fun title(ctx: Context): String = (prefs(ctx).getString("at_title", DEFAULT_TITLE) ?: DEFAULT_TITLE).trim().ifEmpty { DEFAULT_TITLE }
    fun setTitle(ctx: Context, value: String) {
        prefs(ctx).edit().putString("at_title", value.trim().ifEmpty { DEFAULT_TITLE }.take(80)).apply()
    }

    fun message(ctx: Context): String = (prefs(ctx).getString("at_message", DEFAULT_MESSAGE) ?: DEFAULT_MESSAGE).trim()
    fun setMessage(ctx: Context, value: String) {
        prefs(ctx).edit().putString("at_message", value.trim().take(280)).apply()
    }

    fun phone(ctx: Context): String = (prefs(ctx).getString("at_phone", DEFAULT_PHONE) ?: DEFAULT_PHONE).trim().ifEmpty { DEFAULT_PHONE }
    fun setPhone(ctx: Context, value: String) {
        prefs(ctx).edit().putString("at_phone", value.trim().ifEmpty { DEFAULT_PHONE }.take(60)).apply()
    }

    fun ownerName(ctx: Context): String {
        val def = try { Personas.userName(ctx) } catch (_: Throwable) { "ISHAQ" }
        return (prefs(ctx).getString("at_owner", def) ?: def).trim().ifEmpty { def }
    }
    fun setOwnerName(ctx: Context, value: String) {
        prefs(ctx).edit().putString("at_owner", value.trim().take(50)).apply()
    }

    fun accentHex(ctx: Context): String = (prefs(ctx).getString("at_accent_hex", DEFAULT_ACCENT) ?: DEFAULT_ACCENT).trim()
    fun accentColor(ctx: Context): Int = try {
        Color.parseColor(accentHex(ctx))
    } catch (_: Throwable) {
        Color.parseColor(DEFAULT_ACCENT)
    }
    fun setAccentHex(ctx: Context, hex: String) {
        val clean = if (hex.startsWith("#")) hex else "#$hex"
        val valid = try { Color.parseColor(clean); clean } catch (_: Throwable) { DEFAULT_ACCENT }
        prefs(ctx).edit().putString("at_accent_hex", valid).apply()
    }

    fun dimPercent(ctx: Context): Int = prefs(ctx).getInt("at_dim", 62).coerceIn(10, 90)
    fun setDimPercent(ctx: Context, pct: Int) {
        prefs(ctx).edit().putInt("at_dim", pct.coerceIn(10, 90)).apply()
    }

    fun autoRestoreOnReconnect(ctx: Context): Boolean = prefs(ctx).getBoolean("at_auto_restore", true)
    fun setAutoRestoreOnReconnect(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("at_auto_restore", on).apply()
    }

    fun autoNetHelper(ctx: Context): Boolean = prefs(ctx).getBoolean("at_auto_net", true)
    fun setAutoNetHelper(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("at_auto_net", on).apply()
    }

    // ==================== Power-Off Password Guard ====================
    fun isPowerGuardEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("at_power_guard", false)
    fun setPowerGuardEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("at_power_guard", on).apply()
    }

    fun hasPin(ctx: Context): Boolean {
        val enc = prefs(ctx).getString("at_pin_enc", "") ?: ""
        return enc.isNotEmpty() && Crypto.dec(enc).isNotEmpty()
    }

    fun setPin(ctx: Context, rawPin: String): Boolean {
        val clean = rawPin.trim()
        if (clean.length < 4 || clean.length > 16) return false
        val enc = Crypto.enc(clean)
        if (enc.isEmpty()) return false
        prefs(ctx).edit().putString("at_pin_enc", enc).apply()
        return true
    }

    fun verifyPin(ctx: Context, candidate: String): Boolean {
        val enc = prefs(ctx).getString("at_pin_enc", "") ?: ""
        if (enc.isEmpty()) return false
        val stored = Crypto.dec(enc)
        return stored.isNotEmpty() && stored == candidate.trim()
    }

    fun clearPin(ctx: Context) {
        prefs(ctx).edit().remove("at_pin_enc").putBoolean("at_power_guard", false).apply()
    }

    // ==================== Custom Background Photo ====================
    fun saveCustomBg(ctx: Context, uri: Uri): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
            var sample = 1
            val maxDim = 1600
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return false
            val tmp = File(ctx.filesDir, "$BG_FILE.tmp")
            FileOutputStream(tmp).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
            if (!bmp.isRecycled) bmp.recycle()
            val target = customBgFile(ctx)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        } catch (_: Throwable) {
            false
        }
    }

    fun removeCustomBg(ctx: Context) {
        try { customBgFile(ctx).delete() } catch (_: Throwable) {}
    }

    // ==================== Connectivity Monitoring & Dead-Man Switch ====================
    fun isInternetConnected(ctx: Context): Boolean {
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } catch (_: Throwable) {
            false
        }
    }

    fun offlineElapsedMs(ctx: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val last = lastOnlineMs(ctx)
        return (nowMs - last).coerceAtLeast(0L)
    }

    fun formatDuration(ms: Long): String {
        val totalMin = (ms / 60_000L).coerceAtLeast(0L)
        val days = totalMin / 1440L
        val hours = (totalMin % 1440L) / 60L
        val mins = totalMin % 60L
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${mins}m"
            else -> "${mins}m"
        }
    }

    fun resetTimer(ctx: Context) {
        val wasTriggered = isTriggered(ctx)
        val now = System.currentTimeMillis()
        prefs(ctx).edit()
            .putLong("at_last_online_ms", now)
            .putBoolean("at_triggered", false)
            .apply()
        if (wasTriggered) {
            SunsetColors.bumpBgVersion(ctx)
        }
    }

    fun onConnected(ctx: Context, nowMs: Long = System.currentTimeMillis()) {
        val wasTriggered = isTriggered(ctx)
        prefs(ctx).edit()
            .putLong("at_last_online_ms", nowMs)
            .putBoolean("at_triggered", false)
            .apply()
        if (wasTriggered) {
            SunsetColors.bumpBgVersion(ctx)
            if (autoRestoreOnReconnect(ctx) && !VideoWallHelper.isSystemVideoActive(ctx)) {
                Thread { restoreThemeWallpaper(ctx.applicationContext) }.start()
            }
        }
    }

    fun registerNetworkMonitor(ctx: Context) {
        if (monitorRegistered) return
        try {
            val app = ctx.applicationContext
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    onConnected(app)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        onConnected(app)
                    }
                }
            })
            monitorRegistered = true
            if (isInternetConnected(app)) {
                setLastOnlineMs(app, System.currentTimeMillis())
            }
        } catch (_: Throwable) {}
    }

    fun scheduleCheck(ctx: Context) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getBroadcast(
                ctx.applicationContext,
                ALARM_REQ,
                Intent(ctx.applicationContext, AntiTheftReceiver::class.java).setAction(AntiTheftReceiver.ACTION_CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val interval = 15L * 60L * 1000L
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + interval,
                interval,
                pi
            )
        } catch (_: Throwable) {}
    }

    /**
     * Checks whether the device has been offline >= thresholdHours.
     * Returns true if the anti-theft alert wallpaper was triggered on this check.
     */
    fun checkNow(ctx: Context, nowMs: Long = System.currentTimeMillis(), applyWallpaper: Boolean = true): Boolean {
        val app = ctx.applicationContext
        if (isInternetConnected(app)) {
            onConnected(app, nowMs)
            return false
        }
        if (!isEnabled(app)) return false
        val thresholdMs = thresholdHours(app) * 3_600_000L
        val elapsed = offlineElapsedMs(app, nowMs)
        if (elapsed < thresholdMs) return false

        val alreadyTriggered = isTriggered(app)
        setTriggered(app, true)
        if (!alreadyTriggered) {
            SunsetColors.bumpBgVersion(app)
        }
        if (applyWallpaper && !alreadyTriggered) {
            if (VideoWallHelper.isSystemVideoActive(app)) {
                // Keep live Video+HUD WallpaperService active on Home (it renders the stolen poster live);
                // update Lock Screen with the stolen poster directly.
                applyStolenWallpaper(app, lockOnly = true)
            } else {
                applyStolenWallpaper(app, lockOnly = false)
            }
            showAlertNotification(app, "Anti-Theft Triggered (${formatDuration(elapsed)} offline)", "${title(app)} — call ${phone(app)}")
            if (autoNetHelper(app)) {
                tryEnableConnectivity(app, launchPanel = false)
            }
        }
        return true
    }

    /**
     * Tries to turn Wi-Fi ON directly (Android 9 and lower).
     * On Android 10+ (API 29+), OS blocks silent Wi-Fi/Data toggling, so opens the Connectivity Panel
     * and returns an honest message.
     */
    @Suppress("DEPRECATION")
    fun tryEnableConnectivity(ctx: Context, launchPanel: Boolean = true): String {
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return try {
                val wm = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (wm != null && !wm.isWifiEnabled) {
                    val ok = wm.setWifiEnabled(true)
                    if (ok) "Wi-Fi auto-turned ON" else "Wi-Fi toggle blocked by system"
                } else {
                    "Wi-Fi already ON"
                }
            } catch (e: Throwable) {
                "Wi-Fi error: ${e.message}"
            }
        } else {
            if (launchPanel) {
                try {
                    val panel = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    ctx.startActivity(panel)
                    return "Android 10+ silent Wi-Fi/Data toggle block karta hai — Internet Panel khol diya hai"
                } catch (_: Throwable) {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        return "Wi-Fi settings khol di hain (Android 10+ security limit)"
                    } catch (_: Throwable) {}
                }
            }
            showConnectivityHelperNotification(app)
            return "Android 10+ par Wi-Fi/Data silent ON blocked hai — notification tap kar ke panel kholein"
        }
    }

    private fun restoreThemeWallpaper(ctx: Context) {
        try {
            val th = Themes.current(ctx)
            val bmp = Themes.wallpaper(ctx, th) ?: return
            WallpaperWidgets.applySystemWallpaper(ctx, bmp, true, false)
        } catch (_: Throwable) {}
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(CHANNEL_ID, "NOVA Anti-Theft Alerts", NotificationManager.IMPORTANCE_HIGH)
        nm.createNotificationChannel(ch)
    }

    fun showAlertNotification(ctx: Context, title: String, body: String) {
        try {
            ensureChannel(ctx)
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val pi = PendingIntent.getActivity(
                ctx, NOTIF_ID,
                Intent(ctx, AntiTheftActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID, n)
        } catch (_: Throwable) {}
    }

    private fun showConnectivityHelperNotification(ctx: Context) {
        try {
            ensureChannel(ctx)
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
                Intent(Settings.ACTION_WIFI_SETTINGS)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(
                ctx, NOTIF_ID + 1, panelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("Reconnect Wi-Fi / Mobile Data")
                .setContentText("Device is offline — tap to turn on Internet immediately.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID + 1, n)
        } catch (_: Throwable) {}
    }

    // ==================== Stylish Stolen Phone Wallpaper Renderer ====================
    fun applyStolenWallpaper(ctx: Context, lockOnly: Boolean = false): String {
        return try {
            val dm = ctx.resources.displayMetrics
            val w = dm.widthPixels.coerceIn(720, 1440)
            val h = dm.heightPixels.coerceIn(1280, 3200)
            val bmp = renderStolenWallpaper(ctx, w, h)
            val msg = WallpaperWidgets.applySystemWallpaper(ctx, bmp, !lockOnly, lockOnly)
            if (!bmp.isRecycled) bmp.recycle()
            msg
        } catch (e: Throwable) {
            "Anti-Theft wallpaper error: ${e.message}"
        }
    }

    fun renderStolenWallpaper(ctx: Context, width: Int, height: Int): Bitmap {
        val W = width.coerceAtLeast(360)
        val H = height.coerceAtLeast(640)
        val fw = W.toFloat()
        val fh = H.toFloat()
        val u = W / 360f

        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        val accent = accentColor(ctx)
        val aR = Color.red(accent)
        val aG = Color.green(accent)
        val aB = Color.blue(accent)

        // 1. Background: Custom Gallery photo (CENTER_CROP) or dramatic dark gradient
        val bgFile = customBgFile(ctx)
        var drewPhoto = false
        if (bgFile.exists()) {
            try {
                val src = BitmapFactory.decodeFile(bgFile.absolutePath)
                if (src != null) {
                    val scale = max(fw / src.width, fh / src.height)
                    val dx = (fw - src.width * scale) / 2f
                    val dy = (fh - src.height * scale) / 2f
                    val m = Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(dx, dy)
                    }
                    val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    c.drawBitmap(src, m, p)
                    if (!src.isRecycled) src.recycle()
                    drewPhoto = true
                }
            } catch (_: Throwable) {}
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (!drewPhoto) {
            val dark1 = Color.rgb((aR * 0.14f).toInt().coerceIn(8, 42), (aG * 0.08f).toInt().coerceIn(4, 26), (aB * 0.14f).toInt().coerceIn(10, 44))
            val dark2 = Color.rgb(4, 7, 16)
            bgPaint.shader = LinearGradient(0f, 0f, fw * 0.35f, fh, dark1, dark2, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, fw, fh, bgPaint)
            bgPaint.shader = null
        }

        // Dim / Frost Scrim
        val dimAlpha = if (drewPhoto) (dimPercent(ctx) * 2.55f).toInt().coerceIn(40, 230) else 100
        c.drawColor(Color.argb(dimAlpha, 4, 6, 14))

        // Radial glow behind title
        bgPaint.shader = RadialGradient(
            fw * 0.5f, fh * 0.30f, min(fw, fh) * 0.72f,
            intArrayOf(Color.argb(95, aR, aG, aB), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(fw * 0.5f, fh * 0.30f, min(fw, fh) * 0.72f, bgPaint)
        bgPaint.shader = null

        // Subtle hazard stripes at top & bottom edges
        val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, aR, aG, aB)
            strokeWidth = 10f * u
        }
        val stripeBand = 16f * u
        c.save()
        c.clipRect(0f, 0f, fw, stripeBand)
        var sx = -stripeBand
        while (sx < fw + stripeBand) {
            c.drawLine(sx, stripeBand, sx + stripeBand * 1.4f, 0f, stripePaint)
            sx += 28f * u
        }
        c.restore()
        c.save()
        c.clipRect(0f, fh - stripeBand, fw, fh)
        sx = -stripeBand
        while (sx < fw + stripeBand) {
            c.drawLine(sx, fh, sx + stripeBand * 1.4f, fh - stripeBand, stripePaint)
            sx += 28f * u
        }
        c.restore()

        // Outer glass border frame
        val frameR = RectF(16f * u, 28f * u, fw - 16f * u, fh - 28f * u)
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * u
            color = Color.argb(190, aR, aG, aB)
        }
        c.drawRoundRect(frameR, 26f * u, 26f * u, strokeP)

        val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        val textP = TextPaint(Paint.ANTI_ALIAS_FLAG)

        // Top warning pill
        val hoursLabel = "${thresholdHours(ctx)}H+"
        val pillW = 216f * u
        val pillH = 30f * u
        val pillR = RectF((fw - pillW) / 2f, fh * 0.14f, (fw + pillW) / 2f, fh * 0.14f + pillH)
        fillP.color = Color.argb(72, aR, aG, aB)
        c.drawRoundRect(pillR, 15f * u, 15f * u, fillP)
        strokeP.strokeWidth = 1.2f * u
        strokeP.color = Color.argb(220, aR, aG, aB)
        c.drawRoundRect(pillR, 15f * u, 15f * u, strokeP)

        textP.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textP.textSize = 11f * u
        textP.color = Color.WHITE
        textP.textAlign = Paint.Align.CENTER
        c.drawText("⚠  STOLEN DEVICE • OFFLINE $hoursLabel", fw / 2f, pillR.centerY() + 4f * u, textP)

        // Lock shield circle icon
        val shieldCy = fh * 0.27f
        val shieldRad = 36f * u
        fillP.color = Color.argb(60, aR, aG, aB)
        c.drawCircle(fw / 2f, shieldCy, shieldRad, fillP)
        strokeP.strokeWidth = 2f * u
        strokeP.color = accent
        c.drawCircle(fw / 2f, shieldCy, shieldRad, strokeP)
        // Lock body
        val lockP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        c.drawRoundRect(RectF(fw / 2f - 14f * u, shieldCy - 2f * u, fw / 2f + 14f * u, shieldCy + 19f * u), 5f * u, 5f * u, lockP)
        strokeP.color = Color.WHITE
        strokeP.strokeWidth = 4f * u
        c.drawArc(RectF(fw / 2f - 9f * u, shieldCy - 18f * u, fw / 2f + 9f * u, shieldCy + 2f * u), 180f, 180f, false, strokeP)

        // Main bold title ("YE MOBILE CHORI KA HAI")
        val titleStr = title(ctx).uppercase(Locale.US)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 28f * u
            color = Color.WHITE
            setShadowLayer(10f * u, 0f, 2f * u, Color.argb(200, aR, aG, aB))
        }
        val contentW = (fw - 56f * u).toInt().coerceAtLeast(180)
        val titleLayout = StaticLayout.Builder.obtain(titleStr, 0, titleStr.length, titlePaint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f * u, 1.05f)
            .setMaxLines(3)
            .build()
        val titleY = fh * 0.36f
        c.save()
        c.translate(28f * u, titleY)
        titleLayout.draw(c)
        c.restore()

        // Frosted Glass Message Card
        val cardTop = titleY + titleLayout.height + 22f * u
        val msgStr = message(ctx)
        val msgPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 14f * u
            color = Color.argb(235, 240, 244, 255)
        }
        val cardInnerW = (fw - 88f * u).toInt().coerceAtLeast(140)
        val msgLayout = StaticLayout.Builder.obtain(msgStr, 0, msgStr.length, msgPaint, cardInnerW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(5f * u, 1.08f)
            .setMaxLines(5)
            .build()

        val cardBottom = (cardTop + msgLayout.height + 36f * u).coerceAtMost(fh * 0.67f)
        val cardR = RectF(28f * u, cardTop, fw - 28f * u, max(cardTop + 60f * u, cardBottom))
        fillP.color = Color.argb(145, 10, 14, 28)
        c.drawRoundRect(cardR, 20f * u, 20f * u, fillP)
        strokeP.strokeWidth = 1.2f * u
        strokeP.color = Color.argb(110, 255, 255, 255)
        c.drawRoundRect(cardR, 20f * u, 20f * u, strokeP)
        // Specular top highlight
        strokeP.strokeWidth = 1.5f * u
        strokeP.color = Color.argb(140, 255, 255, 255)
        c.drawLine(cardR.left + 20f * u, cardR.top + 1f * u, cardR.right - 20f * u, cardR.top + 1f * u, strokeP)

        c.save()
        c.translate(44f * u, cardR.top + (cardR.height() - msgLayout.height) / 2f)
        msgLayout.draw(c)
        c.restore()

        // Giant Contact Number Pill
        val phoneCardTop = cardR.bottom + 24f * u
        val phoneCardH = 82f * u
        val phoneR = RectF(28f * u, phoneCardTop, fw - 28f * u, (phoneCardTop + phoneCardH).coerceAtMost(fh - 92f * u))
        fillP.shader = LinearGradient(phoneR.left, phoneR.top, phoneR.right, phoneR.bottom,
            Color.argb(230, aR, aG, aB),
            Color.argb(210, (aR * 0.55f).toInt(), (aG * 0.45f).toInt(), (aB * 0.72f).toInt()),
            Shader.TileMode.CLAMP)
        c.drawRoundRect(phoneR, 22f * u, 22f * u, fillP)
        fillP.shader = null
        strokeP.strokeWidth = 1.4f * u
        strokeP.color = Color.argb(190, 255, 255, 255)
        c.drawRoundRect(phoneR, 22f * u, 22f * u, strokeP)

        textP.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        textP.textSize = 10.5f * u
        textP.color = Color.argb(225, 255, 255, 255)
        textP.textAlign = Paint.Align.CENTER
        c.drawText("CALL OWNER IMMEDIATELY", fw / 2f, phoneR.top + 26f * u, textP)

        val phStr = phone(ctx)
        val phSize = if (phStr.length > 15) 19f * u else 24f * u
        textP.textSize = phSize
        textP.color = if (accent == Color.parseColor("#F8FAFC")) Color.parseColor("#080D1B") else Color.WHITE
        c.drawText(phStr, fw / 2f, phoneR.top + 60f * u, textP)

        // Owner badge & footer
        val ownerStr = "OWNER: ${ownerName(ctx).uppercase(Locale.US)}"
        textP.textSize = 12f * u
        textP.color = Color.argb(215, 235, 240, 255)
        c.drawText(ownerStr, fw / 2f, (phoneR.bottom + 34f * u).coerceAtMost(fh - 62f * u), textP)

        textP.textSize = 9.5f * u
        textP.color = Color.argb(150, 200, 210, 235)
        c.drawText("NOVA ANTI-THEFT SHIELD • X32 TEAM", fw / 2f, fh - 40f * u, textP)

        return bmp
    }
}
