package com.phoneuse.jarvis

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ReadAloud
import com.phoneuse.app.RunOutcome
import com.phoneuse.voice.JarvisVoice
import kotlinx.coroutines.delay

/** What Jarvis feels in the chat, from what just happened. Plain so it can be tested. */
object ChatMood {
    const val HAPPY_MS = 3_500L
    const val SAD_MS = 4_500L
    const val SLEEP_AFTER_MS = 25_000L

    /** In his own room he stays up longer: he has things to do there. */
    const val SLEEP_AFTER_HOME_MS = 180_000L

    fun of(
        now: Long, speaking: Boolean, running: Boolean, happyUntil: Long, sadUntil: Long, lastActivity: Long,
        listening: Boolean = false, sleepAfter: Long = SLEEP_AFTER_MS,
    ): RobotMood = when {
        listening -> RobotMood.LISTENING
        speaking -> RobotMood.SPEAKING
        running -> RobotMood.THINKING
        now < happyUntil -> RobotMood.HAPPY
        now < sadUntil -> RobotMood.SAD
        now - lastActivity > sleepAfter -> RobotMood.SLEEPING
        else -> RobotMood.IDLE
    }
}

/** Jarvis in the app, kept while the user moves between the room and the chat. */
@Stable
class JarvisAtHome(val driver: RobotDriver) {
    internal var lastActivity by mutableLongStateOf(System.currentTimeMillis())

    fun wake() { lastActivity = System.currentTimeMillis() }
}

/**
 * Jarvis keeping you company: he listens while you talk, thinks while a task runs, is happy when it finishes, hangs his
 * head when it fails, talks while an answer is read aloud and folds himself up to sleep when nothing happens. [activity]
 * changes when you type or something new arrives, which keeps him awake. [hearing] is the microphone's loudness while it
 * is open, else null.
 */
@Composable
fun rememberJarvisAtHome(running: Boolean, activity: Any?, hearing: Float?): JarvisAtHome {
    val jarvis = remember { JarvisAtHome(RobotDriver(enter = false)) }
    val driver = jarvis.driver
    val speaking by ReadAloud.speaking.collectAsState()
    var happyUntil by remember { mutableLongStateOf(0L) }
    var sadUntil by remember { mutableLongStateOf(0L) }
    var tick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        AppGraph.runner.outcomes.collect { outcome ->
            val now = System.currentTimeMillis()
            jarvis.wake()
            when (outcome) {
                RunOutcome.FINISHED -> { happyUntil = now + ChatMood.HAPPY_MS; sadUntil = 0L }
                RunOutcome.FAILED, RunOutcome.SERVICE_LOST -> { sadUntil = now + ChatMood.SAD_MS; happyUntil = 0L }
                RunOutcome.CANCELLED -> driver.cue(RobotCue.Shake)
            }
        }
    }
    LaunchedEffect(running) {
        jarvis.wake()
        if (running) driver.cue(RobotCue.Nod)
    }
    LaunchedEffect(activity, speaking, hearing != null) { jarvis.wake() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            tick++
        }
    }
    val mood = remember(tick, speaking, running, happyUntil, sadUntil, jarvis.lastActivity, hearing != null) {
        ChatMood.of(
            System.currentTimeMillis(), speaking, running, happyUntil, sadUntil, jarvis.lastActivity,
            listening = hearing != null, sleepAfter = ChatMood.SLEEP_AFTER_HOME_MS,
        )
    }
    SideEffect {
        driver.mood = mood
        if (hearing != null) driver.level = hearing
    }
    // His eye follows his own voice, faster than the screen is composed.
    LaunchedEffect(speaking) {
        if (speaking) JarvisVoice.level.collect { driver.level = it } else if (hearing == null) driver.level = 0f
    }
    return jarvis
}
