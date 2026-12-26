package com.nova.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.SurfaceHolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max

/**
 * Hardware-accelerated OpenGL ES 2.0 compositor for `NovaWallpaperService`:
 * - Bottom layer: continuous looping video (`zombie_glass.mp4` or custom gallery video)
 *   rendered directly via `GL_TEXTURE_EXTERNAL_OES` (zero CPU frame copying).
 * - Top layer: transparent `HackerWall` live HUD (17 agents, battery, CPU, RAM, storage,
 *   net speed, sensors, voice log, reminders, namaz, weather, charging overlay, touch worms).
 */
class VideoHudGlRenderer(
    private val ctx: Context,
    private val wall: HackerWall
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var surfaceW = 0
    private var surfaceH = 0
    private var videoW = 1080
    private var videoH = 1920

    private var videoProg = 0
    private var videoTexId = 0
    private var hudProg = 0
    private var hudTexId = 0

    private var videoSt: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var mp: MediaPlayer? = null
    private var videoKey = ""
    private var videoMuted = true
    @Volatile private var frameAvailable = false

    private var hudBitmap: Bitmap? = null
    private var hudCanvas: Canvas? = null
    private var hudScale = 1f
    private var lastHudDrawMs = 0L

    private val stMatrix = FloatArray(16).apply { android.opengl.Matrix.setIdentityM(this, 0) }
    private var quadVerts: FloatBuffer = floatBuf(
        floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    )
    private var hudUvs: FloatBuffer = floatBuf(
        floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)
    )
    private var videoUvs: FloatBuffer = floatBuf(
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    )

    @Volatile private var visible = false
    @Volatile private var running = false
    @Volatile private var eglReady = false
    private var lastBgVer = -1L
    private var antiTheftBmp: Bitmap? = null
    private var antiTheftKey = ""

    private val renderTick = object : Runnable {
        override fun run() {
            if (!running || !visible || !eglReady) return
            try {
                renderFrame()
            } catch (_: Throwable) {}
            val delay = if (mp?.isPlaying == true) 33L else 80L
            handler?.postDelayed(this, delay)
        }
    }

    fun start(holder: SurfaceHolder, width: Int, height: Int): Boolean {
        stop()
        surfaceW = max(1, width)
        surfaceH = max(1, height)
        val ht = HandlerThread("nova_gl_wall").apply { start() }
        thread = ht
        val h = Handler(ht.looper)
        handler = h
        running = true
        wall.videoOverlayMode = true

        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        h.post {
            try {
                ok = initEglAndGl(holder)
                eglReady = ok
                if (ok) {
                    ensureHudBitmap()
                    wall.resize(hudBitmap?.width ?: surfaceW, hudBitmap?.height ?: surfaceH)
                    ensureMediaPlayer()
                    lastBgVer = SunsetColors.bgVersion(ctx)
                }
            } catch (_: Throwable) {
                ok = false
            } finally {
                latch.countDown()
            }
        }
        try { latch.await(2500L, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        if (!ok) {
            stop()
            return false
        }
        return true
    }

    fun resize(width: Int, height: Int) {
        if (!running || width <= 0 || height <= 0) return
        handler?.post {
            surfaceW = width
            surfaceH = height
            if (eglReady) {
                GLES20.glViewport(0, 0, surfaceW, surfaceH)
                updateVideoCropUvs()
                ensureHudBitmap()
                wall.resize(hudBitmap?.width ?: surfaceW, hudBitmap?.height ?: surfaceH)
                lastHudDrawMs = 0L
            }
        }
    }

    fun setVisible(v: Boolean) {
        visible = v
        val h = handler ?: return
        h.post {
            if (!running || !eglReady) return@post
            h.removeCallbacks(renderTick)
            if (v) {
                try { wall.reloadStyle() } catch (_: Throwable) {}
                ensureMediaPlayer()
                try { if (mp?.isPlaying == false) mp?.start() } catch (_: Throwable) {}
                lastHudDrawMs = 0L
                h.post(renderTick)
            } else {
                try { mp?.pause() } catch (_: Throwable) {}
            }
        }
    }

    fun isActive(): Boolean = running && eglReady

    fun onTouch(x: Float, y: Float, down: Boolean) {
        handler?.post {
            val s = hudScale
            try { wall.touch(x * s, y * s, down) } catch (_: Throwable) {}
        }
    }

    fun onTap(x: Float, y: Float) {
        handler?.post {
            val s = hudScale
            try { wall.tap(x * s, y * s) } catch (_: Throwable) {}
        }
    }

    fun setPanX(px: Float) {
        handler?.post {
            wall.panX = px
        }
    }

    fun stop() {
        running = false
        visible = false
        val h = handler
        val ht = thread
        handler = null
        thread = null
        if (h != null) {
            val latch = java.util.concurrent.CountDownLatch(1)
            h.post {
                try {
                    h.removeCallbacks(renderTick)
                    releasePlayer()
                    releaseGlAndEgl()
                } finally {
                    latch.countDown()
                }
            }
            try { latch.await(1500L, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: Exception) {}
        }
        try { ht?.quitSafely() } catch (_: Throwable) {}
        try {
            antiTheftBmp?.recycle()
        } catch (_: Throwable) {}
        antiTheftBmp = null
        antiTheftKey = ""
        try {
            hudBitmap?.recycle()
        } catch (_: Throwable) {}
        hudBitmap = null
        hudCanvas = null
        eglReady = false
    }

    private fun initEglAndGl(holder: SurfaceHolder): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay === EGL14.EGL_NO_DISPLAY) return false
        val vers = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)) return false

        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_NONE
        )
        val cfgs = arrayOfNulls<EGLConfig>(1)
        val numCfg = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, cfgs, 0, 1, numCfg, 0) || numCfg[0] == 0) {
            return false
        }
        val cfg = cfgs[0] ?: return false
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, cfg, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext === EGL14.EGL_NO_CONTEXT) return false

        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfg, holder.surface, surfAttribs, 0)
        if (eglSurface === EGL14.EGL_NO_SURFACE) return false
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

        GLES20.glViewport(0, 0, surfaceW, surfaceH)

        videoProg = createProgram(VERT_SHADER, FRAG_OES)
        hudProg = createProgram(VERT_SHADER, FRAG_2D)
        if (videoProg == 0 || hudProg == 0) return false

        val tex = IntArray(2)
        GLES20.glGenTextures(2, tex, 0)
        videoTexId = tex[0]
        hudTexId = tex[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
        val st = SurfaceTexture(videoTexId)
        st.setOnFrameAvailableListener { frameAvailable = true }
        videoSt = st
        videoSurface = Surface(st)
        updateVideoCropUvs()
        return true
    }

    private fun ensureHudBitmap() {
        // Cap HUD texture around 720px wide for silky-smooth upload & sharp crisp text
        val scale = if (surfaceW > 900) 720f / surfaceW.toFloat() else 1f
        hudScale = scale
        val bw = max(1, (surfaceW * scale).toInt())
        val bh = max(1, (surfaceH * scale).toInt())
        val cur = hudBitmap
        if (cur != null && cur.width == bw && cur.height == bh && !cur.isRecycled) return
        try { cur?.recycle() } catch (_: Throwable) {}
        val nb = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        hudBitmap = nb
        hudCanvas = Canvas(nb)
    }

    private fun ensureMediaPlayer() {
        val wantKey = VideoWallHelper.activeVideoKey(ctx)
        val wantMuted = VideoWallHelper.isSystemVideoMuted(ctx)
        if (mp != null && videoKey == wantKey) {
            if (videoMuted != wantMuted) {
                videoMuted = wantMuted
                val v = if (wantMuted) 0f else 1f
                try { mp?.setVolume(v, v) } catch (_: Throwable) {}
            }
            if (visible && mp?.isPlaying == false) {
                try { mp?.start() } catch (_: Throwable) {}
            }
            return
        }
        releasePlayer()
        val surf = videoSurface ?: return
        try {
            val uri = VideoWallHelper.activeVideoUri(ctx)
            val player = MediaPlayer().apply {
                setDataSource(ctx, uri)
                setSurface(surf)
                isLooping = true
                videoMuted = wantMuted
                val v = if (wantMuted) 0f else 1f
                setVolume(v, v)
                setOnVideoSizeChangedListener { _, vw, vh ->
                    if (vw > 0 && vh > 0) {
                        videoW = vw
                        videoH = vh
                        updateVideoCropUvs()
                    }
                }
                setOnPreparedListener { p ->
                    if (p.videoWidth > 0 && p.videoHeight > 0) {
                        videoW = p.videoWidth
                        videoH = p.videoHeight
                        updateVideoCropUvs()
                    }
                    if (visible && running) {
                        try { p.start() } catch (_: Throwable) {}
                    }
                }
                setOnCompletionListener { p ->
                    if (visible && running) {
                        try { p.seekTo(0); p.start() } catch (_: Throwable) {}
                    }
                }
                setOnErrorListener { _, _, _ ->
                    releasePlayer()
                    if (visible && running) {
                        handler?.postDelayed({ if (visible && running) ensureMediaPlayer() }, 600L)
                    }
                    true
                }
                prepareAsync()
            }
            mp = player
            videoKey = wantKey
        } catch (_: Throwable) {
            releasePlayer()
        }
    }

    private fun releasePlayer() {
        try { mp?.stop() } catch (_: Throwable) {}
        try { mp?.reset() } catch (_: Throwable) {}
        try { mp?.release() } catch (_: Throwable) {}
        mp = null
        videoKey = ""
    }

    private fun releaseGlAndEgl() {
        try { videoSurface?.release() } catch (_: Throwable) {}
        videoSurface = null
        try { videoSt?.release() } catch (_: Throwable) {}
        videoSt = null
        try {
            if (videoTexId != 0 || hudTexId != 0) {
                GLES20.glDeleteTextures(2, intArrayOf(videoTexId, hudTexId), 0)
                videoTexId = 0
                hudTexId = 0
            }
            if (videoProg != 0) { GLES20.glDeleteProgram(videoProg); videoProg = 0 }
            if (hudProg != 0) { GLES20.glDeleteProgram(hudProg); hudProg = 0 }
        } catch (_: Throwable) {}
        if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface !== EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext !== EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglTerminate(eglDisplay)
        }
        eglDisplay = EGL14.EGL_NO_DISPLAY
        eglContext = EGL14.EGL_NO_CONTEXT
        eglSurface = EGL14.EGL_NO_SURFACE
    }

    private fun updateVideoCropUvs() {
        if (surfaceW <= 0 || surfaceH <= 0 || videoW <= 0 || videoH <= 0) return
        val surfRatio = surfaceW.toFloat() / surfaceH.toFloat()
        val vidRatio = videoW.toFloat() / videoH.toFloat()
        var u0 = 0f; var u1 = 1f
        var v0 = 0f; var v1 = 1f
        if (vidRatio > surfRatio) {
            val keep = surfRatio / vidRatio
            val pad = (1f - keep) * 0.5f
            u0 = pad; u1 = 1f - pad
        } else {
            val keep = vidRatio / surfRatio
            val pad = (1f - keep) * 0.5f
            v0 = pad; v1 = 1f - pad
        }
        videoUvs = floatBuf(floatArrayOf(u0, v0, u1, v0, u0, v1, u1, v1))
    }

    private fun renderFrame() {
        val curVer = SunsetColors.bgVersion(ctx)
        if (curVer != lastBgVer) {
            lastBgVer = curVer
            ensureMediaPlayer()
            lastHudDrawMs = 0L
        }

        // If 24h anti-theft offline alert is triggered, display the full Stolen Poster right on the wallpaper
        val theftTriggered = AntiTheftManager.isTriggered(ctx)
        if (theftTriggered) {
            val key = "${AntiTheftManager.title(ctx)}|${AntiTheftManager.phone(ctx)}|${AntiTheftManager.message(ctx)}|${AntiTheftManager.accentColor(ctx)}|${AntiTheftManager.dimPercent(ctx)}|${AntiTheftManager.thresholdHours(ctx)}|${AntiTheftManager.ownerName(ctx)}|${surfaceW}x${surfaceH}"
            if (antiTheftBmp == null || antiTheftKey != key) {
                try { antiTheftBmp?.recycle() } catch (_: Throwable) {}
                antiTheftBmp = AntiTheftManager.renderStolenWallpaper(ctx, hudBitmap?.width ?: 720, hudBitmap?.height ?: 1280)
                antiTheftKey = key
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId)
                antiTheftBmp?.let { GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, it, 0) }
            }
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glDisable(GLES20.GL_BLEND)
            drawHudQuad()
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
            return
        } else if (antiTheftBmp != null) {
            try { antiTheftBmp?.recycle() } catch (_: Throwable) {}
            antiTheftBmp = null
            antiTheftKey = ""
            lastHudDrawMs = 0L
        }

        if (mp?.isPlaying == false && visible) {
            try { mp?.start() } catch (_: Throwable) { ensureMediaPlayer() }
        }

        if (frameAvailable) {
            frameAvailable = false
            try {
                videoSt?.updateTexImage()
                videoSt?.getTransformMatrix(stMatrix)
            } catch (_: Throwable) {}
        }

        // Re-render HackerWall transparent HUD ~12 fps (all agents, battery, CPU, RAM, net, clock stay live!)
        val nowMs = System.currentTimeMillis()
        val bmp = hudBitmap
        val cv = hudCanvas
        if (bmp != null && cv != null && nowMs - lastHudDrawMs >= 80L) {
            lastHudDrawMs = nowMs
            wall.videoOverlayMode = true
            wall.draw(cv)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        }

        // Layer 1: Full-bleed looping video
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glDisable(GLES20.GL_BLEND)
        drawVideoQuad()

        // Layer 2: Premultiplied-alpha live HackerWall HUD on top of video
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        drawHudQuad()

        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun drawVideoQuad() {
        GLES20.glUseProgram(videoProg)
        val aPos = GLES20.glGetAttribLocation(videoProg, "aPos")
        val aTex = GLES20.glGetAttribLocation(videoProg, "aTex")
        val uMat = GLES20.glGetUniformLocation(videoProg, "uTexMatrix")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadVerts)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, videoUvs)
        GLES20.glUniformMatrix4fv(uMat, 1, false, stMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun drawHudQuad() {
        GLES20.glUseProgram(hudProg)
        val aPos = GLES20.glGetAttribLocation(hudProg, "aPos")
        val aTex = GLES20.glGetAttribLocation(hudProg, "aTex")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quadVerts)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, hudUvs)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, hudTexId)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun createProgram(vs: String, fs: String): Int {
        val v = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val f = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        if (v == 0 || f == 0) return 0
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val st = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, st, 0)
        GLES20.glDeleteShader(v)
        GLES20.glDeleteShader(f)
        if (st[0] == 0) {
            GLES20.glDeleteProgram(p)
            return 0
        }
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val st = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, st, 0)
        if (st[0] == 0) {
            GLES20.glDeleteShader(s)
            return 0
        }
        return s
    }

    private fun floatBuf(arr: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(arr)
            position(0)
        }

    companion object {
        private const val VERT_SHADER = """
            attribute vec4 aPos;
            attribute vec2 aTex;
            varying vec2 vTex;
            void main() {
                gl_Position = aPos;
                vTex = aTex;
            }
        """

        private const val FRAG_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTex;
            uniform mat4 uTexMatrix;
            varying vec2 vTex;
            void main() {
                vec2 uv = (uTexMatrix * vec4(vTex, 0.0, 1.0)).xy;
                gl_FragColor = texture2D(uTex, uv);
            }
        """

        private const val FRAG_2D = """
            precision mediump float;
            uniform sampler2D uTex;
            varying vec2 vTex;
            void main() {
                gl_FragColor = texture2D(uTex, vTex);
            }
        """
    }
}
