package com.phoneuse.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

class JarvisTest {
    private fun run(brain: RobotBrain, secs: Float): RobotPose {
        var p = RobotPose()
        repeat((secs * 60).toInt()) { p = brain.step(1f / 60f) }
        return p
    }

    @Test fun meshesAreSound() {
        for (m in listOf(RobotMesh.ring(), RobotMesh.head(), RobotMesh.sphere(0.4f, 16, 12), RobotMesh.shadowDisc())) {
            assertTrue(m.pos.all { it.isFinite() } && m.nrm.all { it.isFinite() })
            assertTrue(m.idx.all { it in 0 until m.vertexCount })
            for (i in 0 until m.vertexCount) {
                val l = sqrt(m.nrm[i * 3] * m.nrm[i * 3] + m.nrm[i * 3 + 1] * m.nrm[i * 3 + 1] + m.nrm[i * 3 + 2] * m.nrm[i * 3 + 2])
                assertEquals(1f, l, 0.02f)
            }
        }
    }

    @Test fun eyeSitsInsideTheHeadShell() {
        val head = RobotMesh.head()
        val d = RobotMesh.EYE_DIR
        // The deepest point of the socket is below the shell, and the eye's front stays inside it.
        var deepest = Float.MAX_VALUE
        for (i in 0 until head.vertexCount) {
            val x = head.pos[i * 3]; val y = head.pos[i * 3 + 1]; val z = head.pos[i * 3 + 2]
            if (x * d[0] + y * d[1] + z * d[2] > 0.99f * sqrt(x * x + y * y + z * z)) deepest = min(deepest, sqrt(x * x + y * y + z * z))
        }
        assertTrue(deepest < RobotMesh.HEAD_R - 0.2f)
        assertTrue(RobotMesh.EYE_DEPTH + RobotMesh.LID_R < RobotMesh.HEAD_R)
    }

    @Test fun rollsInAndOpensHisEye() {
        val b = RobotBrain(enter = true, random = Random(1))
        val start = b.step(1f / 60f)
        assertTrue(start.x > 3f && start.lid < 0.2f)
        val p = run(b, 4f)
        assertEquals(0f, p.x, 0.1f)
        assertTrue(p.lid > 0.6f)
    }

    @Test fun rocksHimselfToSleep() {
        val b = RobotBrain(enter = false, random = Random(2))
        run(b, 1f)
        b.setMood(RobotMood.SLEEPING)
        var maxLean = 0f
        repeat(120) { maxLean = max(maxLean, abs(b.step(1f / 60f).lean)) }
        val p = run(b, 8f)
        assertTrue("rocks first", maxLean > 0.1f)
        assertTrue("eye nearly shut", p.lid < 0.15f)
        assertEquals(0f, p.mouthGlow, 0.02f)
        assertTrue("settles", abs(p.lean - 0.1f) < 0.03f)
    }

    @Test fun moodsShowOnTheFace() {
        val b = RobotBrain(enter = false, random = Random(3))
        b.setMood(RobotMood.HAPPY)
        assertTrue(run(b, 1.5f).mouthCurve > 0.7f)
        b.setMood(RobotMood.SAD)
        val sad = run(b, 1.5f)
        assertTrue(sad.mouthCurve < -0.5f && sad.headPitch > 0.2f)
        b.setMood(RobotMood.LISTENING)
        b.level = 1f
        val l = run(b, 1.5f)
        assertTrue(l.z > 0.3f && l.eyeGlow > 0.8f)
    }

    @Test fun staysFiniteThroughAnything() {
        val r = Random(4)
        val b = RobotBrain(enter = true, random = r)
        val cues = listOf(RobotCue.Nod, RobotCue.Shake, RobotCue.Tap, RobotCue.Startle(1f), RobotCue.Stroke(-1f), RobotCue.Flick(1f), RobotCue.Enter)
        repeat(6000) { i ->
            if (i % 97 == 0) b.setMood(RobotMood.entries[r.nextInt(RobotMood.entries.size)])
            if (i % 61 == 0) b.cue(cues[r.nextInt(cues.size)])
            b.level = r.nextFloat()
            val p = b.step(if (i % 50 == 0) 0.2f else 1f / 60f)
            assertTrue(p.isFinite())
            assertTrue(p.lid in 0f..1f)
        }
    }

