package com.phoneuse.jarvis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** What one thing on his shelf stands for: a memory of its kind, or a word he was taught. */
enum class ThingKind { ME, PERSON, PLACE, HABIT, TODO, WORD }

/** One object on the shelf. [seed] varies its size and turn a little, so no two look stamped out. */
data class RoomThing(val kind: ThingKind, val seed: Int)

/** Everything the room shows: the time and weather outside, the phone's battery, and what he remembers. */
data class RoomState(
    /** Local time as a fraction of hours, 0..24. */
    val hour: Float = 20f,
    /** 0..1. */
    val battery: Float = 1f,
    val charging: Boolean = false,
    /** 0 clear .. 1 overcast. */
    val cloud: Float = 0.2f,
    /** 0 dry .. 1 pouring. */
    val rain: Float = 0f,
    /** Newest first; the shelf holds [RoomScene.SHELF_MAX]. */
    val things: List<RoomThing> = emptyList(),
    val month: RoomMonth = RoomMonth(),
    /** Things waiting for the user: envelopes in the letter holder, which glows. */
    val letters: Int = 0,
    /** The user can switch his lamp off. */
    val lampOn: Boolean = true,
)

/** The wall calendar: today, which weekday the month starts on (0 = Monday), its length, and the days with plans. */
data class RoomMonth(val day: Int = 1, val first: Int = 0, val length: Int = 31, val busy: Int = 0) {
    fun isBusy(d: Int): Boolean = busy ushr (d - 1) and 1 == 1
}

/** What a tap in the room landed on. */
sealed interface RoomHit {
    data object Robot : RoomHit
    data object Window : RoomHit
    data object Lamp : RoomHit
    data object Clock : RoomHit
    data object Calendar : RoomHit
    data object Dial : RoomHit
    data object Notebooks : RoomHit
    data object Letters : RoomHit
    data object Shelf : RoomHit
    data class Thing(val index: Int) : RoomHit
    data object Nothing : RoomHit
}

/**
 * Triangles that carry their own colour: position (3) and premultiplied colour with opacity (4) per corner. Opacity 0
 * with a colour adds light. Reused from frame to frame.
 */
class Paint {
    var data = FloatArray(7 * 1024)
        private set
    var idx = IntArray(6 * 1024)
        private set
    var vertices = 0
        private set
    var indices = 0
        private set

    fun clear() { vertices = 0; indices = 0 }

    fun v(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float, a: Float = 1f): Int {
        val at = vertices * 7
        if (at + 7 > data.size) data = data.copyOf(data.size * 2)
        data[at] = x; data[at + 1] = y; data[at + 2] = z
        data[at + 3] = r; data[at + 4] = g; data[at + 5] = b; data[at + 6] = a
        return vertices++
    }

    fun tri(a: Int, b: Int, c: Int) {
        if (indices + 3 > idx.size) idx = idx.copyOf(idx.size * 2)
        idx[indices++] = a; idx[indices++] = b; idx[indices++] = c
    }

    fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a, b, c); tri(a, c, d) }
}

/** How the room is framed: half the height of the view in body units at him, a shift of the picture, and how far along. */
class RoomCamera(val half: Float, val shift: Float, val pan: Float = 0f) {
    companion object {
        /** How tall he stands and where his feet are, as parts of the view's height, when [free] of it is not covered. */
        private fun home(free: Float) = min(0.315f, free * 0.62f) to free * 0.9f
        private fun corner(free: Float) = min(0.235f, free * 0.3f) to free * 0.985f

        /**
         * Frames him in the part of the screen nothing covers. [covered] is how much of the height, from the bottom,
         * the message box, the keyboard or a sheet takes up. [chat] moves from his room (0) to the corner where he
         * projects a conversation (1): the picture slides along with him, and he stands lower and smaller.
         */
        fun frame(covered: Float, aspect: Float, chat: Float = 0f): RoomCamera {
            val free = 1f - covered.coerceIn(0f, 0.85f)
            val (t0, f0) = home(free); val (t1, f1) = corner(free)
            val tall = t0 + (t1 - t0) * chat
            val feet = f0 + (f1 - f0) * chat
            // On a wide screen the height decides; on a narrow one the things on the walls do.
            val half = max(4.9f / tall / 2f, 3.5f / aspect.coerceAtLeast(0.2f) * (1f - covered * 0.6f) * (1f - chat))
            val pan = RoomScene.CORNER_X * chat
            val f = Mat4.point(RoomScene.viewProj(aspect, RoomCamera(half, 0f, pan)), pan, RobotMesh.FLOOR_Y, 0f)
            return RoomCamera(half, (1f - 2f * feet) - f[1] / f[3], pan)
        }

        /** In the corner, where the space above his head ends, as a part of the view's height. */
        fun headTop(covered: Float): Float {
            val free = 1f - covered.coerceIn(0f, 0.85f)
            val (tall, feet) = corner(free)
            return feet - tall * 1.03f
        }
    }
}

/**
 * Jarvis's room: one curved shell of wall and floor, a round window with the real sky in it, a shelf that fills with
 * what he learns, a dock in the floor and a single orange light. Colours are worked out here for the phone and for the
 * test picture alike, so what a test draws is what the phone draws.
 */
object RoomScene {
    const val SHELF_MAX = 12
    private const val FLOOR = RobotMesh.FLOOR_Y
    private const val WALL_Z = -5.2f
    private const val COVE_R = 2.6f
    private const val WALL_TOP = 21f
    private const val LEFT_END = 11f
    private const val RIGHT_END = 19f

    /** The dark end of his home, past the shelf, where he shows conversations. */
    const val CORNER_X = 11f
    val CORNER_SPOT = floatArrayOf(CORNER_X, 0f)

    private const val WIN_X = -1.75f
    private const val WIN_Y = 5.05f
    private const val WIN_R = 1.5f
    private val WIN_Z = wallZ(WIN_X - WIN_R) + 0.06f

    private const val SHELF_X = 2.6f
    private const val SHELF_W = 2.4f
    private const val SHELF_D = 0.62f
    private const val PER_SHELF = 6
    private val SHELF_Y = floatArrayOf(1.05f, 2.35f)
    private val SHELF_Z = wallZ(SHELF_X) + 0.36f

    private const val CLOCK_X = -2.95f
    private const val CLOCK_Y = 1.75f
    private const val CLOCK_R = 0.82f
    private val CLOCK_Z = wallZ(CLOCK_X - CLOCK_R) + 0.1f

    private const val CAL_X = 2.05f
    private const val CAL_Y = 5.15f
    private const val CAL_W = 2.5f
    private const val CAL_H = 2.75f
    private val CAL_Z = wallZ(CAL_X + CAL_W / 2) + 0.12f

    // Under the clock: the dial that opens the settings, and the holder for letters.
    private const val DIAL_X = -3.3f
    private const val DIAL_Y = 0.2f
    private const val DIAL_R = 0.33f
    private val DIAL_Z = wallZ(DIAL_X - DIAL_R) + 0.1f
    private const val MAIL_X = -2.3f
    private const val MAIL_Y = 0.12f
    private val MAIL_Z = wallZ(MAIL_X - 0.4f) + 0.26f

    /** The notebooks on the floor: past conversations. */
    private val BOOKS = floatArrayOf(-2.75f, FLOOR, -2.7f)

    private val LAMP = floatArrayOf(2.75f, FLOOR + 0.46f, -3.1f)
    private const val LAMP_R = 0.46f

    /** Where he likes to be: his dock, the window, the shelf. */
    val WINDOW_SPOT = floatArrayOf(-1.5f, 0f)
    val SHELF_SPOT = floatArrayOf(0.7f, 0f)

    private const val FOV = (30.0 * PI / 180.0).toFloat()

    /** The wall bends gently around the middle of the room and runs straight after that. */
    private fun wallZ(x: Float) = WALL_Z + min(0.03f * x * x, 0.48f + 0.03f * (abs(x) - 4f)).let { if (abs(x) < 4f) 0.03f * x * x else it }

    fun eye(cam: RoomCamera): FloatArray = floatArrayOf(cam.pan, 2.4f, cam.half / tan(FOV / 2f))

    fun viewProj(aspect: Float, cam: RoomCamera): FloatArray {
        val e = eye(cam)
        val view = Mat4.lookAt(e, floatArrayOf(cam.pan, 0.9f, 0f), floatArrayOf(0f, 1f, 0f))
        val p = Mat4.mul(Mat4.perspective(FOV, aspect, max(2f, e[2] * 0.35f), e[2] + 14f), view)
        return Mat4.mul(Mat4.translate(0f, cam.shift, 0f), p)
    }

    // ---- light --------------------------------------------------------------------------------------------------

