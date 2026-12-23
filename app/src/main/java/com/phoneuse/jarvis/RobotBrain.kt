package com.phoneuse.jarvis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** What Jarvis is doing; the screen he is on decides it, the brain turns it into movement. */
enum class RobotMood { SLEEPING, IDLE, LISTENING, THINKING, SPEAKING, HAPPY, SAD, WORKING }

/** One-off reactions on top of the mood. [side] and [dir] are -1 (left) or 1 (right) of the screen. */
sealed interface RobotCue {
    data object Enter : RobotCue
    data object Nod : RobotCue
    data object Shake : RobotCue
    data object Wave : RobotCue
    data object Tap : RobotCue
    data class Startle(val side: Float) : RobotCue
    data class Stroke(val dir: Float) : RobotCue
    data class Flick(val dir: Float) : RobotCue
    /** Something happened at this angle (radians, right and down positive): he looks there for a moment. */
    data class Look(val yaw: Float, val pitch: Float) : RobotCue
    /** At home: go and stand somewhere for [secs]. */
    data class Visit(val spot: RoomSpot, val secs: Float = 7f) : RobotCue
}

/** Where he can be in his room. */
enum class RoomSpot { DOCK, WINDOW, SHELF, CORNER }

/** Everything the renderer needs for one frame. Angles in radians; lid and glows 0..1. */
data class RobotPose(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val bodyYaw: Float = 0f,
    val bodyPitch: Float = 0f,
    val lean: Float = 0f,
    val ringRoll: Float = 0f,
    val headYaw: Float = 0f,
    val headPitch: Float = 0f,
    val headRoll: Float = 0f,
    val headLift: Float = 0f,
    val lid: Float = 0f,
    val eyeGlow: Float = 0.2f,
    val eyeScale: Float = 1f,
    val pupilX: Float = 0f,
    val pupilY: Float = 0f,
    val mouthGlow: Float = 0f,
    val mouthCurve: Float = 0f,
    /** How far his arms are out, 0 (folded away: the logo) .. 1. */
    val arms: Float = 0f,
    val left: FloatArray = RobotArms.DOWN.toArray(),
    val right: FloatArray = RobotArms.DOWN.toArray(),
) {
    fun isFinite(): Boolean = listOf(
        x, y, z, bodyYaw, bodyPitch, lean, ringRoll, headYaw, headPitch, headRoll, headLift,
        lid, eyeGlow, eyeScale, pupilX, pupilY, mouthGlow, mouthCurve, arms,
    ).all { it.isFinite() } && left.all { it.isFinite() } && right.all { it.isFinite() }
}

/** A damped spring: what gives every move its weight, overshoot and settle. */
class Spring(var value: Float, var velocity: Float = 0f) {
    fun step(target: Float, stiffness: Float, damping: Float, dt: Float): Float {
        velocity += ((target - value) * stiffness - velocity * damping) * dt
        value += velocity * dt
        return value
    }
}

/**
 * Turns a mood, the microphone level and cues into a pose, one frame at a time. Plain Kotlin with no clock of its own,
 * so the same steps can be played in a test. Kept by the drawing thread only.
 */
class RobotBrain(enter: Boolean = true, private val random: Random = Random.Default) {
    var mood: RobotMood = RobotMood.IDLE
        private set
    /** Microphone loudness, 0..1, while listening. */
    var level = 0f
    /** True in his own room: when nobody needs him he wanders to the window or his shelf and back to the dock. */
    var atHome = false
    /** In a conversation: he stands in the dark corner of his home and shows it in the air above him. */
    var projecting = false
    /** How brightly he projects, 0..1: full while an answer is coming. */
    var beam = 0f
    /** How far he may roll either side of home, in body units; set from the view's width. */
    var roam = 2f

    private var t = 0f
    private var moodSince = 0f
    private var prevMood = RobotMood.IDLE

