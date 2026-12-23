package com.phoneuse.overlay

import com.phoneuse.i18n.tr
import com.phoneuse.voice.JarvisVoice
import com.phoneuse.jarvis.RobotMood
import com.phoneuse.jarvis.RobotDriver
import com.phoneuse.jarvis.JarvisRobot
import com.phoneuse.app.ReadAloud
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.chat.CardHeader
import com.phoneuse.ui.chat.ConfirmDetails
import com.phoneuse.ui.chat.OptionButtons
import com.phoneuse.ui.chat.confirmCopy
import com.phoneuse.ui.chat.look
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.ButtonPair
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.PlexSans
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.SendCircle
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.delay

/** Jarvis's own light, the same in light and dark. */
private val GlowEdge = Color(0xFFFF8C00)
private val Halo = Color(0xFFFF8C00)

private const val GLOW_STEPS = 14
private const val CORNER_DP = 36f
private const val EDGE_DP = 2f
private const val GLOW_DP = 20f
private const val LAP_MS = 5200

/**
 * The edge of the screen while Jarvis has the phone: a faint warm rim, and one light that runs around it, slowly while
 * he works and not at all while he waits for you.
 */
@Composable
fun BorderGlow(phase: AgentPhase) {
    val moving = phase == AgentPhase.THINKING || phase == AgentPhase.ACTING
    Box(Modifier.fillMaxSize().drawBehind { drawRim(if (moving) 0.5f else 0.85f) }) {
        if (moving) {
            val lap by rememberInfiniteTransition(label = "border").animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(LAP_MS, easing = LinearEasing)),
                label = "borderLap",
            )
            Canvas(Modifier.fillMaxSize()) { drawRunner(lap) }
        }
    }
}

private fun DrawScope.drawRim(strength: Float) {
    val edge = EDGE_DP.dp.toPx()
    val step = GLOW_DP.dp.toPx() / GLOW_STEPS
    val corner = CORNER_DP.dp.toPx()
    for (i in 0 until GLOW_STEPS) {
        val inset = i * step + step / 2
        val fall = 1f - i / GLOW_STEPS.toFloat()
        drawRoundRect(
            color = GlowEdge.copy(alpha = 0.16f * strength * fall * fall),
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2 * inset, size.height - 2 * inset),
            cornerRadius = CornerRadius((corner - inset).coerceAtLeast(0f)),
            style = Stroke(step + 0.5f),
        )
    }
    drawRoundRect(
        color = GlowEdge.copy(alpha = 0.55f * strength),
        topLeft = Offset(edge / 2, edge / 2),
        size = Size(size.width - edge, size.height - edge),
        cornerRadius = CornerRadius(corner),
        style = Stroke(edge),
    )
}

/** The running light: a short comet on the rim at [degrees] around the middle of the screen. */
private fun DrawScope.drawRunner(degrees: Float) {
    val clear = GlowEdge.copy(alpha = 0f)
    val brush = turnedSweep(degrees, listOf(0f to clear, 0.72f to clear, 0.93f to GlowEdge.copy(alpha = 0.55f), 0.985f to Color(0xFFFFE2B8), 1f to clear))
    for ((width, alpha) in listOf(12f to 0.22f, 6f to 0.4f, 2.6f to 1f)) {
        val w = width.dp.toPx()
        drawRoundRect(
            brush = brush,
            alpha = alpha,
            topLeft = Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(CORNER_DP.dp.toPx()),
            style = Stroke(w),
        )
    }
}

/** A sweep gradient turned by [degrees]: its stops are moved around the circle and split where they pass the start. */
private fun turnedSweep(degrees: Float, stops: List<Pair<Float, Color>>): Brush {
    val turn = (degrees / 360f) % 1f
    fun at(p: Float): Color {
        val x = ((p - turn) % 1f + 1f) % 1f
        val i = stops.indexOfLast { it.first <= x }.coerceIn(0, stops.size - 2)
        val (a, ca) = stops[i]; val (b, cb) = stops[i + 1]
        return lerp(ca, cb, ((x - a) / (b - a)).coerceIn(0f, 1f))
    }
    val n = 72
    return Brush.sweepGradient(*Array(n + 1) { k -> (k / n.toFloat()) to at(k / n.toFloat()) })
}

