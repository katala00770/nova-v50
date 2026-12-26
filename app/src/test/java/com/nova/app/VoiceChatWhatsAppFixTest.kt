package com.nova.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class VoiceChatWhatsAppFixTest {

    @Test
    fun repairSttGarbleFixesCommonMishearings() {
        val r1 = VoiceIntelligence.repairSttGarble("whatsrobek pr vice kro broken ko").lowercase()
        assertTrue("Expected whatsapp in '$r1'", r1.contains("whatsapp"))
        assertTrue("Expected voice in '$r1'", r1.contains("voice"))

        val r2 = VoiceIntelligence.repairSttGarble("watsap chennel news mein vice karo").lowercase()
        assertTrue("Expected whatsapp in '$r2'", r2.contains("whatsapp"))
        assertTrue("Expected channel in '$r2'", r2.contains("channel"))
        assertTrue("Expected voice in '$r2'", r2.contains("voice"))

        val r3 = VoiceIntelligence.repairSttGarble("whatsap stetus lagao hello").lowercase()
        assertTrue("Expected whatsapp in '$r3'", r3.contains("whatsapp"))
        assertTrue("Expected status in '$r3'", r3.contains("status"))

        val r4 = VoiceIntelligence.repairSttGarble("grop friends mein wais bhejo").lowercase()
        assertTrue("Expected group in '$r4'", r4.contains("group"))
        assertTrue("Expected voice in '$r4'", r4.contains("voice"))
    }

    @Test
    fun pickBestSpeechCandidatePrefersRealCommandOverGarble() {
        val pick1 = VoiceIntelligence.pickBestSpeechCandidate(
            listOf("snoker game", "whatsapp open karo")
        )
        assertEquals("whatsapp open karo", pick1.lowercase())

        val pick2 = VoiceIntelligence.pickBestSpeechCandidate(
            listOf("voy a sombrero", "whatsapp par voice karo broken ko")
        )
        assertEquals("whatsapp par voice karo broken ko", pick2.lowercase())

        val pick3 = VoiceIntelligence.pickBestSpeechCandidate(
            listOf("no tengo ningún inglés", "whatsap chennel tech mein vice karo")
        )
        assertTrue(pick3.lowercase().contains("whatsapp"))
        assertTrue(pick3.lowercase().contains("channel"))
        assertTrue(pick3.lowercase().contains("voice"))
    }

    @Test
    fun offlineBrainRecognizesGarbledAndChannelGroupStatusCommands() {
        assertTrue(OfflineBrain.canHandleFast("whatsrobek pr vice kro broken ko"))
        assertTrue(OfflineBrain.canHandleFast("whatsapp channel news mein voice karo"))
        assertTrue(OfflineBrain.canHandleFast("whatsapp group friends mein voice karo"))
        assertTrue(OfflineBrain.canHandleFast("whatsapp status lagao hello"))
        assertFalse(OfflineBrain.canHandleFast("aaj mausam kaisa hai"))
    }

    @Test
    fun whatsappScannerDetectsKindAndCleansTargetName() {
        assertEquals(WhatsAppScanner.TargetKind.CHANNEL, WhatsAppScanner.detectKind("Tech News channel"))
        assertEquals(WhatsAppScanner.TargetKind.GROUP, WhatsAppScanner.detectKind("College friends group"))
        assertEquals(WhatsAppScanner.TargetKind.CHANNEL, WhatsAppScanner.detectKind("X32", rawHint = "channel"))
        assertEquals(WhatsAppScanner.TargetKind.AUTO, WhatsAppScanner.detectKind("Sajid"))

        assertEquals("X32 News", WhatsAppScanner.cleanTargetName("whatsapp channel X32 News mein"))
        assertEquals("College Friends", WhatsAppScanner.cleanTargetName("whatsapp group College Friends ke"))
    }

    @Test
    fun voiceBiometricsAndOwnerVoiceLockAreCompletelyDisabled() {
        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        // Simulate legacy enrolled/enabled prefs on an existing user phone
        ctx.getSharedPreferences("nova", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("vb_enabled", true)
            .putBoolean("vb_v2_ready", true)
            .putBoolean("hey_nova_voice_match", true)
            .putString("vb_vec_v2", (1..20).joinToString(",") { "0.1" })
            .commit()

        assertFalse(VoiceIntelligence.isBiometricEnabled(ctx))
        assertFalse(VoiceIntelligence.isVoiceEnrolled(ctx))
        assertFalse(WakeService.isVoiceMatchRequired(ctx))
        assertTrue(VoiceIntelligence.verifyLiveTurnOnset(ctx, ByteArray(1600), 1600).first)
        assertTrue(VoiceIntelligence.verifyPcmBuffer(ctx, ByteArray(1600), 1600).first)
        assertTrue(VoiceIntelligence.verifyShorts(ctx, ShortArray(100)).first)
    }

    @Test
    fun parseWhatsAppVoiceHandlesBrokenKoAndOpenChannelQuotes() {
        val repaired = VoiceIntelligence.repairSttGarble("Whatsapp pr vice kro broken ko heloo ki")
        val (who1, say1) = OfflineBrain.parseWhatsAppVoiceCommand(repaired)
        assertEquals("broken", who1.lowercase())
        assertEquals("heloo", say1.lowercase())

        val openChannelMsg = "aik Whatsapp channel ma vice krni ha app bs Whatsapp business open kro ma na aus channel ki chat open kr di ha bs app ko voice button pr click kr KA ya vice bj deni ha \"Offer rakhi jaye phir aik? Enjoy!\" bs ya vice krni ha"
        val (who2, say2) = OfflineBrain.parseWhatsAppVoiceCommand(VoiceIntelligence.repairSttGarble(openChannelMsg))
        assertEquals("__CURRENT_CHAT__", who2)
        assertEquals("Offer rakhi jaye phir aik? Enjoy!", say2)

        val ctx = org.robolectric.RuntimeEnvironment.getApplication()
        val vague = "ma Whatsapp open kr do ga app na bs vice krni ha"
        val (who3, _) = OfflineBrain.parseWhatsAppVoiceCommand(VoiceIntelligence.repairSttGarble(vague))
        assertEquals("", who3)
        // Must return null so AI handles conversation instead of canned 'Kisko WhatsApp voice...'
        assertEquals(null, OfflineBrain.tryHandle(ctx, vague))
    }

    @Test
    fun liveClientGuardBlocksHallucinatedToolsAndAllowsRealRequests() {
        // False tool calls on unrelated commands must be BLOCKED
        assertTrue(LiveClient.guardToolCall("prayer_times", "whatsapp business open karo") != null)
        assertTrue(LiveClient.guardToolCall("volume", "maine kaha broken ko voice karo") != null)
        assertTrue(LiveClient.guardToolCall("weather", "nahi tum batao kaise ho") != null)
        assertTrue(LiveClient.guardToolCall("music_play", "mera channel hai udhar voice karoge") != null)
        assertTrue(LiveClient.guardToolCall("get_battery", "chrome open karo") != null)

        // Genuine requests in English, Roman Urdu, or Urdu script must PASS (null)
        assertEquals(null, LiveClient.guardToolCall("prayer_times", "aaj namaz ka time kya hai"))
        assertEquals(null, LiveClient.guardToolCall("prayer_times", "آج فجر کی نماز کب ہے"))
        assertEquals(null, LiveClient.guardToolCall("weather", "aaj mausam kaisa hai"))
        assertEquals(null, LiveClient.guardToolCall("volume", "volume thoda up karo"))
        assertEquals(null, LiveClient.guardToolCall("music_play", "koi song play karo"))
        assertEquals(null, LiveClient.guardToolCall("get_battery", "battery kitni hai"))
        assertEquals(null, LiveClient.guardToolCall("whatsapp_voice", "broken ko hello bolo"))
    }
}