    private val x = Spring(if (enter) 6f else 0f)
    private var xTarget = 0f
    private var xHoldUntil = 0f
    private var prevVx = 0f
    private val z = Spring(0f)
    private val lean = Spring(0f)
    private var y = 0f
    private var vy = 0f
    private val headYaw = Spring(0f)
    private val headPitch = Spring(if (enter) 0.2f else 0f)
    private val headRoll = Spring(0f)
    private val lid = Spring(if (enter) 0.05f else 0.85f)
    private val glow = Spring(0.2f)
    private val eyeScale = Spring(1f)
    private val mouthGlow = Spring(0f)
    private val mouthCurve = Spring(0f)
    private var pupilX = 0f
    private var pupilY = 0f

    private var entering = enter
    private var nodAt = -9f
    private var shakeAt = -9f
    private var waveAt = -9f
    private val arms = Spring(if (enter) 0f else 1f)
    private val leftHand = Array(10) { Spring(RobotArms.DOWN.toArray()[it]) }
    private val rightHand = Array(10) { Spring(RobotArms.DOWN.toArray()[it]) }
    private var armsLed = false
    private var startleAt = -9f
    private var startleSide = 0f
    private var strokeAt = -9f
    private var strokeDir = 0f
    private var offendedUntil = -9f
    private var offendedDir = 0f
    private var tapAt = -9f
    private var sleepAt = -9f
    private var wakeAt = -9f
    private var blinkAt = 2f
    private var glanceAt = 1.5f
    private var glanceYaw = 0f
    private var glancePitch = 0f
    private var lookUntil = -9f
    private var lookYaw = 0f
    private var lookPitch = 0f
    private var spot = RoomSpot.DOCK
    private var spotUntil = 0f
    private var strollAt = 12f
    private var roll = 0f

    /** Puts him at [x] at once, without rolling there. */
    fun standAt(x: Float) {
        this.x.value = x; this.x.velocity = 0f; prevVx = 0f
    }

    fun setMood(m: RobotMood) {
        if (m == mood) return
        prevMood = mood
        mood = m
        moodSince = t
        if (m == RobotMood.SLEEPING) sleepAt = t
        if (prevMood == RobotMood.SLEEPING) {
            wakeAt = t
            vy = max(vy, 1.2f)
        }
    }

    fun cue(c: RobotCue) {
        when (c) {
            RobotCue.Enter -> { x.value = roam + 4f; x.velocity = 0f; entering = true; lid.value = 0.05f }
            RobotCue.Nod -> nodAt = t
            RobotCue.Shake -> shakeAt = t
            RobotCue.Wave -> waveAt = t
            RobotCue.Tap -> { tapAt = t; if (y <= 0.001f) vy = 2.6f }
            is RobotCue.Startle -> { startleAt = t; startleSide = c.side; if (y <= 0.001f) vy = 3.2f }
            is RobotCue.Stroke -> { strokeAt = t; strokeDir = c.dir }
            is RobotCue.Look -> { lookUntil = t + 1.6f; lookYaw = c.yaw; lookPitch = c.pitch }
            is RobotCue.Visit -> { spot = c.spot; spotUntil = t + c.secs; strollAt = t + c.secs + 14f }
            is RobotCue.Flick -> {
                xTarget = c.dir * min(roam, 2.6f)
                xHoldUntil = t + 0.7f
                offendedUntil = t + 2.6f
                offendedDir = c.dir
            }
        }
    }

