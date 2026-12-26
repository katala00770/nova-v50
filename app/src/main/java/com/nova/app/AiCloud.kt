package com.nova.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Unified AI Router bridging Gemini REST and OpenAI REST.
 * - If ONLY Gemini key exists -> uses Gemini.
 * - If ONLY OpenAI key exists -> uses OpenAI automatically (for all text & tool tasks).
 * - If BOTH keys exist -> obeys Keys.aiProviderPref(ctx) ("auto" / "openai" / "gemini") and falls
 *   back to the second provider automatically if the first fails!
 * - Binary inlineData (WAV audio / JPEG screenshots) routes through Gemini because text-only
 *   chat wrapper does not forward raw Gemini inlineData blobs.
 */
object AiCloud {
    fun hasInlineBinary(body: JSONObject): Boolean {
        val contents = body.optJSONArray("contents") ?: return false
        for (i in 0 until contents.length()) {
            val parts = contents.optJSONObject(i)?.optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                if (parts.optJSONObject(j)?.has("inlineData") == true) return true
            }
        }
        return false
    }

    fun shouldUseOpenAiFirst(
        ctx: Context,
        overrideKey: String = "",
        hasBinaryMedia: Boolean = false
    ): Boolean {
        if (hasBinaryMedia) return false
        val ov = overrideKey.trim()
        if (ov.isNotEmpty()) return Keys.isOpenAiKey(ov)
        val hasGem = Keys.hasGeminiKey(ctx)
        val hasOai = Keys.hasOpenAiKey(ctx)
        if (!hasOai) return false
        if (!hasGem) return true
        return Keys.aiProviderPref(ctx) == "openai"
    }

    fun postGeminiCompatible(ctx: Context, body: JSONObject, overrideKey: String = ""): GeminiRest.Result {
        val hasBinary = hasInlineBinary(body)
        if (hasBinary && !Keys.hasGeminiKey(ctx) && !Keys.isGeminiKey(overrideKey)) {
            return GeminiRest.Result(false, "Image ya WAV audio file analyze karne ke liye Gemini key bhi add karein (baaki sab OpenAI se chal raha hai Sir).")
        }
        val oaiFirst = shouldUseOpenAiFirst(ctx, overrideKey, hasBinaryMedia = hasBinary)
        return if (oaiFirst) {
            val r = OpenAiRest.postGeminiCompatible(ctx, body, overrideKey = if (Keys.isOpenAiKey(overrideKey)) overrideKey else "")
            if (r.ok || hasBinary || !Keys.hasGeminiKey(ctx)) r
            else GeminiRest.post(ctx, body)
        } else {
            val gemOverride = if (Keys.isGeminiKey(overrideKey)) overrideKey else ""
            val r = GeminiRest.post(ctx, body, overrideKey = gemOverride)
            if (r.ok || hasBinary || !Keys.hasOpenAiKey(ctx)) r
            else OpenAiRest.postGeminiCompatible(ctx, body)
        }
    }

    fun extractText(res: GeminiRest.Result): String {
        if (!res.ok) return res.text
        return try {
            val parts = JSONObject(res.text).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            buildString {
                if (parts != null) for (i in 0 until parts.length()) append(parts.optJSONObject(i)?.optString("text", "") ?: "")
            }.trim().ifBlank { res.text }
        } catch (_: Throwable) {
            res.text
        }
    }

    fun askText(ctx: Context, system: String, userPrompt: String, overrideKey: String = ""): GeminiRest.Result {
        val body = JSONObject().put(
            "contents",
            JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userPrompt))))
        )
        if (system.isNotBlank()) {
            body.put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        }
        return postGeminiCompatible(ctx, body, overrideKey = overrideKey)
    }
}
