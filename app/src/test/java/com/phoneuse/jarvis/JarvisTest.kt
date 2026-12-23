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
        assertTrue("eye nearly shut", p.lid < 0.4f)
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

    @Test fun armsReachForTheirHandsAndFoldAway() {
        for (h in listOf(RobotArms.DOWN, RobotArms.EAR, RobotArms.CHIN, RobotArms.TALK, RobotArms.UP, RobotArms.LIMP, RobotArms.TYPE, RobotArms.REACH, RobotArms.HOLD, RobotArms.SHOW)) {
            for (side in listOf(-1f, 1f)) {
                val items = RobotArms.items(Mat4.identity(), side, h.toArray(), 1f, RobotScene.BONE)
                assertTrue(items.all { d -> d.model.all { it.isFinite() } })
                // The wrist is where it was asked to be, or as far that way as the arm goes.
                val wrist = items.filter { it.part == Part.JOINT }.last().model
                val far = sqrt((wrist[12] - side * h.x) * (wrist[12] - side * h.x) + (wrist[13] - h.y) * (wrist[13] - h.y) + (wrist[14] - h.z) * (wrist[14] - h.z))
                assertTrue("$h is out of reach by $far", far < 0.35f)
            }
        }
        assertTrue(RobotArms.items(Mat4.identity(), 1f, RobotArms.DOWN.toArray(), 0f, RobotScene.BONE).isEmpty())
    }

    @Test fun asleepHeIsTheLogoAndAwakeHeHasArms() {
        val b = RobotBrain(enter = false, random = Random(8))
        assertTrue(run(b, 1f).arms > 0.9f)
        b.setMood(RobotMood.SLEEPING)
        assertTrue(run(b, 5f).arms < 0.02f)
    }

    @Test fun atHomeHeGoesWhereHeIsSentAndComesBack() {
        val b = RobotBrain(enter = false, random = Random(9)).apply { atHome = true }
        run(b, 1f)
        b.cue(RobotCue.Visit(RoomSpot.WINDOW, 5f))
        val there = run(b, 4f)
        assertEquals(RoomScene.WINDOW_SPOT[0], there.x, 0.15f)
        // He only rolls left and right.
        assertEquals(0f, there.z, 0.05f)
        b.setMood(RobotMood.LISTENING)
        assertEquals("called, he comes back to his dock", 0f, run(b, 4f).x, 0.15f)
    }

    @Test fun inAConversationHeProjectsFromHisDarkCornerAndComesHome() {
        val b = RobotBrain(enter = false, random = Random(11)).apply { atHome = true; projecting = true; beam = 1f }
        for (m in listOf(RobotMood.THINKING, RobotMood.SPEAKING, RobotMood.IDLE)) {
            b.setMood(m)
            assertEquals("$m", RoomScene.CORNER_X, run(b, 4f).x, 0.15f)
        }
        val light = Paint()
        for (beam in listOf(0f, 0.4f, 1f)) {
            RoomScene.paintBeam(light, RoomScene.CORNER_X, 0.1f, -0.3f, beam, 2f)
            for (k in 0 until light.vertices * 7) assertTrue(light.data[k].isFinite())
            for (k in 0 until light.indices) assertTrue(light.idx[k] in 0 until light.vertices)
        }
        // He stands in the middle of the picture, below the words and above the message box.
        for (aspect in listOf(0.42f, 0.46f, 0.56f)) for (covered in listOf(0.1f, 0.2f, 0.45f)) {
            val cam = RoomCamera.frame(covered, aspect, 1f)
            fun y(at: Float): Float { val p = Mat4.point(RoomScene.viewProj(aspect, cam), RoomScene.CORNER_X, at, 0f); assertEquals(0f, p[0] / p[3], 0.01f); return 0.5f - p[1] / p[3] * 0.5f }
            assertTrue(y(RobotMesh.FLOOR_Y) < 1f - covered)
            assertTrue(y(RobotMesh.FLOOR_Y + 4.9f) > RoomCamera.headTop(covered) - 0.02f)
            assertTrue(RoomCamera.headTop(covered) > 0.25f)
        }
        b.projecting = false
        assertEquals("the conversation over, he comes back to his dock", 0f, run(b, 5f).x, 0.2f)
    }

    @Test fun everythingInTheRoomCanBeTapped() {
        for (aspect in listOf(0.42f, 0.46f, 0.56f)) for (covered in listOf(0.1f, 0.16f, 0.2f)) {
            val cam = RoomCamera.frame(covered, aspect)
            for (hit in listOf(RoomHit.Window, RoomHit.Calendar, RoomHit.Clock, RoomHit.Dial, RoomHit.Letters, RoomHit.Notebooks, RoomHit.Shelf, RoomHit.Lamp)) {
                val (x, y) = RoomScene.label(hit, aspect, cam)!!
                assertTrue("$hit is off the screen at $aspect: $x, $y", x in 0.03f..0.97f && y in 0.02f..0.98f)
                // Its name stands just under it: a finger going up from there finds it.
                val found = (0..60).map { RoomScene.hit(x, y - it * 0.004f, aspect, cam, 0, 0f, 0f) }.firstOrNull { it != RoomHit.Nothing }
                assertEquals(hit, found)
            }
            val feet = Mat4.point(RoomScene.viewProj(aspect, cam), 0f, RobotMesh.FLOOR_Y + 2f, 0f)
            assertEquals(RoomHit.Robot, RoomScene.hit(0.5f, 0.5f - feet[1] / feet[3] * 0.5f, aspect, cam, 12, 0f, 0f))
        }
    }

    @Test fun theRoomIsSoundAtAnyHour() {
        val r = Random(10)
        val still = Paint(); val solid = Paint(); val over = Paint()
        for (i in 0 until 48) {
            val s = RoomState(
                i / 2f, r.nextFloat(), r.nextBoolean(), r.nextFloat(), r.nextFloat(),
                List(r.nextInt(16)) { RoomThing(ThingKind.entries[r.nextInt(6)], it) }, RoomMonth(1 + r.nextInt(28), r.nextInt(7), 28 + r.nextInt(4), r.nextInt()), r.nextInt(5), r.nextBoolean(),
            )
            RoomScene.paintStill(s, still)
            RoomScene.paintMoving(s, i * 1.7f, solid, over, r.nextFloat(), 1f, 0f)
            for (p in listOf(still, solid, over)) {
                for (k in 0 until p.vertices * 7) assertTrue(p.data[k].isFinite())
                for (k in 0 until p.indices) assertTrue(p.idx[k] in 0 until p.vertices)
            }
        }
    }

    /** Draws the same scene the phone draws, in software, so a build can show what he looks like: his moods, then his room. */
    @Test fun previewPoses() {
        val out = File("build/jarvis-preview").apply { mkdirs() }
        val cw = 260; val ch = 290; val rh = 620
        val moods = listOf(RobotMood.IDLE, RobotMood.LISTENING, RobotMood.THINKING, RobotMood.SPEAKING, RobotMood.WORKING, RobotMood.HAPPY, RobotMood.SAD, RobotMood.SLEEPING)
        val sheet = BufferedImage(cw * 4, ch * 2 + rh, BufferedImage.TYPE_INT_RGB)
        val g = sheet.graphics
        moods.forEachIndexed { i, m ->
            val b = RobotBrain(enter = false, random = Random(5))
            b.setMood(m)
            if (m == RobotMood.LISTENING || m == RobotMood.SPEAKING) b.level = 0.7f
            g.drawImage(Preview.render(run(b, if (m == RobotMood.SLEEPING) 9f else 2.2f), cw, ch), (i % 4) * cw, (i / 4) * ch, null)
        }
        val things = ThingKind.entries.mapIndexed { i, k -> RoomThing(k, i) }
        val month = RoomMonth(23, 1, 31, 0x0C400808)
        val rooms = listOf(
            RoomState(21.8f, 0.9f, false, 0.1f, 0f, things, month, 2), RoomState(7f, 0.7f, false, 0.3f, 0f, things.take(3), month),
            RoomState(18.4f, 0.6f, false, 0.3f, 0f, things, month, 1), RoomState(1f, 0.3f, true, 0.8f, 0.7f, things, month),
        )
        rooms.forEachIndexed { i, s ->
            val b = RobotBrain(enter = false, random = Random(5)).apply { atHome = true }
            if (i == 3) b.setMood(RobotMood.SLEEPING)
            if (i == 1) { b.projecting = true; b.beam = 1f }
            val pose = run(b, if (i == 3) 9f else 2.2f)
            g.drawImage(RoomPicture.render(pose, s, 3f, cw, rh, RoomCamera.frame(0.14f, cw / rh.toFloat(), if (i == 1) 1f else 0f), beam = if (i == 1) 1f else 0f), i * cw, ch * 2, null)
        }
        g.dispose()
        ImageIO.write(sheet, "jpg", File(out, "sheet.jpg"))
        assertTrue(File(out, "sheet.jpg").length() > 1000)
    }
}
