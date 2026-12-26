package com.nova.app

import android.content.Context

/**
 * Unified Dual-AI Key Manager (Gemini + OpenAI) & Per-Agent API Keys (Agents 1..17).
 * - Either Gemini ONLY, OpenAI ONLY, or BOTH keys work seamlessly across the entire app.
 * - `Keys.active(ctx)` strictly returns Gemini keys (so Google-only endpoints like LiveClient
 *   and GeminiVoiceSynth never receive an `sk-...` OpenAI key).
 * - `Keys.hasAnyAi(ctx)` returns true whenever either Gemini OR OpenAI key is configured.
 * - OpenAI `sk-...` keys pasted into Gemini boxes are auto-routed to OpenAiRest.
 */
object Keys {
    @Volatile private var idx = 0
    private val activeAgentTL = ThreadLocal<Int?>()

    private fun p(ctx: Context) = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)

    fun isOpenAiKey(key: String): Boolean {
        val k = key.trim()
        return k.startsWith("sk-") && !k.startsWith("sk-ant-")
    }

    fun isGeminiKey(key: String): Boolean {
        val k = key.trim()
        return k.isNotEmpty() && !isOpenAiKey(k)
    }

    fun currentAgentId(): Int? = activeAgentTL.get()

    fun setCurrentAgentId(id: Int?) {
        if (id == null) activeAgentTL.remove() else activeAgentTL.set(id)
    }

    inline fun <T> withAgent(agentId: Int, block: () -> T): T {
        val prev = currentAgentId()
        setCurrentAgentId(agentId)
        return try {
            block()
        } finally {
            setCurrentAgentId(prev)
        }
    }

    /** AI provider priority when both Gemini and OpenAI keys exist: "auto", "openai", or "gemini". */
    fun aiProviderPref(ctx: Context): String {
        val raw = (p(ctx).getString("ai_provider_pref", "auto") ?: "auto").lowercase().ifBlank { "auto" }
        return if (raw == "openai" || raw == "gemini" || raw == "auto") raw else "auto"
    }

    fun setAiProviderPref(ctx: Context, pref: String) {
        val norm = when (pref.lowercase().trim()) {
            "openai", "gemini", "auto" -> pref.lowercase().trim()
            else -> "auto"
        }
        p(ctx).edit().putString("ai_provider_pref", norm).apply()
    }

    /** Shared NOVA Gemini pool keys ("k" primary + "k2" 2nd fallback). Strictly filters out OpenAI sk- keys. */
    fun allShared(ctx: Context): List<String> {
        val a = Crypto.dec(p(ctx).getString("k", "") ?: "").trim()
        val b = Crypto.dec(p(ctx).getString("k2", "") ?: "").trim()
        return listOf(a, b).filter { isGeminiKey(it) }.distinct()
    }

    /** All usable Gemini keys (shared first, falling back to any Gemini per-agent key). */
    fun all(ctx: Context): List<String> {
        val shared = allShared(ctx)
        if (shared.isNotEmpty()) return shared
        return (1..NovaAgents.ALL.size).mapNotNull { id ->
            customAgentKey(ctx, id).takeIf { isGeminiKey(it) }
        }.distinct()
    }

    fun hasGeminiKey(ctx: Context): Boolean = all(ctx).isNotEmpty()

    fun hasOpenAiKey(ctx: Context): Boolean {
        if (OpenAiRest.hasKey(ctx)) return true
        return (1..NovaAgents.ALL.size).any { id -> isOpenAiKey(customAgentKey(ctx, id)) }
    }

    fun hasAnyAi(ctx: Context): Boolean = hasGeminiKey(ctx) || hasOpenAiKey(ctx)

    fun hasSecond(ctx: Context): Boolean {
        val k2 = Crypto.dec(p(ctx).getString("k2", "") ?: "").trim()
        return isGeminiKey(k2) || OpenAiRest.secondKey(ctx).isNotBlank()
    }

    fun savePrimary(ctx: Context, key: String) {
        val clean = key.trim()
        if (clean.isNotEmpty() && isOpenAiKey(clean)) {
            OpenAiRest.saveKey(ctx, clean)
            return
        }
        p(ctx).edit().putString("k", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
    }

    fun saveSecond(ctx: Context, key: String) {
        val clean = key.trim()
        if (clean.isNotEmpty() && isOpenAiKey(clean)) {
            OpenAiRest.saveSecondKey(ctx, clean)
            return
        }
        p(ctx).edit().putString("k2", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
    }

    /** Active shared Gemini key (ignoring ThreadLocal agent override). */
    fun activeShared(ctx: Context): String {
        val l = all(ctx)
        return if (l.isEmpty()) "" else l[idx.coerceIn(0, l.size - 1)]
    }

    /** Active Gemini key for current thread (strictly Gemini keys only). */
    fun active(ctx: Context): String {
        val aid = activeAgentTL.get()
        if (aid != null) return forAgent(ctx, aid)
        return activeShared(ctx)
    }

    /** Ordered Gemini key pool for current thread. */
    fun activePool(ctx: Context): List<String> {
        val aid = activeAgentTL.get()
        return if (aid != null) allForAgent(ctx, aid) else all(ctx)
    }

    /** Ordered Gemini keys for a specific agent: custom Gemini key first, then shared Gemini keys. */
    fun allForAgent(ctx: Context, agentId: Int): List<String> {
        val custom = customAgentKey(ctx, agentId).takeIf { isGeminiKey(it) } ?: ""
        val shared = allShared(ctx)
        val combined = buildList {
            if (custom.isNotBlank()) add(custom)
            addAll(shared)
        }.distinct()
        return if (combined.isNotEmpty()) combined else all(ctx)
    }

    /** Rotate to next available Gemini key on 429/403 quota errors. */
    @Synchronized fun rotate(ctx: Context): String? {
        val aid = activeAgentTL.get()
        if (aid != null) {
            val pool = allForAgent(ctx, aid)
            if (pool.size < 2) return null
            idx = (idx + 1) % pool.size
            WallBus.pushFeed("KEY", "AG#$aid fallback key badli (limit/quota)")
            return pool[idx]
        }
        val l = all(ctx)
        if (l.size < 2) return null
        idx = (idx + 1) % l.size
        WallBus.pushFeed("KEY", "API key badli (limit/quota)")
        return l[idx]
    }

    /** Raw custom key set specifically for this agent (may be Gemini OR OpenAI sk-...). */
    fun customAgentKey(ctx: Context, agentId: Int): String =
        Crypto.dec(p(ctx).getString("agent_key_$agentId", "") ?: "").trim()

    /** Effective Gemini key for agent: custom Gemini key if set, else shared Gemini key ("" if none). */
    fun forAgent(ctx: Context, agentId: Int): String {
        val custom = customAgentKey(ctx, agentId)
        return if (isGeminiKey(custom)) custom else activeShared(ctx)
    }

    /** Effective OpenAI key for agent: custom OpenAI key if set, else shared OpenAI key. */
    fun openAiAgentKey(ctx: Context, agentId: Int): String {
        val custom = customAgentKey(ctx, agentId)
        return if (isOpenAiKey(custom)) custom else OpenAiRest.primaryKey(ctx)
    }

    /** Ordered OpenAI keys for agent (custom OpenAI key first, then shared OpenAI keys). */
    fun allAgentOpenAiKeys(ctx: Context, agentId: Int): List<String> {
        val custom = customAgentKey(ctx, agentId).takeIf { isOpenAiKey(it) } ?: ""
        return buildList {
            if (custom.isNotBlank()) add(custom)
            addAll(OpenAiRest.keyPool(ctx))
        }.distinct()
    }

    /**
     * Effective AI key for an agent (Gemini OR OpenAI):
     * - If the agent has its own custom key (Gemini or OpenAI), return it first.
     * - Otherwise follow aiProviderPref (OpenAI / Gemini / Auto), falling back to whichever key exists.
     */
    fun anyForAgent(ctx: Context, agentId: Int): String {
        val custom = customAgentKey(ctx, agentId)
        if (custom.isNotBlank()) return custom
        val gem = activeShared(ctx).ifBlank { active(ctx) }
        val oai = OpenAiRest.primaryKey(ctx)
        return when (aiProviderPref(ctx)) {
            "openai" -> oai.ifBlank { gem }
            "gemini" -> gem.ifBlank { oai }
            else -> gem.ifBlank { oai }
        }
    }

    fun hasCustomAgentKey(ctx: Context, agentId: Int): Boolean =
        customAgentKey(ctx, agentId).isNotBlank()

    fun saveForAgent(ctx: Context, agentId: Int, key: String) {
        val clean = key.trim()
        p(ctx).edit().putString("agent_key_$agentId", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
        if (isOpenAiKey(clean) && !OpenAiRest.hasKey(ctx)) {
            OpenAiRest.saveKey(ctx, clean)
        } else if (isGeminiKey(clean) && allShared(ctx).isEmpty()) {
            savePrimary(ctx, clean)
        }
    }

    fun saveAllAgentKeys(ctx: Context, keysById: Map<Int, String>) {
        val ed = p(ctx).edit()
        var firstGemini = ""
        var firstOpenAi = ""
        for (sp in NovaAgents.ALL) {
            val clean = keysById[sp.id]?.trim().orEmpty()
            if (isGeminiKey(clean) && firstGemini.isEmpty()) firstGemini = clean
            if (isOpenAiKey(clean) && firstOpenAi.isEmpty()) firstOpenAi = clean
            ed.putString("agent_key_${sp.id}", if (clean.isEmpty()) "" else Crypto.enc(clean))
        }
        ed.apply()
        if (firstGemini.isNotEmpty() && allShared(ctx).isEmpty()) {
            savePrimary(ctx, firstGemini)
        }
        if (firstOpenAi.isNotEmpty() && !OpenAiRest.hasKey(ctx)) {
            OpenAiRest.saveKey(ctx, firstOpenAi)
        }
    }

    fun clearAllCustomAgentKeys(ctx: Context) {
        val ed = p(ctx).edit()
        for (sp in NovaAgents.ALL) {
            ed.remove("agent_key_${sp.id}")
        }
        ed.apply()
    }

    /** Parses bulk pasted text (1 key per line, comma or whitespace separated) and assigns sequentially to Agents 1..17. */
    fun parseBulkKeys(rawText: String): List<String> =
        rawText.split('\n', '\r', ',', ';', ' ', '\t')
            .map { it.trim().trim('"', '\'') }
            .filter { it.length >= 12 }
            .take(NovaAgents.ALL.size)

    fun customAgentCount(ctx: Context): Int =
        NovaAgents.ALL.count { hasCustomAgentKey(ctx, it.id) }

    fun masked(key: String): String {
        val k = key.trim()
        if (k.isEmpty()) return "Missing"
        if (k.length <= 10) return "****${k.takeLast(3)}"
        return "${k.take(4)}...${k.takeLast(4)}"
    }

    fun githubToken(ctx: Context): String =
        Crypto.dec(p(ctx).getString("gh_token", "") ?: "").trim()

    fun saveGithubToken(ctx: Context, token: String) {
        p(ctx).edit().putString("gh_token", if (token.isBlank()) "" else Crypto.enc(token.trim())).apply()
    }
}
