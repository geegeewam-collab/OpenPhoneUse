package com.phoneuse.jarvis

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.phoneuse.app.AppGraph
import com.phoneuse.memory.Memory
import com.phoneuse.routine.RoutineSystem
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.sign

/** What the room is made of right now: the pieces the drawing needs and what they stand for. */
class RoomFacts(
    val state: RoomState, val shelf: List<Memory>, val agenda: List<AgendaItem>, val outside: Outside?, val power: JarvisLife.Power, val bond: Bond,
)

/** Gathers the room from the phone, and keeps it current while it is on screen. [refresh] reads the plans again. */
@Composable
fun rememberRoomFacts(refresh: Any?): RoomFacts {
    val context = LocalContext.current
    val power by remember { JarvisLife.power(context) }.collectAsState(JarvisLife.Power(1f, false))
    val outside by JarvisLife.outside.collectAsState()
    LaunchedEffect(Unit) {
        while (true) {
            JarvisLife.lookOutside()
            delay(10 * 60_000L)
        }
    }
    val memories by remember { AppGraph.memories.observe() }.collectAsState(emptyList())
    var minute by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L)
            minute++
        }
    }
    val routines by remember { RoutineSystem.get(context).store.routines }.collectAsState()
    val agenda by produceState(emptyList<AgendaItem>(), refresh, memories, routines, minute / 5) { value = JarvisLife.agenda(context) }
    val today = remember(minute) { LocalDate.now() }
    return remember(power, outside, memories, agenda, today) {
        val shelf = Shelf.of(memories)
        RoomFacts(
            RoomState(
                battery = power.level, charging = power.charging, cloud = outside?.cloud ?: 0.2f, rain = outside?.rain ?: 0f,
                things = shelf.map(Shelf::thing), month = Agenda.month(today, agenda),
            ),
            shelf, agenda, outside, power, Bond.of(memories, JarvisLife.days(context)),
        )
    }
}

/**
 * The room, filling whatever it is given. [covered] is how much of its height the message box, the keyboard or the chat
 * hides from below. In a [chat] he stands in his dark corner and projects it, [beam] strong. [onHit] tells what was tapped; touches on him are answered by him as well.
 */
@Composable
fun JarvisRoom(jarvis: JarvisAtHome, room: RoomState, covered: Float, modifier: Modifier = Modifier, chat: Boolean = false, beam: Float = 0f, restful: Boolean = false, onHit: (RoomHit) -> Unit = {}) {
    val driver = jarvis.driver
    SideEffect {
        driver.room = room
        driver.covered = covered
        driver.chat = chat
        driver.beam = beam
        driver.restful = restful
    }
    val hit by rememberUpdatedState(onHit)
    val things by rememberUpdatedState(room.things.size)
    Box(
        modifier
            .semantics { contentDescription = "Jarvis in his room" }
            .pointerInput(driver) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val cam = driver.camera ?: return@awaitEachGesture
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    // The chat lies over the rest of the room.
                    if (down.position.y / h > 1f - driver.covered) return@awaitEachGesture
                    fun at(x: Float, y: Float) = RoomScene.hit(x / w, y / h, w / h, cam, things, driver.x, driver.z)
                    fun look(x: Float, y: Float) {
                        // From his head to the finger, as seen from here.
                        driver.cue(RobotCue.Look(((x / w - 0.5f - (driver.x - cam.pan) * 0.13f) * 2.2f).coerceIn(-0.95f, 0.95f), ((y / h - 0.5f) * 1.5f).coerceIn(-0.45f, 0.5f)))
                    }
                    jarvis.wake()
                    val first = at(down.position.x, down.position.y)
                    if (first != RoomHit.Robot) look(down.position.x, down.position.y)
                    val began = System.nanoTime()
                    var moved = 0f
                    var last = down.position
                    var up = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        moved = maxOf(moved, abs(change.position.x - down.position.x), abs(change.position.y - down.position.y))
                        last = change.position
                        if (first != RoomHit.Robot && moved > 24f) look(last.x, last.y)
                        if (change.changedToUp()) { change.consume(); up = true; break }
                        if (!change.pressed) break
                    }
                    if (!up) return@awaitEachGesture
                    val dx = last.x - down.position.x
                    val slop = 14.dp.toPx()
                    if (moved < slop) {
                        if (first == RoomHit.Robot) driver.cue(if (driver.mood == RobotMood.IDLE && down.position.x / w > 0.62f) RobotCue.Startle(1f) else RobotCue.Tap)
                        hit(first)
                    } else if (first == RoomHit.Robot && abs(dx) > slop) {
                        val secs = ((System.nanoTime() - began) / 1e9f).coerceAtLeast(0.02f)
                        if (abs(dx) / secs / density > 900f) driver.cue(RobotCue.Flick(sign(dx))) else driver.cue(RobotCue.Stroke(sign(dx)))
                    }
                }
            },
    ) {
        // Until the room is drawn, the picture of it from last time.
        val drawn by driver.drawn.collectAsState()
        val context = LocalContext.current
        val still = remember { if (chat) null else RoomStill.load(context)?.asImageBitmap() }
        if (still != null && !drawn && !chat) Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        AndroidView(factory = { RobotView(it, driver) }, modifier = Modifier.fillMaxSize())
    }
}

/** The things in the room that open something, and what they are called. */
val ROOM_CONTROLS: List<Pair<RoomHit, String>> = listOf(
    RoomHit.Window to "Weather", RoomHit.Calendar to "Schedule", RoomHit.Clock to "Routines", RoomHit.Dial to "Settings",
    RoomHit.Letters to "Today", RoomHit.Notebooks to "Chats", RoomHit.Shelf to "Memory", RoomHit.Lamp to "Lamp",
)

/**
 * The names of the things in the room, each under its own thing. They show for a while on the first visits and whenever
 * the bare wall is touched ([visible]); a screen reader finds them always, as buttons.
 */
@Composable
fun RoomLabels(covered: Float, visible: Boolean, onHit: (RoomHit) -> Unit, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 350 else 900), label = "roomLabels")
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = maxWidth; val h = maxHeight
        val aspect = w / h
        val cam = remember(covered, aspect) { RoomCamera.frame(covered, aspect) }
        for ((hit, name) in ROOM_CONTROLS) {
            val (x, y) = RoomScene.label(hit, aspect, cam) ?: continue
            Text(
                name,
                Modifier
                    .offset(w * x - 50.dp, h * y - 10.dp)
                    .width(100.dp)
                    .alpha(alpha)
                    .semantics {
                        role = Role.Button
                        contentDescription = name
                        onClick { onHit(hit); true }
                    },
                fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = Bone, textAlign = TextAlign.Center,
                style = TextStyle(shadow = Shadow(Color(0xCC000000), Offset(0f, 1f), 10f)),
            )
        }
    }
}

private val Glass = Color(0xB3141210)
private val Bone = Color(0xFFEDE6DA)
private val Orange = Color(0xFFFF8C00)

/** A small button that floats in the room. */
@Composable
fun RoomChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, lit: Boolean = false) {
    Row(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(if (lit) Orange else Glass)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val c = if (lit) Color(0xFF1A1206) else Bone
        if (icon != null) Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c, maxLines = 1)
    }
}