    fun step(dtIn: Float): RobotPose {
        val dt = dtIn.coerceIn(0.001f, 0.05f)
        t += dt
        val m = mood
        val since = t - moodSince
        val sleeping = m == RobotMood.SLEEPING

        // Rolling: home is the middle; a flick sends him off and he comes back once the hold ends.
        if (t > xHoldUntil) xTarget = 0f
        // At home he strolls when nothing is going on, and comes back to his dock the moment something is.
        val free = atHome && m == RobotMood.IDLE && !entering && t > xHoldUntil
        if (free && !projecting && t > strollAt) {
            spot = if (random.nextFloat() < 0.6f) RoomSpot.WINDOW else RoomSpot.SHELF
            spotUntil = t + 6f + random.nextFloat() * 6f
            strollAt = spotUntil + 14f + random.nextFloat() * 26f
        }
        if (projecting) { spot = RoomSpot.CORNER; strollAt = t + 14f }
        else if (spot == RoomSpot.CORNER || t > spotUntil || (atHome && m != RobotMood.IDLE && m != RobotMood.SPEAKING)) spot = RoomSpot.DOCK
        val place = when (spot) {
            RoomSpot.DOCK -> DOCK_SPOT
            RoomSpot.WINDOW -> RoomScene.WINDOW_SPOT
            RoomSpot.SHELF -> RoomScene.SHELF_SPOT
            RoomSpot.CORNER -> RoomScene.CORNER_SPOT
        }
        val goal = if (entering) 0f else if (t > xHoldUntil) place[0] else xTarget
        // A stroll is unhurried; the long way to the corner and back is quick, with a soft stop.
        val way = abs(goal - x.value)
        when {
            !atHome || entering || t <= xHoldUntil -> x.step(goal, 9f, 5.4f, dt)
            projecting || way > 4f || x.value > 4f -> x.step(goal, 7f, 4.9f, dt)
            else -> x.step(goal, 2.7f, 3.9f, dt)
        }
        if (entering && abs(x.value) < 0.15f && abs(x.velocity) < 0.3f) {
            entering = false
            waveAt = t + 0.45f
        }
        val vx = x.velocity
        val ax = (vx - prevVx) / dt
        prevVx = vx

        // A round-bottomed body leans against its own acceleration, then wobbles to a stop.
        val rock = if (sleeping) 0.2f * sin(2f * PI.toFloat() * 0.7f * (t - sleepAt)) * exp(-(t - sleepAt) / 1.5f) else 0f
        val restLean = if (sleeping) 0.1f * min(1f, (t - sleepAt) / 2.5f) else 0f
        lean.velocity += ax * 0.25f * dt
        lean.step(restLean + rock, 55f, 5.5f, dt)

        val zGoal = when (m) {
            RobotMood.LISTENING -> 0.45f
            RobotMood.SAD -> -0.5f
            else -> 0f
        }
        z.step(zGoal, 12f, 6f, dt)
        val far = abs(place[0] - x.value)
        roll -= vx * dt / (RobotMesh.RING_R + RobotMesh.TUBE_R)

        // Hops fall back with gravity.
        vy -= 14f * dt
        y += vy * dt
        if (y < 0f) { y = 0f; vy = 0f }

        // Glances while idle: the distracted look-around.
        if (t > glanceAt) {
            glanceAt = t + 1.8f + random.nextFloat() * 3.2f
            glanceYaw = (random.nextFloat() * 2f - 1f) * 0.6f
            glancePitch = (random.nextFloat() * 2f - 1f) * 0.15f
        }

        var hy: Float; var hp: Float; var hr: Float
        var lidGoal: Float; var glowGoal: Float; var mg: Float; var mc: Float
        var eyeGoal = 1f
        var px = 0f; var py = 0f
        when (m) {
            RobotMood.SLEEPING -> {
                hy = -0.1f; hp = 0.32f; hr = 0.22f
                lidGoal = 0.31f
                glowGoal = 0.4f + 0.2f * sin(t * 2f * PI.toFloat() * 0.22f)
                mg = 0f; mc = 0f
            }
            RobotMood.IDLE -> {
                hy = glanceYaw; hp = glancePitch; hr = 0f
                lidGoal = 0.85f; glowGoal = 0.45f; mg = 0.1f; mc = 0.2f
                px = glanceYaw * 0.6f
                if (far < 0.7f && (spot == RoomSpot.WINDOW || spot == RoomSpot.SHELF) && glanceYaw > -0.35f) {
                    // Looking out, or at what he keeps; now and then he looks back at you.
                    if (spot == RoomSpot.WINDOW) { hy = -1.75f; hp = -0.42f; hr = -0.08f } else { hy = 1.35f; hp = -0.12f; hr = 0.1f }
                    px = 0f
                }
            }
            RobotMood.LISTENING -> {
                hy = 0.3f; hp = 0.14f + 0.05f * level; hr = -0.05f
                lidGoal = 1f; glowGoal = 0.55f + 0.4f * level; mg = 0.12f; mc = 0.1f
                eyeGoal = 1f + 0.07f * level
            }
            RobotMood.THINKING -> {
                hy = 0.15f * sin(t * 0.9f); hp = -0.1f; hr = 0.16f
                lidGoal = 0.5f; glowGoal = 0.45f + 0.2f * sin(t * 5f); mg = 0.08f; mc = -0.05f
                px = 0.8f * sin(t * 2.2f); py = 0.2f
            }
            RobotMood.SPEAKING -> {
                hy = 0.2f + 0.05f * sin(t * 1.3f); hp = 0.08f + 0.03f * sin(t * 2.7f); hr = 0f
                lidGoal = 0.9f; glowGoal = 0.6f
                // With his own voice the eye follows its loudness; the phone's voice gives none, so it is made up.
                val talk = if (level > 0f) level else abs(sin(t * 11f) * sin(t * 3.7f + 1f)) * 0.7f + abs(sin(t * 6.3f)) * 0.3f
                glowGoal = 0.45f + 0.5f * talk; eyeGoal = 1f + 0.06f * talk; hp += 0.05f * talk
                mg = 0.3f + 0.6f * talk; mc = 0.2f
            }
            RobotMood.WORKING -> {
                hy = 0.12f * sin(t * 0.7f); hp = 0.2f + 0.03f * sin(t * 3.1f); hr = 0f
                lidGoal = 0.78f; glowGoal = 0.55f + 0.15f * sin(t * 4f); mg = 0.1f; mc = 0.05f
                px = 0.45f * sin(t * 1.9f); py = -0.35f
            }
            RobotMood.HAPPY -> {
                hy = 0.25f; hp = -0.08f; hr = 0.06f * sin(t * 4f)
                lidGoal = 0.72f; glowGoal = 0.85f; mg = 0.7f; mc = 1f
                if (since < 0.05f && y <= 0.001f) vy = 2.4f
            }
            RobotMood.SAD -> {
                hy = -0.15f; hp = 0.36f; hr = -0.1f
                lidGoal = 0.45f; glowGoal = 0.25f; mg = 0.18f; mc = -0.75f
            }
        }

        // Projecting, he looks up at what he shows; between answers he looks at you, with a glance up now and then.
        if (projecting && !sleeping && m != RobotMood.LISTENING) {
            if (beam > 0.5f) { hy = 0.1f * sin(t * 0.8f); hp = -0.36f + 0.03f * sin(t * 1.7f); lidGoal = 0.95f; glowGoal = max(glowGoal, 0.85f); px = 0.2f * sin(t * 1.3f); py = 0.3f }
            else if (m == RobotMood.IDLE && sin(t * 0.43f) > 0.75f) { hp = -0.28f }
        }
        // Touch: a stroke relaxes him into your finger; after a flick he looks away, offended.
        if (t - strokeAt < 1.4f) { lidGoal = 0.45f; hr = 0.16f * strokeDir; glowGoal = max(glowGoal, 0.7f); mc = max(mc, 0.6f); mg = max(mg, 0.3f) }
        if (t < offendedUntil && t > xHoldUntil) { hy = -offendedDir * 0.55f; lidGoal = min(lidGoal, 0.5f); mc = min(mc, -0.3f) }
        if (t < lookUntil && !sleeping) { hy = lookYaw; hp = lookPitch; px = lookYaw * 0.5f; lidGoal = max(lidGoal, 0.95f) }
        if (t - tapAt < 0.45f) lidGoal = 1f
        // Startled: he jumps, snaps his head towards what moved and his eye opens wide.
        val startled = t - startleAt < 0.7f
        if (startled) { hy = startleSide * 0.7f; lidGoal = 1f; eyeGoal = 1.15f; px = 0f }
        // Waking from sleep: a slow lid with a stretch; entering: eyes stay shut until he has stopped rolling.
        if (entering) lidGoal = 0.05f

        // Nod: the whole body tips towards you twice. Shake: it rocks left and right.
        val nodT = t - nodAt
        val bodyPitch = if (nodT < 0.9f) 0.2f * sin(nodT * 2f * PI.toFloat() * 2.2f) * (1f - nodT / 0.9f) else 0f
        val shakeT = t - shakeAt
        val bodyYaw = if (shakeT < 1f) 0.32f * sin(shakeT * 2f * PI.toFloat() * 2.5f) * (1f - shakeT) else 0f

        val snap = if (startled) 160f else 26f
        headYaw.step(hy, snap, if (startled) 18f else 7f, dt)
        headPitch.step(hp, 26f, 7f, dt)
        headRoll.step(hr - lean.value * 0.6f, 22f, 6f, dt)

        val lidStiff = when {
            sleeping -> 6f
            t - wakeAt < 2f -> 9f
            else -> 140f
        }
        // Blinks, never while asleep or entering.
        var lidShown = lid.step(lidGoal, lidStiff, if (lidStiff > 100f) 22f else 5f, dt)
        if (!sleeping && !entering && t > blinkAt) {
            val bt = t - blinkAt
            if (bt < 0.14f) lidShown = min(lidShown, 0.04f + 0.9f * abs(bt - 0.07f) / 0.07f)
            else blinkAt = t + 2.5f + random.nextFloat() * 3.5f
        }
        glow.step(glowGoal, 30f, 9f, dt)
        eyeScale.step(eyeGoal, 120f, 12f, dt)
        mouthGlow.step(mg, 60f, 12f, dt)
        mouthCurve.step(mc, 40f, 10f, dt)
        pupilX += (px - pupilX) * min(1f, dt * 8f)
        pupilY += (py - pupilY) * min(1f, dt * 8f)

        val breathe = sin(t * if (sleeping) 1.3f else 2.2f)
        moveHands(m, dt, far)
        return RobotPose(
            arms = arms.value.coerceIn(0f, 1.05f),
            left = FloatArray(10) { leftHand[it].value },
            right = FloatArray(10) { rightHand[it].value },
            x = x.value,
            y = y + if (sleeping) 0f else 0.03f * breathe,
            z = z.value,
            bodyYaw = bodyYaw,
            bodyPitch = bodyPitch,
            lean = lean.value,
            ringRoll = roll,
            headYaw = headYaw.value,
            headPitch = headPitch.value,
            headRoll = headRoll.value,
            headLift = if (sleeping) -0.06f + 0.012f * breathe else 0.012f * breathe,
            lid = lidShown.coerceIn(0f, 1f),
            eyeGlow = glow.value.coerceIn(0f, 1f),
            eyeScale = eyeScale.value,
            pupilX = pupilX.coerceIn(-1f, 1f),
            pupilY = pupilY.coerceIn(-1f, 1f),
            mouthGlow = mouthGlow.value.coerceIn(0f, 1f),
            mouthCurve = mouthCurve.value.coerceIn(-1f, 1f),
        )
    }

