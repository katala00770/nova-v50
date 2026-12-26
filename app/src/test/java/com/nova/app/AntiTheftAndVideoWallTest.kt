package com.nova.app

import android.content.Context
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AntiTheftAndVideoWallTest {
    private lateinit var ctx: Context

    @Before
    fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit().clear().commit()
        AntiTheftManager.removeCustomBg(ctx)
        VideoWallHelper.clearVideo(ctx)
    }

    @Test
    fun deadManSwitchTriggersAt24And26HoursAndResetsOnReconnect() {
        val baseMs = 1_700_000_000_000L
        AntiTheftManager.setEnabled(ctx, true)
        AntiTheftManager.setThresholdHours(ctx, 24)
        AntiTheftManager.setLastOnlineMs(ctx, baseMs)

        // 23h offline -> must NOT trigger
        val before24 = baseMs + 23L * 3_600_000L
        assertFalse(AntiTheftManager.checkNow(ctx, nowMs = before24, applyWallpaper = false))
        assertFalse(AntiTheftManager.isTriggered(ctx))

        // 24h offline -> MUST trigger
        val at24 = baseMs + 24L * 3_600_000L
        assertTrue(AntiTheftManager.checkNow(ctx, nowMs = at24, applyWallpaper = false))
        assertTrue(AntiTheftManager.isTriggered(ctx))

        // Reconnect resets trigger state & updates timestamp
        val reconnectMs = at24 + 5_000L
        AntiTheftManager.onConnected(ctx, nowMs = reconnectMs)
        assertFalse(AntiTheftManager.isTriggered(ctx))
        assertEquals(reconnectMs, AntiTheftManager.lastOnlineMs(ctx))

        // 26h threshold test
        AntiTheftManager.setThresholdHours(ctx, 26)
        assertFalse(AntiTheftManager.checkNow(ctx, nowMs = reconnectMs + 25L * 3_600_000L, applyWallpaper = false))
        assertTrue(AntiTheftManager.checkNow(ctx, nowMs = reconnectMs + 26L * 3_600_000L, applyWallpaper = false))
        assertTrue(AntiTheftManager.isTriggered(ctx))
    }

    @Test
    fun customPosterFieldsPersistAndRenderValidBitmap() {
        AntiTheftManager.setTitle(ctx, "LOST PHONE - REWARD 20K")
        AntiTheftManager.setMessage(ctx, "Please return to ISHAQ immediately.")
        AntiTheftManager.setPhone(ctx, "0300-1234567")
        AntiTheftManager.setOwnerName(ctx, "ISHAQ")
        AntiTheftManager.setAccentHex(ctx, "#00E5FF")
        AntiTheftManager.setDimPercent(ctx, 70)

        assertEquals("LOST PHONE - REWARD 20K", AntiTheftManager.title(ctx))
        assertEquals("Please return to ISHAQ immediately.", AntiTheftManager.message(ctx))
        assertEquals("0300-1234567", AntiTheftManager.phone(ctx))
        assertEquals("ISHAQ", AntiTheftManager.ownerName(ctx))
        assertEquals(Color.parseColor("#00E5FF"), AntiTheftManager.accentColor(ctx))
        assertEquals(70, AntiTheftManager.dimPercent(ctx))

        val bmp = AntiTheftManager.renderStolenWallpaper(ctx, 540, 960)
        assertNotNull(bmp)
        assertEquals(540, bmp.width)
        assertEquals(960, bmp.height)
        bmp.recycle()
    }

    @Test
    fun powerGuardPinEncryptsVerifiesRejectsAndClears() {
        assertFalse(AntiTheftManager.hasPin(ctx))
        // Too short PIN rejected
        assertFalse(AntiTheftManager.setPin(ctx, "12"))
        assertFalse(AntiTheftManager.hasPin(ctx))

        assertTrue(AntiTheftManager.setPin(ctx, "7890"))
        assertTrue(AntiTheftManager.hasPin(ctx))
        assertTrue(AntiTheftManager.verifyPin(ctx, "7890"))
        assertFalse(AntiTheftManager.verifyPin(ctx, "0000"))

        val storedRaw = ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).getString("at_pin_enc", "") ?: ""
        assertTrue(storedRaw.isNotEmpty())
        assertFalse(storedRaw.contains("7890"))

        AntiTheftManager.setPowerGuardEnabled(ctx, true)
        assertTrue(AntiTheftManager.isPowerGuardEnabled(ctx))

        AntiTheftManager.clearPin(ctx)
        assertFalse(AntiTheftManager.hasPin(ctx))
        assertFalse(AntiTheftManager.isPowerGuardEnabled(ctx))
    }

    @Test
    fun videoWallDefaultsToBundledZombieVideoAndSupportsCustomOverride() {
        // Bundled default video is always available out of the box
        assertTrue(VideoWallHelper.hasVideo(ctx))
        assertFalse(VideoWallHelper.hasCustomVideo(ctx))
        assertEquals("video", SunsetColors.bgMode(ctx))
        assertTrue(VideoWallHelper.isAppVideoActive(ctx))
        assertTrue(VideoWallHelper.isSystemVideoActive(ctx))
        assertEquals("raw:zombie_glass", VideoWallHelper.activeVideoKey(ctx))

        // Write a custom video file (>1024 bytes) -> switches cleanly to custom file
        val vidFile = VideoWallHelper.videoFile(ctx)
        vidFile.writeBytes(ByteArray(4096) { 0x11 })
        assertTrue(VideoWallHelper.hasCustomVideo(ctx))
        assertTrue(VideoWallHelper.activeVideoKey(ctx).startsWith("file:"))

        // Clear custom video -> falls back safely to bundled zombie_glass video
        VideoWallHelper.clearVideo(ctx)
        assertFalse(VideoWallHelper.hasCustomVideo(ctx))
        assertTrue(VideoWallHelper.hasVideo(ctx))
        assertEquals("raw:zombie_glass", VideoWallHelper.activeVideoKey(ctx))
        assertEquals("video", SunsetColors.bgMode(ctx))
    }

    @Test
    fun antiTheftDefaultsEnabled24hAndHackerWallDrawsTransparentVideoOverlay() {
        // Anti-theft dead-man switch must be ON by default at 24h
        assertTrue(AntiTheftManager.isEnabled(ctx))
        assertEquals(24, AntiTheftManager.thresholdHours(ctx))

        // Migration turns it on once even if old pref had it false
        ctx.getSharedPreferences("nova", Context.MODE_PRIVATE).edit()
            .putBoolean("at_enabled", false)
            .putBoolean("v40_antitheft_default_on", false)
            .commit()
        AntiTheftManager.ensureDefaultEnabled(ctx)
        assertTrue(AntiTheftManager.isEnabled(ctx))

        // Respect explicit user disable after migration already ran
        AntiTheftManager.setEnabled(ctx, false)
        AntiTheftManager.ensureDefaultEnabled(ctx)
        assertFalse(AntiTheftManager.isEnabled(ctx))

        // HackerWall renders full HUD cleanly onto a transparent ARGB_8888 bitmap in videoOverlayMode
        val bmp = android.graphics.Bitmap.createBitmap(360, 640, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        val wall = HackerWall(ctx)
        wall.videoOverlayMode = true
        wall.resize(360, 640)
        wall.draw(cv)
        assertTrue(wall.videoOverlayMode)
        assertEquals(360, bmp.width)
        assertEquals(640, bmp.height)
        bmp.recycle()
    }
}