    @Test fun chatMoodFollowsWhatHappened() {
        val now = 100_000L
        assertEquals(RobotMood.SPEAKING, ChatMood.of(now, true, true, 0, 0, now))
        assertEquals(RobotMood.THINKING, ChatMood.of(now, false, true, now + 9, 0, now))
        assertEquals(RobotMood.HAPPY, ChatMood.of(now, false, false, now + 9, 0, now))
        assertEquals(RobotMood.SAD, ChatMood.of(now, false, false, 0, now + 9, now))
        assertEquals(RobotMood.SLEEPING, ChatMood.of(now, false, false, 0, 0, now - ChatMood.SLEEP_AFTER_MS - 1))
        assertEquals(RobotMood.IDLE, ChatMood.of(now, false, false, 0, 0, now))
    }

    /** Draws the same scene the phone draws, in software, so a build can show what he looks like. */
    @Test fun previewPoses() {
        val out = File("build/jarvis-preview").apply { mkdirs() }
        val poses = linkedMapOf<String, RobotBrain.() -> Unit>(
            "1-idle" to { setMood(RobotMood.IDLE) },
            "2-listening" to { setMood(RobotMood.LISTENING); level = 0.8f },
            "3-thinking" to { setMood(RobotMood.THINKING) },
            "4-happy" to { setMood(RobotMood.HAPPY) },
            "5-sad" to { setMood(RobotMood.SAD) },
            "6-speaking" to { setMood(RobotMood.SPEAKING) },
            "7-sleeping" to { setMood(RobotMood.SLEEPING) },
        )
        // One contact sheet: the seven moods, then him rolling in.
        val cw = 300; val ch = 330
        val sheet = BufferedImage(cw * 4, ch * 2 + 220, BufferedImage.TYPE_INT_RGB)
        val g = sheet.graphics
        poses.entries.forEachIndexed { i, (name, set) ->
            val b = RobotBrain(enter = false, random = Random(5))
            b.set()
            val pose = run(b, if (name == "7-sleeping") 9f else 2.2f)
            val img = Preview.render(pose, cw, ch)
            ImageIO.write(img, "png", File(out, "$name.png"))
            g.drawImage(img, (i % 4) * cw, (i / 4) * ch, null)
        }
        val b = RobotBrain(enter = true, random = Random(6))
        run(b, 0.45f)
        g.drawImage(Preview.render(run(b, 0.2f), cw * 2, 220), 0, ch * 2, null)
        g.drawImage(Preview.render(run(b, 0.35f), cw * 2, 220), cw * 2, ch * 2, null)
        g.dispose()
        ImageIO.write(sheet, "jpg", File(out, "sheet.jpg"))
        assertTrue(File(out, "sheet.jpg").length() > 1000)
    }
}

/** A small software rasteriser with the same scene, camera and lighting as the phone. */
object Preview {
    private val BG = floatArrayOf(0.043f, 0.039f, 0.035f)

