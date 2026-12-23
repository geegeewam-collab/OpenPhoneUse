package com.phoneuse.ui.chat

import com.phoneuse.app.AppGraph
import com.phoneuse.app.ReadAloud
import com.phoneuse.app.voiceLanguageNow
import com.phoneuse.jarvis.JarvisLife
import com.phoneuse.jarvis.JarvisRoom
import com.phoneuse.jarvis.RobotCue
import com.phoneuse.jarvis.RoomCamera
import com.phoneuse.jarvis.RoomChip
import com.phoneuse.jarvis.RoomHit
import com.phoneuse.jarvis.RoomLabels
import com.phoneuse.jarvis.RoomSpot
import com.phoneuse.jarvis.RoomTalk
import com.phoneuse.jarvis.ScheduleSheet
import com.phoneuse.jarvis.rememberJarvisAtHome
import com.phoneuse.jarvis.rememberRoomFacts
import com.phoneuse.memory.MemoryKind
import com.phoneuse.proactive.NudgeLog
import com.phoneuse.ui.voice.InterruptOnPause
import com.phoneuse.ui.voice.rememberVoiceInput
import com.phoneuse.voice.JarvisVoice
import com.phoneuse.voice.VoicePhase

import com.phoneuse.i18n.tr
import android.widget.Toast
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import com.phoneuse.chat.MessageRole
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import com.phoneuse.app.ChatCard
import com.phoneuse.chat.Attachment
import com.phoneuse.files.AttachmentStore
import com.phoneuse.phone.NotificationStore
import com.phoneuse.proactive.ProactiveSystem
import com.phoneuse.today.TodayLoader
import com.phoneuse.today.TodayLayout
import com.phoneuse.today.TodaySummary
import com.phoneuse.today.TodayTile
import com.phoneuse.ui.home.runNudgeAction
import com.phoneuse.ui.theme.DarkPu
import com.phoneuse.ui.theme.FastTag
import com.phoneuse.ui.theme.LocalPu
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.pu
import com.phoneuse.ui.fold.FoldLayoutPolicy

/** Where the chat pane sits in the fold layouts (FoldLayoutPolicy). */
enum class ChatPaneLayout {
    NORMAL,

    /** Beside the unfolded result pane: the pane's card is not repeated in the conversation. */
    BESIDE_RESULT,

    /** A small window beside the app being operated (board UnfoldedSplit): progress header and the current request only. */
    PROGRESS,
}

/**
 * The chat screen: top bar (☰, model chip, 새 대화), the home screen or the conversation,
 * a question card when the agent asks, and the composer. Lays itself out above the keyboard.
 * The composer draft ([input]) is owned by the caller so it survives moving between layouts (fold/unfold).
 */
