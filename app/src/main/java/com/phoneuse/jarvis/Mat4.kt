package com.phoneuse.jarvis

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Column-major 4x4 matrices laid out as OpenGL expects; plain Kotlin so the scene can be checked in unit tests. */
object Mat4 {
    fun identity() = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }

    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(16)
        for (c in 0..3) for (row in 0..3) {
            var s = 0f
            for (k in 0..3) s += a[k * 4 + row] * b[c * 4 + k]
            r[c * 4 + row] = s
        }
        return r
    }

    fun chain(vararg m: FloatArray): FloatArray = m.reduce { a, b -> mul(a, b) }

    fun translate(x: Float, y: Float, z: Float) = identity().also { it[12] = x; it[13] = y; it[14] = z }

    fun scale(x: Float, y: Float, z: Float) = identity().also { it[0] = x; it[5] = y; it[10] = z }

    fun scale(s: Float) = scale(s, s, s)

    fun rotX(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[5] = c; it[6] = s; it[9] = -s; it[10] = c }

    fun rotY(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[0] = c; it[2] = -s; it[8] = s; it[10] = c }

    fun rotZ(a: Float) = identity().also { val c = cos(a); val s = sin(a); it[0] = c; it[1] = s; it[4] = -s; it[5] = c }

    fun perspective(fovY: Float, aspect: Float, near: Float, far: Float): FloatArray {
        val f = 1f / tan(fovY / 2f)
        return FloatArray(16).also {
            it[0] = f / aspect
            it[5] = f
            it[10] = (far + near) / (near - far)
            it[11] = -1f
            it[14] = 2f * far * near / (near - far)
        }
    }

    fun lookAt(eye: FloatArray, center: FloatArray, up: FloatArray): FloatArray {
        val f = norm(floatArrayOf(center[0] - eye[0], center[1] - eye[1], center[2] - eye[2]))
        val s = norm(cross(f, up))
        val u = cross(s, f)
        return identity().also {
            it[0] = s[0]; it[4] = s[1]; it[8] = s[2]
            it[1] = u[0]; it[5] = u[1]; it[9] = u[2]
            it[2] = -f[0]; it[6] = -f[1]; it[10] = -f[2]
            it[12] = -dot(s, eye); it[13] = -dot(u, eye); it[14] = dot(f, eye)
        }
    }

    /** The rotation that turns +Z onto the unit vector [d]. */
    fun alignZ(d: FloatArray): FloatArray {
        val axis = cross(floatArrayOf(0f, 0f, 1f), d)
        val len = sqrt(dot(axis, axis))
        if (len < 1e-6f) return identity()
        val x = axis[0] / len; val y = axis[1] / len; val z = axis[2] / len
        val a = acos(d[2].coerceIn(-1f, 1f))
        val c = cos(a); val s = sin(a); val t = 1 - c
        return identity().also {
            it[0] = t * x * x + c; it[1] = t * x * y + s * z; it[2] = t * x * z - s * y
            it[4] = t * x * y - s * z; it[5] = t * y * y + c; it[6] = t * y * z + s * x
            it[8] = t * x * z + s * y; it[9] = t * y * z - s * x; it[10] = t * z * z + c
        }
    }

    fun point(m: FloatArray, x: Float, y: Float, z: Float): FloatArray = floatArrayOf(
        m[0] * x + m[4] * y + m[8] * z + m[12],
        m[1] * x + m[5] * y + m[9] * z + m[13],
        m[2] * x + m[6] * y + m[10] * z + m[14],
        m[3] * x + m[7] * y + m[11] * z + m[15],
    )

    fun direction(m: FloatArray, x: Float, y: Float, z: Float): FloatArray =
        norm(floatArrayOf(m[0] * x + m[4] * y + m[8] * z, m[1] * x + m[5] * y + m[9] * z, m[2] * x + m[6] * y + m[10] * z))

    fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

    fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    fun norm(a: FloatArray): FloatArray {
        val l = sqrt(dot(a, a))
        return if (l < 1e-9f) floatArrayOf(0f, 1f, 0f) else floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }
}
