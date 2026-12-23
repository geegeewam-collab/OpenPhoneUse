package com.phoneuse.jarvis

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Draws Jarvis with OpenGL ES 3 into a transparent surface. Must be created and used on the drawing thread that owns
 * the GL context. The lighting mirrors [RobotScene.shade].
 */
class RobotRenderer {
    private class Gpu(val vao: Int, val count: Int, val vbo: Int)

    /** Coloured triangles that are sent again whenever they change (the room). */
    private class Stream(val vao: Int, val vbo: Int, val ebo: Int) {
        var count = 0
        var floats: java.nio.FloatBuffer = java.nio.FloatBuffer.allocate(0)
        var ints: java.nio.IntBuffer = java.nio.IntBuffer.allocate(0)
    }

    private var lit = 0
    private var flat = 0
    private var painted = 0
    private val meshes = HashMap<Part, Gpu>()
    private var still: Stream? = null
    private var moving: Stream? = null
    private var over: Stream? = null
    private var light: Stream? = null
    private val paint = Paint()
    private val paintOver = Paint()
    private var stillKey: Any? = null
    private var width = 1
    private var height = 1

    fun create() {
        lit = program(LIT_VS, LIT_FS)
        flat = program(FLAT_VS, FLAT_FS)
        for (part in Part.entries) meshes[part] = upload(RobotMesh.of(part))
    }

    fun resize(w: Int, h: Int) {
        width = maxOf(1, w); height = maxOf(1, h)
        GLES30.glViewport(0, 0, width, height)
    }

    val aspect: Float get() = width.toFloat() / height

    fun draw(pose: RobotPose) {
        clear()
        robot(pose, RobotScene.viewProj(aspect), RobotScene.cameraPos, null)
    }

    /** Jarvis at home: the room behind, around and in front of him. [t] in seconds; [voice] is how loud he speaks. */
    fun drawRoom(pose: RobotPose, s: RoomState, cam: RoomCamera, t: Float, voice: Float, beam: Float = 0f) {
        clear()
        val vp = RoomScene.viewProj(aspect, cam)
        val still = still ?: stream().also { still = it }
        val moving = moving ?: stream().also { moving = it }
        val over = over ?: stream().also { over = it }
        val key = RoomScene.stillKey(s)
        if (key != stillKey) {
            RoomScene.paintStill(s, paint)
            send(still, paint, GLES30.GL_STATIC_DRAW)
            stillKey = key
        }
        RoomScene.paintMoving(s, t, paint, paintOver, voice, pose.x, pose.z, beam)
        send(moving, paint, GLES30.GL_STREAM_DRAW)
        send(over, paintOver, GLES30.GL_STREAM_DRAW)
        if (painted == 0) painted = program(PAINT_VS, PAINT_FS)
        GLES30.glUseProgram(painted)
        GLES30.glUniformMatrix4fv(GLES30.glGetUniformLocation(painted, "uMvp"), 1, false, vp, 0)
        show(still)
        show(moving)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        show(over)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        robot(pose, vp, RoomScene.eye(cam), RoomScene.onRobot(s, pose.x))
        if (beam > 0.01f) {
            // In front of him: the light starts at his eye.
            val light = light ?: stream().also { light = it }
            RoomScene.paintBeam(paintOver, pose.x, pose.headYaw, pose.headPitch, beam, t)
            send(light, paintOver, GLES30.GL_STREAM_DRAW)
            GLES30.glUseProgram(painted)
            GLES30.glEnable(GLES30.GL_BLEND)
            GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
            GLES30.glDepthMask(false)
            show(light)
            GLES30.glDepthMask(true)
            GLES30.glDisable(GLES30.GL_BLEND)
        }
    }

    private fun clear() {
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
    }

