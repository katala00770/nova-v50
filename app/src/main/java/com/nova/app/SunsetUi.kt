package com.nova.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import kotlin.math.*

/**
 * iPhone-inspired Liquid Glass & Dynamic Custom Backdrop Design System:
 * - Custom Background Photo (CENTER_CROP + configurable Frost/Dim scrim) OR Custom/Preset Colors
 * - Liquid Glass Optics: translucent refractive glass, wet meniscus specular arc,
 *   caustic bottom light bounce, micro water-droplet glints, and chromatic rim catchlight
 * - SunsetOrbView: Luminous Liquid-Plasma 3D Sphere + Audio Wave Ring + Liquid Glass CTA Pill
 * - SunsetNavBar: Floating iOS Liquid Glass Capsule with Active Water Pill & Dual-Ring Mic
 */
object SunsetColors {
    val PEACH_TOP = Color.parseColor("#040E22")
    val PEACH_MID = Color.parseColor("#0A1D3D")
    val PEACH_BOTTOM = Color.parseColor("#111032")
    val CORAL = Color.parseColor("#38BDF8")
    val PINK = Color.parseColor("#00E5FF")
    val ORANGE = Color.parseColor("#6366F1")
    val CYAN = Color.parseColor("#00E5FF")
    val VIOLET = Color.parseColor("#8B5CF6")
    val GLASS_BG = Color.parseColor("#7A0D1934")
    val GLASS_SOFT = Color.parseColor("#4D1E2B4D")
    val GLASS_STROKE = Color.parseColor("#6EFFFFFF")
    val TEXT_PRIMARY = Color.parseColor("#F8FAFC")
    val TEXT_SECONDARY = Color.parseColor("#DCE6F5")
    val TEXT_MUTED = Color.parseColor("#A4B4CB")
    val GREEN_BG = Color.parseColor("#3810B981")
    val GREEN_FG = Color.parseColor("#34D399")
    val CORAL_BG = Color.parseColor("#38FF4D6D")
    val BLUE_BG = Color.parseColor("#3D38BDF8")
    val BLUE_FG = Color.parseColor("#38BDF8")
    val DIVIDER = Color.parseColor("#2BFFFFFF")
    val SLATE_DOT = Color.parseColor("#64748B")
    val RADIO_OFF = Color.parseColor("#94A3B8")

    const val CUSTOM_BG_FILE = "nova_custom_bg.jpg"

    private fun safeCtx(ctx: Context?): Context? = ctx ?: try {
        NovaApp.appCtx
    } catch (_: Throwable) {
        null
    }

    fun accent(ctx: Context? = null): Int {
        val c = safeCtx(ctx) ?: return CYAN
        val p = c.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (p.contains("app_accent")) return p.getInt("app_accent", CYAN)
        return when (p.getString("app_bg_theme", "liquid_ocean")) {
            "crimson_sapphire" -> Color.parseColor("#FF4D6D")
            "emerald_aqua" -> Color.parseColor("#2EE6A6")
            "royal_amethyst" -> Color.parseColor("#A855F7")
            "rose_quartz" -> Color.parseColor("#F472B6")
            "golden_sunset" -> Color.parseColor("#FB923C")
            "frosted_ice" -> Color.parseColor("#60A5FA")
            else -> CYAN
        }
    }

    fun accentSecondary(ctx: Context? = null): Int {
        val c = safeCtx(ctx) ?: return VIOLET
        val p = c.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (p.contains("app_accent2")) return p.getInt("app_accent2", VIOLET)
        return when (p.getString("app_bg_theme", "liquid_ocean")) {
            "crimson_sapphire" -> Color.parseColor("#38BDF8")
            "emerald_aqua" -> Color.parseColor("#00E5FF")
            "royal_amethyst" -> Color.parseColor("#38BDF8")
            "rose_quartz" -> Color.parseColor("#8B5CF6")
            "golden_sunset" -> Color.parseColor("#FF4D6D")
            "frosted_ice" -> Color.parseColor("#00E5FF")
            else -> Color.parseColor("#3B82F6")
        }
    }

    fun bgColors(ctx: Context? = null): Triple<Int, Int, Int> {
        val c = safeCtx(ctx)
        val p = c?.getSharedPreferences("nova", Context.MODE_PRIVATE)
        if (p != null && p.contains("app_bg_color1")) {
            val c1 = p.getInt("app_bg_color1", Color.parseColor("#041024"))
            val c2 = p.getInt("app_bg_color2", darkenColor(c1, 0.55f))
            val c3 = darkenColor(c1, 0.35f)
            return Triple(c1, c2, c3)
        }
        return when (p?.getString("app_bg_theme", "liquid_ocean")) {
            "crimson_sapphire" -> Triple(Color.parseColor("#060D20"), Color.parseColor("#2A0918"), Color.parseColor("#130716"))
            "emerald_aqua" -> Triple(Color.parseColor("#031919"), Color.parseColor("#092D36"), Color.parseColor("#04121A"))
            "royal_amethyst" -> Triple(Color.parseColor("#0D0824"), Color.parseColor("#211146"), Color.parseColor("#0B0B20"))
            "rose_quartz" -> Triple(Color.parseColor("#1D0A1C"), Color.parseColor("#32132D"), Color.parseColor("#12091E"))
            "golden_sunset" -> Triple(Color.parseColor("#1A0D18"), Color.parseColor("#331416"), Color.parseColor("#100B1C"))
            "frosted_ice" -> Triple(Color.parseColor("#0A1D37"), Color.parseColor("#13315C"), Color.parseColor("#081428"))
            "obsidian" -> Triple(Color.parseColor("#050811"), Color.parseColor("#101726"), Color.parseColor("#060912"))
            else -> Triple(Color.parseColor("#031026"), Color.parseColor("#0B254A"), Color.parseColor("#07152F"))
        }
    }

    fun bgMode(ctx: Context? = null): String {
        val c = safeCtx(ctx) ?: return "video"
        val p = c.getSharedPreferences("nova", Context.MODE_PRIVATE)
        val mode = p.getString("app_bg_mode", "video") ?: "video"
        if (mode == "image" && !customBgFile(c).exists()) return "video"
        if (mode == "video" && !VideoWallHelper.hasVideo(c)) return "liquid"
        return mode
    }

