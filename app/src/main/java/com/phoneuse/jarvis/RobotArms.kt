package com.phoneuse.jarvis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * What one hand is asked to do, in his body's space with x counted outwards from his middle: where the wrist goes, which
 * way the fingers and the palm point, and how closed the hand is (0 open .. 1 fist).
 */
data class HandPose(
    val x: Float, val y: Float, val z: Float,
    val fx: Float = 0f, val fy: Float = -1f, val fz: Float = 0f,
    val px: Float = -1f, val py: Float = 0f, val pz: Float = 0f,
    val curl: Float = 0.35f,
) {
    fun toArray() = floatArrayOf(x, y, z, fx, fy, fz, px, py, pz, curl)
}

/**
 * Jarvis's arms: white shells over black joints and hands. They come out of his shoulders and fold away into them, so at
 * rest he is the two round shapes of the logo. The elbow finds its own place from where the hand is.
 */
object RobotArms {
    const val UPPER = 0.82f
    const val FORE = 0.8f
    private const val SX = 1.13f
    private const val SY = -0.42f

    private val INK = floatArrayOf(0.14f, 0.135f, 0.135f)

    // Hands at work, in the order the brain picks them.
    val DOWN = HandPose(1.72f, -1.62f, 0.42f, 0.02f, -1f, 0.2f, -1f, 0f, 0.1f, 0.42f)
    val EAR = HandPose(1.62f, 0.75f, 0.5f, -0.25f, 1f, 0.1f, -0.7f, 0f, 0.7f, 0.2f)
    val CHIN = HandPose(0.6f, 0.05f, 1.3f, -0.45f, 0.95f, 0.05f, -0.3f, 0.2f, -1f, 0.55f)
    val TALK = HandPose(1.72f, -0.62f, 1.05f, 0.25f, 0.35f, 0.9f, 0f, 1f, -0.3f, 0.22f)
    val UP = HandPose(1.95f, 1.2f, 0.35f, 0.2f, 1f, 0f, 0f, 0f, 1f, 0.12f)
    val LIMP = HandPose(1.32f, -1.78f, 0.62f, -0.1f, -1f, 0.15f, 0f, 0f, -1f, 0.6f)
    val TYPE = HandPose(0.78f, -0.72f, 1.32f, -0.1f, -0.25f, 1f, 0f, -1f, -0.2f, 0.5f)
    val SHOW = HandPose(1.62f, 0.12f, 0.95f, 0.35f, 0.8f, 0.45f, -0.2f, 0.7f, -0.7f, 0.15f)
    val REACH = HandPose(2.05f, 0.42f, -0.1f, 0.7f, 0.55f, -0.3f, 0f, -1f, 0.4f, 0.3f)
    val HOLD = HandPose(0.95f, -1.0f, 1.15f, -0.9f, 0.1f, 0.25f, 0f, 0.1f, -1f, 0.5f)

    private fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    private fun len(a: FloatArray) = sqrt(Mat4.dot(a, a))

    /** A frame at [o] whose +Y runs along [up] and whose +Z leans towards [front]. */
    private fun frame(o: FloatArray, up: FloatArray, front: FloatArray): FloatArray {
        val y = Mat4.norm(up)
        var x = Mat4.cross(y, front)
        if (len(x) < 1e-3f) x = Mat4.cross(y, floatArrayOf(0.3f, 0.2f, 0.9f))
        x = Mat4.norm(x)
        val z = Mat4.cross(x, y)
        return floatArrayOf(x[0], x[1], x[2], 0f, y[0], y[1], y[2], 0f, z[0], z[1], z[2], 0f, o[0], o[1], o[2], 1f)
    }

