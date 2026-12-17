package com.phoneuse.jarvis

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * What the screens tell Jarvis. Safe to call from the main thread; the drawing thread reads it every frame.
 */
class RobotDriver(val enter: Boolean = true) {
    @Volatile var mood: RobotMood = RobotMood.IDLE
    /** Microphone loudness while listening, 0..1. */
    @Volatile var level: Float = 0f
    internal val cues = ConcurrentLinkedQueue<RobotCue>()

    fun cue(c: RobotCue) {
        cues.add(c)
    }
}

/**
 * A transparent view that draws Jarvis on its own thread, once per display frame while it is on screen. Asleep and
 * still, he is drawn at a lower rate to save battery.
 */
class RobotView(context: Context, private val driver: RobotDriver) : TextureView(context), TextureView.SurfaceTextureListener {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var loop: Loop? = null

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        val t = HandlerThread("jarvis-draw").also { it.start() }
        thread = t
        val h = Handler(t.looper)
        handler = h
        h.post {
            val l = Loop(surface, driver)
            if (l.start(width, height)) loop = l
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        handler?.post { loop?.resize(width, height) }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        val h = handler
        val t = thread
        handler = null
        thread = null
        if (h != null && t != null) {
            h.post {
                loop?.stop()
                loop = null
            }
            t.quitSafely()
            runCatching { t.join(500) }
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    /** Lives on the drawing thread: the GL context, the brain and the frame callback. */
    private class Loop(private val surface: SurfaceTexture, private val driver: RobotDriver) : Choreographer.FrameCallback {
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private val renderer = RobotRenderer()
        private val brain = RobotBrain(driver.enter)
        private var running = false
        private var last = 0L
        private var skip = 0

        fun start(w: Int, h: Int): Boolean = try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize" }
            val config = chooseConfig(4) ?: chooseConfig(0) ?: error("no EGL config")
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext" }
            eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface" }
            check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent" }
            renderer.create()
            resize(w, h)
            // Start just off the edge of this view, whatever its width, and roll in.
            if (driver.enter) brain.cue(RobotCue.Enter)
            running = true
            Choreographer.getInstance().postFrameCallback(this)
            true
        } catch (e: Exception) {
            Log.w("Jarvis", "can't draw Jarvis: ${e.message}")
            stop()
            false
        }

        private fun chooseConfig(samples: Int): EGLConfig? {
            val attrs = mutableListOf(
                EGL14.EGL_RENDERABLE_TYPE, 0x40, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16,
            )
            if (samples > 0) attrs += listOf(EGL14.EGL_SAMPLE_BUFFERS, 1, EGL14.EGL_SAMPLES, samples)
            attrs += EGL14.EGL_NONE
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attrs.toIntArray(), 0, configs, 0, 1, count, 0) || count[0] == 0) return null
            return configs[0]
        }

        fun resize(w: Int, h: Int) {
            renderer.resize(w, h)
            brain.roam = RobotScene.roam(renderer.aspect)
        }

        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            Choreographer.getInstance().postFrameCallback(this)
            val dt = if (last == 0L) 1f / 60f else (frameTimeNanos - last) / 1e9f
            // Asleep: every other frame is enough for slow breathing.
            if (driver.mood == RobotMood.SLEEPING && brain.mood == RobotMood.SLEEPING && skip++ % 2 == 1) return
            last = frameTimeNanos
            brain.setMood(driver.mood)
            brain.level = driver.level
            while (true) brain.cue(driver.cues.poll() ?: break)
            val pose = brain.step(dt)
            try {
                renderer.draw(pose)
                EGL14.eglSwapBuffers(display, eglSurface)
            } catch (e: Exception) {
                Log.w("Jarvis", "draw failed: ${e.message}")
                stop()
            }
        }

        fun stop() {
            running = false
            Choreographer.getInstance().removeFrameCallback(this)
            if (display != EGL14.EGL_NO_DISPLAY) {
                if (context != EGL14.EGL_NO_CONTEXT && eglSurface != EGL14.EGL_NO_SURFACE) {
                    runCatching { renderer.release() }
                }
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                // No eglTerminate: the display is shared with the app's own drawing.
                EGL14.eglReleaseThread()
            }
            display = EGL14.EGL_NO_DISPLAY
            context = EGL14.EGL_NO_CONTEXT
            eglSurface = EGL14.EGL_NO_SURFACE
        }
    }
}