@Composable
fun ChatScreen(
    vm: ChatViewModel,
    homeSession: Int,
    onNewChat: () -> Unit,
    todayLayout: TodayLayout?,
    todayLayoutReady: Boolean,
    onChangeTodayLayout: (TodayLayout, (TodayLayout) -> TodayLayout) -> Unit,
    current: Long?,
    attach: AttachActions,
    model: String,
    fast: Boolean,
    showMenuButton: Boolean,
    onMenu: () -> Unit,
    onModelChip: () -> Unit,
    input: TextFieldValue,
    onInput: (TextFieldValue) -> Unit,
    onAppendSpeech: (String) -> Unit,
    modifier: Modifier = Modifier,
    memoryIds: Set<Long>? = null,
    onForgetMemory: (Long) -> Unit = {},
    memoryTexts: Set<String>? = null,
    onRestoreMemory: (com.phoneuse.chat.ForgottenMemory) -> Unit = {},
    onOpenMemory: () -> Unit = {},
    layout: ChatPaneLayout = ChatPaneLayout.NORMAL,
    /** Board Digest, from the home notification tile. */
    onOpenDigest: () -> Unit = {},
    /** The dial and the clock on his wall. */
    onOpenSettings: () -> Unit = {},
    onOpenRoutines: () -> Unit = {},
    /** Scroll position and attach sheet; held by the caller so they survive flex mode, where no chat is drawn. */
    paneState: ChatPaneState = remember { ChatPaneState() },
) {
    val c = pu
    val messages by vm.messages.collectAsState()
    val conversations by vm.conversations.collectAsState()
    val live by vm.live.collectAsState()
    val running by vm.running.collectAsState()
    val runningHere by vm.runningHere.collectAsState()
    val active by vm.activeConversation.collectAsState()
    val streaming by vm.streamingText.collectAsState()
    val liveSteps by vm.liveSteps.collectAsState()
    val liveWebSearch by vm.liveWebSearch.collectAsState()
    // Only the card of the run shown here; another chat's question shows as the banner below.
    val card by vm.cardHere.collectAsState()
    val anyCard by vm.card.collectAsState()
    val pending by vm.pending.collectAsState()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AttachmentStore(context) }
    var attachOpen by paneState::attachOpen
    val focus = remember { FocusRequester() }
    var focusRequest by remember { mutableStateOf(0) }
    LaunchedEffect(focusRequest) {
        if (focusRequest > 0) runCatching { focus.requestFocus() }
    }

    val home = current == null && messages.isEmpty()
    var panel by paneState::panel
    if (!home && panel != null) SideEffect { panel = null }
    var editingToday by rememberSaveable(home, homeSession, panel) { mutableStateOf(false) }
    // A pending question or running task keeps its composer and stop controls.
    val fullEditor = home && editingToday && !running && card == null && !attach.busy()
    val listState = paneState.listState(current)
    // Newest content is item 0 of the reversed list. The list keeps its position by item key, so a new
    // message would land below the screen: follow new messages and the start/end of a live answer.
    // Only for a change: coming back from flex mode keeps the position the user scrolled to.
    val followKey = Triple(current, messages.lastOrNull()?.id, live)
    val reveal = paneState.reveal
    LaunchedEffect(followKey, reveal) {
        if (paneState.follow.shouldFollow(followKey) && !home) listState.animateScrollToItem(0)
        // Opened from a result notification: once that conversation's answer is here, show it from its start.
        val newest = messages.lastOrNull()
        if (reveal != null && reveal == current && !live && newest?.conversationId == reveal && newest.role == MessageRole.ASSISTANT) {
            paneState.reveal = null
            withFrameNanos { }
            revealNewestStart(listState)
        }
    }

    fun submit() {
        val t = input.text
        if (t.isBlank() && pending.isEmpty()) return
        when {
            vm.send(t) -> {
                onInput(TextFieldValue(""))
                attachOpen = false
            }
            pending.isNotEmpty() && (running || card != null) ->
                Toast.makeText(context, tr("You can send photos and files when the current task finishes", "사진과 파일은 지금 작업이 끝나면 보낼 수 있어요"), Toast.LENGTH_SHORT).show()
            runningHere -> Toast.makeText(context, tr("Your instruction is still here. Try Send again when the task finishes.", "지시가 입력창에 남아 있어요. 작업이 끝나면 다시 보내 주세요."), Toast.LENGTH_SHORT).show()
            running -> Toast.makeText(context, tr("You can send when the task in the other chat finishes", "다른 대화의 작업이 끝나면 보낼 수 있어요"), Toast.LENGTH_SHORT).show()
        }
    }

    val progress = layout == ChatPaneLayout.PROGRESS

    // Talking back and forth: he listens, answers aloud and listens again, until nothing is said or the user stops.
    var talking by remember { mutableStateOf(false) }
    var heard by remember { mutableStateOf("") }
    var turn by remember { mutableStateOf(false) }
    val speaking by ReadAloud.speaking.collectAsState()
    val mic = rememberVoiceInput(
        onText = { said ->
            heard = ""
            turn = true
            if (!(if (current == null) vm.startTyped(said) else vm.send(said))) talking = false
        },
        onEnd = { talking = false },
        onPartial = { heard = it },
        canStart = { talking },
        sendsWithoutTap = true,
    )
    InterruptOnPause(mic)
    LaunchedEffect(talking) {
        AppGraph.runner.talking = talking
        if (talking) {
            turn = false
            ReadAloud.stop()
            JarvisVoice.warm(context)
            if (!mic.state.active) mic.toggle()
        } else if (mic.state.active) {
            mic.cancel()
        }
    }
    DisposableEffect(Unit) { onDispose { AppGraph.runner.talking = false } }
    LaunchedEffect(talking, turn, running, speaking) {
        if (!talking || !turn || running || speaking) return@LaunchedEffect
        // The answer's first word can take a moment; if it starts, this is cancelled and waits for its end.
        kotlinx.coroutines.delay(TURN_GAP_MS)
        turn = false
        if (!mic.state.active) mic.toggle()
    }

    // Ready before the first word is needed, once the room is up.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2_500)
        JarvisVoice.warm(context)
    }

    val hearing = if (talking && mic.state.phase == VoicePhase.LISTENING) mic.state.level else null
    val jarvis = rememberJarvisAtHome(running = runningHere, activity = input.text.length to messages.size, hearing = hearing)
    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    BoxWithConstraints(modifier.fillMaxSize().background(c.bg)) {
    // A short window (split screen, landscape) has no space for a room above the chat.
    val tall = maxHeight >= 560.dp
    val roomOn = !progress && (tall || home)
    // A conversation takes nothing of his home away: he rolls to its dark end and projects it in the air above him.
    val projecting = roomOn && tall && !home
    val sheet = panel != null || (!home && !projecting)
    // Over the dark corner everything is light on dark, whatever the theme, and lets the light through.
    CompositionLocalProvider(LocalPu provides if (projecting) ProjectedPu else c) {
    val fullHeight = with(LocalDensity.current) { maxHeight.toPx() }
    // Where the lowest uncovered point of the room is, from the top, in pixels: above the chips at home, above the sheet else.
    var free by remember { mutableFloatStateOf(0f) }
    val covered = if (free <= 0f) 0.2f else (1f - free / fullHeight).coerceIn(0f, 0.85f)
    val proactive = remember { ProactiveSystem.get(context) }
    val nudgeLog by proactive.log.entries.collectAsState()
    val letters = remember(nudgeLog, home, panel) { NudgeLog.active(nudgeLog, System.currentTimeMillis()).size }
    var lampOn by rememberSaveable { mutableStateOf(true) }
    // The names of the things in the room: on the first visits, and for a moment after a touch on the bare wall.
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(home) { if (home && JarvisLife.stillNew(context)) naming = true }
    LaunchedEffect(naming) {
        if (naming) {
            kotlinx.coroutines.delay(NAMES_MS)
            naming = false
        }
    }
    val facts = if (roomOn) rememberRoomFacts(refresh = Triple(home, panel, running)) else null
    val nowAt = java.time.LocalDateTime.now()
    val name by remember { AppGraph.settings.personalization }.collectAsState(null)
    val callName = name?.callName?.trim()?.takeIf { it.isNotEmpty() } ?: "GeeGee"
    var line by rememberSaveable(homeSession) { mutableStateOf("") }
    // He says something real when the user comes in, once the plans have been read.
    LaunchedEffect(home, homeSession, facts?.agenda) {
        val f = facts ?: return@LaunchedEffect
        if (!home || line.isNotEmpty()) return@LaunchedEffect
        kotlinx.coroutines.delay(150)
        val away = JarvisLife.awayHours(context)
        line = RoomTalk.greeting(java.time.LocalDateTime.now(), callName, away, f.agenda, f.power.level, f.power.charging, (System.currentTimeMillis() / 1000 % 97).toInt())
        JarvisLife.seen(context)
        if (away == null || away >= 20f) jarvis.driver.cue(RobotCue.Wave)
    }
    fun say(text: String, aloud: Boolean = true) {
        line = text
        jarvis.wake()
        if (aloud && JarvisVoice.ready(context)) scope.launch { ReadAloud.speak(context, text, AppGraph.voiceLanguageNow().tag) }
    }
    fun touched(hit: RoomHit) {
        val f = facts ?: return
        if (projecting) {
            if (hit == RoomHit.Robot) talking = !talking
            return
        }
        if (!home) return
        if (panel != null) {
            if (!editingToday) panel = null
            return
        }
        val now = java.time.LocalDateTime.now()
        when (hit) {
            RoomHit.Dial -> onOpenSettings()
            RoomHit.Clock -> onOpenRoutines()
            RoomHit.Notebooks -> if (showMenuButton) onMenu()
            RoomHit.Shelf -> onOpenMemory()
            RoomHit.Letters -> panel = RoomPanel.TODAY
            RoomHit.Calendar -> panel = RoomPanel.SCHEDULE
            RoomHit.Window -> { jarvis.driver.cue(RobotCue.Visit(RoomSpot.WINDOW)); say(RoomTalk.window(f.outside, now.toLocalTime())) }
            RoomHit.Lamp -> {
                lampOn = !lampOn
                say(if (lampOn) RoomTalk.lamp(f.power.level, f.power.charging) else "Lights out.")
            }
            is RoomHit.Thing -> f.shelf.getOrNull(hit.index)?.let {
                jarvis.driver.cue(RobotCue.Visit(RoomSpot.SHELF))
                say(RoomTalk.thing(it.text, it.kind == MemoryKind.WORD))
            }
            // He is the talk button.
            RoomHit.Robot -> talking = !talking
            RoomHit.Nothing -> naming = !naming
        }
    }
    LaunchedEffect(mic.state.error) { mic.state.error?.let { if (talking) line = it.message } }
    if (facts != null) {
        val room = remember(facts.state, letters, lampOn) { facts.state.copy(letters = letters, lampOn = lampOn) }
        // Bright while an answer is coming or being said, a glow while it is only there to read.
        val beam = if (!projecting) 0f else if (live || runningHere || speaking) 1f else 0.45f
        JarvisRoom(
            jarvis, room, covered, Modifier.fillMaxSize(), chat = projecting, beam = beam,
            restful = home && panel == null && covered < 0.32f && !talking, onHit = ::touched,
        )
        if (home && panel == null) RoomLabels(covered, naming, ::touched)
    }
    BackHandler(enabled = home && panel != null && !editingToday) { panel = null }
    // Back from a conversation is back to his room; a task he is on goes on.
    BackHandler(enabled = projecting) { onNewChat() }
    BackHandler(enabled = talking) { talking = false }
    val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Column(Modifier.fillMaxSize().windowInsetsPadding(topInsets)) {
        if (progress) {
            ProgressHeader(onStop = { vm.stop() })
        } else if (home && roomOn) {
            // At home the room is the menu; its things open what the bar would.
            if (sheet && tall) Spacer(Modifier.height(56.dp))
        } else if (projecting) {
            Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(PuIcons.Back, "Back to his room", onNewChat)
            }
        } else {
            TopBar(model, fast, showMenuButton, onMenu, onModelChip, onNewChat = onNewChat)
        }
        if (sheet && roomOn && tall) Spacer(Modifier.height(ROOM_BAND))

        Box(
            Modifier.weight(1f).fillMaxWidth()
                .then(if (sheet && roomOn) Modifier.onGloballyPositioned { free = it.positionInRoot().y + 14f }.clip(sheetShape).background(c.bg.copy(alpha = 0.97f)) else Modifier),
        ) {
            if (home && panel == null) {
                // What he just said, on the floor in front of him.
                Text(
                    when {
                        talking && heard.isNotEmpty() -> heard
                        talking && !speaking && !running -> "I'm listening."
                        naming && !speaking -> facts?.bond?.let { "Tap me to talk. ${it.line}" } ?: "Tap me to talk."
                        else -> line
                    },
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 32.dp, vertical = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF1EADF), textAlign = TextAlign.Center,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 1f), 8f)),
                )
            } else if (home && panel == RoomPanel.SCHEDULE) {
                ScheduleSheet(
                    today = nowAt.toLocalDate(),
                    onAdd = { day, plan ->
                        vm.startTyped(if (day == nowAt.toLocalDate()) "Add to my calendar: $plan" else "Add to my calendar on $day: $plan").also { ok ->
                            if (!ok) Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClose = { panel = null },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (home) {
                val notifications = remember { NotificationStore.get(context) }
                val notificationVersion by notifications.changes.collectAsState()
                // Board Main "오늘 챙길 것": read again whenever a notification arrives or the home is shown.
                // A burst of notifications reads once: each arrival restarts this, and only the first read is
                // immediate (the loader queries SMS, the calendar and the notification store).
                val tilesLoaded = remember { booleanArrayOf(false) }
                val tiles by produceState(emptyList<TodayTile>(), notificationVersion) {
                    if (tilesLoaded[0]) kotlinx.coroutines.delay(TILES_DEBOUNCE_MS)
                    tilesLoaded[0] = true
                    value = try {
                        val now = ZonedDateTime.now()
                        TodaySummary.build(now, TodayLoader.load(context, now))
                    } catch (e: Exception) {
                        emptyList()
                    }
                }
                key(homeSession) {
                    HomeContent(
                        savedLayout = todayLayout,
                        layoutReady = todayLayoutReady,
                        onLayoutChange = onChangeTodayLayout,
                        editing = editingToday,
                        onEditingChange = { editingToday = it },
                        latest = conversations.firstOrNull(),
                        onQuickAction = { qa ->
                            onInput(TextFieldValue(qa.prompt, TextRange(qa.prompt.length)))
                            focusRequest++
                        },
                        onContinue = { vm.select(it) },
                        modifier = if (fullEditor) Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else Modifier.fillMaxSize(),
                        tiles = tiles,
                        tileActions = TodayTileActions(
                            onParcel = {
                                onInput(TextFieldValue(TodaySummary.PARCEL_PROMPT, TextRange(TodaySummary.PARCEL_PROMPT.length)))
                                focusRequest++
                            },
                            onDigest = onOpenDigest,
                            // The event by its time only (its title may come from someone else's invitation).
                            onEvent = { item ->
                                if (!vm.startCardPrompt(tr("Show my ${item.time} event today as a card", "오늘 ${item.time} 일정 카드로 보여줘"))) {
                                    Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
                                }
                            },
                        ),
                        nudgeLog = nudgeLog,
                        onNudgeAction = { sent, action -> runNudgeAction(context, sent.dedupeKey, action) { vm.startCardPrompt(it) } },
                        onNudgeClose = { proactive.ignored(it.dedupeKey) },
                    )
                }
            } else {
                // What he projects ends just above his head, fading out at both ends.
                val above = if (!projecting) 0.dp else with(LocalDensity.current) { (free - RoomCamera.headTop(covered) * fullHeight).coerceAtLeast(0f).toDp() } + 6.dp
                MessageList(
                    if (progress) FoldLayoutPolicy.latestExchange(messages) else messages,
                    live, streaming, liveSteps, listState,
                    if (projecting) Modifier.fillMaxSize().padding(bottom = above).projected() else Modifier.fillMaxSize(),
                    liveWebSearch = liveWebSearch,
                    memoryIds = memoryIds,
                    onForgetMemory = onForgetMemory,
                    memoryTexts = memoryTexts,
                    onRestoreMemory = onRestoreMemory,
                    onOpenMemory = onOpenMemory,
                    paneCardKey = if (layout == ChatPaneLayout.BESIDE_RESULT) FoldLayoutPolicy.resultCard(messages)?.key else null,
                    // A card button that needs the agent sends its text as the next message here.
                    onCardPrompt = { text ->
                        if (!vm.sendCardPrompt(text)) Toast.makeText(context, tr("You can do that when the current task finishes", "지금 작업이 끝나면 할 수 있어요"), Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }

        if (fullEditor) return@Column
        if (roomOn && home && panel == null) {
            val voiceState by JarvisVoice.state.collectAsState()
            LaunchedEffect(Unit) { JarvisVoice.check(context) }
            // Only until he has his voice; after that nothing but the room.
            Box(Modifier.fillMaxWidth().onGloballyPositioned { free = it.positionInRoot().y }, contentAlignment = Alignment.Center) {
                when (val v = voiceState) {
                    JarvisVoice.State.Missing -> RoomChip("Give Jarvis his voice · ${JarvisVoice.SIZE_MB} MB", { JarvisVoice.download(context) }, icon = PuIcons.Mic)
                    is JarvisVoice.State.Fetching -> RoomChip(if (v.part >= 1f) "Clearing his throat…" else "Learning to speak · ${(v.part * 100).toInt()}%", {})
                    is JarvisVoice.State.Failed -> RoomChip(if (v.reason.isBlank()) "Get his voice again" else "His voice failed. Get it again", { JarvisVoice.download(context) })
                    JarvisVoice.State.Ready, null -> Spacer(Modifier.height(4.dp))
                }
            }
        } else if (talking) {
            Box(
                Modifier.fillMaxWidth().background(if (sheet) c.bg.copy(alpha = 0.97f) else Color.Transparent)
                    .then(if (projecting) Modifier.onGloballyPositioned { free = it.positionInRoot().y } else Modifier).padding(top = 6.dp), contentAlignment = Alignment.Center) {
                RoomChip(if (hearing != null) heard.ifEmpty { "Listening…" }.take(44) else if (speaking) "Talking · tap to stop" else "Stop talking", { talking = false }, icon = PuIcons.Close, lit = hearing != null)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (sheet && roomOn) Modifier.background(c.bg.copy(alpha = 0.97f)) else Modifier)
                .then(if (projecting && !talking) Modifier.onGloballyPositioned { free = it.positionInRoot().y } else Modifier)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom))
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                visible = card != null,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
            ) {
                // Keep showing the last card while it animates out.
                var shown by remember { mutableStateOf<ChatCard?>(null) }
                card?.let { shown = it }
                shown?.let { ChatCardView(it, onAnswer = { id, text -> vm.answer(id, text) }) }
            }
            if (running && !runningHere) {
                OtherRunBanner(asking = anyCard != null && card == null, onShow = { active?.let { vm.select(it) } })
            }
            if (pending.isNotEmpty() || attach.busy()) {
                PendingAttachments(
                    pending,
                    busy = attach.busy(),
                    onRemove = { a ->
                        vm.detach(a)
                        scope.launch { store.discard(listOf(a)) }
                    },
                )
            }
            AnimatedVisibility(
                visible = attachOpen,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
            ) {
                AttachSheet(attach)
            }
            Composer(
                conversationId = current,
                value = input,
                onValueChange = onInput,
                onAppendSpeech = onAppendSpeech,
                placeholder = when {
                    card is ChatCard.Confirm -> tr("Say here if you want it different", "다르게 하려면 여기에 말해요")
                    card is ChatCard.Ask -> tr("You can type another answer", "다른 답을 써도 돼요")
                    progress && runningHere -> tr("Instruct differently", "다르게 지시")
                    runningHere -> tr("You can instruct while I work", "작업 중에도 지시할 수 있어요")
                    attachOpen || pending.isNotEmpty() -> tr("Ask with the photo", "사진과 함께 물어보기")
                    home -> tr("Ask me anything", "무엇이든 말해 주세요")
                    else -> tr("Message or task", "메시지 또는 할 일")
                },
                // Stop and steering belong to the run shown here; another conversation's run has the banner.
                running = runningHere,
                showMic = card !is ChatCard.Confirm,
                onSend = { submit() },
                onStop = { vm.stop() },
                focusRequester = focus,
                attachOpen = attachOpen,
                onAttach = { attachOpen = !attachOpen },
                hasAttachments = pending.isNotEmpty(),
            )
        }
    }
    }
    }
}