    /** The sky and what it does to the room at one time of day. */
    class Sky(val top: FloatArray, val horizon: FloatArray, val light: FloatArray, val ambient: FloatArray, val lamp: Float, val stars: Float)

    private class Key(
        val h: Float, val top: FloatArray, val hor: FloatArray, val light: FloatArray, val amb: FloatArray, val lamp: Float, val stars: Float,
    )

    private fun c(r: Int, g: Int, b: Int) = floatArrayOf(r / 255f, g / 255f, b / 255f)
    private fun f(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b)

    /** Nairobi's day: sunrise about half past six and sunset a little after half past six all year. */
    private val KEYS = listOf(
        Key(0f, c(9, 13, 30), c(24, 32, 60), f(0.16f, 0.2f, 0.34f), f(0.125f, 0.13f, 0.165f), 1f, 1f),
        Key(5.4f, c(11, 16, 36), c(38, 44, 74), f(0.18f, 0.22f, 0.36f), f(0.13f, 0.135f, 0.168f), 1f, 0.9f),
        Key(6.2f, c(52, 66, 110), c(214, 142, 110), f(0.6f, 0.46f, 0.42f), f(0.17f, 0.15f, 0.16f), 0.8f, 0.15f),
        Key(6.9f, c(112, 146, 186), c(255, 202, 150), f(1.25f, 0.95f, 0.66f), f(0.3f, 0.27f, 0.24f), 0.5f, 0f),
        Key(9f, c(104, 158, 208), c(205, 226, 236), f(1.5f, 1.42f, 1.28f), f(0.4f, 0.385f, 0.36f), 0.35f, 0f),
        Key(13f, c(88, 148, 206), c(198, 222, 236), f(1.6f, 1.54f, 1.42f), f(0.44f, 0.425f, 0.4f), 0.3f, 0f),
        Key(16.6f, c(102, 150, 196), c(240, 216, 176), f(1.5f, 1.28f, 1f), f(0.37f, 0.345f, 0.31f), 0.4f, 0f),
        Key(18.3f, c(86, 88, 138), c(255, 146, 74), f(1.25f, 0.68f, 0.38f), f(0.23f, 0.19f, 0.17f), 0.7f, 0f),
        Key(19f, c(30, 36, 76), c(138, 84, 96), f(0.38f, 0.3f, 0.4f), f(0.16f, 0.148f, 0.168f), 0.95f, 0.45f),
        Key(20.2f, c(11, 16, 38), c(34, 40, 72), f(0.19f, 0.23f, 0.38f), f(0.13f, 0.135f, 0.168f), 1f, 1f),
        Key(24f, c(9, 13, 30), c(24, 32, 60), f(0.16f, 0.2f, 0.34f), f(0.125f, 0.13f, 0.165f), 1f, 1f),
    )

    fun sky(s: RoomState): Sky {
        val h = ((s.hour % 24f) + 24f) % 24f
        val i = KEYS.indexOfLast { it.h <= h }.coerceIn(0, KEYS.size - 2)
        val a = KEYS[i]; val b = KEYS[i + 1]
        val t = ((h - a.h) / (b.h - a.h)).coerceIn(0f, 1f)
        val grey = (s.cloud * 0.55f + s.rain * 0.45f).coerceIn(0f, 1f)
        fun mix(x: FloatArray, y: FloatArray, mute: Float): FloatArray {
            val o = FloatArray(3) { x[it] + (y[it] - x[it]) * t }
            val l = (o[0] * 0.3f + o[1] * 0.55f + o[2] * 0.15f) * 0.82f
            for (k in 0..2) o[k] += (l * (if (k == 2) 1.08f else 1f) - o[k]) * mute
            return o
        }
        val light = mix(a.light, b.light, grey * 0.7f).also { for (k in 0..2) it[k] *= 1f - 0.45f * grey }
        val amb = mix(a.amb, b.amb, grey * 0.5f).also { for (k in 0..2) it[k] *= 1f - 0.15f * grey }
        return Sky(
            mix(a.top, b.top, grey * 0.85f), mix(a.hor, b.hor, grey * 0.8f), light, amb,
            min(1f, a.lamp + (b.lamp - a.lamp) * t + 0.2f * grey), (a.stars + (b.stars - a.stars) * t) * (1f - grey),
        )
    }

    /** How strong his lamp burns: brighter after dark, dimmer as the battery runs down. */
    fun lampPower(s: RoomState, sky: Sky = sky(s)): Float = sky.lamp * (0.22f + 0.78f * s.battery.coerceIn(0f, 1f)) * if (s.lampOn) 1f else 0.03f

    private val ORANGE = RobotScene.ORANGE
    private val PLASTER = floatArrayOf(0.88f, 0.845f, 0.785f)

    /** The light on a surface of colour [col] at p facing n, into [out]. */
    private fun light(
        px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, col: FloatArray, sky: Sky, lamp: Float, out: FloatArray,
    ) {
        // Daylight comes in through the window as from a soft round area light.
        var dx = WIN_X - px; var dy = WIN_Y - py; var dz = WIN_Z + 1.6f - pz
        var d2 = dx * dx + dy * dy + dz * dz
        var inv = 1f / sqrt(d2)
        val win = max(0f, (nx * dx + ny * dy + nz * dz) * inv * 0.75f + 0.25f) * 1.5f / (1f + 0.055f * d2)
        // The lamp: a small warm pool that wraps around.
        dx = LAMP[0] - px; dy = LAMP[1] + 0.25f - py; dz = LAMP[2] + 0.2f - pz
        d2 = dx * dx + dy * dy + dz * dz
        inv = 1f / sqrt(d2)
        val lam = max(0f, (nx * dx + ny * dy + nz * dz) * inv * 0.7f + 0.3f) * 1.9f / (1f + 0.42f * d2) * lamp
        val hemi = 0.72f + 0.28f * ny
        out[0] = soft(col[0] * (sky.ambient[0] * hemi + sky.light[0] * win * 0.36f + lam * 1f))
        out[1] = soft(col[1] * (sky.ambient[1] * hemi + sky.light[1] * win * 0.36f + lam * 0.47f))
        out[2] = soft(col[2] * (sky.ambient[2] * hemi + sky.light[2] * win * 0.36f + lam * 0.1f))
    }

    /** How much of the room's light reaches along the wall to [x]: the far end stays dark, like a small cinema. */
    fun daylight(x: Float): Float {
        val t = ((x - 4.2f) / 5f).coerceIn(0f, 1f)
        return 1f - 0.72f * t * t * (3f - 2f * t)
    }

    /** Keeps bright spots from clipping hard. */
    private fun soft(v: Float): Float = if (v < 0.6f) v else 0.6f + 0.4f * (1f - exp(-(v - 0.6f) / 0.4f))

    /** What the room's light does to him: how much of his own studio light is left, and the lamp's warmth from his right. */
    class OnRobot(val tint: FloatArray, val lamp: FloatArray)

    fun onRobot(s: RoomState, x: Float = 0f): OnRobot {
        val k = sky(s)
        // Away from the lamp and the window he is lit a little by what he projects himself.
        val here = (daylight(x) - 0.28f) / 0.72f
        val lamp = lampPower(s, k) * here
        val day = here * (k.ambient[1] - 0.13f) / 0.29f
        val b = 0.42f + 0.16f * (1f - here) + 0.53f * day.coerceIn(0f, 1f)
        val warm = 0.5f * lamp
        return OnRobot(
            floatArrayOf(b * (1f + 0.1f * lamp), b, b * (1.06f - 0.12f * lamp)),
            floatArrayOf(warm, warm * 0.47f, warm * 0.1f),
        )
    }

    // ---- the shell ----------------------------------------------------------------------------------------------

    /** The colour of what he projects. */
    private val WARM = floatArrayOf(1f, 0.66f, 0.3f)

    private const val COLS = 84
    private val ROWS_FLOOR = 18
    private val ROWS_COVE = 12
    private val ROWS_WALL = 30

    /** Works out his shape and the room ahead of the first picture, away from the thread that draws. */
    fun prepare() {
        for (part in Part.entries) RobotMesh.of(part)
        val s = RoomState(12f, 1f, false, 0f, 0f, ThingKind.entries.mapIndexed { i, k -> RoomThing(k, i) })
        paintStill(s, Paint())
        paintMoving(s, 0f, Paint(), Paint())
    }

