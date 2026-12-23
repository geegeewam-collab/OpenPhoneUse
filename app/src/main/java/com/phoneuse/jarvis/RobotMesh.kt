package com.phoneuse.jarvis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Triangles with a normal and a shade per vertex ([ao]: ambient occlusion for lit parts, opacity for glow parts). */
class Mesh(val pos: FloatArray, val nrm: FloatArray, val ao: FloatArray, val idx: IntArray) {
    val vertexCount: Int get() = pos.size / 3
}

/**
 * Jarvis's body, built from the Geegee Co logo: the ring is the torso and rolls, the round head sits on top of it with
 * the logo's orange dot sunk into it as the eye. Units match the logo (ring radius 0.875, tube 0.485, head 1.12).
 */
object RobotMesh {
    const val RING_R = 0.875f
    const val TUBE_R = 0.485f
    const val RING_Y = -1.15f
    const val RING_DEPTH = 0.85f
    const val HEAD_R = 1.12f
    const val EYE_R = 0.42f
    const val LID_R = 0.435f
    const val EYE_DEPTH = 0.66f
    /** The pupil lies on the eye, under the lid. */
    const val PUPIL_R = 0.428f
    private const val PUPIL_ANGLE = 0.56f
    const val FLOOR_Y = RING_Y - RING_R - TUBE_R

    /** Where the eye looks out of the head: dead centre, straight at whoever is looking. */
    val EYE_DIR: FloatArray = Mat4.norm(floatArrayOf(0f, 0f, 1f))
    private const val SOCKET_ANGLE = 0.45f
    private const val SOCKET_SINK = 0.26f

    /** The mouth: a short glowing seam in the middle of the face, below the eye. */
    private const val MOUTH_ELEVATION = -0.28f
    private const val MOUTH_HALF_WIDTH = 0.2f
    const val MOUTH_COLS = 33
    private val MOUTH_ROWS = floatArrayOf(-0.055f, -0.018f, 0.018f, 0.055f)
    private val MOUTH_ROW_ALPHA = floatArrayOf(0f, 1f, 1f, 0f)

    fun ring(tube: Int = 40, around: Int = 96): Mesh {
        val n = (tube + 1) * (around + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3); val ao = FloatArray(n)
        var k = 0
        for (j in 0..tube) {
            val v = j.toFloat() / tube * 2f * PI.toFloat()
            for (i in 0..around) {
                val u = i.toFloat() / around * 2f * PI.toFloat()
                val cv = cos(v); val sv = sin(v)
                pos[k * 3] = (RING_R + TUBE_R * cv) * cos(u)
                pos[k * 3 + 1] = (RING_R + TUBE_R * cv) * sin(u)
                pos[k * 3 + 2] = TUBE_R * sv
                nrm[k * 3] = cv * cos(u); nrm[k * 3 + 1] = cv * sin(u); nrm[k * 3 + 2] = sv
                // Darker where the head rests on the ring, and a little inside the hole.
                val du = angleDiff(u, PI.toFloat() / 2f)
                val contact = exp(-du * du / 0.04f) * max(0f, cv)
                ao[k] = (1f - 0.35f * contact) * (0.86f + 0.14f * (0.5f + 0.5f * cv))
                k++
            }
        }
        return Mesh(pos, nrm, ao, grid(tube, around))
    }

