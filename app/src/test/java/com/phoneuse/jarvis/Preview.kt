package com.phoneuse.jarvis

import java.awt.image.BufferedImage
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A small software rasteriser with the same scene, camera and lighting as the phone. */
class Raster(val w: Int, val h: Int, bg: FloatArray = floatArrayOf(0.043f, 0.039f, 0.035f)) {
    private val color = FloatArray(w * h * 3) { bg[it % 3] }
    private val depth = FloatArray(w * h) { Float.MAX_VALUE }

    fun robot(pose: RobotPose, vp: FloatArray, cam: FloatArray, light: RoomScene.OnRobot? = null) {
        val items = RobotScene.items(pose)
        for (item in items.filter { it.part == Part.SHADOW } + items.filter { !it.part.glow } + items.filter { it.part == Part.HIGHLIGHT }) {
            val m = MESHES.getValue(item.part)
            val n = m.vertexCount
            val out = Paint()
            for (i in 0 until n) {
                val wp = Mat4.point(item.model, m.pos[i * 3], m.pos[i * 3 + 1], m.pos[i * 3 + 2])
                if (item.part.glow) {
                    val a = (m.ao[i] * item.alpha).coerceIn(0f, 1f)
                    out.v(wp[0], wp[1], wp[2], item.color[0] * a, item.color[1] * a, item.color[2] * a, a)
                } else {
                    val nn = Mat4.direction(item.model, m.nrm[i * 3], m.nrm[i * 3 + 1], m.nrm[i * 3 + 2])
                    val v = Mat4.norm(floatArrayOf(cam[0] - wp[0], cam[1] - wp[1], cam[2] - wp[2]))
                    val c = if (light == null) RobotScene.shade(nn, v, m.ao[i], item.color, item.emissive)
                    else RobotScene.shade(nn, v, m.ao[i], item.color, item.emissive, light.tint, light.lamp)
                    out.v(wp[0], wp[1], wp[2], c[0], c[1], c[2], 1f)
                }
            }
            var t = 0
            while (t < m.idx.size) { out.tri(m.idx[t], m.idx[t + 1], m.idx[t + 2]); t += 3 }
            paint(out, vp, solid = !item.part.glow, nudge = if (item.part == Part.HIGHLIGHT) 0.0004f else 0f)
        }
    }

    fun paint(p: Paint, vp: FloatArray, solid: Boolean, nudge: Float = 0f) {
        val s = FloatArray(p.vertices * 3)
        for (i in 0 until p.vertices) {
            val c = Mat4.point(vp, p.data[i * 7], p.data[i * 7 + 1], p.data[i * 7 + 2])
            s[i * 3] = (c[0] / c[3] * 0.5f + 0.5f) * w; s[i * 3 + 1] = (0.5f - c[1] / c[3] * 0.5f) * h; s[i * 3 + 2] = c[2] / c[3]
        }
        var t = 0
        while (t < p.indices) { tri(p, s, p.idx[t], p.idx[t + 1], p.idx[t + 2], solid, nudge); t += 3 }
    }

    private fun tri(p: Paint, s: FloatArray, a: Int, b: Int, c: Int, solid: Boolean, nudge: Float) {
        val ax = s[a * 3]; val ay = s[a * 3 + 1]; val bx = s[b * 3]; val by = s[b * 3 + 1]; val cx = s[c * 3]; val cy = s[c * 3 + 1]
        val x0 = max(0, min(ax, min(bx, cx)).toInt()); val x1 = min(w - 1, max(ax, max(bx, cx)).toInt() + 1)
        val y0 = max(0, min(ay, min(by, cy)).toInt()); val y1 = min(h - 1, max(ay, max(by, cy)).toInt() + 1)
        val area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
        if (abs(area) < 1e-6f) return
        for (y in y0..y1) for (x in x0..x1) {
            val px = x + 0.5f; val py = y + 0.5f
            val w0 = ((bx - px) * (cy - py) - (cx - px) * (by - py)) / area
            val w1 = ((cx - px) * (ay - py) - (ax - px) * (cy - py)) / area
            val w2 = 1f - w0 - w1
            if (w0 < 0 || w1 < 0 || w2 < 0) continue
            val z = w0 * s[a * 3 + 2] + w1 * s[b * 3 + 2] + w2 * s[c * 3 + 2] - nudge
            val at = y * w + x
            if (z >= depth[at] || z < -1f || z > 1f) continue
            fun ch(k: Int) = w0 * p.data[a * 7 + 3 + k] + w1 * p.data[b * 7 + 3 + k] + w2 * p.data[c * 7 + 3 + k]
            val al = if (solid) 1f else ch(3)
            for (k in 0..2) color[at * 3 + k] = ch(k) + color[at * 3 + k] * (1f - al)
            if (solid) depth[at] = z
        }
    }

    fun image(): BufferedImage {
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until w * h) img.setRGB(i % w, i / w, (to8(color[i * 3]) shl 16) or (to8(color[i * 3 + 1]) shl 8) or to8(color[i * 3 + 2]))
        return img
    }

    private fun to8(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    companion object {
        val MESHES = Part.entries.associateWith { RobotMesh.of(it) }
    }
}

/** Jarvis alone, as over another app. */
object Preview {
    fun render(pose: RobotPose, w: Int, h: Int): BufferedImage =
        Raster(w, h).apply { robot(pose, RobotScene.viewProj(w.toFloat() / h), RobotScene.cameraPos) }.image()
}

/** Jarvis at home. Drawn at twice the size and shrunk, as the phone smooths its edges too. */
object RoomPicture {
    fun render(pose: RobotPose, s: RoomState, t: Float, w: Int, h: Int, cam: RoomCamera, voice: Float = 0f, beam: Float = 0f): BufferedImage {
        val r = Raster(w * 2, h * 2)
        val vp = RoomScene.viewProj(w.toFloat() / h, cam)
        val still = Paint(); val solid = Paint(); val over = Paint()
        RoomScene.paintStill(s, still)
        RoomScene.paintMoving(s, t, solid, over, voice, pose.x, pose.z, beam)
        r.paint(still, vp, solid = true)
        r.paint(solid, vp, solid = true)
        r.paint(over, vp, solid = false)
        r.robot(pose, vp, RoomScene.eye(cam), RoomScene.onRobot(s, pose.x))
        val light = Paint(); RoomScene.paintBeam(light, pose.x, pose.headYaw, pose.headPitch, beam, t); r.paint(light, vp, solid = false)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        img.createGraphics().apply {
            setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(r.image(), 0, 0, w, h, null)
            dispose()
        }
        return img
    }
}