/** The dark colours with see-through bubbles and cards, for what he projects. */
private val ProjectedPu = DarkPu.copy(
    bubble = Color(0x2EFFB25A), surface = Color(0xD9161412), sunken = Color(0x66000000), memorySoft = Color(0x29FFFFFF), textSub = Color(0xFFB5A995),
)

/** Text in the air: it fades out at the top and just above his head. */
private fun Modifier.projected(): Modifier = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val top = 26.dp.toPx() / size.height.coerceAtLeast(1f)
    val low = 18.dp.toPx() / size.height.coerceAtLeast(1f)
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, top.coerceAtMost(0.4f) to Color.Black, 1f - low.coerceAtMost(0.4f) to Color.Black, 1f to Color.Transparent),
        blendMode = BlendMode.DstIn,
    )
}

@Composable
private fun TopBar(
    model: String,
    fast: Boolean,
    showMenuButton: Boolean,
    onMenu: () -> Unit,
    onModelChip: () -> Unit,
    onNewChat: () -> Unit,
) {
    val c = pu
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showMenuButton) IconBtn(PuIcons.Menu, tr("Conversations", "대화 목록"), onMenu) else Spacer(Modifier.width(44.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .clickable(role = Role.Button, onClick = onModelChip)
                    .semantics { contentDescription = tr("Model: ${modelDisplayName(model)}${if (fast) ", fast mode" else ""}. Change", "모델: ${modelDisplayName(model)}${if (fast) ", 빠른 모드" else ""}. 바꾸기") }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    modelChipName(model),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (fast) FastTag()
                Icon(PuIcons.ChevronDown, null, tint = c.textSub, modifier = Modifier.size(14.dp))
            }
        }
        IconBtn(PuIcons.Plus, tr("New chat", "새 대화"), onNewChat)
    }
}

