package com.phoneuse.jarvis

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Draws Jarvis with OpenGL ES 3 into a transparent surface. Must be created and used on the drawing thread that owns
 * the GL context. The lighting mirrors [RobotScene.shade].
 */
class RobotRenderer {
    private class Gpu(val vao: Int, val count: Int, val vbo: Int)

    private var lit = 0
    private var flat = 0
    private val meshes = HashMap<Part, Gpu>()
    private var width = 1
    private var height = 1
    private val mouthPos = FloatArray(RobotMesh.mouthVertexCount() * 3)
    private val mouthAlpha = FloatArray(RobotMesh.mouthVertexCount())
    private var mouthBuffer: FloatBuffer? = null

    fun create() {
        lit = program(LIT_VS, LIT_FS)
        flat = program(FLAT_VS, FLAT_FS)
        val head = RobotMesh.head()
        val eyeBall = RobotMesh.sphere(RobotMesh.EYE_R, 40, 30)
        meshes[Part.RING] = upload(RobotMesh.ring())
        meshes[Part.HEAD] = upload(head)
        meshes[Part.EYE] = upload(eyeBall)
        meshes[Part.PUPIL] = upload(RobotMesh.sphere(0.17f, 32, 24))
        meshes[Part.LID] = upload(RobotMesh.sphere(RobotMesh.LID_R, 40, 16, (Math.PI / 2).toFloat()))
        meshes[Part.HIGHLIGHT] = upload(RobotMesh.sphere(0.028f, 12, 8))
        meshes[Part.SHADOW] = upload(RobotMesh.shadowDisc())
        RobotMesh.mouth(0f, mouthPos, mouthAlpha)
        meshes[Part.MOUTH] = upload(
            Mesh(mouthPos, FloatArray(mouthPos.size), mouthAlpha, RobotMesh.mouthIndices),
            dynamic = true,
        )
        mouthBuffer = ByteBuffer.allocateDirect(RobotMesh.mouthVertexCount() * STRIDE).order(ByteOrder.nativeOrder()).asFloatBuffer()
    }

    fun resize(w: Int, h: Int) {
        width = maxOf(1, w); height = maxOf(1, h)
        GLES30.glViewport(0, 0, width, height)
    }

    val aspect: Float get() = width.toFloat() / height

    fun draw(pose: RobotPose) {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        val vp = RobotScene.viewProj(aspect)
        val cam = RobotScene.cameraPos
        val items = RobotScene.items(pose)
        updateMouth(pose.mouthCurve)

        // The contact shadow first, without writing depth, so the body covers it.
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        items.first { it.part == Part.SHADOW }.let { drawFlat(it, vp) }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        GLES30.glUseProgram(lit)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uCam"), 1, cam, 0)
        for (it in items) {
            if (it.part.glow) continue
            val gpu = meshes[it.part] ?: continue
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(lit, "uMvp"), 1, false, Mat4.mul(vp, it.model), 0)
            GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(lit, "uModel"), 1, false, it.model, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uColor"), 1, it.color, 0)
            GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uEmissive"), 1, it.emissive, 0)
            GLES30.glBindVertexArray(gpu.vao)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
        }