    /**
     * The head: a sphere with a socket pressed into it, so the eye sits inside the shell rather than on it. Its rings run
     * around the eye, close together at the socket, so the rim is a clean circle.
     */
    fun head(w: Int = 96, h: Int = 72): Mesh {
        val n = (w + 1) * (h + 1)
        val pos = FloatArray(n * 3); val ao = FloatArray(n)
        val turn = Mat4.alignZ(EYE_DIR)
        val inner = h * 5 / 9
        var k = 0
        for (iy in 0..h) {
            // More than half of the rings go to the face around the eye.
            val th = if (iy <= inner) 0.7f * iy / inner else 0.7f + (PI.toFloat() - 0.7f) * (iy - inner) / (h - inner)
            var shade = 1f
            var r = HEAD_R
            if (th < SOCKET_ANGLE) {
                val f = 1f - (th / SOCKET_ANGLE).pow(8)
                r *= 1f - SOCKET_SINK * f
                shade = 1f - 0.5f * min(1f, f * 1.3f)
            }
            for (ix in 0..w) {
                val ph = ix.toFloat() / w * 2f * PI.toFloat()
                val p = Mat4.point(turn, r * sin(th) * cos(ph), r * sin(th) * sin(ph), r * cos(th))
                pos[k * 3] = p[0]; pos[k * 3 + 1] = p[1]; pos[k * 3 + 2] = p[2]
                // The underside, where it meets the ring.
                ao[k] = shade * if (p[1] < -0.8f) 1f - 0.25f * ((-0.8f - p[1]) / 0.32f).coerceIn(0f, 1f) else 1f
                k++
            }
        }
        val idx = grid(h, w)
        return Mesh(pos, smoothNormals(pos, idx, w, h), ao, idx)
    }

    private val made = java.util.concurrent.ConcurrentHashMap<Part, Mesh>()

    /** The mesh each part is drawn with, made once; the phone and the test picture use the same. */
    fun of(part: Part): Mesh = made.getOrPut(part) { make(part) }

    private fun make(part: Part): Mesh = when (part) {
        Part.RING -> ring()
        Part.HEAD -> head()
        Part.EYE -> sphere(EYE_R, 40, 30)
        Part.PUPIL -> sphere(PUPIL_R, 36, 10, PUPIL_ANGLE)
        Part.LID -> sphere(LID_R, 40, 16, (PI / 2).toFloat())
        Part.HIGHLIGHT -> sphere(0.034f, 12, 8)
        Part.SHADOW -> shadowDisc()
        Part.JOINT -> sphere(1f, 22, 16)
        Part.COLLAR -> sphere(1f, 32, 16)
        Part.UPPER_ARM -> RobotArms.upperArm()
        Part.FOREARM -> RobotArms.forearm()
        Part.PALM -> RobotArms.palm()
        Part.FINGER -> RobotArms.finger()
    }

    /** A sphere around +Y; [thetaMax] below PI cuts a cap (the eyelid is the top half). */
    fun sphere(r: Float, w: Int, h: Int, thetaMax: Float = PI.toFloat()): Mesh {
        val n = (w + 1) * (h + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3); val ao = FloatArray(n) { 1f }
        var k = 0
        for (iy in 0..h) {
            val th = iy.toFloat() / h * thetaMax
            for (ix in 0..w) {
                val ph = ix.toFloat() / w * 2f * PI.toFloat()
                val nx = sin(th) * cos(ph); val ny = cos(th); val nz = sin(th) * sin(ph)
                nrm[k * 3] = nx; nrm[k * 3 + 1] = ny; nrm[k * 3 + 2] = nz
                pos[k * 3] = nx * r; pos[k * 3 + 1] = ny * r; pos[k * 3 + 2] = nz * r
                k++
            }
        }
        return Mesh(pos, nrm, ao, grid(h, w))
    }

    /** A flat disc on the floor whose opacity fades from the centre: his contact shadow. */
    fun shadowDisc(r: Float = 1.5f, seg: Int = 48): Mesh {
        val rings = floatArrayOf(0f, 0.45f, 0.8f, 1f)
        val alpha = floatArrayOf(1f, 0.7f, 0.25f, 0f)
        val n = rings.size * (seg + 1)
        val pos = FloatArray(n * 3); val nrm = FloatArray(n * 3); val ao = FloatArray(n)
        var k = 0
        for (ri in rings.indices) for (i in 0..seg) {
            val a = i.toFloat() / seg * 2f * PI.toFloat()
            pos[k * 3] = cos(a) * rings[ri] * r; pos[k * 3 + 2] = sin(a) * rings[ri] * r
            nrm[k * 3 + 1] = 1f
            ao[k] = alpha[ri]
            k++
        }
        return Mesh(pos, nrm, ao, grid(rings.size - 1, seg))
    }

    val mouthIndices: IntArray by lazy { grid(MOUTH_ROWS.size - 1, MOUTH_COLS - 1) }

