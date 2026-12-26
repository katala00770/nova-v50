package com.nova.app

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

/**
 * Offline Fast-Brain + Downloadable Speed Pack + Low-Data Single-Turn Gemini FastRouter.
 * - Handles instant offline commands (< 30ms, 0 KB data), including WhatsApp voice/message direct routing,
 *   calculator, apps, calls, lock/unlock, battery, time, namaz, hijri, and downloaded Q&A pack.
 * - Provides a fast, low-bandwidth single-turn Gemini REST router (supports audio/wav directly for
 *   accurate Urdu/Hinglish/Punjabi speech understanding + full phone tool execution).
 */
object OfflineBrain {
    private const val PREF_FAST_LOW_DATA = "fast_low_data"
    private const val PREF_PACK_READY = "offline_pack_ready"
    private const val PREF_PACK_VER = "offline_pack_ver"
    private const val PREF_PACK_AT = "offline_pack_at"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)
    private fun packDir(ctx: Context): File = File(ctx.filesDir, "offline_brain").apply { mkdirs() }
    private fun packFile(ctx: Context): File = File(packDir(ctx), "nova_fast_pack.json")
    private fun clipsDir(ctx: Context): File = File(packDir(ctx), "clips").apply { mkdirs() }

    fun isFastLowData(ctx: Context): Boolean = prefs(ctx).getBoolean(PREF_FAST_LOW_DATA, true)
    fun setFastLowData(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(PREF_FAST_LOW_DATA, on).apply()
    }

    fun isPackInstalled(ctx: Context): Boolean =
        prefs(ctx).getBoolean(PREF_PACK_READY, false) && packFile(ctx).exists() && packFile(ctx).length() > 100

    fun packSizeKb(ctx: Context): Int {
        var total = 0L
        val d = packDir(ctx)
        if (d.exists()) {
            d.walkTopDown().forEach { f -> if (f.isFile) total += f.length() }
        }
        return (total / 1024L).toInt()
    }

    fun clearPack(ctx: Context) {
        try { packDir(ctx).deleteRecursively() } catch (_: Throwable) {}
        prefs(ctx).edit()
            .putBoolean(PREF_PACK_READY, false)
            .remove(PREF_PACK_VER)
            .remove(PREF_PACK_AT)
            .apply()
    }

    /** Downloads / compiles the Offline Fast-Brain knowledge dictionary + pre-synthesized fast audio clips. */
    fun downloadSpeedPack(ctx: Context, onProgress: (Int, String) -> Unit): Boolean {
        val owner = Personas.userName(ctx)
        val profile = VoiceEngine.selected(ctx)
        onProgress(5, "Preparing offline brain & fast voice cache...")

        // 1) Build comprehensive offline Urdu/Hinglish/English intent & Q&A pack
        val faqArr = JSONArray()
        val faqItems = listOf(
            listOf("salam", "assalam", "assalamualaikum", "hello", "hi nova", "hey nova") to "Wa Alaikum Assalam $owner, main NOVA hoon. Hukam karein!",
            listOf("who made you", "kisne banaya", "creator", "owner", "malik") to "Mujhe X32 Team aur mere owner $owner ne banaya hai.",
            listOf("your name", "tumhara naam", "naam kya", "who are you") to "Mera naam NOVA hai, aapki personal smart assistant.",
            listOf("thank", "shukriya", "thanks", "meherbani") to "Koi baat nahi $owner, hamesha haazir hoon!",
            listOf("bye", "allah hafiz", "khuda hafiz", "good night") to "Allah Hafiz $owner, apna khayal rakhein.",
            listOf("good morning", "subah bakhair", "morning") to "Subah Bakhair $owner! Aaj ka din aapke liye behtareen ho.",
            listOf("date", "tareekh", "aaj din", "today") to "__DATE__",
            listOf("ayatul kursi", "kursi", "ayat") to "Ayat-ul-Kursi Surah Al-Baqarah (2:255) mein hai — subah, shaam aur har farz namaz ke baad parhna afzal hai.",
            listOf("kalma", "pehla kalma", "tayyab") to "La ilaha illallahu Muhammadur Rasulullah.",
            listOf("speed", "slow", "net", "data") to "Offline Speed Pack active hai — common commands aur replies bina internet ke turant chalte hain."
        )
        for ((keys, ans) in faqItems) {
            faqArr.put(JSONObject().put("keys", JSONArray(keys)).put("reply", ans))
        }

        val packJson = JSONObject()
            .put("version", 1)
            .put("owner", owner)
            .put("voiceId", profile.id)
            .put("builtAt", System.currentTimeMillis())
            .put("faq", faqArr)

        // 2) Pre-cache 12 frequent spoken reply WAVs (Gemini studio voice if online, else offline DSP TTS)
        val cDir = clipsDir(ctx)
        val clipMap = JSONObject()
        val canStudio = Net.online(ctx) && Keys.active(ctx).isNotEmpty()
        val clipEntries = listOf(
            "ready" to "Ji $owner, boliye.",
            "ack" to "Ji $owner, kar rahi hoon.",
            "wa_open" to "WhatsApp open kar diya.",
            "yt_open" to "YouTube open kar diya.",
            "chrome_open" to "Chrome open kar diya.",
            "locked" to "Mobile lock kar diya hai.",
            "unlocked" to "Mobile unlock kar diya hai $owner.",
            "vol_up" to "Awaz barha di hai.",
            "vol_down" to "Awaz kam kar di hai.",
            "muted" to "Volume mute kar diya hai.",
            "unmuted" to "Volume unmute kar diya hai.",
            "salam" to "Wa Alaikum Assalam $owner, kaise madad karun?"
        )

        clipEntries.forEachIndexed { idx, (key, phrase) ->
            val outWav = File(cDir, "$key.wav")
            var ok = false
            if (canStudio) {
                try {
                    val f = GeminiVoiceSynth.synthWav(ctx, phrase, outWav, timeoutMs = 12_000L, boostForSpeaker = true)
                    ok = f != null && f.exists() && f.length() > 400
                } catch (_: Throwable) {}
            }
            if (!ok) {
                val f = TtsFile.synthLocal(ctx, phrase, outWav, timeoutMs = 10_000L, profileOverride = profile)
                ok = f != null && f.exists() && f.length() > 400
            }
            if (ok) clipMap.put(phrase.lowercase().trim(), outWav.absolutePath)
            val pct = 15 + ((idx + 1) * 80) / clipEntries.size
            onProgress(pct.coerceAtMost(95), "Caching fast voice clip ${idx + 1}/${clipEntries.size}...")
        }

        packJson.put("clips", clipMap)
        packFile(ctx).writeText(packJson.toString(2))
        prefs(ctx).edit()
            .putBoolean(PREF_PACK_READY, true)
            .putInt(PREF_PACK_VER, 1)
            .putLong(PREF_PACK_AT, System.currentTimeMillis())
            .apply()
        onProgress(100, "Offline Speed Pack ready (${packSizeKb(ctx)} KB)")
        return true
    }

    /** Looks up a pre-cached fast WAV clip matching the spoken reply text (zero-latency playback). */
    fun lookupCachedClip(ctx: Context, replyText: String): File? {
        return try {
            val f = packFile(ctx)
            if (!f.exists()) return null
            val clips = JSONObject(f.readText()).optJSONObject("clips") ?: return null
            val norm = replyText.lowercase().trim()
            val exact = clips.optString(norm, "")
            if (exact.isNotBlank()) return File(exact).takeIf { it.exists() && it.length() > 400 }
            val keys = clips.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (norm.startsWith(k) || k.startsWith(norm)) {
                    val cf = File(clips.getString(k))
                    if (cf.exists() && cf.length() > 400) return cf
                }
            }
            null
        } catch (_: Throwable) { null }
    }

    fun canHandleFast(rawText: String): Boolean {
        val norm = VoiceIntelligence.repairSttGarble(I18n.normalizeUrduDialect(rawText)).lowercase().trim()
        if (norm.isBlank()) return false
        if (norm.contains("whatsapp") && (norm.contains("voice") || norm.contains("awaz") || norm.contains("message") || norm.contains("msg") || norm.contains("call") || norm.contains("status") || norm.contains("channel") || norm.contains("group"))) return true
        if (NovaCustomizer.isCustomizeCommand(norm)) return true
        if (norm.contains("wifi") || norm.contains("bluetooth") || norm.contains("hotspot") || norm.contains("settings")) return true
        if (Regex("\\b\\d+\\s*[+\\-*/x×]\\s*\\d+").containsMatchIn(norm)) return true
        return false
    }

    /** Instant deterministic offline/fast router (< 30ms). Returns null if cloud AI is needed. */
    fun tryHandle(ctx: Context, rawText: String): String? {
        val normalized = VoiceIntelligence.repairSttGarble(I18n.normalizeUrduDialect(rawText))
            .replace(Regex("(?i)^\\s*(?:(?:hey|hi|ok|okay|hello|sun|suno)[\\s,]+)*(?:nova+h?|noba|nowa|नोवा|नوا|نووا)[\\s,!.:?-]*"), "")
            .trim()
        if (normalized.isBlank()) return null
        val low = normalized.lowercase()
        val owner = Personas.userName(ctx)

        // 0) Self-customization ("wallpaper change karo", "style change karo", "apni voice change karo")
        NovaCustomizer.tryHandleOffline(ctx, normalized)?.let { return it }

        // 1) Calculator (instant math)
        val mathMatch = Regex("(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/x×])\\s*(-?\\d+(?:\\.\\d+)?)").find(low)
        if (mathMatch != null && !low.contains("call") && !low.contains("number")) {
            val a = mathMatch.groupValues[1].toDoubleOrNull()
            val op = mathMatch.groupValues[2]
            val b = mathMatch.groupValues[3].toDoubleOrNull()
            if (a != null && b != null) {
                val res = when (op) {
                    "+" -> a + b
                    "-" -> a - b
                    "*", "x", "×" -> a * b
                    "/" -> if (abs(b) > 1e-9) a / b else Double.NaN
                    else -> Double.NaN
                }
                if (!res.isNaN()) {
                    val fmt = if (res == res.toLong().toDouble()) res.toLong().toString() else String.format(Locale.US, "%.2f", res)
                    return "Jawab: $fmt"
                }
            }
        }

        // 2) Direct WhatsApp Voice routing (Contacts, Groups, AND Channels!)
        if ((low.contains("whatsapp") || low.contains("wa ")) && (low.contains("voice") || low.contains("voic") || low.contains("awaz"))) {
            val whoAndSay = parseWhatsAppVoiceCommand(normalized)
            val who = whoAndSay.first
            val say = whoAndSay.second
            val isTts = low.contains("tts") || low.contains("file") || low.contains("apni awaz") || low.contains("create")
            val isReal = low.contains("meri awaz") || low.contains("khud bol")
            val targetType = when {
                low.contains("channel") -> "channel"
                low.contains("group") -> "group"
                else -> "auto"
            }
            if (who.isBlank()) {
                return null
            }
            val args = JSONObject()
                .put("who", who)
                .put("target_type", targetType)
                .put("business", low.contains("business"))
            when {
                isReal -> args.put("mode", "real").put("seconds", 10)
                isTts -> {
                    args.put("mode", "tts")
                    if (say.isNotBlank()) args.put("speak_text", say)
                    else return "WhatsApp voice mein kya bolna hai? Message bhi batayein."
                }
                say.isNotBlank() -> args.put("mode", "whatsapp").put("speak_text", say)
                else -> args.put("mode", "real").put("seconds", 10)
            }
            Unlocker.wake(ctx, 25_000L)
            if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
            return Tools.execute(ctx, "whatsapp_voice", args)
        }

        // 2B) Direct WhatsApp Status (photo / video / text)
        if (low.contains("status") && (low.contains("whatsapp") || low.contains("laga") || low.contains("post") || low.contains("update"))) {
            val statusTxt = Regex("(?i)(?:likh(?:o|na)?|text|status\\s*(?:laga(?:o|do)?|post|set)?\\s*(?:ke|ki|:))\\s*(.+)$")
                .find(normalized)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val kind = when {
                low.contains("video") -> "video"
                low.contains("photo") || low.contains("pic") || low.contains("picture") || low.contains("tasveer") -> "photo"
                statusTxt.isNotBlank() -> "text"
                else -> "photo"
            }
            val args = JSONObject().put("kind", kind).put("business", low.contains("business"))
            if (statusTxt.isNotBlank() && kind == "text") args.put("text", statusTxt)
            Unlocker.wake(ctx, 25_000L)
            if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
            return Tools.execute(ctx, "whatsapp_status", args)
        }

        // 3) Direct WhatsApp Text Message ("Sajid ko whatsapp par message karo salam")
        if (low.contains("whatsapp") && (low.contains("message") || low.contains("msg") || low.contains("likho") || low.contains("bhejo")) && !low.contains("open")) {
            val m1 = Regex("(?i)^(.+?)\\s+ko\\s+whatsapp\\s+(?:business\\s+)?(?:par|pe|pr|mein)?\\s*(?:message|msg|text)\\s*(?:karo|kar\\s*do|bhejo|bhej\\s*do)?\\s*(?:ke|ki|:)?\\s*(.+)$").find(normalized)
            if (m1 != null) {
                val who = m1.groupValues[1].trim()
                val msg = m1.groupValues[2].trim()
                if (who.isNotBlank() && msg.isNotBlank()) {
                    Unlocker.wake(ctx, 25_000L)
                    if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
                    return Tools.execute(ctx, "whatsapp_send", JSONObject().put("who", who).put("message", msg).put("business", low.contains("business")))
                }
            }
        }

        // 4) Direct WhatsApp Call
        if (low.contains("whatsapp") && low.contains("call")) {
            val mCall = Regex("(?i)(?:^(.+?)\\s+ko\\s+|whatsapp\\s+(?:video\\s+|voice\\s+)?call\\s+(?:to\\s+|karo\\s+)?)([a-z0-9\\s+]+)").find(normalized)
            val candidate = (mCall?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() } ?: mCall?.groupValues?.getOrNull(2).orEmpty())
                .replace(Regex("(?i)\\b(whatsapp|business|video|voice|call|karo|kar|do|ko|par|pe)\\b"), " ")
                .replace(Regex("\\s+"), " ").trim()
            if (candidate.isNotBlank()) {
                Unlocker.wake(ctx, 25_000L)
                if (Unlocker.isLocked(ctx)) Unlocker.unlock(ctx)
                return Tools.execute(ctx, "whatsapp_call", JSONObject().put("who", candidate).put("video", low.contains("video")).put("business", low.contains("business")))
            }
        }

        // 5) Quick Settings toggles / pages
        when {
            "wifi" in low && ("open" in low || "kholo" in low || "setting" in low || "on" in low || "off" in low) ->
                return Tools.execute(ctx, "open_settings", JSONObject().put("page", "wifi"))
            "bluetooth" in low && ("open" in low || "kholo" in low || "setting" in low || "on" in low || "off" in low) ->
                return Tools.execute(ctx, "open_settings", JSONObject().put("page", "bluetooth"))
            "display" in low && "setting" in low ->
                return Tools.execute(ctx, "open_settings", JSONObject().put("page", "display"))
        }

        // 6) Offline FAQ Pack match (instant 0ms lookup from downloaded speed pack)
        try {
            val pf = packFile(ctx)
            if (pf.exists()) {
                val faq = JSONObject(pf.readText()).optJSONArray("faq")
                if (faq != null) {
                    for (i in 0 until faq.length()) {
                        val item = faq.getJSONObject(i)
                        val keys = item.getJSONArray("keys")
                        for (k in 0 until keys.length()) {
                            val kw = keys.getString(k).lowercase()
                            if (low == kw || (kw.length >= 4 && low.contains(kw) && low.length <= 42)) {
                                val r = item.getString("reply")
                                return if (r == "__DATE__") {
                                    val df = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date())
                                    "Aaj $df hai (${SystemSecurityTools.hijriDateString()})."
                                } else r
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {}

        return null
    }

    internal fun parseWhatsAppVoiceCommand(text: String): Pair<String, String> {
        val low = text.lowercase()
        // Pattern 0: User already opened the chat/channel and provided a quoted message to speak directly!
        val quoted = Regex("[\"“”']([^\"“”']{2,})[\"“”']").find(text)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val saysAlreadyOpen = Regex("(?i)(open\\s*kr\\s*di|open\\s*kar\\s*di|already\\s*open|chat\\s*open|channel\\s*open|current\\s*chat|isi\\s*chat|is\\s*chat|bs\\s*(?:app\\s*ko\\s*)?voice\\s*button)").containsMatchIn(low)
        if (quoted.isNotBlank() && saysAlreadyOpen) {
            return "__CURRENT_CHAT__" to quoted
        }

        val cleaned = text.replace(Regex("(?i)\\bwhatsapp\\s+(?:business\\s+)?(?:open|kholo|khol)\\s*(?:karo|kro|kr\\s*do|kar\\s*do)?[,\\s]*(?:aur\\s+)?"), "whatsapp ").trim()
        // Pattern 1: "<who> ko whatsapp (par) voice (karo/kro) (ke/that) <msg>"
        val p1 = Regex("(?i)^(.+?)\\s+ko\\s+whatsapp\\s+(?:business\\s+)?(?:par|pe|pr|mein|me|se)?\\s*(?:tts\\s+|real\\s+)?(?:voice|voic|awaz)(?:\\s+message|\\s+note)?\\s*(?:karo|kro|kar\\s*do|kr\\s*do|krdo|bhejo|bhej\\s*do)?(?:\\s*(?:aur\\s+)?(?:us\\s*se|usse|inko|unhe|ke|ki|ka|that|bolna|bolo|poocho|pucho|kaho|:)\\s*(.+))?$").find(cleaned)
        if (p1 != null) {
            return p1.groupValues[1].trim() to cleanVoiceTail(p1.groupValues[2])
        }
        // Pattern 2: "whatsapp (par) <who> ko voice (karo/kro) (ke/aur us se poocho) <msg>"
        val p2 = Regex("(?i)^(?:tts\\s+)?whatsapp\\s+(?:business\\s+)?(?:par|pe|pr|mein|me|se)?\\s*(.+?)\\s+ko\\s+(?:voice|voic|awaz)(?:\\s+message|\\s+note)?\\s*(?:karo|kro|kar\\s*do|kr\\s*do|krdo|bhejo|bhej\\s*do)?(?:\\s*(?:aur\\s+)?(?:us\\s*se|usse|inko|unhe|ke|ki|ka|that|bolna|bolo|poocho|pucho|kaho|:)\\s*(.+))?$").find(cleaned)
        if (p2 != null) {
            return p2.groupValues[1].trim() to cleanVoiceTail(p2.groupValues[2])
        }
        // Pattern 3: "whatsapp (par) voice karo/kro <who> ko (heloo ki / ke <msg>)"
        val p3 = Regex("(?i)^whatsapp\\s+(?:business\\s+)?(?:par|pe|pr|mein|me)?\\s*(?:voice|voic|awaz)(?:\\s+message|\\s+note)?\\s+(?:karo|kro|kar\\s*do|kr\\s*do|krdo|bhejo|bhej\\s*do|krni|karni)\\s+(.+?)\\s+ko(?:\\s*(?:aur\\s+)?(?:us\\s*se|usse|ke|ki|ka|poocho|pucho|bolo|kaho|:)?\\s*(.+))?$").find(cleaned)
        if (p3 != null) {
            return p3.groupValues[1].trim() to cleanVoiceTail(p3.groupValues[2])
        }
        // Pattern 4: fallback "... <who> ko voice ... aur us se poocho <msg>" anywhere
        val p4 = Regex("(?i)\\b([a-z0-9_+ ]{2,28}?)\\s+ko\\s+(?:whatsapp\\s+)?(?:business\\s+)?(?:par|pe|pr)?\\s*(?:voice|voic|awaz)(?:\\s+message|\\s+note)?\\s*(?:karo|kro|kar\\s*do|kr\\s*do|krdo|bhejo|bhej\\s*do)(?:\\s*(?:aur\\s+)?(?:us\\s*se|usse|ke|ki|ka|poocho|pucho|bolo|kaho)\\s*(.+))?$").find(cleaned)
        if (p4 != null) {
            val w = p4.groupValues[1].replace(Regex("(?i)^.*\\bwhatsapp\\b\\s*"), "").trim()
            if (w.isNotBlank()) return w to cleanVoiceTail(p4.groupValues[2])
        }
        // Pattern 5: "whatsapp channel/group <who> (mein) voice (karo/kro) (ke) <msg>"
        val p5 = Regex("(?i)^whatsapp\\s+(?:business\\s+)?(?:channel|group)\\s+(.+?)\\s+(?:mein|me|par|pe|pr|ko)?\\s*(?:voice|voic|awaz)(?:\\s+message|\\s+note)?\\s*(?:karo|kro|kar\\s*do|kr\\s*do|krdo|bhejo|bhej\\s*do)?(?:\\s*(?:ke|ki|ka|that|bolna|bolo|poocho|pucho|kaho|:)\\s*(.+))?$").find(cleaned)
        if (p5 != null) {
            return p5.groupValues[1].trim() to cleanVoiceTail(p5.groupValues[2])
        }
        return "" to ""
    }

    private fun cleanVoiceTail(raw: String): String =
        raw.trim().replace(Regex("(?i)\\s+(?:ki|ka|ke)$"), "").trim()

    // ==================== Fast Low-Bandwidth Single-Turn Gemini REST Router ====================

    data class FastResult(
        val ok: Boolean,
        val heard: String,
        val reply: String,
        val toolRan: String = ""
    )

    fun fastToolDeclarations(): JSONArray = Tools.declarationsFast(blocking = false)

    /**
     * Ultra-fast single-turn Gemini Flash REST call (works from raw audio WAV bytes OR text).
     * Uses compact 1.2KB system prompt + core phone tools so replies arrive in <1s with tiny bandwidth.
     */
    fun askFast(ctx: Context, textPrompt: String = "", wavBytes: ByteArray? = null): FastResult {
        val trimmedText = textPrompt.trim()
        // 1. Instant local check first (0 KB internet, <30ms)
        if (trimmedText.isNotEmpty() && wavBytes == null) {
            if (VoiceIntelligence.isOfflineActionCommand(trimmedText)) {
                val off = VoiceIntelligence.offlineReply(ctx, trimmedText)
                return FastResult(true, trimmedText, off, "offline")
            }
            tryHandle(ctx, trimmedText)?.let {
                return FastResult(true, trimmedText, it, "offline")
            }
        }

        if (!Net.online(ctx) || !Keys.hasAnyAi(ctx)) {
            val fallback = if (trimmedText.isNotEmpty()) VoiceIntelligence.offlineReply(ctx, trimmedText)
            else "Internet off ya API key missing hai — app open, lock, music, time ya WhatsApp commands offline bol sakte hain."
            return FastResult(true, trimmedText, fallback, "offline")
        }

        val owner = Personas.userName(ctx)
        val persona = Personas.current(ctx)
        val sys = buildString {
            append(persona.prompt(owner)).append(" ")
            append("LANGUAGE & ANTI-HALLUCINATION RULE: $owner speaks ONLY Pakistani Urdu, Roman Urdu, Hinglish, Punjabi, or English. NEVER transcribe unclear audio as Spanish, French, or random names. NEVER invent encyclopedia facts for garbled/misheard words (for example, do NOT say 'X aik game hai' or 'X aik science-daan tha' when audio sounds like an app or WhatsApp command). If speech is unclear, say 'Awaz saaf nahi aayi Sir, dubara bol dein.' ")
            append("If the user asks for ANY phone action (WhatsApp voice to contact/group/channel, WhatsApp status photo/video/text, WhatsApp message, call, open app, YouTube, browser, lock/unlock, alarm, timer, weather, memory, music), call the matching tool IMMEDIATELY. ")
            append("For WhatsApp Channels/Groups/Status: call whatsapp_voice(who, target_type='channel'|'group'|'auto', mode='whatsapp'|'tts'|'real', speak_text=...) or whatsapp_status(kind='photo'|'video'|'text', text=...). NEVER ask Sir where a button is — use read_screen/click_text automatically if needed! ")
            append("For contacts: prioritize NOVA contacts below: ")
            val list = NovaContacts.all(ctx).take(12).joinToString("; ") { "${it.name}${if (it.relation.isNotBlank()) "(${it.relation})" else ""}:${it.number}" }
            if (list.isNotBlank()) append(list).append(". ")
            append("Always address $owner as 'Sir' in a loyal best-friend tone (no markdown). ")
            if (wavBytes != null) {
                append("Put '[HEARD: exact transcript of what user said]' at the very start.")
            }
        }

        val hasBinaryWav = wavBytes != null && wavBytes.size > 200
        val useOpenAiOnlyOrPreferred = AiCloud.shouldUseOpenAiFirst(ctx, hasBinaryMedia = hasBinaryWav)
        if (useOpenAiOnlyOrPreferred || (!Keys.hasGeminiKey(ctx) && Keys.hasOpenAiKey(ctx))) {
            if (trimmedText.isNotEmpty()) {
                val msgs = JSONArray().put(
                    JSONObject().put("role", "user").put("content", I18n.normalizeUrduDialect(trimmedText))
                )
                val oaiRes = OpenAiRest.runToolLoop(
                    ctx = ctx,
                    systemPrompt = sys,
                    historyMessages = msgs,
                    geminiDeclarations = fastToolDeclarations(),
                    maxSteps = 4,
                    maxTokens = 450
                ) { fnName, fnArgs ->
                    Tools.execute(ctx, fnName, fnArgs)
                }
                if (oaiRes.ok) {
                    return FastResult(true, trimmedText, oaiRes.text.ifBlank { "Done Sir." }, oaiRes.lastTool)
                }
                if (!Keys.hasGeminiKey(ctx)) {
                    val fb = VoiceIntelligence.offlineReply(ctx, trimmedText)
                    return FastResult(false, trimmedText, fb.ifBlank { oaiRes.error })
                }
            } else if (!Keys.hasGeminiKey(ctx)) {
                return FastResult(false, "", "OpenAI text mode active hai Sir — mic speech sun kar retry karein ya type karein.")
            }
        }

        val userParts = JSONArray()
        if (hasBinaryWav && wavBytes != null) {
            userParts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "audio/wav")
                        .put("data", Base64.encodeToString(wavBytes, Base64.NO_WRAP))
                )
            )
            userParts.put(
                JSONObject().put(
                    "text",
                    if (trimmedText.isNotEmpty()) "Spoken Urdu/Hinglish/English request (hint: $trimmedText). Listen completely, transcribe accurately, and execute tool or answer."
                    else "Listen carefully to this complete Urdu/Hinglish/English voice command, execute the matching tool immediately, or answer concisely."
                )
            )
        } else {
            userParts.put(JSONObject().put("text", I18n.normalizeUrduDialect(trimmedText)))
        }

        val contents = JSONArray().put(JSONObject().put("role", "user").put("parts", userParts))
        val toolsArr = JSONArray().put(JSONObject().put("functionDeclarations", fastToolDeclarations()))
        var lastTool = ""
        var heardStr = trimmedText

        // Max 2 fast turns (initial intent/tool call + confirmation)
        for (step in 0..1) {
            val genCfg = JSONObject()
                .put("maxOutputTokens", 450)
                .put("temperature", 0.25)
                .put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                .put("contents", contents)
                .put("tools", toolsArr)
                .put("generationConfig", genCfg)

            val res = GeminiRest.post(ctx, body)
            if (!res.ok) {
                if (trimmedText.isNotEmpty() && Keys.hasOpenAiKey(ctx)) {
                    val oaiFallback = OpenAiRest.runToolLoop(
                        ctx = ctx,
                        systemPrompt = sys,
                        historyMessages = JSONArray().put(JSONObject().put("role", "user").put("content", I18n.normalizeUrduDialect(trimmedText))),
                        geminiDeclarations = fastToolDeclarations(),
                        maxSteps = 4,
                        maxTokens = 450
                    ) { fnName, fnArgs -> Tools.execute(ctx, fnName, fnArgs) }
                    if (oaiFallback.ok) {
                        return FastResult(true, heardStr, oaiFallback.text.ifBlank { "Done Sir." }, oaiFallback.lastTool)
                    }
                }
                val fb = if (trimmedText.isNotEmpty()) VoiceIntelligence.offlineReply(ctx, trimmedText) else res.text
                return FastResult(false, heardStr, fb)
            }

            val root = try { JSONObject(res.text) } catch (_: Throwable) { return FastResult(false, heardStr, res.text.take(400)) }
            val content = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")
            val parts = content?.optJSONArray("parts") ?: JSONArray()

            val modelText = StringBuilder()
            val fnCalls = ArrayList<JSONObject>()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                p.optString("text", "").takeIf { it.isNotEmpty() }?.let { modelText.append(it) }
                p.optJSONObject("functionCall")?.let { fnCalls.add(it) }
            }

            if (fnCalls.isEmpty()) {
                var cleanReply = modelText.toString().trim()
                val hm = Regex("^\\[HEARD:\\s*(.*?)\\]\\s*", RegexOption.IGNORE_CASE).find(cleanReply)
                if (hm != null) {
                    val h = hm.groupValues[1].trim()
                    if (h.isNotEmpty()) heardStr = h
                    cleanReply = cleanReply.removeRange(hm.range).trim()
                }
                if (cleanReply.isEmpty()) cleanReply = "Done Sir."
                return FastResult(true, heardStr, cleanReply, lastTool)
            }

            // Append model turn + execute tool calls
            contents.put(content)
            val respParts = JSONArray()
            for (fc in fnCalls) {
                val fnName = fc.optString("name")
                val fnArgs = fc.optJSONObject("args") ?: JSONObject()
                lastTool = fnName
                val guardErr = LiveClient.guardToolCall(fnName, heardStr)
                val toolOut = guardErr ?: try {
                    Tools.execute(ctx, fnName, fnArgs)
                } catch (e: Exception) {
                    "error: ${e.message}"
                }
                respParts.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", fnName).put("response", JSONObject().put("result", toolOut))
                    )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", respParts))
        }
        return FastResult(true, heardStr, "Ho gaya Sir.", lastTool)
    }
}