    fun customBgFile(ctx: Context): File = File(ctx.filesDir, CUSTOM_BG_FILE)

    fun bgDimPercent(ctx: Context? = null): Int {
        val c = safeCtx(ctx) ?: return 36
        return c.getSharedPreferences("nova", Context.MODE_PRIVATE).getInt("app_bg_dim", 36).coerceIn(5, 85)
    }

    fun bgVersion(ctx: Context? = null): Long {
        val c = safeCtx(ctx) ?: return 0L
        return c.getSharedPreferences("nova", Context.MODE_PRIVATE).getLong("app_bg_ver", 0L)
    }

    fun bumpBgVersion(ctx: Context) {
        val p = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
        p.edit().putLong("app_bg_ver", System.currentTimeMillis()).apply()
    }

    fun orbColors(ctx: Context): Triple<Int, Int, Int> {
        val mode = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString("orb_color", "liquid")
        return when (mode) {
            "sunset" -> Triple(Color.parseColor("#FF2A4B"), Color.parseColor("#FF8A3D"), Color.parseColor("#2563EB"))
            "ocean" -> Triple(Color.parseColor("#00E5FF"), Color.parseColor("#8B5CF6"), Color.parseColor("#2563EB"))
            "violet" -> Triple(Color.parseColor("#EC4899"), Color.parseColor("#8B5CF6"), Color.parseColor("#3B82F6"))
            "emerald" -> Triple(Color.parseColor("#10B981"), Color.parseColor("#00E5FF"), Color.parseColor("#047857"))
            "custom" -> {
                val a1 = accent(ctx)
                val a2 = accentSecondary(ctx)
                Triple(a1, lightenColor(a1, 0.35f), a2)
            }
            else -> Triple(Color.parseColor("#00E5FF"), Color.parseColor("#7DD3FC"), Color.parseColor("#6366F1"))
        }
    }

    fun lightenColor(color: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        val r = (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    fun darkenColor(color: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        val r = (Color.red(color) * f).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * f).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * f).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }
}

/**
 * Dynamic Liquid Backdrop Drawable:
 * - Renders user's Gallery Background Photo (CENTER_CROP + adjustable frost/dim overlay), OR
 * - Renders multi-layered iPhone Liquid Glass optical backdrop using active preset or custom RGB colors.
 */
class AtmosphericBackdropDrawable(private val ctx: Context? = null) : Drawable() {
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photoPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photoMatrix = Matrix()

    private var lastW = 0
    private var lastH = 0
    private var lastVer = -1L

    private var cachedMode = "liquid"
    private var cachedDim = 36
    private var cachedPhoto: Bitmap? = null
    private var sBase: Shader? = null
    private var sBloom1: Shader? = null
    private var sBloom2: Shader? = null
    private var sBloom3: Shader? = null

    private fun resolvedCtx(): Context? = ctx ?: try { NovaApp.appCtx } catch (_: Throwable) { null }