    /**
     * The parts of the arm on [side] (-1 or 1, of the screen) for hand [h] (see [HandPose.toArray]); [out] is how far the
     * arm has come out of the body, 0..1.
     */
    fun items(body: FloatArray, side: Float, h: FloatArray, out: Float, shell: FloatArray): List<DrawItem> {
        if (out < 0.02f) return emptyList()
        val o = out.coerceIn(0f, 1f)
        val none = floatArrayOf(0f, 0f, 0f)
        // Folding away, the shoulder sinks into the shell and everything after it shrinks with it.
        val sink = 1f - o
        val s = floatArrayOf(side * (SX - 0.42f * sink), SY - 0.16f * sink, 0f)
        val rest = floatArrayOf(side * (SX + 0.1f), SY - 0.5f, 0.05f)
        val w = FloatArray(3) { i -> val v = if (i == 0) side * h[0] else h[i]; rest[i] + (v - rest[i]) * o }
        val a = UPPER * (0.25f + 0.75f * o); val b = FORE * (0.25f + 0.75f * o)
        var d = sub(w, s)
        val dist = len(d).coerceIn(0.25f, (a + b) * 0.995f)
        d = Mat4.norm(d)
        // The elbow hangs down, out and a little back.
        var pole = floatArrayOf(side * 0.75f, -0.8f, -0.42f)
        val along = Mat4.dot(pole, d)
        pole = Mat4.norm(floatArrayOf(pole[0] - d[0] * along, pole[1] - d[1] * along, pole[2] - d[2] * along))
        val p = ((a * a - b * b + dist * dist) / (2f * dist)).coerceIn(-a, a)
        val q = sqrt(max(0f, a * a - p * p))
        val e = FloatArray(3) { s[it] + d[it] * p + pole[it] * q }
        val wrist = FloatArray(3) { s[it] + d[it] * dist }
        val front = floatArrayOf(0f, 0f, 1f)
        val size = 0.35f + 0.65f * o
        fun part(part: Part, m: FloatArray, sx: Float, sy: Float, col: FloatArray) =
            DrawItem(part, Mat4.chain(body, m, Mat4.scale(sx, sy, sx)), col, none, 1f)
        val list = ArrayList<DrawItem>(18)
        val up = sub(e, s); val fore = sub(wrist, e)
        list += part(Part.JOINT, Mat4.translate(s[0], s[1], s[2]), 0.245f * size, 0.245f * size, INK)
        list += part(Part.UPPER_ARM, frame(s, up, front), size, a / UPPER, shell)
        list += part(Part.JOINT, Mat4.translate(e[0], e[1], e[2]), 0.158f * size, 0.158f * size, INK)
        list += part(Part.FOREARM, frame(e, fore, front), size, b / FORE, shell)
        list += part(Part.JOINT, Mat4.translate(wrist[0], wrist[1], wrist[2]), 0.115f * size, 0.115f * size, INK)
        // The hand: a palm, three fingers of two bones and a thumb.
        val hand = Mat4.mul(frame(wrist, floatArrayOf(side * h[3], h[4], h[5]), floatArrayOf(side * h[6], h[7], h[8])), Mat4.scale(size))
        list += DrawItem(Part.PALM, Mat4.mul(body, hand), INK, none, 1f)
        val curl = h[9].coerceIn(0f, 1f)
        fun finger(x: Float, y: Float, z: Float, splay: Float, bend: Float, length: Float) {
            val m = Mat4.chain(body, hand, Mat4.translate(x, y, z), Mat4.rotZ(splay), Mat4.rotX(bend))
            list += DrawItem(Part.FINGER, Mat4.mul(m, Mat4.scale(1f, length, 1f)), INK, none, 1f)
            val tip = Mat4.chain(m, Mat4.translate(0f, 0.17f * length, 0f), Mat4.rotX(bend * 0.9f + 0.12f))
            list += DrawItem(Part.FINGER, Mat4.mul(tip, Mat4.scale(0.88f, length * 0.86f, 0.88f)), INK, none, 1f)
        }
        val open = 1f - curl
        finger(-0.085f, 0.23f, 0.01f, 0.2f * open + 0.03f, 1.45f * curl, 0.95f)
        finger(0f, 0.255f, 0.01f, 0f, 1.45f * curl, 1.08f)
        finger(0.085f, 0.23f, 0.01f, -0.2f * open - 0.03f, 1.45f * curl, 0.95f)
        // The thumb is on the inner side: towards his middle when the palm faces you.
        val thumb = if (side * 1f > 0f) 1f else -1f
        finger(thumb * 0.1f, 0.07f, 0.03f, -thumb * (0.95f - 0.35f * curl), 0.7f * curl, 0.85f)
        return list
    }