    private fun stream(): Stream {
        val ids = IntArray(3)
        GLES30.glGenVertexArrays(1, ids, 0)
        GLES30.glGenBuffers(2, ids, 1)
        GLES30.glBindVertexArray(ids[0])
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1])
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[2])
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, STRIDE, 12)
        GLES30.glBindVertexArray(0)
        return Stream(ids[0], ids[1], ids[2])
    }

    private fun send(s: Stream, p: Paint, usage: Int) {
        val n = p.vertices * 7
        if (s.floats.capacity() < n) s.floats = ByteBuffer.allocateDirect(p.data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        if (s.ints.capacity() < p.indices) s.ints = ByteBuffer.allocateDirect(p.idx.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
        s.floats.clear(); s.floats.put(p.data, 0, n); s.floats.flip()
        s.ints.clear(); s.ints.put(p.idx, 0, p.indices); s.ints.flip()
        GLES30.glBindVertexArray(s.vao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, s.vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * 4, s.floats, usage)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, s.ebo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, p.indices * 4, s.ints, usage)
        GLES30.glBindVertexArray(0)
        s.count = p.indices
    }

    private fun show(s: Stream) {
        if (s.count == 0) return
        GLES30.glBindVertexArray(s.vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, s.count, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun robot(pose: RobotPose, vp: FloatArray, cam: FloatArray, light: RoomScene.OnRobot?) {
        val items = RobotScene.items(pose)

        // The contact shadow first, without writing depth, so the body covers it.
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        items.first { it.part == Part.SHADOW }.let { drawFlat(it, vp) }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)

        GLES30.glUseProgram(lit)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uCam"), 1, cam, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uTint"), 1, light?.tint ?: RobotScene.WHITE, 0)
        GLES30.glUniform3fv(GLES30.glGetUniformLocation(lit, "uLamp"), 1, light?.lamp ?: DARK, 0)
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

        // The glint in the eye, blended over the shell.
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-2f, -2f)
        for (it in items) if (it.part == Part.HIGHLIGHT) drawFlat(it, vp)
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

    fun release() {
        meshes.values.forEach {
            GLES30.glDeleteVertexArrays(1, intArrayOf(it.vao), 0)
            GLES30.glDeleteBuffers(1, intArrayOf(it.vbo), 0)
        }
        meshes.clear()
        for (s in listOfNotNull(still, moving, over, light)) {
            GLES30.glDeleteVertexArrays(1, intArrayOf(s.vao), 0)
            GLES30.glDeleteBuffers(2, intArrayOf(s.vbo, s.ebo), 0)
        }
        still = null; moving = null; over = null; light = null; stillKey = null
        if (painted != 0) GLES30.glDeleteProgram(painted)
        painted = 0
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
        val DARK = floatArrayOf(0f, 0f, 0f)

        val PAINT_VS = """
            #version 300 es
            layout(location = 0) in vec3 aPos;
            layout(location = 1) in vec4 aColor;
            uniform highp mat4 uMvp;
            out vec4 vColor;
            void main() {
                vColor = aColor;
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        // A grain too fine to see keeps the dark, slow gradients of the walls from showing bands.
        val PAINT_FS = """
            #version 300 es
            precision highp float;
            in vec4 vColor;
            out vec4 oColor;
            void main() {
                float g = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5;
                oColor = vec4(clamp(vColor.rgb + step(0.001, vColor.r + vColor.g + vColor.b) * g / 170.0, 0.0, 1.0), vColor.a);
            }
        """.trimIndent()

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
            uniform vec3 uTint;
            uniform vec3 uLamp;
            out vec4 oColor;
            const vec3 LAMP_DIR = normalize(vec3(0.85, -0.1, -0.25));
            const vec3 KEY = normalize(vec3(-0.45, 0.75, 0.55));
            const vec3 BACK = normalize(vec3(0.6, 0.25, -0.75));
            const vec3 SKY = vec3(1.0, 0.96, 0.9);
            const vec3 GROUND = vec3(0.1, 0.09, 0.08);
            const vec3 KEY_TINT = vec3(1.0, 0.95, 0.88);
            void main() {
                vec3 n = normalize(vN);
                vec3 v = normalize(uCam - vP);
                float hemi = 0.5 + 0.5 * n.y;
                float key = max((dot(n, KEY) + 0.25) / 1.25, 0.0) * 0.72;
                float back = max(dot(n, BACK), 0.0) * 0.28;
                float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0) * max(dot(n, v), 0.0) * 0.12;
                vec3 amb = mix(GROUND, SKY, hemi) * 0.5;
                float shine = pow(max(dot(n, normalize(KEY + v)), 0.0), 28.0) * (uColor.r < 0.2 ? 0.42 : 0.13);
                vec3 own = (uColor * (amb + key * KEY_TINT + back) * vAo + rim * vAo) * uTint;
                vec3 c = own + uColor * uLamp * max(dot(n, LAMP_DIR), 0.0) * vAo + shine * uTint * vAo + uEmissive;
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
