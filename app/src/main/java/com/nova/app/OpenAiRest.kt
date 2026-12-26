package com.nova.app

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full OpenAI Chat Completions + Tool-Calling REST Engine.
 * - Supports `gpt-4o-mini` (default), `gpt-4o`, `gpt-4.1-mini`, `gpt-4.1`, and `o4-mini`.
 * - Handles reasoning models (`o1*`, `o3*`, `o4*`) cleanly by using `max_completion_tokens` and omitting `temperature`.
 * - Standard models (`gpt-4o*`, `gpt-4.1*`) use `max_tokens` and optional `temperature`.
 * - Preserves `tool_calls` and responds with `role: "tool"` + `tool_call_id` in multi-turn tool loops.
 * - Provides a Gemini-compatible wrapper so all existing modules work seamlessly with OpenAI-only or Gemini+OpenAI keys.
 */
object OpenAiRest {
    const val DEFAULT_BASE_URL = "https://api.openai.com/v1/chat/completions"
    const val MODELS_URL = "https://api.openai.com/v1/models"
    const val DEFAULT_MODEL = "gpt-4o-mini"

    val AVAILABLE_MODELS = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini", "gpt-4.1", "o4-mini")

    @Volatile internal var endpointUrl: String = DEFAULT_BASE_URL