    private fun syncState(w: Int, h: Int) {
        val c = resolvedCtx()
        val ver = SunsetColors.bgVersion(c)
        val mode = SunsetColors.bgMode(c)
        val dim = SunsetColors.bgDimPercent(c)

        if (w <= 0 || h <= 0) return
        val sizeChanged = (w != lastW || h != lastH)
        val verChanged = (ver != lastVer || mode != cachedMode || dim != cachedDim)
        if (!sizeChanged && !verChanged && (sBase != null || cachedPhoto != null)) return

        lastW = w
        lastH = h
        lastVer = ver
        cachedMode = mode
        cachedDim = dim

        val fw = w.toFloat()
        val fh = h.toFloat()

        if (mode == "image" && c != null) {
            if (verChanged || cachedPhoto == null) {
                cachedPhoto = try {
                    val f = SunsetColors.customBgFile(c)
                    if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
                } catch (_: Throwable) {
                    null
                }
            }
            cachedPhoto?.let { bmp ->
                val bw = bmp.width.toFloat().coerceAtLeast(1f)
                val bh = bmp.height.toFloat().coerceAtLeast(1f)
                val scale = maxOf(fw / bw, fh / bh)
                val dx = (fw - bw * scale) * 0.5f
                val dy = (fh - bh * scale) * 0.5f
                photoMatrix.reset()
                photoMatrix.postScale(scale, scale)
                photoMatrix.postTranslate(dx, dy)
            }
            val a1 = SunsetColors.accent(c)
            val topScrim = Color.argb((dim * 2.25f).toInt().coerceIn(18, 215), 4, 10, 24)
            val midScrim = Color.argb((dim * 1.95f).toInt().coerceIn(14, 200), Color.red(a1) / 8, Color.green(a1) / 7, Color.blue(a1) / 5)
            val botScrim = Color.argb((dim * 2.45f).toInt().coerceIn(22, 228), 3, 7, 18)
            scrimPaint.shader = LinearGradient(
                0f, 0f, 0f, fh,
                intArrayOf(topScrim, midScrim, botScrim),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            if (cachedPhoto != null) return
        } else {
            cachedPhoto = null
        }

        val (bg1, bg2, bg3) = SunsetColors.bgColors(c)
        val a1 = SunsetColors.accent(c)
        val a2 = SunsetColors.accentSecondary(c)

        sBase = LinearGradient(
            0f, 0f, fw * 0.85f, fh,
            intArrayOf(bg3, bg1, bg2, SunsetColors.darkenColor(bg1, 0.55f)),
            floatArrayOf(0f, 0.34f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        sBloom1 = RadialGradient(
            fw * 0.16f, fh * 0.24f, maxOf(fw, fh) * 0.58f,
            intArrayOf(a1.withAlpha(118), a1.withAlpha(36), Color.TRANSPARENT),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        sBloom2 = RadialGradient(
            fw * 0.88f, fh * 0.18f, maxOf(fw, fh) * 0.55f,
            intArrayOf(a2.withAlpha(112), a2.withAlpha(34), Color.TRANSPARENT),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP
        )
        sBloom3 = RadialGradient(
            fw * 0.76f, fh * 0.84f, maxOf(fw, fh) * 0.62f,
            intArrayOf(a1.withAlpha(88), a2.withAlpha(42), Color.TRANSPARENT),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        syncState(bounds.width(), bounds.height())
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        syncState(b.width(), b.height())
        val fw = b.width().toFloat()
        val fh = b.height().toFloat()

        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val bmp = cachedPhoto
        if (cachedMode == "image" && bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, photoMatrix, photoPaint)
            canvas.drawRect(0f, 0f, fw, fh, scrimPaint)
        } else {
            basePaint.shader = sBase
            canvas.drawRect(0f, 0f, fw, fh, basePaint)
            bloomPaint.shader = sBloom1
            canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
            bloomPaint.shader = sBloom2
            canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
            bloomPaint.shader = sBloom3
            canvas.drawRect(0f, 0f, fw, fh, bloomPaint)
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        basePaint.alpha = alpha
        bloomPaint.alpha = alpha
        photoPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        basePaint.colorFilter = colorFilter
        bloomPaint.colorFilter = colorFilter
        photoPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/**
 * iPhone iOS 26 Liquid Glass / Water-Droplet Optical Drawable:
 * - Translucent refractive glass surface letting custom photos/colors glow through
 * - Convex wet meniscus highlight on top + subtle caustic bounce rim along bottom
 * - Water-droplet corner specular glint beads & prismatic rim border
 */
class Glass3dDrawable(
    private val density: Float,
    private val radiusDp: Float,
    private val primary: Boolean,
    private val oval: Boolean = false,
    private val customBg: Int? = null,
    private val customStroke: Int? = null,
    private val accentOverride: Int? = null,
    private val accent2Override: Int? = null
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val sheenRect = RectF()
    private val causticRect = RectF()
    private val glintRect = RectF()
    private var lastW = -1f
    private var lastH = -1f
    private var lastVer = -1L

    private fun buildShaders(w: Float, h: Float) {
        lastW = w
        lastH = h
        lastVer = SunsetColors.bgVersion(null)
        val a1 = accentOverride ?: SunsetColors.accent(null)
        val a2 = accent2Override ?: SunsetColors.accentSecondary(null)

        fillPaint.shader = when {
            customBg != null -> LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    Color.argb(
                        (Color.alpha(customBg) + 35).coerceIn(90, 235),
                        minOf(255, Color.red(customBg) + 28),
                        minOf(255, Color.green(customBg) + 32),
                        minOf(255, Color.blue(customBg) + 42)
                    ),
                    customBg,
                    SunsetColors.darkenColor(customBg, 0.85f)
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            primary -> LinearGradient(
                0f, 0f, w, h,
                intArrayOf(
                    SunsetColors.lightenColor(a1, 0.22f).withAlpha(232),
                    a1.withAlpha(220),
                    a2.withAlpha(226)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            else -> LinearGradient(
                0f, 0f, w * 0.4f, h,
                intArrayOf(
                    Color.parseColor("#5CFFFFFF"),
                    a1.withAlpha(46),
                    Color.parseColor("#5E0B1830")
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        sheenPaint.shader = LinearGradient(
            0f, 0f, 0f, h * 0.52f,
            if (primary) Color.parseColor("#78FFFFFF") else Color.parseColor("#5CFFFFFF"),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )

        causticPaint.shader = LinearGradient(
            0f, h * 0.62f, 0f, h,
            Color.TRANSPARENT,
            if (primary) Color.parseColor("#4DFFFFFF") else a1.withAlpha(64),
            Shader.TileMode.CLAMP
        )

        val topRim = customStroke ?: if (primary) Color.parseColor("#EAFFFFFF") else Color.parseColor("#CCFFFFFF")
        val midRim = if (primary) Color.parseColor("#77FFFFFF") else a1.withAlpha(125)
        val botRim = if (primary) a1.withAlpha(190) else a2.withAlpha(135)
        strokePaint.shader = LinearGradient(
            0f, 0f, w * 0.35f, h,
            intArrayOf(topRim, midRim, botRim, Color.parseColor("#A8FFFFFF")),
            floatArrayOf(0f, 0.38f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 2f || h <= 2f) return
        val curVer = SunsetColors.bgVersion(null)
        if (w != lastW || h != lastH || curVer != lastVer) buildShaders(w, h)

        val a1 = accentOverride ?: SunsetColors.accent(null)

        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val pad = 1.5f * density
        rect.set(pad, pad, w - pad, h - pad)
        val r = if (oval) minOf(rect.width(), rect.height()) * 0.5f
        else minOf(radiusDp * density, minOf(rect.width(), rect.height()) * 0.5f)

        // Outer soft optical refraction aura
        glowPaint.strokeWidth = (if (primary) 3.0f else 2.4f) * density
        glowPaint.color = if (primary) a1.withAlpha(90) else a1.withAlpha(46)
        if (oval) canvas.drawOval(rect, glowPaint) else canvas.drawRoundRect(rect, r, r, glowPaint)

        // Translucent liquid glass body
        if (oval) canvas.drawOval(rect, fillPaint) else canvas.drawRoundRect(rect, r, r, fillPaint)

        // Upper wet meniscus specular curve
        val inset = 2.4f * density
        sheenRect.set(
            rect.left + inset,
            rect.top + inset * 0.45f,
            rect.right - inset,
            rect.top + rect.height() * 0.52f
        )
        if (sheenRect.height() > 2f) {
            val sr = if (oval) sheenRect.height() * 0.5f else maxOf(4f, r - inset)
            canvas.drawRoundRect(sheenRect, sr, sr, sheenPaint)
        }

        // Bottom caustic light bounce (signature curved-water refraction)
        causticRect.set(
            rect.left + inset * 1.4f,
            rect.bottom - rect.height() * 0.34f,
            rect.right - inset * 1.4f,
            rect.bottom - inset * 0.5f
        )
        if (causticRect.height() > 2f && causticRect.width() > 4f) {
            val cr = if (oval) causticRect.height() * 0.5f else maxOf(3f, r - inset * 1.4f)
            canvas.drawRoundRect(causticRect, cr, cr, causticPaint)
        }

        // Tiny liquid water-droplet specular glint highlight on buttons & circles
        if (rect.height() <= 84f * density) {
            val gw = minOf(rect.width() * 0.24f, 14f * density)
            val gh = (3.4f * density).coerceAtMost(rect.height() * 0.16f)
            val gx = rect.left + (if (oval) rect.width() * 0.26f else maxOf(r * 0.45f, 10f * density))
            val gy = rect.top + 3.8f * density
            glintRect.set(gx, gy, gx + gw, gy + gh)
            glintPaint.color = Color.argb(if (primary) 170 else 145, 255, 255, 255)
            canvas.drawRoundRect(glintRect, gh * 0.5f, gh * 0.5f, glintPaint)
            glintPaint.color = Color.argb(120, 255, 255, 255)
            canvas.drawCircle(glintRect.right + 4.5f * density, gy + gh * 0.55f, 1.5f * density, glintPaint)
        }

        // Crisp liquid glass edge rim
        strokePaint.strokeWidth = (if (primary) 1.45f else 1.25f) * density
        if (oval) canvas.drawOval(rect, strokePaint) else canvas.drawRoundRect(rect, r, r, strokePaint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        sheenPaint.alpha = alpha
        causticPaint.alpha = alpha
        strokePaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object SunsetUiHelper {
    fun dp(ctx: Context, x: Int): Int = (x * ctx.resources.displayMetrics.density).toInt()

    fun pageBg(ctx: Context? = null): Drawable = AtmosphericBackdropDrawable(ctx)

    fun glassCard(
        ctx: Context,
        radiusDp: Int = 22,
        bg: Int = SunsetColors.GLASS_BG,
        stroke: Int = SunsetColors.GLASS_STROKE
    ): Drawable {
        val d = ctx.resources.displayMetrics.density
        val a1 = SunsetColors.accent(ctx)
        val a2 = SunsetColors.accentSecondary(ctx)
        return if (bg == SunsetColors.GLASS_BG && stroke == SunsetColors.GLASS_STROKE) {
            Glass3dDrawable(d, radiusDp.toFloat(), primary = false, accentOverride = a1, accent2Override = a2)
        } else {
            val customDarkBg = if (bg == Color.WHITE) SunsetColors.GLASS_BG else bg
            Glass3dDrawable(
                d, radiusDp.toFloat(), primary = false,
                customBg = customDarkBg,
                customStroke = stroke,
                accentOverride = a1,
                accent2Override = a2
            )
        }
    }

    fun glassInput(ctx: Context, radiusDp: Int = 18): Drawable {
        val d = ctx.resources.displayMetrics.density
        return Glass3dDrawable(
            d, radiusDp.toFloat(), primary = false,
            customBg = Color.parseColor("#85081228"),
            customStroke = Color.parseColor("#88FFFFFF"),
            accentOverride = SunsetColors.accent(ctx),
            accent2Override = SunsetColors.accentSecondary(ctx)
        )
    }

    fun gradientPill(ctx: Context, radiusDp: Int = 28): Drawable {
        val d = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(
            d, radiusDp.toFloat(), primary = true,
            accentOverride = SunsetColors.accent(ctx),
            accent2Override = SunsetColors.accentSecondary(ctx)
        )
        val mask = GradientDrawable().apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#66FFFFFF")), content, mask)
    }

    fun outlinePill(ctx: Context, radiusDp: Int = 28, stroke: Int = SunsetColors.GLASS_STROKE): Drawable {
        val d = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(
            d, radiusDp.toFloat(), primary = false,
            customStroke = if (stroke == SunsetColors.GLASS_STROKE) null else stroke,
            accentOverride = SunsetColors.accent(ctx),
            accent2Override = SunsetColors.accentSecondary(ctx)
        )
        val mask = GradientDrawable().apply {
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(SunsetColors.accent(ctx).withAlpha(80)), content, mask)
    }

    fun badge(ctx: Context, text: String, bgColor: Int, fgColor: Int): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 10.5f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
        setTextColor(fgColor)
        setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(bgColor.withAlpha(minOf(255, Color.alpha(bgColor) + 45)), bgColor)
        ).apply {
            cornerRadius = dp(ctx, 99).toFloat()
            setStroke(maxOf(1, dp(ctx, 1)), fgColor.withAlpha(140))
        }
    }

    /** Background drawable for circular Liquid Glass icon buttons (safe to reuse on theme refresh). */
    fun circleIconBg(ctx: Context): Drawable {
        val density = ctx.resources.displayMetrics.density
        val content = Glass3dDrawable(
            density, 24f, primary = false, oval = true,
            accentOverride = SunsetColors.accent(ctx),
            accent2Override = SunsetColors.accentSecondary(ctx)
        )
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#66FFFFFF")), content, mask)
    }

    /** iPhone Liquid Glass Circular Water-Droplet Icon Button (min 48dp touch target). */
    fun circleIconBtn(ctx: Context, iconName: String, contentDesc: String, onClick: () -> Unit): FrameLayout {
        val d = dp(ctx, 48)
        return FrameLayout(ctx).apply {
            minimumWidth = d
            minimumHeight = d
            elevation = dp(ctx, 6).toFloat()
            contentDescription = contentDesc
            background = circleIconBg(ctx)
            setPadding(dp(ctx, 11), dp(ctx, 11), dp(ctx, 11), dp(ctx, 11))
            addView(IconView(ctx).apply {
                icon = iconName
                tint = Color.WHITE
            }, FrameLayout.LayoutParams(dp(ctx, 21), dp(ctx, 21), Gravity.CENTER))
            setOnClickListener { onClick() }
        }
    }

    /** Glossy Liquid Glass water-droplet circular icon badge for cards & settings rows. */
    fun iconGlassCircle(ctx: Context, iconName: String, iconTint: Int = Color.WHITE): FrameLayout {
        val density = ctx.resources.displayMetrics.density
        return FrameLayout(ctx).apply {
            background = LayerDrawable(arrayOf(
                Glass3dDrawable(
                    density, 20f, primary = false, oval = true,
                    accentOverride = SunsetColors.accent(ctx),
                    accent2Override = SunsetColors.accentSecondary(ctx)
                )
            ))
            addView(IconView(ctx).apply {
                icon = iconName
                tint = if (iconTint == SunsetColors.TEXT_PRIMARY) Color.WHITE else iconTint
            }, FrameLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18), Gravity.CENTER))
        }
    }

    /** Translucent curved liquid glass container drawable for floating sidebar. */
    fun curvedSidebarBg(ctx: Context): Drawable = CurvedSidebarDrawable(ctx.resources.displayMetrics.density, ctx)

    /** Highlighted floating liquid glass pill for active drawer item or CTA. */
    fun drawerActivePill(ctx: Context): Drawable {
        val d = ctx.resources.displayMetrics.density
        val a1 = SunsetColors.accent(ctx)
        val content = Glass3dDrawable(
            d, 16f, primary = false,
            customBg = Color.argb(175, Color.red(a1) / 3, Color.green(a1) / 3 + 12, Color.blue(a1) / 2 + 24),
            customStroke = Color.parseColor("#DDFFFFFF"),
            accentOverride = a1,
            accent2Override = SunsetColors.accentSecondary(ctx)
        )
        val mask = GradientDrawable().apply { cornerRadius = dp(ctx, 16).toFloat(); setColor(Color.WHITE) }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#55FFFFFF")), content, mask)
    }

    /** Subtle liquid ripple pill for inactive drawer rows. */
    fun drawerItemPill(ctx: Context): Drawable {
        val mask = GradientDrawable().apply { cornerRadius = dp(ctx, 14).toFloat(); setColor(Color.WHITE) }
        return RippleDrawable(ColorStateList.valueOf(Color.parseColor("#35FFFFFF")), null, mask)
    }

    /** Stylish iOS Liquid Glass pill button with crisp IconView + label (min 48dp touch target). */
    fun stylishActionPill(
        ctx: Context,
        iconName: String,
        label: String,
        contentDesc: String,
        primary: Boolean = false,
        tagName: String = "",
        onClick: () -> Unit
    ): Triple<LinearLayout, IconView, TextView> {
        val d = ctx.resources.displayMetrics.density
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            minimumHeight = dp(ctx, 48)
            elevation = dp(ctx, 7).toFloat()
            contentDescription = contentDesc
            if (tagName.isNotEmpty()) tag = tagName
            setPadding(dp(ctx, 14), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8))
            background = if (primary) gradientPill(ctx, 24) else outlinePill(ctx, 24)
            setOnClickListener { onClick() }
        }
        val iv = IconView(ctx).apply {
            icon = iconName
            tint = if (primary) Color.WHITE else SunsetColors.accent(ctx)
        }
        val tv = TextView(ctx).apply {
            text = label
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.02f
            setTextColor(Color.WHITE)
            maxLines = 1
            setPadding((7 * d).toInt(), 0, 0, 0)
        }
        box.addView(iv, LinearLayout.LayoutParams(dp(ctx, 17), dp(ctx, 17)))
        box.addView(tv)
        return Triple(box, iv, tv)
    }
}

/**
 * Curved Liquid Glass Sidebar Drawable inspired by floating optical glassmorphism:
 * softly bowed right edge, specular top meniscus sheen, inner glass reflections,
 * and luminous dynamic rim lighting.
 */
class CurvedSidebarDrawable(private val density: Float, private val ctx: Context? = null) : Drawable() {
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val innerSheen = Path()
    private var lastW = -1f
    private var lastH = -1f
    private var lastVer = -1L

    private fun rebuild(w: Float, h: Float) {
        lastW = w
        lastH = h
        lastVer = SunsetColors.bgVersion(ctx)
        val a1 = SunsetColors.accent(ctx)
        val a2 = SunsetColors.accentSecondary(ctx)

        val r = 32f * density
        val pad = 3f * density
        val bow = 10f * density
        val left = pad
        val top = pad
        val right = w - pad - bow * 0.4f
        val bottom = h - pad

        path.reset()
        path.moveTo(left + r, top)
        path.lineTo(right - r, top)
        path.quadTo(right, top, right, top + r)
        path.cubicTo(
            right + bow, top + h * 0.28f,
            right - bow * 0.65f, top + h * 0.72f,
            right, bottom - r
        )
        path.quadTo(right, bottom, right - r, bottom)
        path.lineTo(left + r, bottom)
        path.quadTo(left, bottom, left, bottom - r)
        path.lineTo(left, top + r)
        path.quadTo(left, top, left + r, top)
        path.close()

        innerSheen.reset()
        val sr = 24f * density
        val sx1 = left + 8f * density
        val sx2 = right - 12f * density
        val sy1 = top + 6f * density
        val sy2 = top + h * 0.24f
        innerSheen.addRoundRect(RectF(sx1, sy1, sx2, sy2), sr, sr, Path.Direction.CW)

        bodyPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(
                Color.parseColor("#DA132444"),
                Color.parseColor("#E60D1730"),
                Color.parseColor("#EE091022")
            ),
            floatArrayOf(0f, 0.52f, 1f),
            Shader.TileMode.CLAMP
        )
        sheenPaint.shader = LinearGradient(
            0f, sy1, 0f, sy2,
            Color.parseColor("#48FFFFFF"),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        rimPaint.shader = LinearGradient(
            0f, top, w, bottom,
            intArrayOf(
                Color.parseColor("#DDFFFFFF"),
                a1.withAlpha(140),
                a2.withAlpha(145),
                Color.parseColor("#99FFFFFF")
            ),
            floatArrayOf(0f, 0.35f, 0.70f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        if (w <= 4f || h <= 4f) return
        if (w != lastW || h != lastH || SunsetColors.bgVersion(ctx) != lastVer) rebuild(w, h)

        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        glowPaint.strokeWidth = 3f * density
        glowPaint.color = SunsetColors.accent(ctx).withAlpha(55)
        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, bodyPaint)
        canvas.drawPath(innerSheen, sheenPaint)
        rimPaint.strokeWidth = 1.4f * density
        canvas.drawPath(path, rimPaint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { bodyPaint.alpha = alpha; rimPaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { bodyPaint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Miniature 3D crystal prism emblem for the sidebar BULLETIN / NOTICE glass widget. */
class NoticePrismView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val leftFacet = Path()
    private val rightFacet = Path()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.parseColor("#B8FFFFFF")
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f; val cy = h * 0.5f
        val rx = w * 0.34f; val ry = h * 0.44f
        val a1 = SunsetColors.accent(context)
        val a2 = SunsetColors.accentSecondary(context)

        p.shader = RadialGradient(
            cx, cy, maxOf(rx, ry) * 1.4f,
            intArrayOf(a1.withAlpha(110), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, maxOf(rx, ry) * 1.4f, p)
        p.shader = null

        leftFacet.reset()
        leftFacet.moveTo(cx, cy - ry)
        leftFacet.lineTo(cx - rx, cy)
        leftFacet.lineTo(cx, cy + ry)
        leftFacet.close()
        p.shader = LinearGradient(cx - rx, cy - ry, cx, cy + ry, Color.parseColor("#E0F2FE"), a1, Shader.TileMode.CLAMP)
        c.drawPath(leftFacet, p)

        rightFacet.reset()
        rightFacet.moveTo(cx, cy - ry)
        rightFacet.lineTo(cx + rx, cy)
        rightFacet.lineTo(cx, cy + ry)
        rightFacet.close()
        p.shader = LinearGradient(cx, cy - ry, cx + rx, cy + ry, a2, a1, Shader.TileMode.CLAMP)
        c.drawPath(rightFacet, p)
        p.shader = null

        stroke.strokeWidth = 1.2f * resources.displayMetrics.density
        c.drawPath(leftFacet, stroke)
        c.drawPath(rightFacet, stroke)
    }
}

/**
 * Custom 3D Liquid Glass & Holographic Energy Orb:
 * - Audio-reactive radial equalizer wave bars around perimeter
 * - Glossy liquid water-bubble highlights + rotating plasma ribbons
 * - 200 rotating 3D Fibonacci stardust particles
 * - Liquid Glass CTA pill in the lower-center of orb
 */
class SunsetOrbView(ctx: Context) : View(ctx) {
    var active = false
        set(value) { field = value; invalidate() }
    var speaking = false
        set(value) { field = value; invalidate() }
    var ctaLabel = "TAP TO START"
        set(value) { field = value; invalidate() }

    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillRect = RectF()
    private val arcRect = RectF()
    private val ribbonPath = Path()
    private val points = ArrayList<FloatArray>(210)
    private var visible = true

    init {
        contentDescription = "NOVA Live Voice Sphere"
        isClickable = true
        isFocusable = true
        val n = 200
        val golden = Math.PI * (3.0 - sqrt(5.0))
        for (i in 0 until n) {
            val y = 1.0 - (i.toDouble() / (n - 1)) * 2.0
            val r = sqrt(maxOf(0.0, 1.0 - y * y))
            val theta = golden * i
            points.add(floatArrayOf((cos(theta) * r).toFloat(), y.toFloat(), (sin(theta) * r).toFloat(), (i % 7) / 6f))
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        visible = visibility == VISIBLE
        if (visible) invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val cy = h / 2f - 8f * d
        val baseR = minOf(w, h) * 0.35f
        val level = maxOf(Vol.level, Vol.micLevel).coerceIn(0f, 1f)
        val t = (System.currentTimeMillis() % 600_000L) / 1000f
        val breath = 1f + 0.032f * sin(t * 2.4f) + (if (active || speaking) level * 0.14f else 0f)
        val radius = baseR * breath

        val (c1, c2, c3) = SunsetColors.orbColors(context)
        val acc = SunsetColors.accent(context)

        // 1. Deep outer atmospheric liquid halo
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, radius * 1.62f,
            intArrayOf(
                c1.withAlpha(if (active) 138 else 96),
                c3.withAlpha(if (active) 88 else 54),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius * 1.62f, p)
        p.shader = null

        // 2. Holographic radial soundwave bars around orb
        val barCount = 44
        val innerWaveR = radius * 1.08f
        for (i in 0 until barCount) {
            val ang = (i.toFloat() / barCount) * Math.PI * 2.0 + t * 0.35
            val waveSeed = (sin(t * 4.2f + i * 0.85f) * 0.5f + 0.5f)
            val amp = (if (active || speaking) (0.28f + level * 0.9f) else 0.18f) * waveSeed
            val barLen = (4f + amp * 18f) * d
            val x0 = cx + cos(ang).toFloat() * innerWaveR
            val y0 = cy + sin(ang).toFloat() * innerWaveR
            val x1 = cx + cos(ang).toFloat() * (innerWaveR + barLen)
            val y1 = cy + sin(ang).toFloat() * (innerWaveR + barLen)
            ringPaint.strokeWidth = 2.0f * d
            ringPaint.color = if (i % 2 == 0) acc.withAlpha(128) else c1.withAlpha(142)
            c.drawLine(x0, y0, x1, y1, ringPaint)
        }

        // 3. Concentric liquid glass orbital rings
        val orbitR = radius * 1.03f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        ringPaint.strokeWidth = 1.6f * d
        ringPaint.color = Color.WHITE.withAlpha(110)
        c.drawCircle(cx, cy, orbitR, ringPaint)
        ringPaint.strokeWidth = 2.8f * d
        ringPaint.color = acc.withAlpha(if (active) 235 else 170)
        c.drawArc(arcRect, (t * 48f) % 360f, 115f, false, ringPaint)
        ringPaint.color = c1.withAlpha(if (active) 240 else 185)
        c.drawArc(arcRect, (-t * 36f + 160f) % 360f, 125f, false, ringPaint)

        // 4. Translucent glossy 3D liquid crystal sphere body
        p.shader = RadialGradient(
            cx - radius * 0.24f, cy - radius * 0.28f, radius * 1.15f,
            intArrayOf(
                Color.parseColor("#E6F7FF").withAlpha(225),
                c2.withAlpha(232),
                c1.withAlpha(232),
                SunsetColors.darkenColor(c3, 0.28f).withAlpha(242)
            ),
            floatArrayOf(0f, 0.28f, 0.65f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, radius * 0.90f, p)
        p.shader = null

        // 5. Swirling glowing liquid ribbons + water-droplet specular highlight clipped inside sphere
        c.save()
        val clipPath = Path().apply { addCircle(cx, cy, radius * 0.89f, Path.Direction.CW) }
        c.clipPath(clipPath)
        for (rib in 0..2) {
            ribbonPath.reset()
            val yShift = (rib - 1) * radius * 0.26f
            ribbonPath.moveTo(cx - radius, cy + yShift)
            for (step in 0..16) {
                val f = step / 16f
                val px = cx - radius + f * radius * 2f
                val py = cy + yShift + sin(f * 5.2f + t * (2.0f + rib * 0.5f) + rib * 1.9f) * radius * 0.28f
                ribbonPath.lineTo(px, py)
            }
            ringPaint.strokeWidth = (4.5f - rib) * d
            ringPaint.color = if (rib == 0) Color.WHITE.withAlpha(165) else c2.withAlpha(175)
            c.drawPath(ribbonPath, ringPaint)
        }
        // Top-left water droplet specular crescent reflection
        p.shader = RadialGradient(
            cx - radius * 0.34f, cy - radius * 0.40f, radius * 0.66f,
            intArrayOf(Color.WHITE.withAlpha(175), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx - radius * 0.24f, cy - radius * 0.28f, radius * 0.62f, p)
        p.shader = null
        // Bottom caustic water glow reflection
        p.shader = RadialGradient(
            cx + radius * 0.16f, cy + radius * 0.65f, radius * 0.55f,
            intArrayOf(Color.WHITE.withAlpha(90), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawCircle(cx + radius * 0.14f, cy + radius * 0.55f, radius * 0.45f, p)
        p.shader = null
        c.restore()

        // 6. Rotating 3D stardust water-sparkle particles
        val rotY = t * (if (speaking) 1.4f else if (active) 0.95f else 0.45f)
        val rotX = sin(t * 0.5f) * 0.35f
        val cosY = cos(rotY); val sinY = sin(rotY)
        val cosX = cos(rotX); val sinX = sin(rotX)

        for (pt in points) {
            val x0 = pt[0]; val y0 = pt[1]; val z0 = pt[2]
            val x1 = x0 * cosY - z0 * sinY
            val z1 = x0 * sinY + z0 * cosY
            val y2 = y0 * cosX - z1 * sinX
            val z2 = y0 * sinX + z1 * cosX

            val depth = (z2 + 1f) * 0.5f
            val projScale = 1f + depth * 0.16f
            val px = cx + x1 * radius * projScale
            val py = cy + y2 * radius * projScale
            val dotR = (1.3f + depth * 2.1f + (if (speaking) level * 1.2f else 0f)) * d
            p.color = when {
                z2 > 0.35f -> Color.WHITE.withAlpha((165 + 90 * depth).toInt())
                pt[3] > 0.5f -> c2.withAlpha((105 + 135 * depth).toInt())
                else -> acc.withAlpha((95 + 130 * depth).toInt())
            }
            c.drawCircle(px, py, dotR, p)
        }

        // 7. iOS Liquid Glass CTA Pill in the lower-center of orb
        val label = if (speaking) "SPEAKING..." else if (active) "LISTENING..." else ctaLabel
        tp.textSize = 11.5f * d
        tp.typeface = Typeface.DEFAULT_BOLD
        tp.letterSpacing = 0.08f
        val tw = tp.measureText(label)
        val pw = tw + 34 * d
        val ph = 32 * d
        pillRect.set(cx - pw / 2f, cy + radius * 0.62f, cx + pw / 2f, cy + radius * 0.62f + ph)

        pillPaint.shader = null
        pillPaint.color = Color.argb(72, 0, 0, 0)
        c.save()
        c.translate(0f, 3f * d)
        c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
        c.restore()

        pillPaint.shader = LinearGradient(
            pillRect.left, pillRect.top, pillRect.right, pillRect.bottom,
            if (active) intArrayOf(c1.withAlpha(235), c3.withAlpha(230))
            else intArrayOf(Color.parseColor("#88FFFFFF"), acc.withAlpha(110), Color.parseColor("#B80C1B38")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
        pillPaint.shader = null

        pillPaint.style = Paint.Style.STROKE
        pillPaint.strokeWidth = 1.35f * d
        pillPaint.color = Color.parseColor("#DCFFFFFF")
        c.drawRoundRect(pillRect, ph / 2f, ph / 2f, pillPaint)
        pillPaint.style = Paint.Style.FILL

        tp.textAlign = Paint.Align.CENTER
        tp.color = Color.WHITE
        val fm = tp.fontMetrics
        c.drawText(label, cx, pillRect.centerY() - (fm.ascent + fm.descent) / 2f, tp)

        if (visible) postInvalidateDelayed(36)
    }
}

/**
 * Floating iOS 26 Liquid Glass Bottom Navigation Capsule with luminous water-crest arch
 * cradling the raised Dual-Ring Liquid Glass Center Mic button.
 * Tabs: 0 = Home, 1 = Chat, 2 = Settings, 3 = Updates (plus center Mic action).
 */
class SunsetNavBar(ctx: Context) : FrameLayout(ctx) {
    var selectedTab = 0
        set(value) { field = value; refreshSelection() }
    var micActive = false
        set(value) { field = value; refreshMic() }
    var hasUpdatesDot = true
        set(value) { field = value; updatesDot.visibility = if (value) View.VISIBLE else View.GONE }

    var onTabSelected: ((Int) -> Unit)? = null
    var onMicClick: (() -> Unit)? = null

    private val d = ctx.resources.displayMetrics.density
    private val barBg = BarBackgroundView(ctx)
    private val micCircle: FrameLayout
    private val micIconView: IconView
    private val tabViews = ArrayList<LinearLayout>()
    private val tabIcons = ArrayList<IconView>()
    private val tabLabels = ArrayList<TextView>()
    private val updatesDot: View

    init {
        setPadding(dp(12), dp(6), dp(12), dp(8))
        clipChildren = false
        clipToPadding = false

        addView(barBg, LayoutParams(-1, dp(72), Gravity.BOTTOM))

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        val tabs = listOf("home" to "Home", "chat" to "Chat")
        val tabsRight = listOf("settings" to "Settings", "bell" to "Updates")

        var dotRef: View? = null
        fun buildTab(idx: Int, iconName: String, title: String, withDot: Boolean = false): LinearLayout {
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumWidth = dp(48)
                minimumHeight = dp(56)
                contentDescription = title
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { selectedTab = idx; onTabSelected?.invoke(idx) }
            }
            val iconHolder = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(26), dp(22))
            }
            val iv = IconView(ctx).apply { icon = iconName; tint = SunsetColors.TEXT_SECONDARY }
            iconHolder.addView(iv, LayoutParams(dp(20), dp(20), Gravity.CENTER))
            if (withDot) {
                val dot = View(ctx).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor("#FF3B5C"))
                        setStroke(dp(1), Color.WHITE)
                    }
                }
                iconHolder.addView(dot, LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END))
                dotRef = dot
            }
            val tv = TextView(ctx).apply {
                text = title
                textSize = 11f
                setTextColor(SunsetColors.TEXT_SECONDARY)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(iconHolder)
            col.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            tabViews.add(col)
            tabIcons.add(iv)
            tabLabels.add(tv)
            return col
        }

        row.addView(buildTab(0, tabs[0].first, tabs[0].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(buildTab(1, tabs[1].first, tabs[1].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(View(ctx), LinearLayout.LayoutParams(dp(70), dp(56)))
        row.addView(buildTab(2, tabsRight[0].first, tabsRight[0].second), LinearLayout.LayoutParams(0, dp(60), 1f))
        row.addView(buildTab(3, tabsRight[1].first, tabsRight[1].second, withDot = true), LinearLayout.LayoutParams(0, dp(60), 1f))
        updatesDot = dotRef ?: View(ctx)

        addView(row, LayoutParams(-1, dp(72), Gravity.BOTTOM))

        micIconView = IconView(ctx).apply { icon = "mic"; tint = Color.WHITE }
        micCircle = FrameLayout(ctx).apply {
            contentDescription = "Start or stop NOVA live mic"
            elevation = dp(10).toFloat()
            addView(micIconView, LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener { onMicClick?.invoke() }
        }
        addView(micCircle, LayoutParams(dp(60), dp(60), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(15)
        })

        refreshSelection()
        refreshMic()
    }

    fun refreshTheme() {
        barBg.invalidate()
        refreshSelection()
        refreshMic()
    }

    private fun dp(x: Int) = (x * d).toInt()

    private fun refreshSelection() {
        val a1 = SunsetColors.accent(context)
        val a2 = SunsetColors.accentSecondary(context)
        for (i in tabViews.indices) {
            val active = (i == selectedTab)
            tabViews[i].background = if (active) {
                Glass3dDrawable(
                    d, 22f, primary = false,
                    customBg = a1.withAlpha(88),
                    customStroke = Color.parseColor("#C8FFFFFF"),
                    accentOverride = a1,
                    accent2Override = a2
                )
            } else null
            tabIcons[i].tint = if (active) Color.WHITE else SunsetColors.TEXT_MUTED
            tabLabels[i].setTextColor(if (active) Color.WHITE else SunsetColors.TEXT_MUTED)
            tabLabels[i].typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun refreshMic() {
        val a1 = SunsetColors.accent(context)
        val a2 = SunsetColors.accentSecondary(context)
        val outerRing = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (micActive) intArrayOf(Color.parseColor("#FF2E58"), a2, a1)
            else intArrayOf(a1.withAlpha(115), a2.withAlpha(90), Color.parseColor("#88FFFFFF"))
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), if (micActive) Color.WHITE else Color.parseColor("#BBFFFFFF"))
        }
        val innerSphere = Glass3dDrawable(
            d, 30f, primary = true, oval = true,
            customBg = if (micActive) Color.parseColor("#E6FF2E58") else null,
            customStroke = Color.WHITE,
            accentOverride = a1,
            accent2Override = a2
        )
        val layered = LayerDrawable(arrayOf(outerRing, innerSphere))
        layered.setLayerInset(1, dp(4), dp(4), dp(4), dp(4))
        micCircle.background = layered
        micIconView.tint = Color.WHITE
    }

    private class BarBackgroundView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = Path()
        private val topSheen = RectF()
        private val curvePath = Path()
        private val rect = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val a1 = SunsetColors.accent(context)
            val a2 = SunsetColors.accentSecondary(context)
            val topY = 8 * d
            val r = 30 * d
            rect.set(2 * d, topY, w - 2 * d, h - 2 * d)
            path.reset()
            path.addRoundRect(rect, r, r, Path.Direction.CW)

            // Soft ambient drop shadow without shadowLayer+shader mixing
            fillPaint.style = Paint.Style.FILL
            fillPaint.shader = null
            fillPaint.color = Color.argb(80, 0, 0, 0)
            c.save()
            c.translate(0f, 3f * d)
            c.drawPath(path, fillPaint)
            c.restore()

            // Translucent Liquid Glass capsule body
            fillPaint.shader = LinearGradient(
                0f, topY, 0f, h,
                intArrayOf(Color.parseColor("#B816264B"), Color.parseColor("#D6091124")),
                null, Shader.TileMode.CLAMP
            )
            c.drawPath(path, fillPaint)
            fillPaint.shader = null

            // Upper liquid meniscus sheen inside capsule
            topSheen.set(rect.left + 8 * d, topY + 2 * d, rect.right - 8 * d, topY + 26 * d)
            sheenPaint.shader = LinearGradient(
                0f, topSheen.top, 0f, topSheen.bottom,
                Color.parseColor("#42FFFFFF"),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(topSheen, 20 * d, 20 * d, sheenPaint)

            // Specular chromatic liquid border
            strokePaint.shader = LinearGradient(
                0f, topY, w, topY,
                intArrayOf(a1.withAlpha(155), Color.parseColor("#BBFFFFFF"), a2.withAlpha(155)),
                null, Shader.TileMode.CLAMP
            )
            strokePaint.strokeWidth = 1.3f * d
            c.drawPath(path, strokePaint)
            strokePaint.shader = null

            // Glowing Liquid Arch crest over center Mic
            val cx = w / 2f
            val archSpan = 48 * d
            curvePath.reset()
            curvePath.moveTo(cx - archSpan, topY)
            curvePath.cubicTo(
                cx - archSpan * 0.45f, topY,
                cx - archSpan * 0.38f, 1.5f * d,
                cx, 1.5f * d
            )
            curvePath.cubicTo(
                cx + archSpan * 0.38f, 1.5f * d,
                cx + archSpan * 0.45f, topY,
                cx + archSpan, topY
            )
            strokePaint.shader = LinearGradient(
                cx - archSpan, 0f, cx + archSpan, 0f,
                intArrayOf(a1, Color.WHITE, a2),
                null, Shader.TileMode.CLAMP
            )
            strokePaint.strokeWidth = 2.3f * d
            c.drawPath(curvePath, strokePaint)
            strokePaint.shader = null
        }
    }
}
