package com.phoneuse.jarvis

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.phoneuse.app.AppGraph
import com.phoneuse.app.ReadAloud
import com.phoneuse.app.RunOutcome
import kotlinx.coroutines.delay

/** What Jarvis feels in the chat, from what just happened. Plain so it can be tested. */
object ChatMood {
    const val HAPPY_MS = 3_500L
    const val SAD_MS = 4_500L
    const val SLEEP_AFTER_MS = 25_000L

    fun of(now: Long, speaking: Boolean, running: Boolean, happyUntil: Long, sadUntil: Long, lastActivity: Long): RobotMood = when {
        speaking -> RobotMood.SPEAKING
        running -> RobotMood.THINKING
        now < happyUntil -> RobotMood.HAPPY
        now < sadUntil -> RobotMood.SAD
        now - lastActivity > SLEEP_AFTER_MS -> RobotMood.SLEEPING
        else -> RobotMood.IDLE
    }
}

/**
 * Jarvis keeping you company in the chat: he thinks while a task runs, is happy when it finishes, embarrassed when it
 * fails, talks while an answer is read aloud and rocks himself to sleep when nothing happens. [activity] changes when
 * you type or something new arrives, which keeps him awake.
 */
@Composable
fun ChatJarvis(running: Boolean, activity: Any?, modifier: Modifier = Modifier) {
    val driver = remember { RobotDriver(enter = true) }
    val speaking by ReadAloud.speaking.collectAsState()
    var happyUntil by remember { mutableLongStateOf(0L) }
    var sadUntil by remember { mutableLongStateOf(0L) }
    var lastActivity by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var tick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(Unit) {
        AppGraph.runner.outcomes.collect { outcome ->
            val now = System.currentTimeMillis()
            lastActivity = now
            when (outcome) {
                RunOutcome.FINISHED -> { happyUntil = now + ChatMood.HAPPY_MS; sadUntil = 0L }
                RunOutcome.FAILED, RunOutcome.SERVICE_LOST -> { sadUntil = now + ChatMood.SAD_MS; happyUntil = 0L }
                RunOutcome.CANCELLED -> driver.cue(RobotCue.Shake)
            }
        }
    }
    LaunchedEffect(running) {
        lastActivity = System.currentTimeMillis()
        if (running) driver.cue(RobotCue.Nod)
    }
    LaunchedEffect(activity, speaking) { lastActivity = System.currentTimeMillis() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            tick++
        }
    }
    val mood = remember(tick, speaking, running, happyUntil, sadUntil, lastActivity) {
        ChatMood.of(System.currentTimeMillis(), speaking, running, happyUntil, sadUntil, lastActivity)
    }
    SideEffect { driver.mood = mood }

    JarvisRobot(driver, modifier, onTouched = { lastActivity = System.currentTimeMillis() })
}