    /**
     * The mouth seam in head space. [curve] above 0 bends the ends up (a smile), below 0 down. The opacity fades across
     * the seam and towards its ends, so it reads as light coming through a crack in the shell.
     */
    fun mouth(curve: Float, pos: FloatArray, alpha: FloatArray) {
        var k = 0
        val r = HEAD_R + 0.008f
        for (row in MOUTH_ROWS.indices) for (i in 0 until MOUTH_COLS) {
            val t = i.toFloat() / (MOUTH_COLS - 1) * 2f - 1f
            val az = t * MOUTH_HALF_WIDTH
            val el = MOUTH_ELEVATION + MOUTH_ROWS[row] * (1f - 0.35f * t * t) + curve * 0.075f * (t * t - 0.33f)
            pos[k * 3] = r * cos(el) * sin(az)
            pos[k * 3 + 1] = r * sin(el)
            pos[k * 3 + 2] = r * cos(el) * cos(az)
            alpha[k] = MOUTH_ROW_ALPHA[row] * (1f - t.pow(6))
            k++
        }
    }

    fun mouthVertexCount() = MOUTH_ROWS.size * MOUTH_COLS

    private fun grid(rows: Int, cols: Int): IntArray {
        val out = IntArray(rows * cols * 6)
        var k = 0
        for (r in 0 until rows) for (c in 0 until cols) {
            val a = r * (cols + 1) + c; val b = a + cols + 1
            out[k++] = a; out[k++] = b; out[k++] = a + 1
            out[k++] = b; out[k++] = b + 1; out[k++] = a + 1
        }
        return out
    }

    /** Normals from the faces, with the sphere's seam column and poles shared so no line shows. */
    private fun smoothNormals(pos: FloatArray, idx: IntArray, w: Int, h: Int): FloatArray {
        val nrm = FloatArray(pos.size)
        var t = 0
        while (t < idx.size) {
            val a = idx[t] * 3; val b = idx[t + 1] * 3; val c = idx[t + 2] * 3
            val e1 = floatArrayOf(pos[b] - pos[a], pos[b + 1] - pos[a + 1], pos[b + 2] - pos[a + 2])
            val e2 = floatArrayOf(pos[c] - pos[a], pos[c + 1] - pos[a + 1], pos[c + 2] - pos[a + 2])
            val f = Mat4.cross(e1, e2)
            for (v in intArrayOf(a, b, c)) { nrm[v] += f[0]; nrm[v + 1] += f[1]; nrm[v + 2] += f[2] }
            t += 3
        }
        fun merge(list: List<Int>) {
            var x = 0f; var y = 0f; var z = 0f
            for (v in list) { x += nrm[v * 3]; y += nrm[v * 3 + 1]; z += nrm[v * 3 + 2] }
            for (v in list) { nrm[v * 3] = x; nrm[v * 3 + 1] = y; nrm[v * 3 + 2] = z }
        }
        for (iy in 0..h) merge(listOf(iy * (w + 1), iy * (w + 1) + w))
        merge((0..w).toList())
        merge((0..w).map { h * (w + 1) + it })
        for (v in 0 until pos.size / 3) {
            // Outwards, whichever way the triangles wind.
            val out = if (nrm[v * 3] * pos[v * 3] + nrm[v * 3 + 1] * pos[v * 3 + 1] + nrm[v * 3 + 2] * pos[v * 3 + 2] < 0f) -1f else 1f
            val l = out * sqrt(nrm[v * 3] * nrm[v * 3] + nrm[v * 3 + 1] * nrm[v * 3 + 1] + nrm[v * 3 + 2] * nrm[v * 3 + 2])
            if (l * out > 1e-9f) { nrm[v * 3] /= l; nrm[v * 3 + 1] /= l; nrm[v * 3 + 2] /= l } else {
                val p = Mat4.norm(floatArrayOf(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]))
                nrm[v * 3] = p[0]; nrm[v * 3 + 1] = p[1]; nrm[v * 3 + 2] = p[2]
            }
        }
        return nrm
    }

    private fun angleDiff(a: Float, b: Float): Float {
        var d = (a - b) % (2f * PI.toFloat())
        if (d > PI) d -= 2f * PI.toFloat()
        if (d < -PI) d += 2f * PI.toFloat()
        return abs(d)
    }
}