    // ---- shapes -------------------------------------------------------------------------------------------------

    /** A shape turned from (radius, height) points around +Y, smooth all over. */
    private fun turned(profile: List<Pair<Float, Float>>, around: Int = 24): Mesh {
        val rows = profile.size
        val n = rows * (around + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3); val ao = FloatArray(n) { 1f }
        var k = 0
        for (r in 0 until rows) {
            val p0 = profile[max(0, r - 1)]; val p1 = profile[min(rows - 1, r + 1)]
            val dr = p1.first - p0.first; val dy = p1.second - p0.second
            val l = sqrt(dr * dr + dy * dy).coerceAtLeast(1e-6f)
            for (i in 0..around) {
                val a = i.toFloat() / around * 2f * PI.toFloat()
                pos[k * 3] = profile[r].first * cos(a); pos[k * 3 + 1] = profile[r].second; pos[k * 3 + 2] = profile[r].first * sin(a)
                nrm[k * 3] = dy / l * cos(a); nrm[k * 3 + 1] = -dr / l; nrm[k * 3 + 2] = dy / l * sin(a)
                // Darker at the open ends, where the joints sit.
                ao[k] = if (r == 0 || r == rows - 1) 0.6f else 1f
                k++
            }
        }
        val idx = IntArray((rows - 1) * around * 6)
        k = 0
        for (r in 0 until rows - 1) for (i in 0 until around) {
            val a = r * (around + 1) + i; val b = a + around + 1
            idx[k++] = a; idx[k++] = b; idx[k++] = a + 1; idx[k++] = b; idx[k++] = b + 1; idx[k++] = a + 1
        }
        return Mesh(pos, nrm, ao, idx)
    }

    /** A capsule along +Y from 0 to [h], [r0] thick at the start and [r1] at the end. */
    private fun capsule(h: Float, r0: Float, r1: Float, around: Int): Mesh {
        val p = ArrayList<Pair<Float, Float>>()
        for (i in 0..5) { val a = (i / 5f - 1f) * PI.toFloat() / 2f; p += max(0.001f, r0 * cos(a)) to r0 + r0 * sin(a) }
        for (i in 0..5) { val a = i / 5f * PI.toFloat() / 2f; p += max(0.001f, r1 * cos(a)) to h - r1 + r1 * sin(a) }
        return turned(p, around)
    }

    /** The shell of the upper arm: a rounded sleeve that stops short of the joints. */
    fun upperArm(): Mesh = turned(
        listOf(0.13f to 0.16f, 0.178f to 0.175f, 0.2f to 0.22f, 0.208f to 0.32f, 0.202f to 0.44f, 0.186f to 0.56f, 0.166f to 0.64f, 0.14f to 0.67f, 0.1f to 0.675f),
    )

    fun forearm(): Mesh = turned(
        listOf(0.11f to 0.1f, 0.152f to 0.11f, 0.186f to 0.16f, 0.202f to 0.27f, 0.198f to 0.4f, 0.176f to 0.54f, 0.15f to 0.64f, 0.122f to 0.685f, 0.08f to 0.69f),
    )

    fun finger(): Mesh = capsule(0.22f, 0.041f, 0.038f, 12)

    /** The palm: a flattened, rounded block from the wrist to the knuckles. */
    fun palm(): Mesh {
        val m = capsule(0.3f, 0.12f, 0.135f, 20)
        for (i in 0 until m.vertexCount) { m.pos[i * 3] *= 1.05f; m.pos[i * 3 + 2] *= 0.52f; m.nrm[i * 3 + 2] /= 0.52f }
        for (i in 0 until m.vertexCount) {
            val n = Mat4.norm(floatArrayOf(m.nrm[i * 3], m.nrm[i * 3 + 1], m.nrm[i * 3 + 2]))
            for (k in 0..2) m.nrm[i * 3 + k] = n[k]
        }
        return m
    }
}