    /** The shell's points and normals, once: x, y, z, nx, ny, nz. */
    private val shell: FloatArray by lazy {
        val rows = ROWS_FLOOR + ROWS_COVE + ROWS_WALL
        val out = FloatArray((rows + 1) * (COLS + 1) * 6)
        var k = 0
        for (r in 0..rows) for (i in 0..COLS) {
            val u = i.toFloat() / COLS * 2f - 1f
            val x = (if (u < 0f) LEFT_END else RIGHT_END) * (0.36f * u + 0.64f * u * u * u)
            val y: Float; val z: Float; val ny: Float; val nz: Float
            when {
                r <= ROWS_FLOOR -> {
                    val t = r.toFloat() / ROWS_FLOOR
                    y = FLOOR; z = 20f + (WALL_Z + COVE_R - 20f) * t; ny = 1f; nz = 0f
                }
                r <= ROWS_FLOOR + ROWS_COVE -> {
                    val a = (r - ROWS_FLOOR).toFloat() / ROWS_COVE * PI.toFloat() / 2f
                    y = FLOOR + COVE_R * (1f - cos(a)); z = WALL_Z + COVE_R * (1f - sin(a)); ny = cos(a); nz = sin(a)
                }
                else -> {
                    val t = (r - ROWS_FLOOR - ROWS_COVE).toFloat() / ROWS_WALL
                    y = FLOOR + COVE_R + (WALL_TOP - FLOOR - COVE_R) * t; z = WALL_Z; ny = 0f; nz = 1f
                }
            }
            val bend = if (r <= ROWS_FLOOR) 0f else (wallZ(x) - WALL_Z) * (1f - ny)
            val nx = (if (abs(x) < 4f) -0.06f * x else if (x > 0f) -0.03f else 0.03f) * (1f - ny)
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            out[k++] = x; out[k++] = y; out[k++] = z + bend; out[k++] = nx / l; out[k++] = ny / l; out[k++] = nz / l
        }
        out
    }

    private fun paintShell(p: Paint, sky: Sky, lamp: Float) {
        val s = shell
        val o = FloatArray(3)
        val base = p.vertices
        val n = s.size / 6
        for (i in 0 until n) {
            val k = i * 6
            light(s[k], s[k + 1], s[k + 2], s[k + 3], s[k + 4], s[k + 5], PLASTER, sky, lamp, o)
            // A little darker in the bend and towards the ceiling.
            val high = (1f - 0.3f * ((s[k + 1] - 5f) / 8f).coerceIn(0f, 1f)) * daylight(s[k])
            p.v(s[k], s[k + 1], s[k + 2], o[0] * high, o[1] * high, o[2] * high)
        }
        val rows = ROWS_FLOOR + ROWS_COVE + ROWS_WALL
        for (r in 0 until rows) for (i in 0 until COLS) {
            val a = base + r * (COLS + 1) + i
            p.quad(a, a + 1, a + COLS + 2, a + COLS + 1)
        }
    }

    // ---- solid things -------------------------------------------------------------------------------------------

    /** A lit solid: [m] places the mesh, [glow] is light of its own. */
    private fun solid(p: Paint, mesh: Mesh, m: FloatArray, col: FloatArray, glow: FloatArray, sky: Sky, lamp: Float, shade: Float = 1f) {
        val o = FloatArray(3)
        val base = p.vertices
        for (i in 0 until mesh.vertexCount) {
            val w = Mat4.point(m, mesh.pos[i * 3], mesh.pos[i * 3 + 1], mesh.pos[i * 3 + 2])
            val d = Mat4.direction(m, mesh.nrm[i * 3], mesh.nrm[i * 3 + 1], mesh.nrm[i * 3 + 2])
            light(w[0], w[1], w[2], d[0], d[1], d[2], col, sky, lamp, o)
            val a = mesh.ao[i] * shade
            val g = 0.74f + 0.26f * max(d[2], 0f) + 0.06f * d[1]
            p.v(w[0], w[1], w[2], min(1f, o[0] * a + glow[0] * g), min(1f, o[1] * a + glow[1] * g), min(1f, o[2] * a + glow[2] * g))
        }
        var t = 0
        while (t < mesh.idx.size) { p.tri(base + mesh.idx[t], base + mesh.idx[t + 1], base + mesh.idx[t + 2]); t += 3 }
    }

    /** A torus in the x-y plane. */
    private fun torus(r: Float, tube: Float, around: Int, sides: Int): Mesh {
        val n = (around + 1) * (sides + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3)
        var k = 0
        for (j in 0..sides) for (i in 0..around) {
            val v = j.toFloat() / sides * 2f * PI.toFloat(); val u = i.toFloat() / around * 2f * PI.toFloat()
            pos[k * 3] = (r + tube * cos(v)) * cos(u); pos[k * 3 + 1] = (r + tube * cos(v)) * sin(u); pos[k * 3 + 2] = tube * sin(v)
            nrm[k * 3] = cos(v) * cos(u); nrm[k * 3 + 1] = cos(v) * sin(u); nrm[k * 3 + 2] = sin(v)
            k++
        }
        return Mesh(pos, nrm, FloatArray(n) { 1f }, grid(sides, around))
    }

    /** A solid turned from a profile of (radius, height) points around +Y, with flat-looking rings between them. */
    private fun turned(profile: List<Pair<Float, Float>>, around: Int = 20): Mesh {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        for (s in 0 until profile.size - 1) {
            val (r0, y0) = profile[s]; val (r1, y1) = profile[s + 1]
            val l = sqrt((r1 - r0) * (r1 - r0) + (y1 - y0) * (y1 - y0)).coerceAtLeast(1e-5f)
            val nr = (y1 - y0) / l; val ny = -(r1 - r0) / l
            val base = pos.size / 3
            for (i in 0..around) {
                val a = i.toFloat() / around * 2f * PI.toFloat()
                for ((r, y) in listOf(r0 to y0, r1 to y1)) {
                    pos += r * cos(a); pos += y; pos += r * sin(a)
                    nrm += nr * cos(a); nrm += ny; nrm += nr * sin(a)
                }
            }
            for (i in 0 until around) {
                val a = base + i * 2
                idx += a; idx += a + 1; idx += a + 3; idx += a; idx += a + 3; idx += a + 2
            }
        }
        return Mesh(pos.toFloatArray(), nrm.toFloatArray(), FloatArray(pos.size / 3) { 1f }, idx.toIntArray())
    }

    /** A box centred on the origin with a softened front edge. */
    private fun box(w: Float, h: Float, d: Float): Mesh {
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        fun face(a: FloatArray, b: FloatArray, c: FloatArray, e: FloatArray, n: FloatArray) {
            val base = pos.size / 3
            for (q in listOf(a, b, c, e)) { for (k in 0..2) pos += q[k]; for (k in 0..2) nrm += n[k] }
            for (k in intArrayOf(0, 1, 2, 0, 2, 3)) idx += base + k
        }
        val x = w / 2; val y = h / 2; val z = d / 2
        face(f(-x, y, z), f(x, y, z), f(x, y, -z), f(-x, y, -z), f(0f, 1f, 0f))
        face(f(-x, -y, z), f(x, -y, z), f(x, y, z), f(-x, y, z), f(0f, 0f, 1f))
        face(f(-x, -y, -z), f(x, -y, -z), f(x, -y, z), f(-x, -y, z), f(0f, -1f, 0f))
        face(f(x, -y, z), f(x, -y, -z), f(x, y, -z), f(x, y, z), f(1f, 0f, 0f))
        face(f(-x, -y, -z), f(-x, -y, z), f(-x, y, z), f(-x, y, -z), f(-1f, 0f, 0f))
        return Mesh(pos.toFloatArray(), nrm.toFloatArray(), FloatArray(pos.size / 3) { 1f }, idx.toIntArray())
    }

    /** A long shelf: a box with round ends, seen from above. */
    private fun slab(w: Float, h: Float, d: Float, seg: Int = 10): Mesh {
        val r = d / 2; val half = w / 2 - r
        val ring = ArrayList<Pair<Float, Float>>()
        for (i in 0..seg) { val a = -PI.toFloat() / 2 + PI.toFloat() * i / seg; ring += (half + r * cos(a)) to (r * sin(a)) }
        for (i in 0..seg) { val a = PI.toFloat() / 2 + PI.toFloat() * i / seg; ring += (-half + r * cos(a)) to (r * sin(a)) }
        val pos = ArrayList<Float>(); val nrm = ArrayList<Float>(); val idx = ArrayList<Int>()
        for (up in listOf(1f, -1f)) {
            val base = pos.size / 3
            pos += 0f; pos += up * h / 2; pos += 0f; nrm += 0f; nrm += up; nrm += 0f
            for ((x, z) in ring) { pos += x; pos += up * h / 2; pos += z; nrm += 0f; nrm += up; nrm += 0f }
            for (i in ring.indices) { idx += base; idx += base + 1 + i; idx += base + 1 + (i + 1) % ring.size }
        }
        val base = pos.size / 3
        for (i in ring.indices) {
            val (x, z) = ring[i]
            val cx = if (x > half) half else if (x < -half) -half else x
            val l = sqrt((x - cx) * (x - cx) + z * z).coerceAtLeast(1e-5f)
            for (y in listOf(-h / 2, h / 2)) { pos += x; pos += y; pos += z; nrm += (x - cx) / l; nrm += 0f; nrm += z / l }
        }
        for (i in ring.indices) {
            val a = base + i * 2; val b = base + (i + 1) % ring.size * 2
            idx += a; idx += b; idx += b + 1; idx += a; idx += b + 1; idx += a + 1
        }
        return Mesh(pos.toFloatArray(), nrm.toFloatArray(), FloatArray(pos.size / 3) { 1f }, idx.toIntArray())
    }

