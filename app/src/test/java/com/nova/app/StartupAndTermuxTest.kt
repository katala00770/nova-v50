package com.nova.app

import android.Manifest
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = NovaApp::class)
class StartupAndTermuxTest {

    @Test
    fun mainActivity_launchesResumesAndOpensDrawerWithoutCrashOnAndroid13() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertNotNull(app)

        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        assertNotNull(activity)

        val root = activity.window.decorView
        val wSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        root.measure(wSpec, hSpec)
        root.layout(0, 0, 1080, 2400)

        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))

        // Pause & re-resume (simulating activity lifecycle / style change) must never throw IllegalStateException
        SunsetColors.bumpBgVersion(app)
        controller.pause().resume()

        // Open drawer button and redraw
        val menuBtn = findViewByDesc(root, "Open navigation menu")
        assertNotNull(menuBtn)
        menuBtn!!.performClick()

        // Switch across all 4 tabs and redraw
        val nav = findViewByClass(root, SunsetNavBar::class.java)
        assertNotNull(nav)
        for (tab in 0..3) {
            nav!!.onTabSelected?.invoke(tab)
            root.measure(wSpec, hSpec)
            root.layout(0, 0, 1080, 2400)
            root.draw(Canvas(bmp))
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun setupActivity_allowsSkippingTermuxCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        TermuxBridge.setSkipped(app, false)

        val controller = Robolectric.buildActivity(SetupActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        assertNotNull(activity)

        val skipBtn = findButtonWithText(activity.window.decorView, "Skip Termux")
        assertNotNull("Expected Skip Termux button in SetupActivity", skipBtn)
        skipBtn!!.performClick()
        assertTrue("Expected TermuxBridge.isSkipped to be true after clicking Skip", TermuxBridge.isSkipped(app))

        controller.pause().stop().destroy()
    }

    @Test
    fun voiceAndOfflineBrain_workWithoutTermuxInstalledOrPermitted() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).denyPermissions("com.termux.permission.RUN_COMMAND")
        TermuxBridge.setSkipped(app, true)

        val termuxRes = Tools.execute(app, "termux_run", JSONObject().put("command", "ls"))
        assertTrue("Expected graceful skip message when Termux is unavailable, got: $termuxRes",
            termuxRes.contains("optional", ignoreCase = true) || termuxRes.contains("nahi", ignoreCase = true))

        val offlineReply = VoiceIntelligence.offlineReply(app, "time kya hai")
        assertTrue("VoiceIntelligence should reply cleanly without Termux", offlineReply.isNotBlank())

        val fastRes = OfflineBrain.askFast(app, "time kya hai")
        assertTrue("OfflineBrain.askFast should work cleanly without Termux", fastRes.reply.isNotBlank())
    }

    @Test
    fun wakeService_doesNotCrashWhenStartCalledSafely() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        val svc = Robolectric.setupService(WakeService::class.java)
        val res = svc.onStartCommand(Intent(app, WakeService::class.java), 0, 1)
        assertNotNull(res)
    }

    @Test
    fun hackerWall_drawsCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val wall = HackerWall(app)
        wall.resize(1080, 2400)
        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        wall.draw(Canvas(bmp))
        assertFalse(bmp.isRecycled)
    }

    private fun <T : View> findViewByClass(view: View, clazz: Class<T>): T? {
        if (clazz.isInstance(view)) return clazz.cast(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findViewByClass(view.getChildAt(i), clazz)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findViewByDesc(view: View, desc: String): View? {
        if (view.contentDescription?.toString() == desc) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findViewByDesc(view.getChildAt(i), desc)
                if (found != null) return found
            }
        }
        return null
    }

    private fun findButtonWithText(view: View, needle: String): Button? {
        if (view is Button && view.text?.toString()?.contains(needle, ignoreCase = true) == true) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findButtonWithText(view.getChildAt(i), needle)
                if (found != null) return found
            }
        }
        return null
    }
}