/** Board UnfoldedSplit: "● 다른 앱 조작 중 [■ 중단]" in place of the top bar. */
@Composable
private fun ProgressHeader(onStop: () -> Unit) {
    val c = pu
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(start = 18.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentDot()
        Spacer(Modifier.width(10.dp))
        Text(tr("Operating another app", "다른 앱 조작 중"), Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, maxLines = 1)
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.dangerSoft)
                .clickable(role = Role.Button, onClickLabel = tr("Stop task", "작업 중단"), onClick = onStop)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(c.danger))
            Text(tr("Stop", "중단"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.danger)
        }
    }
}

/** Shown when the agent is working in a different conversation than the one on screen. */
@Composable
private fun OtherRunBanner(asking: Boolean, onShow: () -> Unit) {
    val c = pu
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(c.liveBg)
            .clickable(role = Role.Button, onClick = onShow)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentDot()
        Spacer(Modifier.width(10.dp))
        Text(
            if (asking) tr("A question is waiting in another chat", "다른 대화에서 답을 기다리고 있어요") else tr("Working in another chat", "다른 대화에서 작업 중이에요"),
            Modifier.weight(1f),
            fontSize = 13.5.sp,
            color = c.liveText,
        )
        Text(tr("View", "보기"), fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = c.liveText)
    }
}

/**
 * Scrolls the reversed message list so the newest item (index 0) shows from its top: an answer taller than the
 * list would otherwise show only its end. A short answer is left where it is.
 */
private suspend fun revealNewestStart(state: LazyListState) {
    val info = state.layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == 0 } ?: return
    val viewport = info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding
    if (viewport <= 0 || item.size <= viewport) return
    state.scrollToItem(0, item.size - viewport)
}

/** Notifications arriving within this of each other re-read the home tiles once. */
private const val TILES_DEBOUNCE_MS = 2_000L

/** After an answer, before the microphone opens again: long enough for his voice to start, or for its echo to go. */
private const val TURN_GAP_MS = 900L

/** How long the names of the things in the room stay. */
private const val NAMES_MS = 7_000L

/** How much of the room stays in view above the chat. */
private val ROOM_BAND = 132.dp
