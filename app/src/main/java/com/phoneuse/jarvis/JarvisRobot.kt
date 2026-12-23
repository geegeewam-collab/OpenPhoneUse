package com.phoneuse.jarvis

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.phoneuse.i18n.tr
import kotlin.math.abs
import kotlin.math.sign

/**
 * Jarvis on screen. Touch him: a tap makes him hop (or wakes him), a tap on his blind side (right of his eye) startles
 * him, a slow sideways stroke relaxes him and a quick flick sends him rolling. [onTouched] runs on any touch.
 */
@Composable
fun JarvisRobot(driver: RobotDriver, modifier: Modifier = Modifier, onTouched: () -> Unit = {}) {
    val touched by rememberUpdatedState(onTouched)
    Box(
        modifier
            .semantics { contentDescription = tr("Jarvis", "자비스") }
            .pointerInput(driver) {
                detectTapGestures { at ->
                    touched()
                    val side = at.x / size.width
                    if (driver.mood == RobotMood.SLEEPING || side < 0.55f) driver.cue(RobotCue.Tap)
                    else driver.cue(RobotCue.Startle(1f))
                }
            }
            .pointerInput(driver) {
                var dx = 0f
                var started = 0L
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f; started = System.nanoTime(); touched() },
                    onDragEnd = {
                        val secs = ((System.nanoTime() - started) / 1e9f).coerceAtLeast(0.02f)
                        val speed = dx / secs / density
                        if (abs(speed) > 900f) driver.cue(RobotCue.Flick(sign(dx)))
                        else if (abs(dx) > 12f) driver.cue(RobotCue.Stroke(sign(dx)))
                    },
                    onHorizontalDrag = { _, d -> dx += d },
                )
            },
    ) {
        AndroidView(factory = { RobotView(it, driver) }, modifier = Modifier.fillMaxSize())
    }
}
