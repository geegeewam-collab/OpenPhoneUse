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
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the screens tell Jarvis. Safe to call from the main thread; the drawing thread reads it every frame.
 */
class RobotDriver(val enter: Boolean = true) {
    /** His room, when he is at home; null draws him alone on nothing. The clock runs by itself. */
    @Volatile var room: RoomState? = null
    /** How much of the view, from the bottom, something covers (the message box, the keyboard, the chat): 0..1. */
    @Volatile var covered: Float = -1f
    /** In a conversation: he goes to the dark corner and projects it, [beam] strong (0..1). */
    @Volatile var chat = false
    @Volatile var beam = 0f
    /** The room as it is at rest, worth keeping as the picture to open with. */
    @Volatile var restful = false
    /** The first picture is on the screen. */
    val drawn = MutableStateFlow(false)
    /** Where he stands and how he is framed, from the last frame drawn; for taps. */
    @Volatile internal var x = 0f
    @Volatile internal var z = 0f
    @Volatile internal var camera: RoomCamera? = null

    @Volatile var mood: RobotMood = RobotMood.IDLE
    /** Loudness, 0..1: of the microphone while listening, of his own voice while speaking. */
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
            // A whole room at a phone's full sharpness costs battery for nothing; its shapes are soft.
            val scale = if (driver.room == null) 1f else minOf(1f, ROOM_MAX_WIDTH / width.coerceAtLeast(1))
            val w = (width * scale).toInt().coerceAtLeast(1); val hh = (height * scale).toInt().coerceAtLeast(1)
            surface.setDefaultBufferSize(w, hh)
            val l = Loop(surface, driver, scale) { post { if (isAvailable && driver.restful) RoomStill.keep(context, this) } }
            if (l.start(w, hh)) loop = l
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        handler?.post {
            loop?.let {
                val w = (width * it.scale).toInt().coerceAtLeast(1); val h = (height * it.scale).toInt().coerceAtLeast(1)
                surface.setDefaultBufferSize(w, h)
                it.resize(w, h)
            }
        }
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
        driver.drawn.value = false
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private companion object {
        const val ROOM_MAX_WIDTH = 900f
    }

    /** Lives on the drawing thread: the GL context, the brain and the frame callback. */
    private class Loop(private val surface: SurfaceTexture, private val driver: RobotDriver, val scale: Float, private val onSettled: () -> Unit) : Choreographer.FrameCallback {
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private val renderer = RobotRenderer()
        private val brain = RobotBrain(driver.enter)
        private var running = false
        private var last = 0L
        private var began = 0L
        private var covered = -1f
        private var fast = 0f
        private val chat = Spring(-1f)
        private var beam = 0f
        private var frames = 0
        private var keepAt = 3f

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
            // Never faster than 60 a second; half that is enough while he only looks around or breathes in his sleep.
            val calm = driver.mood == brain.mood && (brain.mood == RobotMood.SLEEPING || (driver.room != null && brain.mood == RobotMood.IDLE)) && fast <= 0f
            if (dt < if (calm) 0.03f else 0.0155f) return
            last = frameTimeNanos
            if (began == 0L) began = frameTimeNanos
            fast -= dt
            brain.setMood(driver.mood)
            brain.level = driver.level
            val room = driver.room
            brain.atHome = room != null
            while (true) {
                brain.cue(driver.cues.poll() ?: break)
                fast = 2.5f
            }
            if (chat.value < 0f) {
                // Opened into a conversation, he is already there.
                chat.value = if (driver.chat) 1f else 0f
                if (driver.chat && room != null) brain.standAt(RoomScene.CORNER_X)
            }
            brain.projecting = driver.chat && room != null
            if (room != null) {
                val to = if (driver.chat) 1f else 0f
                if (kotlin.math.abs(to - chat.value) > 0.003f || kotlin.math.abs(driver.beam - beam) > 0.02f) fast = 0.5f
                chat.step(to, 7f, 5.2f, dt.coerceAtMost(0.05f))
                // The light comes on once he is there.
                val shine = if (driver.chat && chat.value > 0.85f) driver.beam else 0f
                beam += (shine - beam) * minOf(1f, dt * if (shine > beam) 2.4f else 5f)
                brain.beam = driver.beam
            }
            val pose = brain.step(dt)
            driver.x = pose.x; driver.z = pose.z
            try {
                if (room == null) {
                    renderer.draw(pose)
                } else {
                    // The picture follows the chat and the keyboard smoothly.
                    val goal = driver.covered.let { if (it < 0f) 0.16f else it }
                    if (covered < 0f) covered = goal
                    if (kotlin.math.abs(goal - covered) > 0.002f) fast = 0.4f
                    covered += (goal - covered) * minOf(1f, dt * 9f)
                    val cam = RoomCamera.frame(covered, renderer.aspect, chat.value.coerceIn(0f, 1f))
                    driver.camera = cam
                    val now = java.time.LocalTime.now()
                    val state = room.copy(hour = now.toNanoOfDay() / 3.6e12f)
                    renderer.drawRoom(pose, state, cam, (frameTimeNanos - began) / 1e9f, if (brain.mood == RobotMood.SPEAKING) driver.level else 0f, beam)
                }
                EGL14.eglSwapBuffers(display, eglSurface)
                if (++frames == 2) {
                    driver.drawn.value = true
                    Log.i("Jarvis", "JarvisStart room drawn ${android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()} ms after the process began")
                }
                val age = (frameTimeNanos - began) / 1e9f
                if (room != null && driver.restful && age > keepAt && chat.value < 0.01f) {
                    keepAt = age + 600f
                    onSettled()
                }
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