    private val http = Net.client(readTimeoutSec = 90)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)

    fun primaryKey(ctx: Context): String =
        Crypto.dec(prefs(ctx).getString("openai_key", "") ?: "").trim()

    fun secondKey(ctx: Context): String =
        Crypto.dec(prefs(ctx).getString("openai_key2", "") ?: "").trim()

    fun hasKey(ctx: Context): Boolean {
        if (primaryKey(ctx).isNotBlank() || secondKey(ctx).isNotBlank()) return true
        return (1..NovaAgents.ALL.size).any { id -> Keys.isOpenAiKey(Keys.customAgentKey(ctx, id)) }
    }

    fun saveKey(ctx: Context, key: String) {
        val clean = key.trim()
        prefs(ctx).edit().putString("openai_key", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
    }

    fun saveSecondKey(ctx: Context, key: String) {
        val clean = key.trim()
        prefs(ctx).edit().putString("openai_key2", if (clean.isEmpty()) "" else Crypto.enc(clean)).apply()
    }

    fun keyPool(ctx: Context, overrideKey: String = ""): List<String> {
        val aid = Keys.currentAgentId()
        val agentCustom = if (aid != null) Keys.customAgentKey(ctx, aid).takeIf { Keys.isOpenAiKey(it) } ?: "" else ""
        val agentFallbacks = (1..NovaAgents.ALL.size).mapNotNull { id ->
            Keys.customAgentKey(ctx, id).takeIf { Keys.isOpenAiKey(it) }
        }
        return buildList {
            if (overrideKey.trim().isNotEmpty() && Keys.isOpenAiKey(overrideKey)) add(overrideKey.trim())
            if (agentCustom.isNotEmpty()) add(agentCustom)
            primaryKey(ctx).takeIf { it.isNotEmpty() }?.let { add(it) }
            secondKey(ctx).takeIf { it.isNotEmpty() }?.let { add(it) }
            addAll(agentFallbacks)
        }.distinct()
    }

    fun model(ctx: Context): String =
        (prefs(ctx).getString("openai_model", DEFAULT_MODEL) ?: DEFAULT_MODEL).trim().ifEmpty { DEFAULT_MODEL }

    fun setModel(ctx: Context, modelName: String) {
        prefs(ctx).edit().putString("openai_model", modelName.trim().ifEmpty { DEFAULT_MODEL }).apply()
    }

    fun isReasoningModel(model: String): Boolean {
        val m = model.trim().lowercase()
        return m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4")
    }

    /** Builds standard OpenAI Chat Completions JSON payload respecting reasoning vs chat model parameter rules. */
    fun buildChatPayload(
        model: String,
        messages: JSONArray,
        tools: JSONArray? = null,
        maxTokens: Int = 1024,
        temperature: Double? = 0.35
    ): JSONObject {
        val hasTools = tools != null && tools.length() > 0
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", false)

        if (isReasoningModel(model)) {
            payload.put("max_completion_tokens", maxTokens.coerceAtLeast(16))
        } else {
            payload.put("max_tokens", maxTokens.coerceAtLeast(1))
            if (temperature != null) {
                payload.put("temperature", temperature.coerceIn(0.0, 2.0))
            }
        }

        if (hasTools && tools != null) {
            payload.put("tools", tools)
            payload.put("tool_choice", "auto")
        }
        return payload
    }

    /** Converts Gemini `functionDeclarations` array into OpenAI `tools` array with lowercase JSON Schema types. */
    fun geminiToolsToOpenAi(geminiDeclarations: JSONArray?): JSONArray {
        val out = JSONArray()
        if (geminiDeclarations == null) return out
        for (i in 0 until geminiDeclarations.length()) {
            val decl = geminiDeclarations.optJSONObject(i) ?: continue
            val name = decl.optString("name").trim()
            if (name.isEmpty()) continue
            val desc = decl.optString("description")
            val rawParams = decl.optJSONObject("parameters")
            val params = if (rawParams != null) {
                normalizeSchema(rawParams)
            } else {
                JSONObject().put("type", "object").put("properties", JSONObject())
            }
            val fn = JSONObject()
                .put("name", name)
                .put("description", desc)
                .put("parameters", params)
            out.put(JSONObject().put("type", "function").put("function", fn))
        }
        return out
    }

    private fun normalizeSchema(node: JSONObject): JSONObject {
        val copy = JSONObject()
        val keys = node.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = node.opt(k)
            when {
                k == "type" && v is String -> copy.put(k, v.lowercase())
                v is JSONObject -> copy.put(k, normalizeSchema(v))
                v is JSONArray -> copy.put(k, normalizeSchemaArray(v))
                else -> copy.put(k, v)
            }
        }
        if (!copy.has("type") && copy.has("properties")) {
            copy.put("type", "object")
        }
        return copy
    }

    private fun normalizeSchemaArray(arr: JSONArray): JSONArray {
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            when (val v = arr.opt(i)) {
                is JSONObject -> out.put(normalizeSchema(v))
                is JSONArray -> out.put(normalizeSchemaArray(v))
                else -> out.put(v)
            }
        }
        return out
    }

    data class ChatResult(
        val ok: Boolean,
        val content: String = "",
        val toolCalls: JSONArray? = null,
        val rawJson: String = "",
        val error: String = ""
    )

    data class LoopResult(
        val ok: Boolean,
        val text: String = "",
        val lastTool: String = "",
        val error: String = ""
    )

    fun postChat(
        ctx: Context,
        messages: JSONArray,
        tools: JSONArray? = null,
        overrideKey: String = "",
        modelOverride: String? = null,
        maxTokens: Int = 1024,
        temperature: Double? = 0.35
    ): ChatResult {
        val keys = keyPool(ctx, overrideKey)
        if (keys.isEmpty()) return ChatResult(false, error = "OpenAI API key missing")

        val chosenModel = modelOverride?.trim()?.takeIf { it.isNotEmpty() } ?: model(ctx)
        val modelFallbacks = listOf(chosenModel, "gpt-4o-mini", "gpt-4o").distinct()
        var lastErr = ""

        for (key in keys) {
            for (m in modelFallbacks) {
                val payload = buildChatPayload(
                    model = m,
                    messages = messages,
                    tools = tools,
                    maxTokens = maxTokens,
                    temperature = temperature
                )
                val req = Request.Builder()
                    .url(endpointUrl)
                    .addHeader("Authorization", "Bearer $key")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                var tryNextKey = false
                var tryNextModel = false
                try {
                    http.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (resp.isSuccessful) {
                            val root = JSONObject(body)
                            val msg = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
                                ?: return ChatResult(false, rawJson = body, error = "OpenAI returned empty choices")
                            val content = if (msg.isNull("content")) "" else msg.optString("content", "")
                            val tcs = msg.optJSONArray("tool_calls")?.takeIf { it.length() > 0 }
                            return ChatResult(
                                ok = true,
                                content = content,
                                toolCalls = tcs,
                                rawJson = body
                            )
                        }
                        val errMsg = try {
                            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty().ifBlank { body.take(240) }
                        } catch (_: Throwable) {
                            body.take(240)
                        }
                        lastErr = "HTTP ${resp.code}: $errMsg"
                        when {
                            resp.code == 401 || resp.code == 403 || resp.code == 429 -> tryNextKey = true
                            resp.code == 404 || errMsg.contains("model", true) -> tryNextModel = true
                            else -> return ChatResult(false, rawJson = body, error = lastErr)
                        }
                    }
                } catch (e: Throwable) {
                    lastErr = e.message ?: "network error"
                }
                if (tryNextKey) break
                if (tryNextModel) continue
            }
        }
        return ChatResult(false, error = lastErr.ifBlank { "OpenAI request failed" })
    }

    /** Multi-turn tool-calling loop executing Gemini-declared tools through OpenAI Chat Completions. */
    fun runToolLoop(
        ctx: Context,
        systemPrompt: String,
        historyMessages: JSONArray,
        geminiDeclarations: JSONArray?,
        maxSteps: Int = 6,
        maxTokens: Int = 800,
        overrideKey: String = "",
        onToolCall: (name: String, args: JSONObject) -> String
    ): LoopResult {
        val messages = JSONArray()
        if (systemPrompt.isNotBlank()) {
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        }
        for (i in 0 until historyMessages.length()) {
            val m = historyMessages.optJSONObject(i) ?: continue
            messages.put(JSONObject(m.toString()))
        }
        val oaiTools = geminiToolsToOpenAi(geminiDeclarations).takeIf { it.length() > 0 }
        var lastTool = ""

        for (step in 0 until maxSteps.coerceAtLeast(1)) {
            val res = postChat(
                ctx = ctx,
                messages = messages,
                tools = oaiTools,
                overrideKey = overrideKey,
                maxTokens = maxTokens
            )
            if (!res.ok) return LoopResult(false, lastTool = lastTool, error = res.error)

            val tcs = res.toolCalls
            if (tcs == null || tcs.length() == 0) {
                return LoopResult(true, text = res.content.trim(), lastTool = lastTool)
            }

            val assistantMsg = JSONObject().put("role", "assistant")
            assistantMsg.put("content", if (res.content.isNotEmpty()) res.content else JSONObject.NULL)
            assistantMsg.put("tool_calls", tcs)
            messages.put(assistantMsg)

            for (i in 0 until tcs.length()) {
                val tc = tcs.optJSONObject(i) ?: continue
                val id = tc.optString("id", "call_${step}_$i")
                val fn = tc.optJSONObject("function") ?: continue
                val name = fn.optString("name").trim()
                val argStr = fn.optString("arguments", "{}")
                val args = try { JSONObject(argStr) } catch (_: Throwable) { JSONObject() }
                lastTool = name
                val toolOut = try {
                    onToolCall(name, args)
                } catch (e: IllegalStateException) {
                    throw e
                } catch (e: Throwable) {
                    "FAIL: ${e.message ?: "tool error"}"
                }
                messages.put(
                    JSONObject()
                        .put("role", "tool")
                        .put("tool_call_id", id)
                        .put("content", toolOut)
                )
            }
        }
        return LoopResult(false, lastTool = lastTool, error = "OpenAI tool loop max steps reached")
    }

    /** Simple single-shot helper for code generation or quick prompts. */
    fun ask(ctx: Context, userPrompt: String, systemPrompt: String = ""): String? {
        if (!hasKey(ctx)) return null
        val msgs = JSONArray()
        if (systemPrompt.isNotBlank()) msgs.put(JSONObject().put("role", "system").put("content", systemPrompt))
        msgs.put(JSONObject().put("role", "user").put("content", userPrompt))
        val res = postChat(ctx, msgs, maxTokens = 2048)
        return if (res.ok && res.content.isNotBlank()) res.content else null
    }

    /**
     * Translates a Gemini-format generateContent JSON body into OpenAI Chat Completions and wraps the
     * response back into a Gemini-format `candidates[0].content.parts` envelope.
     */
    fun postGeminiCompatible(ctx: Context, geminiBody: JSONObject, overrideKey: String = ""): GeminiRest.Result {
        val msgs = JSONArray()
        val sysParts = geminiBody.optJSONObject("systemInstruction")?.optJSONArray("parts")
        if (sysParts != null) {
            val sysText = buildString {
                for (i in 0 until sysParts.length()) append(sysParts.optJSONObject(i)?.optString("text", "") ?: "")
            }.trim()
            if (sysText.isNotEmpty()) msgs.put(JSONObject().put("role", "system").put("content", sysText))
        }
        val contents = geminiBody.optJSONArray("contents") ?: JSONArray()
        for (i in 0 until contents.length()) {
            val c = contents.optJSONObject(i) ?: continue
            val role = if (c.optString("role") == "model") "assistant" else "user"
            val parts = c.optJSONArray("parts") ?: continue
            val text = buildString {
                for (j in 0 until parts.length()) {
                    val t = parts.optJSONObject(j)?.optString("text", "") ?: ""
                    if (t.isNotEmpty()) append(t)
                }
            }.trim()
            if (text.isNotEmpty()) msgs.put(JSONObject().put("role", role).put("content", text))
        }
        if (msgs.length() == 0) return GeminiRest.Result(false, "Empty prompt for OpenAI")

        val decls = geminiBody.optJSONArray("tools")?.optJSONObject(0)?.optJSONArray("functionDeclarations")
        val oaiTools = geminiToolsToOpenAi(decls).takeIf { it.length() > 0 }
        val maxTok = geminiBody.optJSONObject("generationConfig")?.optInt("maxOutputTokens", 1024) ?: 1024
        val res = postChat(ctx, msgs, tools = oaiTools, overrideKey = overrideKey, maxTokens = maxTok)
        if (!res.ok) return GeminiRest.Result(false, res.error)

        val outParts = JSONArray()
        if (res.content.isNotEmpty()) outParts.put(JSONObject().put("text", res.content))
        res.toolCalls?.let { tcs ->
            for (i in 0 until tcs.length()) {
                val tc = tcs.optJSONObject(i) ?: continue
                val fn = tc.optJSONObject("function") ?: continue
                val argsObj = try { JSONObject(fn.optString("arguments", "{}")) } catch (_: Throwable) { JSONObject() }
                outParts.put(
                    JSONObject().put(
                        "functionCall",
                        JSONObject().put("name", fn.optString("name")).put("args", argsObj)
                    )
                )
            }
        }
        val wrapped = JSONObject().put(
            "candidates",
            JSONArray().put(
                JSONObject().put(
                    "content",
                    JSONObject().put("role", "model").put("parts", outParts)
                )
            )
        )
        return GeminiRest.Result(true, wrapped.toString())
    }
}
