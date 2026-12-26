package com.nova.app

import android.content.Context
import android.graphics.Color
import kotlin.random.Random

/**
 * Self-Customization Engine allowing NOVA to change its own appearance, wallpaper, UI style/theme,
 * accent colors, orb mode, clock style, persona, online voice, and offline voice pack via voice or text.
 */
object NovaCustomizer {
    data class StylePreset(
        val id: String,
        val label: String,
        val keywords: List<String>,
        val bg1Hex: String,
        val bg2Hex: String,
        val accent1Hex: String,
        val accent2Hex: String,
        val orbMode: String
    )

    val STYLE_PRESETS: List<StylePreset> = listOf(
        StylePreset("liquid_ocean", "Liquid Water", listOf("liquid", "water", "ocean", "blue", "aqua", "default", "paani", "pani"), "#031026", "#0B254A", "#00E5FF", "#3B82F6", "liquid"),
        StylePreset("frosted_ice", "iPhone Ice", listOf("ice", "frost", "frosted", "iphone", "sky", "silver", "white"), "#0A1D37", "#13315C", "#60A5FA", "#00E5FF", "ocean"),
        StylePreset("crimson_sapphire", "Crimson Glass", listOf("crimson", "red", "laal", "lal", "ruby", "sapphire"), "#060D20", "#2A0918", "#FF4D6D", "#38BDF8", "sunset"),
        StylePreset("emerald_aqua", "Emerald Drop", listOf("emerald", "green", "hara", "mint", "teal"), "#031919", "#092D36", "#2EE6A6", "#00E5FF", "emerald"),
        StylePreset("royal_amethyst", "Prism Violet", listOf("violet", "purple", "amethyst", "prism", "jaamni", "jamni"), "#0D0824", "#211146", "#A855F7", "#38BDF8", "violet"),
        StylePreset("rose_quartz", "Rose Water", listOf("rose", "pink", "gulabi", "quartz"), "#1D0A1C", "#32132D", "#F472B6", "#8B5CF6", "violet"),
        StylePreset("golden_sunset", "Amber Glow", listOf("sunset", "amber", "gold", "golden", "orange", "peach", "peela"), "#1A0D18", "#331416", "#FB923C", "#FF4D6D", "sunset"),
        StylePreset("obsidian", "Obsidian", listOf("obsidian", "black", "dark", "stealth", "kaala", "kala"), "#050811", "#101726", "#38BDF8", "#8B5CF6", "ocean")
    )