        // Light coming through: the mouth seam and the glint in the eye, over the shell.
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-2f, -2f)
        for (it in items) if (it.part == Part.MOUTH || it.part == Part.HIGHLIGHT) drawFlat(it, vp)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(0)
    }

    private fun drawFlat(item: DrawItem, vp: FloatArray) {
        if (item.alpha <= 0.003f) return
        val gpu = meshes[item.part] ?: return
        GLES30.glUseProgram(flat)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(flat, "uMvp"), 1, false, Mat4.mul(vp, item.model), 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(flat, "uColor"), 1, item.color, 0)
        GLES30.glUniform1f(GLES30.glGetUniformLocation(flat, "uAlpha"), item.alpha)
        GLES30.glBindVertexArray(gpu.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpu.count, GLES30.GL_UNSIGNED_INT, 0)
    }

    private fun updateMouth(curve: Float) {
        val gpu = meshes[Part.MOUTH] ?: return
        val buf = mouthBuffer ?: return
        RobotMesh.mouth(curve, mouthPos, mouthAlpha)
        buf.clear()
        for (i in 0 until RobotMesh.mouthVertexCount()) {
            buf.put(mouthPos, i * 3, 3); buf.put(0f); buf.put(0f); buf.put(1f); buf.put(mouthAlpha[i])
        }
        buf.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpu.vbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, buf.remaining() * 4, buf)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun release() {
        meshes.values.forEach {
            GLES30.glDeleteVertexArrays(1, intArrayOf(it.vao), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(it.vbo), 0)
        }
        meshes.clear()
        if (lit != 0) GLES30.glDeleteProgram(lit)
        if (flat != 0) GLES30.glDeleteProgram(flat)
        lit = 0; flat = 0
    }

    private fun upload(m: Mesh, dynamic: Boolean = false): Gpu {
        val n = m.vertexCount
        val data = ByteBuffer.allocateDirect(n * STRIDE).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until n) {
            data.put(m.pos, i * 3, 3); data.put(m.nrm, i * 3, 3); data.put(m.ao[i])
        }
        data.flip()
        val idx = ByteBuffer.allocateDirect(m.idx.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(m.idx)
        idx.flip()
        val ids = IntArray(3)
        GLES30.glGenVertexArrays(1, ids, 0)
        GLES30.glGenBuffers(2, ids, 1)
        GLES30.glBindVertexArray(ids[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * STRIDE, data, if (dynamic) GLES30.GL_DYNAMIC_DRAW else GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[2])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, m.idx.size * 4, idx, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, STRIDE, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 1, GLES30.GL_FLOAT, false, STRIDE, 24)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return Gpu(ids[0], m.idx.size, ids[1])
    }

    private fun program(vs: String, fs: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, src)
            GLES30.glCompileShader(s)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) {
                val log = GLES30.glGetShaderInfoLog(s)
                GLES30.glDeleteShader(s)
                throw IllegalStateException("Jarvis shader: $log")
            }
            return s
        }
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, shader(GLES30.GL_VERTEX_SHADER, vs))
        GLES30.glAttachShader(p, shader(GLES30.GL_FRAGMENT_SHADER, fs))
        GLES30.glBindAttribLocation(p, 0, "aPos")
        GLES30.glBindAttribLocation(p, 1, "aNrm")
        GLES30.glBindAttribLocation(p, 2, "aShade")
        GLES30.glLinkProgram(p)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            Log.w("Jarvis", "link: ${GLES30.glGetProgramInfoLog(p)}")
            throw IllegalStateException("Jarvis program did not link")
        }
        return p
    }

    private companion object {
        const val STRIDE = 7 * 4

        val LIT_VS = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec3 aNrm;
            layout(location = 2) in float aShade;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            out vec3 vN;
            out vec3 vP;
            out float vAo;
            void main() {
                vN = mat3(uModel) * aNrm;
                vP = (uModel * vec4(aPos, 1.0)).xyz;
                vAo = aShade;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val LIT_FS = """
            #version 300 es
            precision mediump float;
            in vec3 vN;
            in vec3 vP;
            in float vAo;
            uniform vec3 uColor;
            uniform vec3 uEmissive;
            uniform vec3 uCam;
            out vec4 oColor;
            const vec3 KEY = normalize(vec3(-0.45, 0.75, 0.55));
            const vec3 BACK = normalize(vec3(0.6, 0.25, -0.75));
            const vec3 SKY = vec3(1.0, 0.96, 0.9);
            const vec3 GROUND = vec3(0.1, 0.09, 0.08);
            const vec3 KEY_TINT = vec3(1.0, 0.95, 0.88);
            void main() {
                vec3 n = normalize(vN);
                vec3 v = normalize(uCam - vP);
                if (dot(n, v) < -0.3) n = -n;
                float hemi = 0.5 + 0.5 * n.y;
                float key = max((dot(n, KEY) + 0.25) / 1.25, 0.0) * 0.72;
                float back = max(dot(n, BACK), 0.0) * 0.28;
                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * max(dot(n, v), 0.0) * 0.12;
                vec3 amb = mix(GROUND, SKY, hemi) * 0.5;
                vec3 c = uColor * (amb + key * KEY_TINT + back) * vAo + rim * vAo + uEmissive;
                oColor = vec4(min(c, vec3(1.0)), 1.0);
            }
        """.trimIndent()

        val FLAT_VS = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 2) in float aShade;
            uniform mat4 uMvp;
            out float vA;
            void main() {
                vA = aShade;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val FLAT_FS = """
            #version 300 es
            precision mediump float;
            in float vA;
            uniform vec3 uColor;
            uniform float uAlpha;
            out vec4 oColor;
            void main() {
                float a = clamp(vA * uAlpha, 0.0, 1.0);
                oColor = vec4(uColor * a, a);
            }
        """.trimIndent()
    }
}
