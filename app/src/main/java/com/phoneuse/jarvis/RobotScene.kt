package com.phoneuse.jarvis

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/** The parts drawn each frame. GLOW parts are unlit and blended; their mesh's shade is opacity. */
enum class Part(val glow: Boolean) { SHADOW(true), RING(false), HEAD(false), EYE(false), PUPIL(false), LID(false), HIGHLIGHT(true),
    JOINT(false), UPPER_ARM(false), FOREARM(false), PALM(false), FINGER(false), COLLAR(false),
}

class DrawItem(val part: Part, val model: FloatArray, val color: FloatArray, val emissive: FloatArray, val alpha: Float)

/**
 * Places every part from a pose, and the camera, in one place shared by the phone's renderer and the test preview, so
 * what a test draws is what the phone draws.
 */
object RobotScene {
    val BONE = floatArrayOf(0.945f, 0.925f, 0.89f)
    val ORANGE = floatArrayOf(1f, 0.522f, 0f)
    private val INK = floatArrayOf(0.06f, 0.055f, 0.05f)
    private val NONE = floatArrayOf(0f, 0f, 0f)

    /** Half the height of the view, in body units, at the robot; his full height is about 4.9. */
    const val HALF_VIEW = 3.05f
    private const val FOV = (30.0 * PI / 180.0).toFloat()
    private val CAMERA_Y = 0.6f
    private val TARGET_Y = -0.12f
    val distance: Float get() = HALF_VIEW / tan(FOV / 2f)

    /** How far he can roll either side and still be fully on screen, for a view [aspect] wide. */
    fun roam(aspect: Float): Float = max(0f, HALF_VIEW * aspect - 1.6f)

    fun viewProj(aspect: Float): FloatArray {
        val view = Mat4.lookAt(floatArrayOf(0f, CAMERA_Y, distance), floatArrayOf(0f, TARGET_Y, 0f), floatArrayOf(0f, 1f, 0f))
        return Mat4.mul(Mat4.perspective(FOV, aspect, 1f, distance * 3f), view)
    }

    val cameraPos: FloatArray get() = floatArrayOf(0f, CAMERA_Y, distance)

    fun items(p: RobotPose): List<DrawItem> {
        val floor = RobotMesh.FLOOR_Y
        // He rocks about the point where his round bottom touches the floor.
        val body = Mat4.chain(
            Mat4.translate(p.x, p.y, p.z),
            Mat4.translate(0f, floor, 0f),
            Mat4.rotY(p.bodyYaw), Mat4.rotX(p.bodyPitch), Mat4.rotZ(p.lean),
            Mat4.translate(0f, -floor, 0f),
        )
        val ring = Mat4.chain(body, Mat4.translate(0f, RobotMesh.RING_Y, 0f), Mat4.rotZ(p.ringRoll), Mat4.scale(1f, 1f, RobotMesh.RING_DEPTH))
        // The head turns on a hidden joint at the top of the ring, so it never comes off.
        val skull = Mat4.chain(
            body, Mat4.translate(0.08f, 0.17f + p.headLift, 0f),
            Mat4.rotY(p.headYaw), Mat4.rotX(p.headPitch), Mat4.rotZ(p.headRoll),
            Mat4.translate(0f, 1.11f, 0f),
        )
        val d = RobotMesh.EYE_DIR
        val socket = RobotMesh.EYE_DEPTH
        val eyeFrame = Mat4.chain(skull, Mat4.translate(d[0] * socket, d[1] * socket, d[2] * socket), Mat4.alignZ(d))
        val eye = Mat4.mul(eyeFrame, Mat4.scale(p.eyeScale))
        val iris = Mat4.chain(eye, Mat4.rotY(p.pupilX * 0.35f), Mat4.rotX(-p.pupilY * 0.3f))
        // The lid is the top half of a shell around the eye: -90 degrees tucks it inside the socket, +90 shuts the eye.
        val lidAngle = ((90f - 180f * p.lid) * PI / 180.0).toFloat()
        val lid = Mat4.chain(eyeFrame, Mat4.rotX(lidAngle))
        val glow = p.eyeGlow
        val emissive = floatArrayOf(ORANGE[0] * glow * 0.9f, ORANGE[1] * glow * 0.9f, 0f)
        val shadowScale = 1f / (1f + p.y * 0.6f)
        return listOf(
            DrawItem(Part.SHADOW, Mat4.chain(Mat4.translate(p.x, floor - 0.01f, p.z), Mat4.scale(1.25f * shadowScale, 1f, 0.75f * shadowScale)), INK, NONE, 0.42f * shadowScale),
            DrawItem(Part.RING, ring, BONE, NONE, 1f),
            DrawItem(Part.HEAD, skull, BONE, NONE, 1f),
            DrawItem(Part.EYE, eye, ORANGE, emissive, 1f),
            DrawItem(Part.PUPIL, Mat4.mul(iris, Mat4.rotX((PI / 2).toFloat())), INK, NONE, 1f),
            DrawItem(Part.LID, lid, BONE, NONE, 1f),
            DrawItem(Part.HIGHLIGHT, Mat4.chain(iris, Mat4.translate(-0.085f, 0.09f, 0.415f)), floatArrayOf(1f, 1f, 1f), NONE, smooth(0.55f, 0.85f, p.lid) * 0.9f),
            // A dark collar shows between body and head when his arms are out.
            DrawItem(Part.COLLAR, Mat4.chain(body, Mat4.translate(0.04f, 0.13f + p.headLift * 0.5f, 0f), Mat4.scale(1f, 0.6f, 1f), Mat4.scale(0.3f + 0.25f * p.arms)), INK, NONE, 1f),
        ) + RobotArms.items(body, -1f, p.left, p.arms, BONE) + RobotArms.items(body, 1f, p.right, p.arms, BONE)
    }