    fun render(pose: RobotPose, w: Int, h: Int): BufferedImage {
        val aspect = w.toFloat() / h
        val vp = RobotScene.viewProj(aspect)
        val cam = RobotScene.cameraPos
        val color = Array(h) { Array(w) { BG.copyOf() } }
        val depth = Array(h) { FloatArray(w) { Float.MAX_VALUE } }
        val meshes = mapOf(
            Part.RING to RobotMesh.ring(),
            Part.HEAD to RobotMesh.head(),
            Part.EYE to RobotMesh.sphere(RobotMesh.EYE_R, 40, 30),
            Part.PUPIL to RobotMesh.sphere(0.17f, 32, 24),
            Part.LID to RobotMesh.sphere(RobotMesh.LID_R, 40, 16, (Math.PI / 2).toFloat()),
            Part.HIGHLIGHT to RobotMesh.sphere(0.028f, 12, 8),
            Part.SHADOW to RobotMesh.shadowDisc(),
        )
        val mp = FloatArray(RobotMesh.mouthVertexCount() * 3); val ma = FloatArray(RobotMesh.mouthVertexCount())
        RobotMesh.mouth(pose.mouthCurve, mp, ma)
        val mouth = Mesh(mp, FloatArray(mp.size), ma, RobotMesh.mouthIndices)
        val items = RobotScene.items(pose)
        val order = items.filter { it.part == Part.SHADOW } + items.filter { !it.part.glow } + items.filter { it.part == Part.MOUTH || it.part == Part.HIGHLIGHT }
        for (item in order) {
            val m = if (item.part == Part.MOUTH) mouth else meshes.getValue(item.part)
            val mvp = Mat4.mul(vp, item.model)
            val n = m.vertexCount
            val sx = FloatArray(n); val sy = FloatArray(n); val sz = FloatArray(n)
            val col = Array(n) { FloatArray(3) }
            val a = FloatArray(n)
            for (i in 0 until n) {
                val c = Mat4.point(mvp, m.pos[i * 3], m.pos[i * 3 + 1], m.pos[i * 3 + 2])
                sx[i] = (c[0] / c[3] * 0.5f + 0.5f) * w; sy[i] = (0.5f - c[1] / c[3] * 0.5f) * h; sz[i] = c[2] / c[3]
                if (item.part.glow) {
                    col[i] = item.color; a[i] = (m.ao[i] * item.alpha).coerceIn(0f, 1f)
                } else {
                    val wp = Mat4.point(item.model, m.pos[i * 3], m.pos[i * 3 + 1], m.pos[i * 3 + 2])
                    var nn = Mat4.direction(item.model, m.nrm[i * 3], m.nrm[i * 3 + 1], m.nrm[i * 3 + 2])
                    val v = Mat4.norm(floatArrayOf(cam[0] - wp[0], cam[1] - wp[1], cam[2] - wp[2]))
                    if (Mat4.dot(nn, v) < -0.3f) nn = floatArrayOf(-nn[0], -nn[1], -nn[2])
                    col[i] = RobotScene.shade(nn, v, m.ao[i], item.color, item.emissive); a[i] = 1f
                }
            }
            val idx = m.idx
            var t = 0
            while (t < idx.size) {
                tri(idx[t], idx[t + 1], idx[t + 2], sx, sy, sz, col, a, color, depth, w, h, !item.part.glow, item.part == Part.MOUTH || item.part == Part.HIGHLIGHT)
                t += 3
            }
        }
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            val c = color[y][x]
            img.setRGB(x, y, (to8(c[0]) shl 16) or (to8(c[1]) shl 8) or to8(c[2]))
        }
        return img
    }

    private fun to8(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun tri(
        i0: Int, i1: Int, i2: Int, sx: FloatArray, sy: FloatArray, sz: FloatArray, col: Array<FloatArray>, a: FloatArray,
        color: Array<Array<FloatArray>>, depth: Array<FloatArray>, w: Int, h: Int, writeDepth: Boolean, offset: Boolean,
    ) {
        val minX = max(0, min(sx[i0], min(sx[i1], sx[i2])).toInt()); val maxX = min(w - 1, max(sx[i0], max(sx[i1], sx[i2])).toInt() + 1)
        val minY = max(0, min(sy[i0], min(sy[i1], sy[i2])).toInt()); val maxY = min(h - 1, max(sy[i0], max(sy[i1], sy[i2])).toInt() + 1)
        val area = (sx[i1] - sx[i0]) * (sy[i2] - sy[i0]) - (sx[i2] - sx[i0]) * (sy[i1] - sy[i0])
        if (abs(area) < 1e-6f) return
        for (y in minY..maxY) for (x in minX..maxX) {
            val px = x + 0.5f; val py = y + 0.5f
            val w0 = ((sx[i1] - px) * (sy[i2] - py) - (sx[i2] - px) * (sy[i1] - py)) / area
            val w1 = ((sx[i2] - px) * (sy[i0] - py) - (sx[i0] - px) * (sy[i2] - py)) / area
            val w2 = 1f - w0 - w1
            if (w0 < 0 || w1 < 0 || w2 < 0) continue
            val z = w0 * sz[i0] + w1 * sz[i1] + w2 * sz[i2] - if (offset) 0.0004f else 0f
            if (z >= depth[y][x] || z < -1f) continue
            val al = w0 * a[i0] + w1 * a[i1] + w2 * a[i2]
            val dst = color[y][x]
            for (k in 0..2) {
                val c = w0 * col[i0][k] + w1 * col[i1][k] + w2 * col[i2][k]
                dst[k] = c * al + dst[k] * (1f - al)
            }
            if (writeDepth) depth[y][x] = z
        }
    }
}