/**
 * Jarvis at the bottom of the screen while he works in another app: he stands there himself and says what he is doing in
 * a bubble, with Stop beside it. Tapping the bubble opens the last steps and an input to steer him. A question of his
 * opens under him as a card, with the input and stop below it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DockContent(
    state: AgentUiState,
    draft: TextFieldValue,
    onDraftChange: (TextFieldValue) -> Unit,
    focusClears: Int,
    onStop: () -> Unit,
    onSubmit: (DockCard?) -> Boolean,
    onCardResult: (id: Long, result: String) -> Unit,
    onInputFocus: (Boolean) -> Unit,
    onVoice: () -> Unit = {},
    onMoveHandoff: () -> Unit = {},
    handoffSize: IntSize? = null,
    collapsed: Boolean = false,
    onCollapse: (Boolean) -> Unit = {},
    atTop: Boolean = false,
    onMovePanel: () -> Unit = {},
) {
    val card = state.card
    if (card is DockCard.HandOff) {
        HandoffBar(
            card = card,
            availableSize = handoffSize,
            onMove = onMoveHandoff,
            onDone = { onCardResult(card.id, OverlayUserGate.HAND_OFF_DONE) },
            onStop = onStop,
        )
        return
    }

    var wantKeyboard by remember { mutableStateOf(false) }
    var sendRefused by remember(draft.text) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(wantKeyboard) {
        if (wantKeyboard) {
            delay(120) // the window must become focusable before the IME can attach
            keyboard?.show()
            wantKeyboard = false
        }
    }

    // The overlay asks for this before gestures and system keys so they reach the app, not the dock.
    LaunchedEffect(focusClears) {
        if (focusClears > 0) focusManager.clearFocus()
    }

    // Back or IME dismissal leaves the text field focused; drop focus so the dock gives the window focus back.
    val imeVisible = WindowInsets.isImeVisible
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible) focusManager.clearFocus()
        imeWasVisible = imeVisible
    }

    // Text typed while a question card is open answers that card (with its id); otherwise it steers.
    fun send() {
        if (draft.text.isBlank()) return
        if (!onSubmit(state.card)) {
            sendRefused = true
            return
        }
        sendRefused = false
        focusManager.clearFocus()
    }

    val c = pu
    val open = !compactDock(collapsed, card, sendRefused)
    val border = when (card) {
        is DockCard.Confirm -> card.category.look(c).border
        else -> c.line
    }
    val shape = RoundedCornerShape(24.dp)

    Column(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(start = 8.dp, end = 10.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            WorkingJarvis(state.phase, Modifier.size(width = 104.dp, height = 112.dp))
            SpeechBubble(
                state, open = open && card == null, onToggle = if (card == null) ({ onCollapse(open) }) else null, onStop = onStop,
                modifier = Modifier.weight(1f).padding(bottom = 26.dp),
            )
        }
        if (open) Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .shadow(14.dp, shape, ambientColor = Color(0x4014161A), spotColor = Color(0x4014161A))
                .clip(shape)
                .background(c.surface)
                .border(1.dp, border, shape)
                .padding(if (card == null) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (card == null) 10.dp else 12.dp),
        ) {
            val input: @Composable (String, Boolean) -> Unit = { placeholder, stopInPill ->
                InputPill(
                    draft = draft,
                    onText = onDraftChange,
                    placeholder = placeholder,
                    stopInPill = stopInPill,
                    onSend = { send() },
                    onStop = onStop,
                    onVoice = onVoice,
                    onFocus = { focused ->
                        onInputFocus(focused)
                        if (focused) wantKeyboard = true
                    },
                )
            }
            if (card == null) {
                LogLines(state)
                input(tr("Add instruction…", "지시 추가…"), false)
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(PuIcons.Lock, null, tint = c.textSub, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr("Touch is locked while I work", "작업 중에는 화면 터치가 잠겨요"), Modifier.weight(1f), fontSize = 12.sp, color = c.textSub)
                    MovePanel(atTop, onMovePanel)
                }
            } else {
                CardBody(card) { result -> onCardResult(card.id, result) }
                Box(Modifier.align(Alignment.End)) { MovePanel(atTop, onMovePanel) }
                input(if (card is DockCard.Ask) tr("You can type another answer", "다른 답을 써도 돼요") else tr("Tell me if you want it different", "다르게 하려면 말해 주세요"), true)
            }
            if (sendRefused) {
                Text(
                    tr("Still here. Send again when the task finishes", "입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요"),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp, color = c.textSub,
                )
            }
        }
    }
}

private fun phaseLabel(phase: AgentPhase): String = when (phase) {
    AgentPhase.THINKING -> tr("Thinking", "생각 중")
    AgentPhase.ACTING -> tr("Operating the phone", "폰 조작 중")
    AgentPhase.WAITING_USER -> tr("Waiting for your answer", "답을 기다리는 중")
    AgentPhase.IDLE -> tr("Wrapping up", "정리 중")
}

@Composable
private fun MovePanel(atTop: Boolean, onMovePanel: () -> Unit) = Text(
    if (atTop) tr("↓ Move down", "↓ 아래로") else tr("↑ Move up", "↑ 위로"),
    Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onMovePanel).padding(horizontal = 10.dp, vertical = 8.dp),
    fontSize = 12.5.sp, color = pu.textSub,
)

/** Jarvis over the app he is working in; his hands and face follow the run. */
@Composable
private fun WorkingJarvis(phase: AgentPhase, modifier: Modifier) {
    val driver = remember { RobotDriver(enter = true) }
    val speaking by ReadAloud.speaking.collectAsState()
    SideEffect {
        driver.mood = when {
            speaking -> RobotMood.SPEAKING
            phase == AgentPhase.THINKING -> RobotMood.THINKING
            phase == AgentPhase.ACTING -> RobotMood.WORKING
            phase == AgentPhase.WAITING_USER -> RobotMood.LISTENING
            else -> RobotMood.HAPPY
        }
    }
    LaunchedEffect(speaking) { if (speaking) JarvisVoice.level.collect { driver.level = it } else driver.level = 0f }
    JarvisRobot(driver, modifier)
}

