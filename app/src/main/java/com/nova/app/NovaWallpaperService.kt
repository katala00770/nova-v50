package com.nova.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder

/**
 * v40 ANDROID LIVE WALLPAPER:
 * - Uses OpenGL ES 2.0 (`VideoHudGlRenderer`) to composite the looping background video
 *   (`zombie_glass.mp4` or custom gallery video) UNDERNEATH the full live `HackerWall` HUD
 *   (17 agents, battery, CPU, RAM, storage, net speed, sensors, voice log, reminders, prayer,
 *   weather, charging animation, touch worms).
 * - Automatically displays the 24h Anti-Theft Stolen Phone poster when triggered offline,
 *   and restores Video + Live HUD automatically when internet reconnects.
 * - Falls back cleanly to Canvas drawing if EGL/GL is unavailable or video mode is turned off.
 */
class NovaWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = NovaEngine()

    inner class NovaEngine : Engine() {
        private var wall: HackerWall? = null
        private var glRenderer: VideoHudGlRenderer? = null
        private var usingGlVideo = false
        private var lastBgVer = -1L
        private var surfW = 0
        private var surfH = 0
        private var antiTheftBmp: Bitmap? = null
        private var antiTheftKey = ""
        private val h = Handler(Looper.getMainLooper())
        private var visible = false
        private var held = false

        private fun hold() {
            if (!held) {
                held = true
                try { WallData.start(applicationContext) } catch (_: Throwable) {}
            }
        }

        private fun releaseData() {
            BrowserMirror.wanted = false
            if (held) {
                held = false
                try { WallData.stop() } catch (_: Throwable) {}
            }
        }

        private fun stopGl() {
            try { glRenderer?.stop() } catch (_: Throwable) {}
            glRenderer = null
            usingGlVideo = false
            wall?.videoOverlayMode = false
        }

        private fun clearAntiTheftBitmap() {
            try { antiTheftBmp?.recycle() } catch (_: Throwable) {}
            antiTheftBmp = null
            antiTheftKey = ""
        }

        private fun startOrSwitchMode(holder: SurfaceHolder, width: Int, height: Int): Boolean {
            if (width > 0 && height > 0) {
                surfW = width
                surfH = height
            }
            val wl = wall ?: return false
            val wantVideo = VideoWallHelper.isSystemVideoActive(applicationContext)
            if (wantVideo && holder.surface.isValid && surfW > 0 && surfH > 0) {
                val cur = glRenderer
                if (cur != null && cur.isActive()) {
                    usingGlVideo = true
                    wl.videoOverlayMode = true
                    cur.resize(surfW, surfH)
                    cur.setVisible(visible)
                    if (visible) hold()
                    return true
                }
                stopGl()
                val renderer = VideoHudGlRenderer(applicationContext, wl)
                if (renderer.start(holder, surfW, surfH)) {
                    glRenderer = renderer
                    usingGlVideo = true
                    wl.videoOverlayMode = true
                    clearAntiTheftBitmap()
                    if (visible) hold()
                    renderer.setVisible(visible)
                    return true
                }
            }
            stopGl()
            wl.videoOverlayMode = false
            if (surfW > 0 && surfH > 0) wl.resize(surfW, surfH)
            if (visible) {
                hold()
                try { wl.reloadStyle() } catch (_: Throwable) {}
            }
            return false
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!visible) return
                val curVer = SunsetColors.bgVersion(applicationContext)
                if (curVer != lastBgVer) {
                    lastBgVer = curVer
                    val wantVideo = VideoWallHelper.isSystemVideoActive(applicationContext)
                    if (wantVideo != usingGlVideo) {
                        startOrSwitchMode(surfaceHolder, surfW, surfH)
                    }
                }
                if (usingGlVideo) {
                    if (glRenderer?.isActive() != true) {
                        startOrSwitchMode(surfaceHolder, surfW, surfH)
                    }
                    h.postDelayed(this, 1000L)
                    return
                }
                drawFrame()
                if (visible) h.postDelayed(this, 33L)
            }
        }

        override fun onCreate(sh: SurfaceHolder) {
            super.onCreate(sh)
            setTouchEventsEnabled(true)
            wall = HackerWall(applicationContext)
            lastBgVer = SunsetColors.bgVersion(applicationContext)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfW = width
            surfH = height
            if (usingGlVideo && glRenderer?.isActive() == true) {
                glRenderer?.resize(width, height)
                return
            }
            if (!startOrSwitchMode(holder, width, height)) {
                drawFrame()
            }
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            h.removeCallbacks(tick)
            lastBgVer = SunsetColors.bgVersion(applicationContext)
            if (v) {
                hold()
                if (VideoWallHelper.isSystemVideoActive(applicationContext)) {
                    if (usingGlVideo && glRenderer?.isActive() == true) {
                        glRenderer?.setVisible(true)
                        h.postDelayed(tick, 1000L)
                    } else if (startOrSwitchMode(surfaceHolder, surfW, surfH)) {
                        h.postDelayed(tick, 1000L)
                    } else {
                        try { wall?.reloadStyle() } catch (_: Throwable) {}
                        h.post(tick)
                    }
                } else {
                    stopGl()
                    try { wall?.reloadStyle() } catch (_: Throwable) {}
                    h.post(tick)
                }
            } else {
                glRenderer?.setVisible(false)
                releaseData()
            }
        }

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPixels: Int, yPixels: Int) {
            val px = -(xOffset - 0.5f) * 40f
            if (usingGlVideo) {
                glRenderer?.setPanX(px)
            } else {
                wall?.panX = px
            }
        }

        override fun onTouchEvent(e: MotionEvent) {
            val down = e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL
            if (usingGlVideo) {
                glRenderer?.onTouch(e.x, e.y, down)
            } else {
                wall?.touch(e.x, e.y, down)
            }
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            if (action == "android.wallpaper.tap" || action == "android.wallpaper.secondaryTap") {
                if (usingGlVideo) {
                    glRenderer?.onTap(x.toFloat(), y.toFloat())
                } else {
                    wall?.tap(x.toFloat(), y.toFloat())
                }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            h.removeCallbacks(tick)
            stopGl()
            clearAntiTheftBitmap()
            releaseData()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            visible = false
            h.removeCallbacks(tick)
            stopGl()
            clearAntiTheftBitmap()
            releaseData()
            super.onDestroy()
        }

        private fun drawFrame() {
            if (usingGlVideo) return
            val wl = wall ?: return
            if (wl.w <= 0 || wl.h <= 0) return
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            var c: Canvas? = null
            try {
                c = holder.lockCanvas()
                if (c != null) {
                    if (AntiTheftManager.isTriggered(applicationContext)) {
                        val key = "${AntiTheftManager.title(applicationContext)}|${AntiTheftManager.phone(applicationContext)}|${AntiTheftManager.message(applicationContext)}|${AntiTheftManager.accentColor(applicationContext)}|${AntiTheftManager.dimPercent(applicationContext)}|${AntiTheftManager.thresholdHours(applicationContext)}|${AntiTheftManager.ownerName(applicationContext)}|${wl.w}x${wl.h}"
                        if (antiTheftBmp == null || antiTheftKey != key) {
                            clearAntiTheftBitmap()
                            antiTheftBmp = AntiTheftManager.renderStolenWallpaper(applicationContext, wl.w, wl.h)
                            antiTheftKey = key
                        }
                        antiTheftBmp?.let { c.drawBitmap(it, 0f, 0f, null) }
                    } else {
                        if (antiTheftBmp != null) clearAntiTheftBitmap()
                        wl.videoOverlayMode = false
                        wl.draw(c)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try { if (c != null) holder.unlockCanvasAndPost(c) } catch (_: Throwable) {}
            }
        }
    }
}
