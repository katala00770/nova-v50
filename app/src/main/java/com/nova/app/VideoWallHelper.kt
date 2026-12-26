package com.nova.app

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import java.io.File
import java.io.FileOutputStream

/**
 * Stores and manages continuous looping video backgrounds for BOTH:
 * - In-app APK backdrop (`MainActivity` TextureView behind all UI & widgets)
 * - Mobile System Live Wallpaper (`NovaWallpaperService` MediaPlayer on Surface)
 *
 * Includes the bundled `R.raw.zombie_glass` (1080x1920 H.264 30fps) as the default
 * non-stop looping live wallpaper video, while still allowing custom gallery videos.
 */
object VideoWallHelper {
    private const val PREFS = "nova"
    private const val VIDEO_FILE = "custom_bg_video.mp4"
    private const val MAX_BYTES = 160L * 1024L * 1024L // 160 MB safety cap for internal storage
    private const val KEY_DEFAULT_BUNDLED = "v39_zombie_video_default_set"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun videoFile(ctx: Context): File = File(ctx.applicationContext.filesDir, VIDEO_FILE)

    /** True only if the user imported a custom video from Gallery. */
    fun hasCustomVideo(ctx: Context): Boolean {
        val f = videoFile(ctx)
        return f.exists() && f.length() > 1024L
    }

    /** True whenever a playable video exists (bundled zombie_glass.mp4 or custom gallery video). */
    fun hasVideo(ctx: Context): Boolean = hasCustomVideo(ctx) || hasBundledDefault()

    private fun hasBundledDefault(): Boolean = R.raw.zombie_glass != 0

    fun defaultRawUri(ctx: Context): Uri =
        Uri.parse("android.resource://${ctx.applicationContext.packageName}/${R.raw.zombie_glass}")

    /** URI to play right now: custom Gallery video if saved, otherwise the bundled Zombie Glass video. */
    fun activeVideoUri(ctx: Context): Uri =
        if (hasCustomVideo(ctx)) Uri.fromFile(videoFile(ctx)) else defaultRawUri(ctx)

    /** Stable cache key so players reload cleanly when switching between default & custom video. */
    fun activeVideoKey(ctx: Context): String =
        if (hasCustomVideo(ctx)) {
            val f = videoFile(ctx)
            "file:${f.absolutePath}:${f.length()}:${f.lastModified()}"
        } else {
            "raw:zombie_glass"
        }

    /** One-time upgrade so the bundled Zombie Glass video becomes the active live wallpaper immediately. */
    fun ensureDefaultVideoMode(ctx: Context) {
        val p = prefs(ctx)
        if (!p.getBoolean(KEY_DEFAULT_BUNDLED, false)) {
            p.edit()
                .putString("app_bg_mode", "video")
                .putBoolean("sys_wall_video_enabled", true)
                .putBoolean("app_bg_video_muted", true)
                .putBoolean("sys_wall_video_muted", true)
                .putBoolean(KEY_DEFAULT_BUNDLED, true)
                .apply()
            SunsetColors.bumpBgVersion(ctx)
        }
    }

    fun isAppVideoActive(ctx: Context): Boolean =
        SunsetColors.bgMode(ctx) == "video" && hasVideo(ctx)

    fun isAppVideoMuted(ctx: Context): Boolean = prefs(ctx).getBoolean("app_bg_video_muted", true)
    fun setAppVideoMuted(ctx: Context, muted: Boolean) {
        prefs(ctx).edit().putBoolean("app_bg_video_muted", muted).apply()
        SunsetColors.bumpBgVersion(ctx)
    }

    fun isSystemVideoEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("sys_wall_video_enabled", true)
    fun setSystemVideoEnabled(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("sys_wall_video_enabled", on).apply()
        SunsetColors.bumpBgVersion(ctx)
    }

    fun isSystemVideoActive(ctx: Context): Boolean = isSystemVideoEnabled(ctx) && hasVideo(ctx)

    fun isSystemVideoMuted(ctx: Context): Boolean = prefs(ctx).getBoolean("sys_wall_video_muted", true)
    fun setSystemVideoMuted(ctx: Context, muted: Boolean) {
        prefs(ctx).edit().putBoolean("sys_wall_video_muted", muted).apply()
        SunsetColors.bumpBgVersion(ctx)
    }

    /** Copies the user-selected gallery video into app-private storage so it stays playable offline & after reboot. */
    fun saveVideoFromUri(ctx: Context, uri: Uri): Boolean {
        val tmp = File(ctx.applicationContext.filesDir, "$VIDEO_FILE.tmp")
        return try {
            val ins = ctx.contentResolver.openInputStream(uri) ?: return false
            var total = 0L
            ins.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_BYTES) {
                            tmp.delete()
                            return false
                        }
                        output.write(buf, 0, n)
                    }
                    output.flush()
                }
            }
            if (total < 1024L) {
                tmp.delete()
                return false
            }
            val dest = videoFile(ctx)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            prefs(ctx).edit()
                .putString("app_bg_mode", "video")
                .putBoolean("sys_wall_video_enabled", true)
                .apply()
            SunsetColors.bumpBgVersion(ctx)
            true
        } catch (_: Throwable) {
            try { tmp.delete() } catch (_: Throwable) {}
            false
        }
    }

    /** Removes any user-imported gallery video and falls back cleanly to the built-in Zombie Glass video. */
    fun clearVideo(ctx: Context) {
        try { videoFile(ctx).delete() } catch (_: Throwable) {}
        SunsetColors.bumpBgVersion(ctx)
    }

    fun fileSizeLabel(ctx: Context): String {
        if (!hasCustomVideo(ctx)) return "Default HD (Zombie Glass)"
        val f = videoFile(ctx)
        val mb = f.length() / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    /** Scales TextureView video to fill edge-to-edge (CENTER_CROP) without distortion. */
    fun applyCenterCropMatrix(tv: TextureView, videoWidth: Int, videoHeight: Int) {
        if (videoWidth <= 0 || videoHeight <= 0 || tv.width <= 0 || tv.height <= 0) return
        val vw = tv.width.toFloat()
        val vh = tv.height.toFloat()
        val scale = maxOf(vw / videoWidth.toFloat(), vh / videoHeight.toFloat())
        val scaledW = videoWidth * scale
        val scaledH = videoHeight * scale
        val dx = (vw - scaledW) / 2f
        val dy = (vh - scaledH) / 2f
        val matrix = Matrix()
        matrix.setScale(scaledW / vw, scaledH / vh)
        matrix.postTranslate(dx, dy)
        tv.setTransform(matrix)
    }
}