    private val ACCENT_COLORS: List<Triple<String, String, String>> = listOf(
        Triple("cyan", "#00E5FF", "#3B82F6"),
        Triple("sky", "#38BDF8", "#6366F1"),
        Triple("blue", "#3B82F6", "#00E5FF"),
        Triple("crimson", "#FF4D6D", "#38BDF8"),
        Triple("red", "#FF4D6D", "#FB923C"),
        Triple("mint", "#2EE6A6", "#00E5FF"),
        Triple("green", "#10B981", "#2EE6A6"),
        Triple("violet", "#A855F7", "#38BDF8"),
        Triple("purple", "#8B5CF6", "#A855F7"),
        Triple("pink", "#F472B6", "#8B5CF6"),
        Triple("sunset", "#FB923C", "#FF4D6D"),
        Triple("orange", "#FB923C", "#FBBF24"),
        Triple("gold", "#FBBF24", "#FB923C"),
        Triple("silver", "#E2E8F0", "#38BDF8")
    )

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)

    private fun notifyStyleChanged(ctx: Context, summary: String) {
        SunsetColors.bumpBgVersion(ctx)
        WallBus.pushFeed("STYLE", summary)
    }

    /** Tool entry point called by `nova_customize`. */
    fun customize(ctx: Context, categoryRaw: String, valueRaw: String = ""): String {
        val cat = categoryRaw.trim().lowercase()
        val value = valueRaw.trim()
        return when (cat) {
            "wallpaper", "wall", "bg", "background" -> changeWallpaper(ctx, value)
            "theme", "style", "ui", "ui_style" -> changeTheme(ctx, value)
            "accent", "color", "button_color" -> changeAccent(ctx, value)
            "orb", "orb_color", "orb_mode" -> changeOrb(ctx, value)
            "dim", "frost", "brightness" -> changeDim(ctx, value)
            "clock", "clock_style" -> changeClockStyle(ctx, value)
            "voice", "online_voice", "voice_tone", "awaaz", "awaz" -> changeVoice(ctx, value)
            "offline_voice", "voice_pack" -> changeOfflineVoice(ctx, value)
            "persona", "mode", "character" -> changePersona(ctx, value)
            "list", "status", "options", "current", "" -> currentSummary(ctx)
            else -> "OK: Available categories: wallpaper, theme/style, accent, orb, dim, clock_style, voice, offline_voice, persona, list.\n" + currentSummary(ctx)
        }
    }

    fun changeWallpaper(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val p = prefs(ctx)
        if (v == "photo" || v == "image" || v == "gallery" || v == "picture") {
            return if (SunsetColors.customBgFile(ctx).exists()) {
                p.edit().putString("app_bg_mode", "image").apply()
                notifyStyleChanged(ctx, "Background: Custom Photo")
                "OK: App background custom photo par set kar diya hai Sir."
            } else {
                "FAIL: Abhi koi custom photo save nahi hai Sir — Style Studio se Gallery photo pick karein ya built-in wallpaper choose karein."
            }
        }
        if (v == "liquid" || v == "reset" || v == "default_bg") {
            p.edit().putString("app_bg_mode", "liquid").putString("app_bg_theme", "liquid_ocean")
                .remove("app_bg_color1").remove("app_bg_color2").remove("app_accent").remove("app_accent2").apply()
            notifyStyleChanged(ctx, "Background: Liquid Water")
            return "OK: App background default Liquid Water par set kar diya hai Sir."
        }

        val list = WallpaperWidgets.ALL
        val curId = p.getString("theme", list.first().id) ?: list.first().id
        val curIdx = list.indexOfFirst { it.id == curId }.coerceAtLeast(0)

        val chosen = when {
            v.isEmpty() || v == "next" || v == "change" || v == "badlo" -> list[(curIdx + 1) % list.size]
            v == "prev" || v == "previous" || v == "pichla" -> list[(curIdx - 1 + list.size) % list.size]
            v == "random" -> list.filter { it.id != curId }.randomOrNull(Random) ?: list.first()
            else -> list.firstOrNull { it.id.equals(v, true) }
                ?: list.firstOrNull { it.name.lowercase().contains(v) }
                ?: list.firstOrNull { w ->
                    v.split(" ", "_", "-").filter { it.length >= 3 }.any { tok ->
                        w.name.lowercase().contains(tok) || w.category.lowercase().contains(tok)
                    }
                }
                ?: matchWallpaperByColor(v)
                ?: list[(curIdx + 1) % list.size]
        }

        Themes.set(ctx, chosen.id)
        // Also align app liquid backdrop smoothly with the chosen wallpaper colors when using liquid mode
        p.edit()
            .putString("app_bg_mode", "liquid")
            .putInt("app_bg_color1", chosen.bg1)
            .putInt("app_bg_color2", chosen.bg2)
            .putInt("app_accent", chosen.accent)
            .apply()
        notifyStyleChanged(ctx, "Wallpaper: ${chosen.name}")
        return "OK: Wallpaper aur theme '${chosen.name}' (${chosen.category}) par change kar diya hai Sir."
    }

    private fun matchWallpaperByColor(v: String): WallWidget? = when {
        "red" in v || "crimson" in v || "laal" in v || "lal" in v -> WallpaperWidgets.byId("w3d_crimson")
        "holo" in v || "3d" in v || "cyan" in v -> WallpaperWidgets.byId("w3d_holo")
        "matrix" in v || "green" in v || "hara" in v -> WallpaperWidgets.byId("h1")
        "blue" in v || "ocean" in v || "water" in v -> WallpaperWidgets.byId("w8")
        "purple" in v || "violet" in v || "jaamni" in v -> WallpaperWidgets.byId("h4")
        "pink" in v || "rose" in v -> WallpaperWidgets.byId("w29")
        "gold" in v || "yellow" in v || "peela" in v -> WallpaperWidgets.byId("w14")
        "orange" in v || "amber" in v || "fire" in v || "lava" in v -> WallpaperWidgets.byId("w31")
        "dark" in v || "black" in v || "carbon" in v -> WallpaperWidgets.byId("w22")
        "ice" in v || "frost" in v || "white" in v -> WallpaperWidgets.byId("w12")
        else -> null
    }

    fun changeTheme(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val p = prefs(ctx)
        val curId = p.getString("app_bg_theme", "liquid_ocean") ?: "liquid_ocean"
        val curIdx = STYLE_PRESETS.indexOfFirst { it.id == curId }.coerceAtLeast(0)

        val chosen = when {
            v.isEmpty() || v == "next" || v == "change" || v == "badlo" -> STYLE_PRESETS[(curIdx + 1) % STYLE_PRESETS.size]
            v == "prev" || v == "previous" || v == "pichla" -> STYLE_PRESETS[(curIdx - 1 + STYLE_PRESETS.size) % STYLE_PRESETS.size]
            v == "random" -> STYLE_PRESETS.filter { it.id != curId }.randomOrNull(Random) ?: STYLE_PRESETS.first()
            else -> STYLE_PRESETS.firstOrNull { it.id.equals(v, true) || it.label.equals(v, true) }
                ?: STYLE_PRESETS.firstOrNull { preset ->
                    preset.label.lowercase().contains(v) || preset.keywords.any { kw -> v.contains(kw) }
                }
                ?: STYLE_PRESETS[(curIdx + 1) % STYLE_PRESETS.size]
        }

        p.edit()
            .putString("app_bg_mode", "liquid")
            .putString("app_bg_theme", chosen.id)
            .putString("orb_color", chosen.orbMode)
            .remove("app_bg_color1")
            .remove("app_bg_color2")
            .remove("app_accent")
            .remove("app_accent2")
            .apply()
        notifyStyleChanged(ctx, "Style: ${chosen.label}")
        return "OK: NOVA ka style/theme '${chosen.label}' par change kar diya hai Sir (Orb: ${chosen.orbMode})."
    }

    fun changeAccent(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val p = prefs(ctx)
        if (v.startsWith("#") && (v.length == 7 || v.length == 9)) {
            return try {
                val c1 = Color.parseColor(v)
                p.edit().putInt("app_accent", c1).apply()
                notifyStyleChanged(ctx, "Accent: $v")
                "OK: Accent/button color $v kar diya hai Sir."
            } catch (_: Throwable) {
                "FAIL: Invalid hex color '$valueRaw' Sir."
            }
        }
        val match = ACCENT_COLORS.firstOrNull { (name, _, _) -> v.contains(name) }
            ?: ACCENT_COLORS.random(Random)
        p.edit()
            .putInt("app_accent", Color.parseColor(match.second))
            .putInt("app_accent2", Color.parseColor(match.third))
            .apply()
        notifyStyleChanged(ctx, "Accent: ${match.first}")
        return "OK: Button aur icon accent color '${match.first}' (${match.second}) kar diya hai Sir."
    }

    fun changeOrb(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val mode = when {
            "sunset" in v || "red" in v || "coral" in v || "orange" in v || "laal" in v -> "sunset"
            "ocean" in v || "blue" in v || "sky" in v || "ice" in v -> "ocean"
            "violet" in v || "purple" in v || "pink" in v || "rose" in v -> "violet"
            "emerald" in v || "green" in v || "mint" in v || "hara" in v -> "emerald"
            "liquid" in v || "water" in v || "cyan" in v -> "liquid"
            else -> {
                val modes = listOf("liquid", "sunset", "ocean", "violet", "emerald")
                val cur = prefs(ctx).getString("orb_color", "liquid") ?: "liquid"
                modes[(modes.indexOf(cur) + 1) % modes.size]
            }
        }
        prefs(ctx).edit().putString("orb_color", mode).apply()
        notifyStyleChanged(ctx, "Orb: $mode")
        return "OK: NOVA orb style '$mode' par set kar diya hai Sir."
    }

    fun changeDim(ctx: Context, valueRaw: String): String {
        val num = Regex("(\\d{1,3})").find(valueRaw)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: return "FAIL: Dim percentage batayein Sir (jaise 30 ya 60)."
        val clamped = num.coerceIn(5, 85)
        prefs(ctx).edit().putInt("app_bg_dim", clamped).apply()
        notifyStyleChanged(ctx, "Frost Dim: $clamped%")
        return "OK: Background frost dim $clamped% kar diya hai Sir."
    }

    fun changeClockStyle(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val p = prefs(ctx)
        val cur = p.getInt("wp_clockstyle", 0)
        val names = listOf("Grid HUD", "Center", "Left", "Right", "Off")
        val next = when {
            "off" in v || "hide" in v || "band" in v -> 4
            "center" in v || "beech" in v -> 1
            "left" in v || "baye" in v -> 2
            "right" in v || "daye" in v -> 3
            "grid" in v || "hud" in v || "default" in v -> 0
            else -> (cur + 1) % names.size
        }
        p.edit().putInt("wp_clockstyle", next).apply()
        notifyStyleChanged(ctx, "Clock: ${names[next]}")
        return "OK: Clock style '${names[next]}' kar diya hai Sir."
    }

    fun changeVoice(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val p = prefs(ctx)
        val cur = Personas.effectiveVoice(ctx)
        val femaleVoices = listOf("Aoede", "Kore", "Leda", "Zephyr")
        val maleVoices = listOf("Fenrir", "Puck", "Charon", "Orus")
        val allNames = Personas.VOICES.map { it.first }

        val chosen = when {
            v.isEmpty() || v == "next" || v == "change" || v == "badlo" ->
                allNames[(allNames.indexOfFirst { it.equals(cur, true) }.coerceAtLeast(0) + 1) % allNames.size]
            v == "random" -> allNames.filterNot { it.equals(cur, true) }.randomOrNull(Random) ?: allNames.first()
            "girl" in v || "female" in v || "ladki" in v || "larki" in v ->
                femaleVoices.filterNot { it.equals(cur, true) }.firstOrNull() ?: femaleVoices.first()
            "boy" in v || "male" in v || "ladka" in v || "larka" in v ->
                maleVoices.filterNot { it.equals(cur, true) }.firstOrNull() ?: maleVoices.first()
            else -> Personas.VOICES.firstOrNull { it.first.equals(v, true) || it.second.lowercase().contains(v) }?.first
                ?: allNames[(allNames.indexOfFirst { it.equals(cur, true) }.coerceAtLeast(0) + 1) % allNames.size]
        }

        p.edit().putString("voice_tone", chosen).apply()

        // Also keep offline voice gender roughly in sync when user switches girl <-> boy
        val isMale = chosen in maleVoices
        val allOffline = VoiceEngine.all(ctx).filter { it.installed }
        val desiredGender = if (isMale) "male" else "female"
        val curOffline = VoiceEngine.selected(ctx)
        if (curOffline.gender != desiredGender) {
            allOffline.firstOrNull { it.gender == desiredGender }?.let { VoiceEngine.select(ctx, it.id) }
        }

        notifyStyleChanged(ctx, "Voice: $chosen")
        val label = Personas.VOICES.firstOrNull { it.first.equals(chosen, true) }?.second ?: chosen
        return "OK: Awaaz '$label' par change kar di hai Sir."
    }

    fun changeOfflineVoice(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val all = VoiceEngine.all(ctx)
        if (all.isEmpty()) return "FAIL: Koi offline voice pack nahi mila Sir."
        val installed = all.filter { it.installed }.ifEmpty { all }
        val curId = VoiceEngine.selectedId(ctx)

        val chosen = when {
            v.isEmpty() || v == "next" || v == "change" || v == "badlo" ->
                installed[(installed.indexOfFirst { it.id == curId }.coerceAtLeast(0) + 1) % installed.size]
            v == "random" -> installed.filter { it.id != curId }.randomOrNull(Random) ?: installed.first()
            "girl" in v || "female" in v || "ladki" in v || "larki" in v ->
                installed.firstOrNull { it.gender == "female" && it.id != curId } ?: installed.firstOrNull { it.gender == "female" }
            "boy" in v || "male" in v || "ladka" in v || "larka" in v ->
                installed.firstOrNull { it.gender == "male" && it.id != curId } ?: installed.firstOrNull { it.gender == "male" }
            else -> all.firstOrNull { it.id.equals(v, true) || it.name.lowercase().contains(v) }
        } ?: installed.first()

        if (!chosen.installed) {
            return "FAIL: Offline voice '${chosen.name}' abhi download nahi hui Sir. Voices screen se download karein (abhi installed: ${installed.joinToString { it.name }})."
        }
        VoiceEngine.select(ctx, chosen.id)
        notifyStyleChanged(ctx, "Offline Voice: ${chosen.name}")
        return "OK: Offline voice '${chosen.name}' (${chosen.gender}) select kar di hai Sir."
    }

    fun changePersona(ctx: Context, valueRaw: String): String {
        val v = valueRaw.trim().lowercase()
        val cur = Personas.current(ctx)
        val chosen = when {
            "rocky" in v -> Personas.rocky
            "tara" in v || "kritika" in v || "girl" in v -> Personas.kritika
            "max" in v -> Personas.novaMax
            "buddy" in v || "pro" in v -> Personas.novaPro
            else -> Personas.all[(Personas.all.indexOfFirst { it.id == cur.id }.coerceAtLeast(0) + 1) % Personas.all.size]
        }
        prefs(ctx).edit()
            .putString("p", chosen.id)
            .putString("voice_tone", chosen.defaultVoice)
            .apply()
        notifyStyleChanged(ctx, "Persona: ${chosen.title}")
        return "OK: Persona '${chosen.title}' (${chosen.badge}) par switch kar diya hai Sir."
    }

    fun currentSummary(ctx: Context): String {
        val p = prefs(ctx)
        val wp = Themes.current(ctx).name
        val style = p.getString("app_bg_theme", "liquid_ocean") ?: "liquid_ocean"
        val orb = p.getString("orb_color", "liquid") ?: "liquid"
        val voice = Personas.effectiveVoice(ctx)
        val offVoice = try { VoiceEngine.selected(ctx).name } catch (_: Throwable) { VoiceEngine.selectedId(ctx) }
        val persona = Personas.current(ctx).title
        return "Current NOVA Style — Wallpaper: $wp | Theme: $style | Orb: $orb | Voice: $voice | Offline Voice: $offVoice | Persona: $persona"
    }

    /** True if raw text looks like a direct NOVA self-customization command. */
    fun isCustomizeCommand(rawText: String): Boolean {
        val low = rawText.lowercase()
        val isWhatsAppVoice = ("whatsapp" in low || "wa " in low || " ko voice" in low || " ko awaaz" in low || " ko awaz" in low) &&
            !("change" in low || "badlo" in low || "badal" in low || "switch" in low || "apni" in low || "teri" in low || "tumhari" in low)
        if (isWhatsAppVoice) return false
        val targets = listOf(
            "wallpaper", "walpaper", "background", "bg ",
            "theme", "style", "ui style", "color", "colour", "accent", "orb", "clock style",
            "voice", "awaaz", "awaz", "offline voice", "persona", "dim"
        )
        val actions = listOf(
            "change", "badlo", "badal", "switch", "lagao", "laga", "set", "kar do", "karo", "kro", "next", "random", "new", "naya"
        )
        return targets.any { it in low } && actions.any { it in low }
    }

    /** Instant offline natural-language customization handler (Urdu/Hinglish/English). */
    fun tryHandleOffline(ctx: Context, rawText: String): String? {
        val cleaned = rawText
            .replace(Regex("(?i)^\\s*(?:(?:hey|hi|ok|okay|hello|sun|suno)[\\s,]+)*(?:nova+h?|noba|nowa|नोवा|نوا|نووا)[\\s,!.:?-]*"), "")
            .trim()
        val low = cleaned.lowercase()
        if (!isCustomizeCommand(low)) return null

        // Do not steal WhatsApp voice commands ("Sajid ko voice karo")!
        if (("whatsapp" in low || "wa " in low || " ko voice" in low || " ko awaaz" in low || " ko awaz" in low) &&
            !("change" in low || "badlo" in low || "badal" in low || "switch" in low || "apni" in low || "teri" in low || "tumhari" in low)
        ) {
            return null
        }

        // Extract value hint (remove boilerplate command words)
        fun extractValue(vararg stripWords: String): String {
            var s = low
            for (w in stripWords) s = s.replace(Regex("\\b${Regex.escape(w)}\\b"), " ")
            s = s.replace(Regex("\\b(apna|apni|tera|teri|tumhara|tumhari|nova|ka|ki|ke|ko|se|par|pe|mein|main|change|badlo|badal|switch|lagao|laga|set|kar|do|kro|karo|please|plz|ek|aur|new|naya|nayi|style|theme|ui|wallpaper|walpaper|background|voice|awaaz|awaz|offline|online|color|colour|accent|orb|clock|persona|dim|frost)\\b"), " ")
            return s.replace(Regex("\\s+"), " ").trim()
        }

        return when {
            "wallpaper" in low || "walpaper" in low || "background" in low ->
                changeWallpaper(ctx, extractValue())
            "clock style" in low ->
                changeClockStyle(ctx, extractValue())
            "orb" in low ->
                changeOrb(ctx, extractValue())
            "offline voice" in low || "voice pack" in low ->
                changeOfflineVoice(ctx, extractValue())
            "voice" in low || "awaaz" in low || "awaz" in low ->
                if ("apni" in low || "teri" in low || "tumhari" in low || "change" in low || "badlo" in low || "badal" in low || "switch" in low || "girl" in low || "boy" in low || "male" in low || "female" in low || "ladki" in low || "ladka" in low || Personas.VOICES.any { low.contains(it.first.lowercase()) }) {
                    changeVoice(ctx, extractValue())
                } else null
            "persona" in low || "rocky" in low || "tara" in low ->
                changePersona(ctx, extractValue())
            "dim" in low || "frost" in low ->
                changeDim(ctx, low)
            "accent" in low || "button color" in low || "icon color" in low ->
                changeAccent(ctx, extractValue())
            "theme" in low || "style" in low || "color" in low || "colour" in low ->
                changeTheme(ctx, extractValue())
            else -> null
        }
    }
}