    /** Where his hands go: each mood has a gesture, and a wave or a reach comes on top. */
    private fun moveHands(m: RobotMood, dt: Float, far: Float) {
        val sleeping = m == RobotMood.SLEEPING
        // Asleep or still rolling in, they are folded away and he is the logo; awake, they come out one after the other.
        arms.step(if (sleeping || entering) 0f else 1f, if (sleeping) 9f else 30f, if (sleeping) 6f else 8.5f, dt)
        val breathe = 0.03f * sin(t * 2.2f)
        fun HandPose.at(dx: Float = 0f, dy: Float = 0f, dz: Float = 0f, c: Float = curl) = copy(x = x + dx, y = y + dy, z = z + dz, curl = c)
        var l = RobotArms.DOWN.at(dy = breathe); var r = RobotArms.DOWN.at(dy = breathe)
        when (m) {
            RobotMood.SLEEPING -> Unit
            RobotMood.IDLE -> {
                // Hands that are never quite still.
                l = l.at(0.05f * sin(t * 0.8f), 0f, 0.06f * sin(t * 0.6f), 0.4f + 0.12f * sin(t * 0.7f))
                r = r.at(0.05f * sin(t * 0.7f + 2f), 0f, 0.06f * sin(t * 0.5f + 1f), 0.4f + 0.12f * sin(t * 0.9f + 2f))
                if (spot == RoomSpot.SHELF && far < 0.7f) r = RobotArms.REACH.at(0f, 0.08f * sin(t * 1.1f), 0f, 0.3f + 0.15f * sin(t * 1.6f))
                if (spot == RoomSpot.WINDOW && far < 0.7f) { l = RobotArms.HOLD; r = RobotArms.HOLD.at(dy = 0.16f, dz = 0.12f) }
            }
            RobotMood.LISTENING -> r = RobotArms.EAR.at(0.02f * sin(t * 1.5f), 0.04f * level, 0f)
            RobotMood.THINKING -> {
                l = RobotArms.CHIN.at(0f, 0.03f * sin(t * 1.4f), 0f, 0.5f + 0.2f * max(0f, sin(t * 3.2f)))
                r = RobotArms.HOLD
            }
            RobotMood.WORKING -> {
                l = RobotArms.TYPE.at(0.12f * sin(t * 1.3f), 0.1f * max(0f, sin(t * 9f)), 0.05f * sin(t * 2.1f), 0.42f + 0.3f * max(0f, sin(t * 9f)))
                r = RobotArms.TYPE.at(0.12f * sin(t * 1.7f + 1f), 0.1f * max(0f, sin(t * 9f + 2.2f)), 0.05f * sin(t * 2.6f), 0.42f + 0.3f * max(0f, sin(t * 9f + 2.2f)))
            }
            RobotMood.SPEAKING -> {
                val beat = 0.5f + 0.5f * level
                r = RobotArms.TALK.at(0.16f * sin(t * 1.9f), 0.2f * sin(t * 2.6f) * beat, 0.12f * sin(t * 1.4f), 0.2f + 0.15f * sin(t * 2.2f))
                if (sin(t * 0.55f) > -0.2f) l = RobotArms.TALK.at(0.14f * sin(t * 1.6f + 2f), 0.16f * sin(t * 2.2f + 1f) * beat, 0.1f * sin(t * 1.7f), 0.25f)
            }
            RobotMood.HAPPY -> {
                l = RobotArms.UP.at(0.1f * sin(t * 8f), 0.1f * sin(t * 8f), 0f); r = RobotArms.UP.at(0.1f * sin(t * 8f + 1f), 0.1f * sin(t * 8f + 1f), 0f)
            }
            RobotMood.SAD -> { l = RobotArms.LIMP; r = RobotArms.LIMP }
        }
        // Showing something, he holds it up.
        if (projecting && beam > 0.5f && m != RobotMood.LISTENING && !sleeping) {
            l = RobotArms.SHOW.at(0.05f * sin(t * 1.3f), 0.06f * sin(t * 1.7f)); r = RobotArms.SHOW.at(0.05f * sin(t * 1.1f + 1f), 0.06f * sin(t * 1.5f + 2f))
        }
        val w = t - waveAt
        if (w in 0f..2.1f && !sleeping) l = RobotArms.UP.copy(fx = 0.2f + 0.55f * sin(w * 9f)).at(0.12f * sin(w * 9f), 0f, 0.1f)
        // The hand he touches his face with, startled or stroked, comes up in surprise.
        if (t - startleAt < 0.7f) { l = RobotArms.TALK.at(0.1f, 0.7f, 0f, 0f); r = RobotArms.TALK.at(0.1f, 0.7f, 0f, 0f) }
        val lt = l.toArray(); val rt = r.toArray()
        val quick = m == RobotMood.WORKING || w in 0f..2.1f
        for (i in 0..9) {
            if (!armsLed) { leftHand[i].value = lt[i]; rightHand[i].value = rt[i] }
            leftHand[i].step(lt[i], if (quick) 130f else 46f, if (quick) 17f else 10.5f, dt)
            rightHand[i].step(rt[i], if (quick) 130f else 38f, if (quick) 17f else 9.5f, dt)
        }
        armsLed = true
    }

    private companion object {
        val DOCK_SPOT = floatArrayOf(0f, 0f)
    }
}