/**
 * What he is doing, in his own words: one or two lines while he works, his whole answer (as far as it fits) when he is
 * done. A tap opens or folds the steps under him.
 */
@Composable
private fun SpeechBubble(state: AgentUiState, open: Boolean, onToggle: (() -> Unit)?, onStop: () -> Unit, modifier: Modifier) {
    val c = pu
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 6.dp)
    val done = state.phase == AgentPhase.IDLE
    Row(
        modifier
            .shadow(12.dp, shape, ambientColor = Color(0x4014161A), spotColor = Color(0x4014161A))
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .then(if (onToggle != null) Modifier.clickable(role = Role.Button, onClickLabel = if (open) tr("Fold the panel", "패널 접기") else tr("Show the panel", "패널 펼치기"), onClick = onToggle) else Modifier)
            .padding(start = 16.dp, end = if (done) 16.dp else 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
            if (!done) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(state.phase == AgentPhase.THINKING || state.phase == AgentPhase.ACTING)
                    Spacer(Modifier.width(6.dp))
                    Text(phaseLabel(state.phase), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.textSub, maxLines = 1)
                    if (onToggle != null) Icon(if (open) PuIcons.ChevronDown else PuIcons.ChevronUp, null, tint = c.textSub, modifier = Modifier.padding(start = 4.dp).size(13.dp))
                }
            }
            Text(
                spokenLine(state.lines.lastOrNull().orEmpty()).ifEmpty { phaseLabel(state.phase) },
                fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = c.text,
                maxLines = if (done) 7 else 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (!done) {
            Spacer(Modifier.width(6.dp))
            StopChip(onStop)
        }
    }
}