    private fun smooth(a: Float, b: Float, v: Float): Float {
        val x = ((v - a) / (b - a)).coerceIn(0f, 1f)
        return x * x * (3 - 2 * x)
    }

    /**
     * The lighting, written once here for the preview and mirrored in the phone's shader: a soft sky from above, a warm
     * key light from the top left, a cool fill from behind and a faint edge light. Matte, like bone or stone. In his
     * room [tint] turns that light down with the hour and [lamp] adds the orange light from his right.
     */
    fun shade(n: FloatArray, view: FloatArray, ao: Float, color: FloatArray, emissive: FloatArray, tint: FloatArray = WHITE, lamp: FloatArray = NONE): FloatArray {
        val hemi = 0.5f + 0.5f * n[1]
        val key = max((Mat4.dot(n, KEY) + 0.25f) / 1.25f, 0f) * 0.72f
        val back = max(Mat4.dot(n, BACK), 0f) * 0.28f
        val rim = (1f - max(Mat4.dot(n, view), 0f)).pow(3) * max(Mat4.dot(n, view), 0f) * 0.12f
        val side = max(Mat4.dot(n, LAMP_DIR), 0f)
        // A soft sheen, stronger on the black parts.
        val half = Mat4.norm(floatArrayOf(KEY[0] + view[0], KEY[1] + view[1], KEY[2] + view[2]))
        val shine = max(Mat4.dot(n, half), 0f).pow(28) * (if (color[0] < 0.2f) 0.42f else 0.13f)
        val out = FloatArray(3)
        for (i in 0..2) {
            val amb = (GROUND[i] + (SKY[i] - GROUND[i]) * hemi) * 0.5f
            val own = (color[i] * (amb + key * KEY_TINT[i] + back) * ao + rim * ao) * tint[i]
            out[i] = min(1f, own + color[i] * lamp[i] * side * ao + shine * tint[i] * ao + emissive[i])
        }
        return out
    }

    val WHITE = floatArrayOf(1f, 1f, 1f)
    val LAMP_DIR: FloatArray = Mat4.norm(floatArrayOf(0.85f, -0.1f, -0.25f))
    val KEY: FloatArray = Mat4.norm(floatArrayOf(-0.45f, 0.75f, 0.55f))
    val BACK: FloatArray = Mat4.norm(floatArrayOf(0.6f, 0.25f, -0.75f))
    val SKY = floatArrayOf(1f, 0.96f, 0.9f)
    val GROUND = floatArrayOf(0.1f, 0.09f, 0.08f)
    val KEY_TINT = floatArrayOf(1f, 0.95f, 0.88f)
}
