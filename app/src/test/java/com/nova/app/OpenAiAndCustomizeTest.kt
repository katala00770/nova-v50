package com.nova.app

import android.content.Context
import android.widget.EditText
import android.widget.TextView
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OpenAiAndCustomizeTest {
    private lateinit var ctx: Context
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().clear().commit()
        server = MockWebServer()
        server.start()
        OpenAiRest.endpointUrl = server.url("/v1/chat/completions").toString()
    }

    @After
    fun tearDown() {
        OpenAiRest.endpointUrl = OpenAiRest.DEFAULT_BASE_URL
        server.shutdown()
    }

    @Test
    fun keysSupportGeminiOnlyOpenAiOnlyAndBoth() {
        // Initially none
        assertFalse(Keys.hasAnyAi(ctx))
        assertFalse(Keys.hasGeminiKey(ctx))
        assertFalse(Keys.hasOpenAiKey(ctx))

        // OpenAI key pasted into primary auto-routes to OpenAiRest
        Keys.savePrimary(ctx, "sk-proj-test-openai-key-123456")
        assertTrue(Keys.hasOpenAiKey(ctx))
        assertFalse(Keys.hasGeminiKey(ctx))
        assertTrue(Keys.hasAnyAi(ctx))
        assertTrue(AiCloud.shouldUseOpenAiFirst(ctx))
        assertEquals("", Keys.active(ctx)) // Gemini-only endpoint never gets sk- key

        // Add Gemini key too -> both active, honors priority pref
        Keys.savePrimary(ctx, "AIzaSyGeminiTestKey987654")
        assertTrue(Keys.hasGeminiKey(ctx))
        assertTrue(Keys.hasOpenAiKey(ctx))
        assertFalse(AiCloud.shouldUseOpenAiFirst(ctx)) // default "auto" -> Gemini first
        Keys.setAiProviderPref(ctx, "openai")
        assertTrue(AiCloud.shouldUseOpenAiFirst(ctx))
        Keys.setAiProviderPref(ctx, "gemini")
        assertFalse(AiCloud.shouldUseOpenAiFirst(ctx))
    }

    @Test
    fun openAiPayloadHandlesStandardAndReasoningModels() {
        val msgs = JSONArray().put(JSONObject().put("role", "user").put("content", "hi"))

        val standard = OpenAiRest.buildChatPayload("gpt-4o-mini", msgs, maxTokens = 500, temperature = 0.3)
        assertEquals("gpt-4o-mini", standard.getString("model"))
        assertEquals(500, standard.getInt("max_tokens"))
        assertEquals(0.3, standard.getDouble("temperature"), 0.001)
        assertFalse(standard.has("max_completion_tokens"))

        val reasoning = OpenAiRest.buildChatPayload("o4-mini", msgs, maxTokens = 500, temperature = 0.3)
        assertEquals("o4-mini", reasoning.getString("model"))
        assertEquals(500, reasoning.getInt("max_completion_tokens"))
        assertFalse(reasoning.has("temperature"))
        assertFalse(reasoning.has("max_tokens"))
    }

    @Test
    fun openAiToolLoopExecutesToolAndReturnsAnswer() {
        OpenAiRest.saveKey(ctx, "sk-proj-loop-test-123456")

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": null,
                      "tool_calls": [{
                        "id": "call_abc",
                        "type": "function",
                        "function": {
                          "name": "nova_customize",
                          "arguments": "{\"category\":\"theme\",\"value\":\"crimson\"}"
                        }
                      }]
                    }
                  }]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Crimson theme set kar diya hai Sir!"
                    }
                  }]
                }
                """.trimIndent()
            )
        )

        var ranTool = ""
        val loop = OpenAiRest.runToolLoop(
            ctx = ctx,
            systemPrompt = "Call Sir.",
            historyMessages = JSONArray().put(JSONObject().put("role", "user").put("content", "theme red kar do")),
            geminiDeclarations = OfflineBrain.fastToolDeclarations()
        ) { name, args ->
            ranTool = name
            NovaCustomizer.customize(ctx, args.optString("category"), args.optString("value"))
        }

        assertTrue(loop.ok)
        assertEquals("nova_customize", ranTool)
        assertTrue(loop.text.contains("Crimson"))
        assertEquals("crimson_sapphire", ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString("app_bg_theme", ""))

        // Verify second request sent role=tool with matching tool_call_id
        server.takeRequest()
        val secondReq = JSONObject(server.takeRequest().body.readUtf8())
        val sentMsgs = secondReq.getJSONArray("messages")
        val toolMsg = sentMsgs.getJSONObject(sentMsgs.length() - 1)
        assertEquals("tool", toolMsg.getString("role"))
        assertEquals("call_abc", toolMsg.getString("tool_call_id"))
        assertTrue(toolMsg.getString("content").startsWith("OK:"))
    }

    @Test
    fun setupActivityShowsGeminiAndOpenAiOnlyNoDeepSeek() {
        val act = Robolectric.buildActivity(SetupActivity::class.java).setup().get()
        val root = act.window.decorView
        val allText = collectTexts(root).joinToString(" | ").lowercase()
        assertTrue("Expected Gemini in SetupActivity", allText.contains("gemini"))
        assertTrue("Expected OpenAI in SetupActivity", allText.contains("openai"))
        assertFalse("DeepSeek must be completely removed from SetupActivity", allText.contains("deepseek"))
    }

    @Test
    fun novaCustomizerChangesWallpaperStyleVoiceAndWorksOffline() {
        val p = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE)

        // Wallpaper change
        val rWp = OfflineBrain.tryHandle(ctx, "Hey NOVA wallpaper change karo crimson")
        assertNotNull(rWp)
        assertTrue(rWp!!.startsWith("OK:"))
        assertEquals("w3d_crimson", p.getString("theme", ""))

        // Theme / style change
        val rStyle = OfflineBrain.tryHandle(ctx, "style change karo purple")
        assertNotNull(rStyle)
        assertTrue(rStyle!!.startsWith("OK:"))
        assertEquals("royal_amethyst", p.getString("app_bg_theme", ""))
        assertEquals("violet", p.getString("orb_color", ""))

        // Voice change (boy)
        val rVoice = OfflineBrain.tryHandle(ctx, "apni voice change karo boy")
        assertNotNull(rVoice)
        assertTrue(rVoice!!.startsWith("OK:"))
        assertTrue(Personas.effectiveVoice(ctx) in listOf("Fenrir", "Puck", "Charon", "Orus"))
        assertEquals("male", VoiceEngine.selected(ctx).gender)

        // Offline voice direct switch
        val rOff = NovaCustomizer.customize(ctx, "offline_voice", "girl")
        assertTrue(rOff.startsWith("OK:"))
        assertEquals("female", VoiceEngine.selected(ctx).gender)

        // Clock style & dim
        assertTrue(NovaCustomizer.customize(ctx, "clock_style", "center").startsWith("OK:"))
        assertEquals(1, p.getInt("wp_clockstyle", 0))
        assertTrue(NovaCustomizer.customize(ctx, "dim", "45%").startsWith("OK:"))
        assertEquals(45, p.getInt("app_bg_dim", 0))

        // Persona change keeps loyal Sir buddy mode
        assertTrue(NovaCustomizer.customize(ctx, "persona", "rocky").startsWith("OK:"))
        assertEquals("rocky", Personas.current(ctx).id)
        val buddyPrompt = Personas.current(ctx).prompt("ISHAQ")
        assertTrue(buddyPrompt.contains("Sir"))
        assertTrue(buddyPrompt.contains("NEVER act romantic"))

        // WhatsApp voice command must NOT be stolen by self-customizer
        assertFalse(NovaCustomizer.isCustomizeCommand("Sajid ko whatsapp par voice karo"))
    }

    private fun collectTexts(v: android.view.View): List<String> {
        val out = ArrayList<String>()
        if (v is TextView) {
            v.text?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
            v.hint?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        if (v is EditText) {
            v.hint?.toString()?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) out.addAll(collectTexts(v.getChildAt(i)))
        }
        return out
    }
}