    private fun grid(rows: Int, cols: Int): IntArray {
        val out = IntArray(rows * cols * 6)
        var k = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c; val b = a + cols + 1
            out[k++] = a; out[k++] = b; out[k++] = a + 1; out[k++] = b; out[k++] = b + 1; out[k++] = a + 1
        }
        return out
    }

    private val rim by lazy { torus(WIN_R + 0.1f, 0.17f, 64, 14) }
    private val board by lazy { slab(SHELF_W, 0.1f, SHELF_D) }
    private val orb by lazy { RobotMesh.sphere(LAMP_R, 28, 20) }
    private val foot by lazy { turned(listOf(0f to 0.05f, 0.34f to 0.05f, 0.36f to 0f), 28) }
    private val face by lazy { turned(listOf(CLOCK_R to 0f, CLOCK_R to 0.07f, CLOCK_R - 0.04f to 0.1f, 0f to 0.1f), 48) }
    private val plate by lazy { box(CAL_W, CAL_H, 0.14f) }
    private val dockRing by lazy { torus(1.02f, 0.075f, 64, 10) }

    // The things on the shelf, each about 0.3 tall, standing on y = 0.
    private val bead by lazy { RobotMesh.sphere(0.13f, 16, 12) }
    private val pebble by lazy { RobotMesh.sphere(0.15f, 18, 12) }
    private val hoop by lazy { torus(0.115f, 0.045f, 24, 10) }
    private val hill by lazy { turned(listOf(0.17f to 0f, 0.15f to 0.05f, 0.03f to 0.3f, 0f to 0.31f), 20) }
    private val drum by lazy { turned(listOf(0.12f to 0f, 0.12f to 0.24f, 0.1f to 0.26f, 0f to 0.26f), 20) }
    private val block by lazy { box(0.22f, 0.22f, 0.22f) }
    private val small by lazy { RobotMesh.sphere(0.075f, 14, 10) }

    private fun thingAt(i: Int): FloatArray {
        // The lower shelf first, from the middle out, so a young shelf looks placed rather than empty.
        val order = intArrayOf(2, 4, 1, 3, 5, 0)
        val slot = order[i % PER_SHELF]
        val row = i / PER_SHELF
        val span = SHELF_W - 0.5f
        return floatArrayOf(SHELF_X - span / 2 + span * slot / (PER_SHELF - 1), SHELF_Y[row] + 0.05f, SHELF_Z + 0.04f)
    }

    private val THING_COLORS = mapOf(
        ThingKind.ME to c(232, 214, 184), ThingKind.PERSON to c(214, 186, 150), ThingKind.PLACE to c(186, 112, 76),
        ThingKind.HABIT to c(206, 158, 96), ThingKind.TODO to c(120, 92, 74), ThingKind.WORD to c(255, 150, 40),
    )

    private fun paintThing(p: Paint, thing: RoomThing, i: Int, pulse: Float, sky: Sky, lamp: Float) {
        val at = thingAt(i)
        val h = (thing.seed * 2654435761L ushr 7).toInt()
        val size = 1.08f + 0.2f * ((h and 255) / 255f)
        val turn = ((h shr 8) and 255) / 255f * 1.4f - 0.7f
        val col = THING_COLORS.getValue(thing.kind)
        // Each glows from inside.
        val g = (if (thing.kind == ThingKind.WORD) 0.5f else 0.24f) * pulse
        val glow = floatArrayOf(ORANGE[0] * g, ORANGE[1] * g, 0.02f * g)
        fun put(mesh: Mesh, dy: Float) =
            solid(p, mesh, Mat4.chain(Mat4.translate(at[0], at[1], at[2]), Mat4.scale(size), Mat4.translate(0f, dy, 0f), Mat4.rotY(turn)), col, glow, sky, lamp)
        when (thing.kind) {
            ThingKind.ME -> put(pebble, 0.15f)
            // A person is a small figure of his own kind: a ring with a head on it.
            ThingKind.PERSON -> { put(hoop, 0.16f); put(small, 0.38f) }
            ThingKind.PLACE -> put(hill, 0f)
            ThingKind.HABIT -> put(drum, 0f)
            ThingKind.TODO -> put(block, 0.11f)
            ThingKind.WORD -> put(bead, 0.13f)
        }
    }

    // ---- outside ------------------------------------------------------------------------------------------------

    /** The window's glass, in its own -1..1 square, drawn [layer] steps in front of the last. */
    private class Glass(val p: Paint, val layer: Float) {
        fun v(x: Float, y: Float, r: Float, g: Float, b: Float, a: Float): Int =
            p.v(WIN_X + x * WIN_R, WIN_Y + y * WIN_R, WIN_Z + layer * 0.012f, r, g, b, a)
    }

    private fun edge(x: Float, y: Float): Float = ((1f - sqrt(x * x + y * y)) / 0.14f).coerceIn(0f, 1f)

    private fun paintSky(p: Paint, sky: Sky) {
        val g = Glass(p, 0f)
        val rings = 14; val seg = 44
        val base = p.vertices
        for (r in 0..rings) for (i in 0..seg) {
            val rr = r.toFloat() / rings * 1.02f
            val a = i.toFloat() / seg * 2f * PI.toFloat()
            val x = rr * cos(a); val y = rr * sin(a)
            val t = ((y + 0.55f) / 1.35f).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
            // The reveal of a thick wall: a shaded lip around the glass.
            val lip = 0.72f + 0.28f * ((1.02f - rr) / 0.1f).coerceIn(0f, 1f)
            g.v(x, y, (sky.horizon[0] + (sky.top[0] - sky.horizon[0]) * t) * lip, (sky.horizon[1] + (sky.top[1] - sky.horizon[1]) * t) * lip,
                (sky.horizon[2] + (sky.top[2] - sky.horizon[2]) * t) * lip, 1f)
        }
        for (r in 0 until rings) for (i in 0 until seg) {
            val a = base + r * (seg + 1) + i
            p.quad(a, a + 1, a + seg + 2, a + seg + 1)
        }
    }

    /** A soft round spot on the glass; [add] makes it light rather than cover. */
    private fun spot(g: Glass, x: Float, y: Float, rx: Float, ry: Float, col: FloatArray, a: Float, hard: Float, add: Boolean = false) {
        val seg = 20
        val am = a * edge(x, y)
        val mid = g.v(x, y, col[0] * am, col[1] * am, col[2] * am, if (add) 0f else am)
        val radii = if (hard >= 1f) floatArrayOf(0.94f, 1f) else floatArrayOf(max(0.05f, hard), (1f + hard) / 2f, 1f)
        val alphas = if (hard >= 1f) floatArrayOf(1f, 0f) else floatArrayOf(1f, 0.36f, 0f)
        var prev = IntArray(0)
        for (k in radii.indices) {
            val ring = IntArray(seg + 1) { i ->
                val an = i.toFloat() / seg * 2f * PI.toFloat()
                val px = x + rx * radii[k] * cos(an); val py = y + ry * radii[k] * sin(an)
                val al = a * alphas[k] * edge(px, py)
                g.v(px, py, col[0] * al, col[1] * al, col[2] * al, if (add) 0f else al)
            }
            for (i in 0 until seg) if (k == 0) g.p.tri(mid, ring[i], ring[i + 1]) else g.p.quad(prev[i], prev[i + 1], ring[i + 1], ring[i])
            prev = ring
        }
    }

    /** The city: (left edge, height) steps across the glass, with one round tower that has a saucer on top. */
    private val CITY = listOf(
        -1f to -0.62f, -0.86f to -0.5f, -0.74f to -0.56f, -0.66f to -0.3f, -0.52f to -0.42f, -0.4f to -0.52f, -0.32f to -0.22f,
        -0.19f to -0.46f, -0.08f to -0.38f, 0.03f to -0.55f, 0.36f to -0.44f, 0.47f to -0.34f, 0.6f to -0.5f, 0.7f to -0.4f, 0.84f to -0.56f, 1f to -0.56f,
    )

    private fun paintOutside(p: Paint, s: RoomState, sky: Sky, t: Float) {
        val h = ((s.hour % 24f) + 24f) % 24f
        val stars = Glass(p, 1f)
        if (sky.stars > 0.02f) {
            var seed = 7
            repeat(26) {
                seed = seed * 1103515245 + 12345
                val x = ((seed ushr 8) and 1023) / 1023f * 1.8f - 0.9f
                seed = seed * 1103515245 + 12345
                val y = ((seed ushr 8) and 1023) / 1023f * 1.1f - 0.15f
                val tw = 0.55f + 0.45f * sin(t * (0.8f + it % 5 * 0.35f) + it)
                val a = sky.stars * tw * edge(x, y) * 0.9f
                val r = 0.009f + (it % 4) * 0.003f
                val q = intArrayOf(stars.v(x - r, y, a, a, a, 0f), stars.v(x, y - r, a, a, a, 0f), stars.v(x + r, y, a, a, a, 0f), stars.v(x, y + r, a, a, a, 0f))
                p.quad(q[0], q[1], q[2], q[3])
            }
        }
        val clear = 1f - 0.75f * max(s.cloud - 0.35f, 0f) / 0.65f - 0.5f * s.rain
        val disc = Glass(p, 2f)
        if (h in 6f..19f) {
            // The sun climbs on the left in the morning and goes down on the right.
            val u = (h - 6.2f) / 12.4f
            val x = -0.72f + 1.44f * u; val y = -0.5f + 1.08f * sin(PI.toFloat() * u.coerceIn(0f, 1f))
            val low = 1f - ((y + 0.4f) / 0.7f).coerceIn(0f, 1f)
            val col = floatArrayOf(1f, 0.95f - 0.3f * low, 0.8f - 0.52f * low)
            val a = clear.coerceIn(0f, 1f)
            spot(disc, x, y, 0.55f, 0.55f, col, 0.35f * a, 0.1f, add = true)
            spot(disc, x, y, 0.13f, 0.13f, col, a, 1f)
        } else {
            val u = ((h + 24f - 18.5f) % 24f) / 12f
            val x = -0.6f + 1.2f * u; val y = -0.1f + 0.62f * sin(PI.toFloat() * u.coerceIn(0f, 1f))
            val a = clear.coerceIn(0f, 1f)
            spot(disc, x, y, 0.42f, 0.42f, floatArrayOf(0.5f, 0.56f, 0.7f), 0.2f * a, 0.1f, add = true)
            spot(disc, x, y, 0.12f, 0.12f, floatArrayOf(0.93f, 0.92f, 0.86f), a, 1f)
        }
        val clouds = Glass(p, 3f)
        val count = (s.cloud * 7f + s.rain * 3f).toInt().coerceIn(0, 9)
        val cc = FloatArray(3) { min(1f, sky.horizon[it] * 0.55f + sky.light[it] * 0.32f + 0.05f) }
        for (i in 0 until count) {
            val drift = ((i * 0.61f + t * (0.006f + 0.002f * (i % 3))) % 1f) * 2.6f - 1.3f
            val y = 0.02f + (i * 0.37f % 1f) * 0.62f
            spot(clouds, drift, y, 0.42f, 0.11f, cc, 0.5f, 0.25f)
            spot(clouds, drift + 0.16f, y + 0.06f, 0.26f, 0.12f, cc, 0.45f, 0.25f)
        }
        // The skyline, in the haze of the hour, with lit windows after dark.
        val far = Glass(p, 4f)
        val night = 1f - ((sky.ambient[1] - 0.135f) / 0.2f).coerceIn(0f, 1f)
        val wall = FloatArray(3) { (sky.horizon[it] * 0.42f + sky.top[it] * 0.12f) * (1f - 0.35f * night) }
        fun tower(x0: Float, x1: Float, top: Float, col: FloatArray, layer: Glass) {
            val steps = max(2, ((x1 - x0) / 0.03f).toInt())
            var a0 = -1; var b0 = -1
            for (k in 0..steps) {
                val x = x0 + (x1 - x0) * k / steps
                val lim = sqrt(max(0f, 1f - x * x)) * 1.01f
                val a = layer.v(x, -lim, col[0], col[1], col[2], 1f)
                val b = layer.v(x, min(max(top, -lim), lim), col[0], col[1], col[2], 1f)
                if (k > 0) p.quad(a0, a, b, b0)
                a0 = a; b0 = b
            }
        }
        for (i in 0 until CITY.size - 1) tower(CITY[i].first, CITY[i + 1].first, CITY[i].second, FloatArray(3) { wall[it] * (0.86f + 0.07f * (i % 3)) }, far)
        val near = Glass(p, 5f)
        val dark = FloatArray(3) { wall[it] * 0.7f }
        fun band(x0: Float, x1: Float, y0: Float, y1: Float) {
            val q = near.v(x0, y0, dark[0], dark[1], dark[2], 1f)
            near.v(x1, y0, dark[0], dark[1], dark[2], 1f); near.v(x1, y1, dark[0], dark[1], dark[2], 1f); near.v(x0, y1, dark[0], dark[1], dark[2], 1f)
            p.quad(q, q + 1, q + 2, q + 3)
        }
        // The round tower: a shaft, a saucer near the top and a thin mast.
        tower(0.13f, 0.26f, -0.04f, dark, near)
        band(0.085f, 0.305f, -0.05f, -0.005f)
        band(0.15f, 0.24f, -0.005f, 0.03f)
        band(0.19f, 0.2f, 0.03f, 0.16f)
        val lit = Glass(p, 6f)
        if (night > 0.15f) {
            var seed = 11
            for (i in 0 until CITY.size - 1) {
                val x0 = CITY[i].first; val x1 = CITY[i + 1].first; val top = CITY[i].second
                var y = top - 0.05f
                while (y > -0.95f) {
                    var x = x0 + 0.025f
                    while (x < x1 - 0.02f) {
                        seed = seed * 1103515245 + 12345
                        if ((seed ushr 16) % 100 < 34 && x * x + y * y < 0.86f) {
                            val a = night * (0.35f + ((seed ushr 8) and 63) / 63f * 0.5f)
                            val r = 1f * a; val gg = 0.72f * a; val b = 0.36f * a
                            val q = lit.v(x, y, r, gg, b, a); lit.v(x + 0.014f, y, r, gg, b, a); lit.v(x + 0.014f, y + 0.02f, r, gg, b, a); lit.v(x, y + 0.02f, r, gg, b, a)
                            p.quad(q, q + 1, q + 2, q + 3)
                        }
                        x += 0.034f
                    }
                    y -= 0.05f
                }
            }
        }
        if (s.rain > 0.02f) {
            val drops = Glass(p, 7f)
            val n = (18 + 60 * s.rain).toInt()
            for (i in 0 until n) {
                val x = ((i * 0.6180339f) % 1f) * 2f - 1f
                val y = 1f - ((i * 0.377f + t * (1.1f + (i % 5) * 0.12f)) % 1f) * 2f
                val a = 0.32f * edge(x, y)
                val len = 0.12f + 0.05f * (i % 3)
                val q = drops.v(x, y, 0f, 0f, 0f, 0f); drops.v(x + 0.007f, y, 0f, 0f, 0f, 0f)
                drops.v(x + 0.007f - 0.02f, y - len, a, a, a * 1.1f, a * 0.4f); drops.v(x - 0.02f, y - len, a, a, a * 1.1f, a * 0.4f)
                p.quad(q, q + 1, q + 2, q + 3)
            }
        }
    }

    // ---- the frame ----------------------------------------------------------------------------------------------

    /** A round patch of light on the floor that fades out; opacity 0, so it only adds. */
    private fun pool(p: Paint, x: Float, z: Float, rx: Float, rz: Float, col: FloatArray, power: Float, inner: Float = 0f, y: Float = 0.012f) {
        val seg = 36; val rings = 9
        val base = p.vertices
        for (r in 0..rings) for (i in 0..seg) {
            val t = r.toFloat() / rings
            val a = i.toFloat() / seg * 2f * PI.toFloat()
            val e = if (inner > 0f) exp(-((t - inner) / 0.16f).let { it * it }) else (1f - t * t).let { it * it }
            val k = power * e * (if (r == rings) 0f else 1f)
            p.v(x + rx * t * cos(a), FLOOR + y, z + rz * t * sin(a), col[0] * k, col[1] * k, col[2] * k, 0f)
        }
        for (r in 0 until rings) for (i in 0 until seg) {
            val a = base + r * (seg + 1) + i
            p.quad(a, a + 1, a + seg + 2, a + seg + 1)
        }
    }

    /** A disc of light facing the viewer. */
    private fun halo(p: Paint, x: Float, y: Float, z: Float, r: Float, col: FloatArray, power: Float) {
        val seg = 30; val rings = 7
        val base = p.vertices
        for (k in 0..rings) for (i in 0..seg) {
            val t = k.toFloat() / rings
            val a = i.toFloat() / seg * 2f * PI.toFloat()
            val e = power * (1f - t).let { it * it * it }
            p.v(x + r * t * cos(a), y + r * t * sin(a), z, col[0] * e, col[1] * e, col[2] * e, 0f)
        }
        for (k in 0 until rings) for (i in 0 until seg) {
            val a = base + k * (seg + 1) + i
            p.quad(a, a + 1, a + seg + 2, a + seg + 1)
        }
    }

    /**
     * What only changes with the hour, the weather, the battery or his memory: the shell, the window's sky, the shelf.
     * Repainted when [stillKey] changes, since every point's light is worked out again.
     */
    fun paintStill(s: RoomState, p: Paint) {
        p.clear()
        val sky = sky(s)
        val lamp = lampPower(s, sky)
        val none = floatArrayOf(0f, 0f, 0f)
        paintShell(p, sky, lamp)
        paintSky(p, sky)
        solid(p, rim, Mat4.translate(WIN_X, WIN_Y, WIN_Z), PLASTER, none, sky, lamp)
        for (y in SHELF_Y) solid(p, board, Mat4.translate(SHELF_X, y, SHELF_Z), PLASTER, none, sky, lamp)
        solid(p, foot, Mat4.translate(LAMP[0], FLOOR, LAMP[2]), floatArrayOf(0.2f, 0.18f, 0.16f), none, sky, lamp)
        val burn = if (s.lampOn) 0.35f + 0.65f * lamp else 0.03f
        solid(p, orb, Mat4.translate(LAMP[0], LAMP[1] + 0.04f, LAMP[2]), floatArrayOf(0.5f, 0.3f, 0.1f), floatArrayOf(burn, burn * 0.56f, burn * 0.12f), sky, lamp)
        solid(p, face, Mat4.chain(Mat4.translate(CLOCK_X, CLOCK_Y, CLOCK_Z), Mat4.rotX(PI.toFloat() / 2f)), PLASTER, none, sky, lamp)
        solid(p, plate, Mat4.translate(CAL_X, CAL_Y, CAL_Z), PLASTER, none, sky, lamp)
        paintControls(p, sky, lamp)
        for (i in 1 until min(s.things.size, SHELF_MAX)) paintThing(p, s.things[i], i, 1f, sky, lamp)
    }

    fun stillKey(s: RoomState): Any = listOf((s.hour * 20f).toInt(), (s.battery * 50f).toInt(), (s.cloud * 20f).toInt(), (s.rain * 20f).toInt(), s.things, s.month, s.lampOn)

    /**
     * What moves, at [t] seconds: solid parts into [solid], and what is seen through or added to the room into [over].
     * [voice] is how loud he is speaking, which his eye throws on the floor in front of him.
     */
    fun paintMoving(s: RoomState, t: Float, solid: Paint, over: Paint, voice: Float = 0f, robotX: Float = 0f, robotZ: Float = 0f, beam: Float = 0f) {
        solid.clear(); over.clear()
        val sky = sky(s)
        val lamp = lampPower(s, sky)
        // The dock: a ring let into the floor that breathes while the phone charges.
        val pulse = if (s.charging) 0.72f + 0.28f * sin(t * 1.5f) else 0f
        solid(
            solid, dockRing, Mat4.chain(Mat4.translate(0f, FLOOR + 0.005f, 0f), Mat4.rotX(PI.toFloat() / 2f), Mat4.scale(1f, 1f, 0.55f)),
            floatArrayOf(0.5f, 0.47f, 0.43f), floatArrayOf(ORANGE[0] * pulse, ORANGE[1] * pulse, 0f), sky, lamp,
        )
        // The newest memory breathes.
        s.things.firstOrNull()?.let { paintThing(solid, it, 0, 1.25f + 0.45f * sin(t * 2.2f), sky, lamp) }

        paintLetters(solid, over, s, t, sky, lamp)
        paintOutside(over, s, sky, t)
        paintClock(over, s, sky, lamp)
        paintCalendar(over, s, sky, lamp, t)
        // Daylight, or the moon, lying on the floor.
        val sun = (sky.light[0] * 0.5f + sky.light[1] * 0.5f) * (1f - 0.8f * max(s.cloud, s.rain))
        pool(over, -0.15f, 1.5f, 1.9f, 1.25f, sky.light, 0.11f * sun.coerceIn(0f, 1f) + 0.03f)
        halo(over, LAMP[0], LAMP[1] + 0.04f, LAMP[2] + LAMP_R, 2.3f, ORANGE, 0.34f * lamp * (0.97f + 0.03f * sin(t * 1.7f)))
        if (pulse > 0f) pool(over, 0f, 0f, 2.6f, 2.6f, ORANGE, 0.42f * pulse, inner = 0.4f)
        // In the dark corner what he projects lights the floor and the wall around him.
        val dim = (1f - daylight(robotX)) / 0.72f
        if (dim > 0.01f) {
            val own = dim * (0.45f + 0.55f * beam)
            pool(over, robotX, robotZ + 0.3f, 4.6f, 2.6f, WARM, 0.2f * own)
            halo(over, robotX, FLOOR + 4.6f, wallZ(robotX) + 0.3f, 7.5f, WARM, 0.17f * own)
        }
        if (voice > 0.01f) pool(over, robotX, robotZ + 1.7f, 1.8f, 1.1f, ORANGE, 0.34f * voice, y = 0.02f)
        for (i in 0 until min(s.things.size, SHELF_MAX)) {
            val at = thingAt(i)
            val k = (if (s.things[i].kind == ThingKind.WORD) 0.26f else 0.13f) * (if (i == 0) 1.3f + 0.5f * sin(t * 2.2f) else 1f)
            halo(over, at[0], at[1] + 0.15f, at[2] + 0.2f, 0.5f, ORANGE, k)
        }
    }

    // ---- the room's controls ------------------------------------------------------------------------------------

    private val knob by lazy { turned(listOf(DIAL_R to 0f, DIAL_R to 0.1f, DIAL_R - 0.05f to 0.14f, 0f to 0.14f), 36) }
    private val collar by lazy { torus(DIAL_R + 0.07f, 0.035f, 40, 8) }
    private val tray by lazy { box(0.86f, 0.24f, 0.16f) }
    private val letterBack by lazy { box(0.86f, 0.6f, 0.05f) }
    private val letter by lazy { box(0.62f, 0.44f, 0.035f) }
    private val book by lazy { box(1.05f, 0.15f, 0.74f) }

    private val COVERS = listOf(c(224, 134, 84), c(244, 232, 208), c(120, 108, 98), c(236, 186, 122))

    private fun paintControls(p: Paint, sky: Sky, lamp: Float) {
        val none = floatArrayOf(0f, 0f, 0f)
        val dark = floatArrayOf(0.34f, 0.31f, 0.28f)
        solid(p, collar, Mat4.translate(DIAL_X, DIAL_Y, DIAL_Z), dark, none, sky, lamp)
        solid(p, knob, Mat4.chain(Mat4.translate(DIAL_X, DIAL_Y, DIAL_Z), Mat4.rotX(PI.toFloat() / 2f)), PLASTER, none, sky, lamp)
        // The letter holder: a pale back plate, a lower front, and a dark slot between them.
        solid(p, letterBack, Mat4.translate(MAIL_X, MAIL_Y + 0.02f, MAIL_Z - 0.18f), PLASTER, floatArrayOf(0.03f, 0.026f, 0.02f), sky, lamp)
        solid(p, tray, Mat4.translate(MAIL_X, MAIL_Y - 0.17f, MAIL_Z), PLASTER, floatArrayOf(0.055f, 0.045f, 0.035f), sky, lamp)
        // A small pile, not quite straight, as if one was just put back.
        val turns = floatArrayOf(0.05f, -0.09f, 0.14f, -0.03f)
        for (i in COVERS.indices) {
            solid(
                p, book, Mat4.chain(Mat4.translate(BOOKS[0] + 0.03f * (i % 2), BOOKS[1] + 0.08f + 0.158f * i, BOOKS[2]), Mat4.rotY(0.25f + turns[i]), Mat4.scale(1f - 0.05f * i, 1f, 1f - 0.04f * i)),
                COVERS[i], floatArrayOf(0.055f, 0.045f, 0.035f), sky, lamp,
            )
        }
    }

    /** Envelopes stand in the holder behind its front; with something waiting they glow. */
    private fun paintLetters(solid: Paint, over: Paint, s: RoomState, t: Float, sky: Sky, lamp: Float) {
        // The mark on the dial.
        val glow = 0.85f + 0.15f * lamp
        val fire = floatArrayOf(ORANGE[0] * glow, ORANGE[1] * glow, 0f)
        val a = 0.7f
        stroke(over, DIAL_X + 0.13f * sin(a), DIAL_Y + 0.13f * cos(a), DIAL_X + 0.26f * sin(a), DIAL_Y + 0.26f * cos(a), DIAL_Z + 0.16f, 0.045f, fire)
        val n = s.letters.coerceIn(0, 3)
        val beat = if (n > 0) 0.24f + 0.1f * sin(t * 2.4f) else 0f
        for (i in 0 until n) {
            solid(
                solid, letter, Mat4.chain(Mat4.translate(MAIL_X - 0.05f + 0.07f * i, MAIL_Y + 0.17f + 0.05f * i, MAIL_Z - 0.09f - 0.025f * i), Mat4.rotZ(0.1f - 0.09f * i)),
                c(240, 226, 200), floatArrayOf(ORANGE[0] * beat, ORANGE[1] * beat, 0f), sky, lamp,
            )
        }
        if (n > 0) halo(over, MAIL_X, MAIL_Y + 0.2f, MAIL_Z + 0.15f, 0.95f, ORANGE, 0.3f + 0.12f * sin(t * 2.4f))
    }

    private val NAMED = listOf(
        RoomHit.Window, RoomHit.Calendar, RoomHit.Clock, RoomHit.Dial, RoomHit.Letters, RoomHit.Notebooks, RoomHit.Shelf, RoomHit.Lamp,
    )

    /** Where a control is on the screen, 0..1 from the top left: just under it, for its name. */
    fun label(hit: RoomHit, aspect: Float, cam: RoomCamera): Pair<Float, Float>? {
        val at = when (hit) {
            RoomHit.Window -> floatArrayOf(WIN_X, WIN_Y - WIN_R - 0.42f, WIN_Z)
            RoomHit.Calendar -> floatArrayOf(CAL_X, CAL_Y - CAL_H / 2 - 0.22f, CAL_Z)
            RoomHit.Clock -> floatArrayOf(CLOCK_X, CLOCK_Y - CLOCK_R - 0.2f, CLOCK_Z)
            RoomHit.Dial -> floatArrayOf(DIAL_X, DIAL_Y - DIAL_R - 0.28f, DIAL_Z)
            RoomHit.Letters -> floatArrayOf(MAIL_X, MAIL_Y - 0.62f, MAIL_Z)
            RoomHit.Notebooks -> floatArrayOf(BOOKS[0], BOOKS[1] - 0.3f, BOOKS[2] + 0.4f)
            RoomHit.Shelf -> floatArrayOf(SHELF_X, SHELF_Y[0] - 0.3f, SHELF_Z)
            RoomHit.Lamp -> floatArrayOf(LAMP[0], FLOOR - 0.3f, LAMP[2] + 0.4f)
            else -> return null
        }
        val p = Mat4.point(viewProj(aspect, cam), at[0], at[1], at[2])
        return (p[0] / p[3] * 0.5f + 0.5f) to (0.5f - p[1] / p[3] * 0.5f)
    }

    // ---- the clock and the calendar -----------------------------------------------------------------------------

    /** Dark ink by day; after dark the same marks glow softly, like a watch. */
    private fun ink(sky: Sky): FloatArray {
        val dark = 1f - ((sky.ambient[1] - 0.2f) / 0.06f).coerceIn(0f, 1f)
        return floatArrayOf(0.12f + 0.66f * dark, 0.11f + 0.5f * dark, 0.1f + 0.32f * dark)
    }

    /** A round-ended stroke from a to b on the plane z. */
    private fun stroke(p: Paint, ax: Float, ay: Float, bx: Float, by: Float, z: Float, w: Float, c: FloatArray, a: Float = 1f) {
        val dx = bx - ax; val dy = by - ay
        val l = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-5f)
        val ux = dx / l * w / 2; val uy = dy / l * w / 2
        fun v(x: Float, y: Float) = p.v(x, y, z, c[0] * a, c[1] * a, c[2] * a, a)
        p.quad(v(ax - uy, ay + ux), v(bx - uy, by + ux), v(bx + uy, by - ux), v(ax + uy, ay - ux))
        dot(p, ax, ay, z, w / 2, c, a, 10); dot(p, bx, by, z, w / 2, c, a, 10)
    }

    private fun dot(p: Paint, x: Float, y: Float, z: Float, r: Float, c: FloatArray, a: Float = 1f, seg: Int = 18) {
        val mid = p.v(x, y, z, c[0] * a, c[1] * a, c[2] * a, a)
        for (i in 0..seg) {
            val an = i.toFloat() / seg * 2f * PI.toFloat()
            p.v(x + r * cos(an), y + r * sin(an), z, c[0] * a, c[1] * a, c[2] * a, a)
            if (i > 0) p.tri(mid, mid + i, mid + i + 1)
        }
    }

    private fun paintClock(p: Paint, s: RoomState, sky: Sky, lamp: Float) {
        val z = CLOCK_Z + 0.115f
        val c = ink(sky)
        val h = ((s.hour % 24f) + 24f) % 24f
        for (i in 0 until 12) {
            val a = i / 12f * 2f * PI.toFloat()
            val r = CLOCK_R * 0.82f
            dot(p, CLOCK_X + r * sin(a), CLOCK_Y + r * cos(a), z, if (i % 3 == 0) 0.042f else 0.022f, c, 0.85f, 12)
        }
        fun hand(turn: Float, len: Float, w: Float, col: FloatArray, dz: Float) {
            val a = turn * 2f * PI.toFloat()
            stroke(p, CLOCK_X - 0.1f * sin(a), CLOCK_Y - 0.1f * cos(a), CLOCK_X + len * sin(a), CLOCK_Y + len * cos(a), z + dz, w, col)
        }
        hand(h / 12f, CLOCK_R * 0.46f, 0.085f, c, 0.01f)
        hand(h % 1f, CLOCK_R * 0.7f, 0.055f, c, 0.02f)
        // The logo's orange dot counts the seconds around the edge.
        val a = (h * 60f % 1f) * 2f * PI.toFloat()
        val r = CLOCK_R * 0.82f
        val glow = 0.8f + 0.2f * lamp
        dot(p, CLOCK_X + r * sin(a), CLOCK_Y + r * cos(a), z + 0.03f, 0.062f, floatArrayOf(ORANGE[0] * glow, ORANGE[1] * glow, 0f), 1f, 16)
        dot(p, CLOCK_X, CLOCK_Y, z + 0.035f, 0.05f, c, 1f, 14)
    }

    /** Digits as strokes in a box 0.6 wide and 1 tall; arcs are spelled out in short pieces. */
    private fun arc(cx: Float, cy: Float, rx: Float, ry: Float, from: Float, to: Float): List<FloatArray> =
        (0..14).map { val a = (from + (to - from) * it / 14f) * PI.toFloat() / 180f; floatArrayOf(cx + rx * cos(a), cy + ry * sin(a)) }

    private fun line(vararg v: Float): List<FloatArray> = v.toList().chunked(2).map { floatArrayOf(it[0], it[1]) }

    private val DIGITS: List<List<List<FloatArray>>> = listOf(
        listOf(arc(0.3f, 0.5f, 0.27f, 0.47f, 0f, 360f)),
        listOf(line(0.12f, 0.8f, 0.34f, 0.97f, 0.34f, 0.03f)),
        listOf(arc(0.3f, 0.7f, 0.25f, 0.27f, 165f, -38f) + line(0.05f, 0.03f, 0.57f, 0.03f)),
        listOf(arc(0.28f, 0.735f, 0.23f, 0.235f, 150f, -90f), arc(0.28f, 0.265f, 0.27f, 0.235f, 90f, -150f)),
        listOf(line(0.42f, 0.03f, 0.42f, 0.97f, 0.04f, 0.3f, 0.58f, 0.3f)),
        listOf(line(0.52f, 0.97f, 0.12f, 0.97f, 0.08f, 0.55f) + arc(0.29f, 0.32f, 0.27f, 0.3f, 128f, -145f)),
        listOf(arc(0.3f, 0.3f, 0.26f, 0.27f, 0f, 360f), line(0.05f, 0.36f, 0.12f, 0.66f, 0.42f, 0.97f)),
        listOf(line(0.04f, 0.97f, 0.56f, 0.97f, 0.2f, 0.03f)),
        listOf(arc(0.3f, 0.74f, 0.21f, 0.23f, 0f, 360f), arc(0.3f, 0.27f, 0.26f, 0.24f, 0f, 360f)),
        listOf(arc(0.3f, 0.7f, 0.26f, 0.27f, 0f, 360f), line(0.55f, 0.64f, 0.48f, 0.34f, 0.18f, 0.03f)),
    )

    private fun number(p: Paint, n: Int, x: Float, y: Float, z: Float, size: Float, w: Float, c: FloatArray) {
        var at = x
        for (ch in n.toString()) {
            for (path in DIGITS[ch - '0']) for (i in 1 until path.size) {
                stroke(p, at + path[i - 1][0] * size, y + path[i - 1][1] * size, at + path[i][0] * size, y + path[i][1] * size, z, w, c)
            }
            at += 0.76f * size
        }
    }

    /** Today's number, then the month as dots: gone days faint, days with plans orange, today alight. */
    private fun paintCalendar(p: Paint, s: RoomState, sky: Sky, lamp: Float, t: Float) {
        val m = s.month
        val z = CAL_Z + 0.085f
        val c = ink(sky)
        val left = CAL_X - CAL_W / 2 + 0.26f
        number(p, m.day, left, CAL_Y + CAL_H / 2 - 0.98f, z, 0.74f, 0.085f, c)
        val stepX = (CAL_W - 0.52f) / 6f
        val stepY = 0.235f
        val top = CAL_Y + CAL_H / 2 - 1.28f
        val glow = 0.85f + 0.15f * lamp
        val fire = floatArrayOf(ORANGE[0] * glow, ORANGE[1] * glow, 0f)
        for (d in 1..m.length) {
            val slot = m.first + d - 1
            val x = left + stepX * (slot % 7); val y = top - stepY * (slot / 7)
            when {
                d == m.day -> {
                    halo(p, x, y, z + 0.02f, 0.42f, ORANGE, 0.5f + 0.12f * sin(t * 1.8f))
                    dot(p, x, y, z + 0.03f, 0.1f, fire)
                }
                m.isBusy(d) -> dot(p, x, y, z, 0.07f, fire, if (d < m.day) 0.35f else 0.95f)
                else -> dot(p, x, y, z, 0.042f, c, if (d < m.day) 0.22f else 0.6f, 12)
            }
        }
    }

    /**
     * What he projects: light that fans out from his eye at ([x], in front of his head) and stands in the air above him,
     * with a little dust in it. [beam] 0..1. Drawn after him, so it starts in front of his eye.
     */
    fun paintBeam(p: Paint, x: Float, headYaw: Float, headPitch: Float, beam: Float, t: Float) {
        p.clear()
        if (beam < 0.01f) return
        val ex = x + 1.1f * sin(headYaw); val ey = FLOOR + 3.95f - 1.0f * sin(headPitch); val ez = 1.25f
        val low = FLOOR + 5.2f
        val flick = 0.95f + 0.05f * sin(t * 7f) * sin(t * 3.1f)
        fun v(px: Float, py: Float, pz: Float, k: Float): Int = p.v(px, py, pz, WARM[0] * k, WARM[1] * k, WARM[2] * k, 0f)
        // A fan from the eye that opens softly: brightest in the middle, nothing at its edges, fading as it rises.
        val rows = 14; val cols = 20
        val base = p.vertices
        for (r in 0..rows) {
            val h = r / rows.toFloat()
            val y = ey + (low + 11.5f - ey) * h * h
            val rise = ((y - ey) / 3.6f).coerceIn(0f, 1f)
            val wide = 0.05f + 4.9f * sin(rise * PI.toFloat() / 2f)
            val fade = (0.3f * exp(-(y - ey) / 0.8f) + 0.17f) * (1f - h * h) * beam * flick
            for (i in 0..cols) {
                val u = i / cols.toFloat() * 2f - 1f
                val soft = (1f - u * u).let { it * it }
                v(ex + (x - ex) * rise + wide * u, y, ez + (0.2f - ez) * rise, fade * soft)
            }
        }
        for (r in 0 until rows) for (i in 0 until cols) {
            val a = base + r * (cols + 1) + i
            p.quad(a, a + 1, a + cols + 2, a + cols + 1)
        }
        for (i in 0 until 18) {
            val rise = (i * 0.37f + t * (0.035f + 0.012f * (i % 4))) % 1f
            val px = x + (((i * 0.618034f) % 1f) * 2f - 1f) * 3.2f * (0.35f + 0.65f * min(1f, rise * 3f)) + 0.15f * sin(t * 0.7f + i)
            val py = low + rise * 8.5f; val r = 0.035f + 0.015f * (i % 3)
            val mid = v(px, py, 0.7f, 0.5f * beam * sin(PI.toFloat() * rise))
            for (j in 0..6) {
                val an = j / 6f * 2f * PI.toFloat()
                v(px + r * cos(an), py + r * sin(an), 0.7f, 0f)
                if (j > 0) p.tri(mid, mid + j, mid + j + 1)
            }
        }
    }

    /** What is under a tap at ([nx], [ny]), 0..1 from the top left of the view. */
    fun hit(nx: Float, ny: Float, aspect: Float, cam: RoomCamera, count: Int, robotX: Float, robotZ: Float): RoomHit {
        val vp = viewProj(aspect, cam)
        fun at(x: Float, y: Float, z: Float): FloatArray {
            val p = Mat4.point(vp, x, y, z)
            return floatArrayOf((p[0] / p[3] * 0.5f + 0.5f) * aspect, 0.5f - p[1] / p[3] * 0.5f)
        }
        fun far(a: FloatArray): Float = sqrt((nx * aspect - a[0]) * (nx * aspect - a[0]) + (ny - a[1]) * (ny - a[1]))
        val feet = at(robotX, FLOOR, robotZ); val top = at(robotX, FLOOR + 4.9f, robotZ)
        val tall = abs(feet[1] - top[1])
        if (abs(nx * aspect - feet[0]) < tall * 0.33f && ny in top[1] - 0.01f..feet[1] + 0.01f) return RoomHit.Robot
        // A name under a thing is part of it, however close the next thing is.
        for (control in NAMED) {
            val (x, y) = label(control, aspect, cam) ?: continue
            if (abs(nx - x) * aspect < 0.036f && abs(ny - y) < 0.011f) return control
        }
        var best = -1; var bestD = 0.034f
        for (i in 0 until min(count, SHELF_MAX)) {
            val p = thingAt(i)
            val d = far(at(p[0], p[1] + 0.15f, p[2]))
            if (d < bestD) { bestD = d; best = i }
        }
        if (best >= 0) return RoomHit.Thing(best)
        val lt = at(CAL_X - CAL_W / 2, CAL_Y + CAL_H / 2, CAL_Z); val rb = at(CAL_X + CAL_W / 2, CAL_Y - CAL_H / 2, CAL_Z)
        if (nx * aspect in lt[0]..rb[0] && ny in lt[1]..rb[1]) return RoomHit.Calendar
        val ck = at(CLOCK_X, CLOCK_Y, CLOCK_Z)
        if (far(ck) < abs(ck[1] - at(CLOCK_X, CLOCK_Y + CLOCK_R, CLOCK_Z)[1]) * 1.2f) return RoomHit.Clock
        val sl = at(SHELF_X - SHELF_W / 2, SHELF_Y[1] + 0.75f, SHELF_Z); val sr = at(SHELF_X + SHELF_W / 2, SHELF_Y[0] - 0.2f, SHELF_Z)
        if (nx * aspect in sl[0]..sr[0] && ny in sl[1]..sr[1]) return RoomHit.Shelf
        // Small things take a finger that is a little off; the nearer one wins.
        val dial = far(at(DIAL_X, DIAL_Y, DIAL_Z)); val mail = far(at(MAIL_X, MAIL_Y, MAIL_Z))
        if (min(dial, mail) < 0.042f) return if (dial < mail) RoomHit.Dial else RoomHit.Letters
        if (far(at(BOOKS[0], BOOKS[1] + 0.3f, BOOKS[2])) < 0.055f) return RoomHit.Notebooks
        val w = at(WIN_X, WIN_Y, WIN_Z); val edge = at(WIN_X, WIN_Y + WIN_R, WIN_Z)
        if (far(w) < abs(w[1] - edge[1]) * 1.12f) return RoomHit.Window
        if (far(at(LAMP[0], LAMP[1], LAMP[2])) < 0.045f) return RoomHit.Lamp
        return RoomHit.Nothing
    }
}