@Composable
private fun StopChip(onStop: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(c.dangerSoft)
            .clickable(role = Role.Button, onClick = onStop)
            .padding(start = 12.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c.danger))
        Spacer(Modifier.width(6.dp))
        Text(tr("Stop", "중단"), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = c.danger)
    }
}

/** His orange dot, with a halo that breathes while he works. */
@Composable
private fun StatusDot(live: Boolean) {
    val halo: Float = if (live) {
        val t = rememberInfiniteTransition(label = "dot")
        val a by t.animateFloat(0.10f, 0.26f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "halo")
        a
    } else {
        0.16f
    }
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(Halo.copy(alpha = halo)))
        Box(Modifier.size(7.dp).clip(CircleShape).background(Halo))
    }
}

@Composable
private fun LogLines(state: AgentUiState) {
    val c = pu
    val lines = state.lines.takeLast(3)
    if (lines.isEmpty()) return
    Column(Modifier.padding(horizontal = 4.dp)) {
        lines.forEachIndexed { i, line ->
            Text(
                line,
                fontSize = 13.sp,
                lineHeight = 19.5.sp,
                color = if (i == lines.lastIndex) c.text else c.textSub,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InputPill(
    draft: TextFieldValue,
    onText: (TextFieldValue) -> Unit,
    placeholder: String,
    stopInPill: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onFocus: (Boolean) -> Unit,
    onVoice: () -> Unit,
) {
    val c = pu
    val text = draft.text
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(c.sunken)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp, top = 9.dp, bottom = 9.dp)) {
            if (text.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
            BasicTextField(
                value = draft,
                onValueChange = onText,
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { onFocus(it.isFocused) }
                    .semantics { contentDescription = placeholder },
                singleLine = true,
                textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
            )
        }
        IconBtn(PuIcons.Mic, tr("Voice input", "음성 입력"), onClick = onVoice, tint = c.textSub, modifier = Modifier.size(48.dp))
        if (stopInPill && text.isBlank()) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(c.dangerSoft)
                    .clickable(role = Role.Button, onClick = onStop)
                    .semantics { contentDescription = tr("Stop", "중단") },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(c.danger))
            }
        } else {
            SendCircle(onSend, enabled = text.isNotBlank(), size = 40.dp)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.CardBody(card: DockCard, onResult: (String) -> Unit) {
    val c = pu
    when (card) {
        is DockCard.Confirm -> {
            val look = card.category.look(c)
            val copy = confirmCopy(card.category, card.summary)
            card.alarm?.let { ticket ->
                com.phoneuse.voice.AlarmVoiceEffect(ticket, copy, overlay = true) { yes ->
                    onResult(if (yes) OverlayUserGate.CONFIRM_YES else OverlayUserGate.CONFIRM_NO)
                }
            }
            CardHeader(look.icon, look.fg, look.soft, copy.kicker, copy.question)
            ConfirmDetails(copy)
            copy.note?.let { Text(it, fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub) }
            ButtonPair {
                PuButton(tr("Deny", "거부"), { onResult(OverlayUserGate.CONFIRM_NO) }, Modifier.weight(1f), ButtonKind.OUTLINE)
                PuButton(
                    copy.allowLabel,
                    { onResult(OverlayUserGate.CONFIRM_YES) },
                    Modifier.weight(1f),
                    if (look.danger) ButtonKind.DANGER else ButtonKind.PRIMARY,
                )
            }
        }
        is DockCard.Ask -> {
            CardHeader(PuIcons.Question, c.accentText, c.accentSoft, null, card.question)
            OptionButtons(card.options, onResult)
        }
        is DockCard.HandOff -> Unit // Uses the compact handoff bar in place of the dock.
    }
}
