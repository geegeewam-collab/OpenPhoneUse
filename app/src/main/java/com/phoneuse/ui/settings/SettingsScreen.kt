package com.phoneuse.ui.settings

import com.phoneuse.understand.UnderstandScheduler
import com.phoneuse.understand.UnderstandText
import com.phoneuse.i18n.tr
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import com.phoneuse.app.ControlSpeed
import com.phoneuse.app.FontSize
import com.phoneuse.app.QuietHours
import com.phoneuse.app.ScreenContent
import com.phoneuse.app.UnfoldedLayout
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.BuildConfig
import com.phoneuse.agent.AnswerLength
import com.phoneuse.agent.Personalization
import com.phoneuse.app.AuthMode
import com.phoneuse.app.ReasoningEffort
import com.phoneuse.app.ModelProviders
import com.phoneuse.app.SettingsStore
import com.phoneuse.app.ThemeMode
import com.phoneuse.ui.chat.DeleteDialog
import com.phoneuse.ui.chat.EFFORT_OPTIONS
import com.phoneuse.ui.chat.FAST_MODE_LABEL
import com.phoneuse.ui.chat.REASONING_EFFORT_LABEL
import com.phoneuse.ui.chat.modelDisplayName
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PlexSans
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.PuRadio
import com.phoneuse.ui.theme.PuSwitch
import com.phoneuse.ui.theme.Segmented
import com.phoneuse.ui.theme.pu
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Who the app talks to the model as. */
data class AccountInfo(
    val mode: AuthMode = AuthMode.CHATGPT,
    val chatGptSignedIn: Boolean = false,
    val email: String? = null,
    val hasApiKey: Boolean = false,
    /** The sign-in was granted the ChatGPT plan's scope; without it it is only an identity. */
    val planEnabled: Boolean = false,
    /** [AuthMode.COMPATIBLE]'s saved server; empty when none. */
    val compatibleBaseUrl: String = "",
    /** A model is chosen (or the server's one listed model is used); a compatible server has no default. */
    val hasModel: Boolean = true,
) {
    /** The drawer's line under 설정. */
    val summary: String
        get() = when (mode) {
            AuthMode.CHATGPT -> if (chatGptSignedIn) "Signed in to ChatGPT" + (email?.let { " · $it" } ?: "") else "Sign-in needed"
            AuthMode.API_KEY -> if (hasApiKey) "Using API key" else "Enter an API key"
            AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI -> ModelProviders.label(mode) + " · " +
                if (hasApiKey) "Using API key" else "Enter an API key"
            AuthMode.COMPATIBLE -> ModelProviders.label(mode) + " · " + when {
                compatibleBaseUrl.isBlank() -> "Enter the server address"
                !hasModel -> "Choose a model"
                else -> com.phoneuse.app.CompatibleEndpoints.displayHost(compatibleBaseUrl)
            }
        }
}

val THEME_OPTIONS get() = listOf(ThemeMode.SYSTEM to "Follow system", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")

/**
 * The Settings board, limited to what works today: account, AI, phone permissions, phone-control locks,
 * theme, delete all conversations, version. [resumeTick] changes whenever the activity resumes, so
 * permission states are re-read after returning from system settings.
 */
@Composable
fun SettingsScreen(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    model: String,
    fast: Boolean,
    effort: ReasoningEffort,
    theme: ThemeMode,
    resumeTick: Int,
    webSearch: Boolean,
    memory: MemorySettings,
    onAccountChanged: () -> Unit,
    onOpenModelSheet: () -> Unit,
    onOpenUsage: () -> Unit,
    onOpenMemory: () -> Unit,
    /** Wipes everything; returns the line to show (what failed, if anything). */
    onDeleteAll: suspend () -> String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /** Board Connectors; [connectorsSummary] is its sub line (what is connected). */
    onOpenConnectors: () -> Unit = {},
    connectorsSummary: String = "",
    /** Board Digest (알림 요약). */
    onOpenDigest: () -> Unit = {},
    /** Board NudgeSettings (알아서 챙기기). */
    onOpenNudges: () -> Unit = {},
    /** "대화 내보내기": writes the JSON to Downloads and returns the file name; throws when it could not. */
    onExport: suspend () -> String = { error("export unavailable") },
    /** How many conversations a retention of this many days would delete right now (asked before shortening). */
    countExpired: suspend (Int) -> Int = { 0 },
) {
    val c = pu
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permissions by remember { mutableStateOf(Permissions.check(context)) }
    LaunchedEffect(resumeTick) { permissions = Permissions.check(context) }
    var themeDialog by remember { mutableStateOf(false) }
    var deleteAllDialog by remember { mutableStateOf(false) }
    var styleDialog by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    var choice by rememberSaveable { mutableStateOf<Choice?>(null) }
    var permissionsOpen by rememberSaveable { mutableStateOf(false) }
    var licensesOpen by rememberSaveable { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var diagnosticControls by remember { mutableStateOf(com.phoneuse.chat.diagnosticsEnabled(context)) }
    // A shorter retention that would delete conversations at once: (days, how many) until confirmed.
    var shorten by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val modelAuto by settings.modelAuto.collectAsState(true)
    val retention by settings.retentionDays.collectAsState(0)
    val confirmSend by settings.confirmSend.collectAsState(true)
    val riskJudge by settings.riskJudge.collectAsState(true)
    val understand by settings.understandNotifications.collectAsState(true)
    val assistAction by settings.assistAction.collectAsState(SettingsStore.DEFAULT_ASSIST_ACTION)
    val speed by settings.controlSpeed.collectAsState(ControlSpeed.NORMAL)
    val summaryMinute by settings.summaryMinute.collectAsState(SettingsStore.DEFAULT_SUMMARY_MINUTE)
    val quiet by settings.quietHours.collectAsState(QuietHours())
    val fontSize by settings.fontSize.collectAsState(FontSize.DEFAULT)
    val unfolded by settings.unfoldedLayout.collectAsState(UnfoldedLayout.SIDE_BY_SIDE)
    val voice by settings.voiceLanguage.collectAsState(SettingsStore.DEFAULT_VOICE_LANGUAGE)
    val dictationWait by settings.dictationWaitSeconds.collectAsState(SettingsStore.DEFAULT_DICTATION_WAIT_SECONDS)
    val readAloud by settings.readAloud.collectAsState(false)
    val screenContent by settings.screenContent.collectAsState(ScreenContent.ALL)

    if (permissionsOpen) {
        BackHandler { permissionsOpen = false }
        PermissionsPage(permissions, onBack = { permissionsOpen = false }, modifier = modifier)
        return
    }
    if (licensesOpen) {
        BackHandler { licensesOpen = false }
        LicensesPage(onBack = { licensesOpen = false }, modifier = modifier)
        return
    }

    Column(
        modifier
            .fillMaxSize()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, "Back", onBack)
            Text("Settings", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, textAlign = TextAlign.Center)
            Spacer(Modifier.width(44.dp))
        }

        Column(
            Modifier
                .weight(1f)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        ) {
            AccountCard(settings, http, account, scope = scope, onAccountChanged = onAccountChanged, onOpenUsage = onOpenUsage)

            Section("AI")
            Group {
                // An OpenAI-compatible server has no default to follow: until one is picked there is nothing to show.
                val modelValue = when {
                    model.isBlank() -> "Choose"
                    modelAuto && account.mode != AuthMode.COMPATIBLE -> "Auto · " + modelDisplayName(model)
                    else -> modelDisplayName(model)
                }
                ValueRow("Default model", modelValue, onClick = onOpenModelSheet, first = true)
                if (ModelProviders.supportsFast(account.mode)) SwitchRow(FAST_MODE_LABEL, "Faster answers, uses your plan or credits faster", fast) { v -> scope.launch { settings.setFastMode(v) } }
                ValueRow(REASONING_EFFORT_LABEL, EFFORT_OPTIONS.first { it.first == effort }.second, onClick = onOpenModelSheet)
                SwitchRow("Web search", "Looks things up on the web when needed and shows sources", webSearch) { v -> scope.launch { settings.setWebSearch(v) } }
                SubRow("Tone and name", styleSummary(memory.personalization), onClick = { styleDialog = true })
                SubRow(
                    "Tell me about you",
                    memory.personalization.about.trim().ifEmpty { "Job, where you live, interests" },
                    onClick = { aboutDialog = true },
                )
            }

            Section("Memory and history")
            Group {
                SubRow(
                    "Manage memory",
                    if (memory.enabled) "${memory.count} things remembered" else "Off · ${memory.count} things remembered",
                    onClick = onOpenMemory,
                    first = true,
                )
                SwitchRow("Use memory", "Uses what it remembered when answering", memory.enabled) { v -> scope.launch { settings.setMemoryEnabled(v) } }
                SwitchRow(
                    "Remember from chats automatically",
                    "Saves new things you share, like family, places and tastes",
                    memory.autoRemember,
                    enabled = memory.enabled,
                ) { v -> scope.launch { settings.setAutoRemember(v) } }
                ValueRow("Keep chat history", label(RETENTION_LABELS, retention), onClick = { choice = Choice.RETENTION })
            }

            Section("Connections")
            Group {
                SubRow("Connectors", connectorsSummary.ifEmpty { "Google, Notion, MCP servers" }, onClick = onOpenConnectors, first = true)
                val missing = permissions.count { !it.granted }
                ValueRow(
                    "Phone permissions",
                    if (missing == 0) "All allowed" else "$missing needed",
                    onClick = { permissionsOpen = true },
                    sub = "Accessibility, files, notifications, location",
                    dot = if (missing == 0) c.success else c.accentText,
                )
            }

            Section("Phone control")
            Group {
                // Money, security and deletion are the user's always-confirm scope.
                LockRow("Confirm before payments and transfers", first = true)
                LockRow("You enter passwords yourself")
                LockRow("Confirm before deleting")
                SwitchRow(
                    "Confirm before sending messages",
                    "Asks before sending messages or mail, calling, posting, or changing alarms and wallpaper. A call, alarm or timer you asked for yourself, or a text you dictated word for word, goes ahead without asking. Off: still confirms in tasks that read SMS or outside content",
                    confirmSend,
                ) { v -> scope.launch { settings.setConfirmSend(v) } }
                SwitchRow(
                    "AI safety check",
                    "The AI judges from the screen whether a step pays, sends or deletes, and asks you then. Off: keyword checks only",
                    riskJudge,
                ) { v -> scope.launch { settings.setRiskJudge(v) } }
                ValueRow("Press and hold side button", label(ASSIST_LABELS, assistAction), onClick = { choice = Choice.ASSIST })
                ValueRow("Control speed", label(SPEED_LABELS, speed), onClick = { choice = Choice.SPEED })
            }

            Section("Notifications and routines")
            Group {
                SubRow("Notification summary", "Sorts incoming notifications into replies, money and parcels", onClick = onOpenDigest, first = true)
                SubRow("Proactive help", "Tells you before you ask · briefing, leaving, replies, anniversaries", onClick = onOpenNudges)
                ValueRow("Daily summary", summaryLabel(summaryMinute), onClick = { choice = Choice.SUMMARY }, mono = summaryMinute >= 0)
                ValueRow("Quiet hours", quietLabel(quiet), onClick = { choice = Choice.QUIET }, mono = quiet.on)
            }

            Section("Display and voice")
            Group {
                ValueRow("Theme", THEME_OPTIONS.first { it.first == theme }.second, onClick = { themeDialog = true }, first = true)
                ValueRow("Text size", label(FONT_LABELS, fontSize), onClick = { choice = Choice.FONT })
                ValueRow("On the unfolded screen", label(UNFOLDED_LABELS, unfolded), onClick = { choice = Choice.UNFOLDED })
                ValueRow("Speak by voice", label(VOICE_LABELS, voice), onClick = { choice = Choice.VOICE })
                ValueRow("Dictation wait time", label(DICTATION_WAIT_LABELS, dictationWait), onClick = { choice = Choice.DICTATION_WAIT })
                com.phoneuse.voice.AlarmVoiceSetting { enabled, change ->
                    SwitchRow("Voice approval for alarms",
                        "Reads alarms aloud, then listens for “approve alarm” or “cancel” for 5 seconds. Anyone nearby could answer. Requires offline speech and the phone speaker.", enabled, onChange = change)
                }
                SwitchRow("Show diagnostic controls",
                    "Record masked tool details for new steps and preview one run before saving.", diagnosticControls) {
                    com.phoneuse.chat.setDiagnostics(context, it)
                    diagnosticControls = it
                }
                SwitchRow("Read answers aloud", "Reads the answer when a task finishes", readAloud) { v -> scope.launch { settings.setReadAloud(v) } }
            }

            Section("Privacy")
            Group {
                ValueRow("Screen content sent to the model", label(SCREEN_LABELS, screenContent), onClick = { choice = Choice.SCREEN }, first = true)
                SwitchRow(UnderstandText.TITLE, UnderstandText.subtitle(account.mode), understand) { v ->
                    scope.launch { UnderstandScheduler.setEnabled(context, v) }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button, enabled = !exporting) {
                            exporting = true
                            scope.launch {
                                val message = try {
                                    "Saved to Downloads · ${onExport()}"
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    "Couldn't export"
                                } finally {
                                    exporting = false
                                }
                                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Export chats", Modifier.weight(1f), fontSize = 15.sp, color = c.text)
                    Text(if (exporting) "Saving…" else "JSON ›", fontSize = 13.5.sp, color = c.textSub)
                }
                RowDivider(false)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable(role = Role.Button) { deleteAllDialog = true }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Delete all chats and memory", fontSize = 15.sp, color = c.danger)
                }
            }

            Section("About")
            Group {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Version", Modifier.weight(1f), fontSize = 15.sp, color = c.text)
                    Text(BuildConfig.VERSION_NAME, style = MonoStyle, fontSize = 13.5.sp, color = c.textSub)
                }
                SubRow("Open-source licenses", "Libraries bundled in this app", onClick = { licensesOpen = true })
            }
        }
    }

    if (themeDialog) {
        AlertDialog(
            onDismissRequest = { themeDialog = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Theme", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Column {
                    for ((mode, label) in THEME_OPTIONS) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .selectable(selected = mode == theme, role = Role.RadioButton) {
                                    scope.launch { settings.setThemeMode(mode) }
                                    themeDialog = false
                                }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PuRadio(mode == theme)
                            Spacer(Modifier.width(12.dp))
                            Text(label, fontSize = 15.sp, color = c.text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { themeDialog = false }) { Text("Close", color = c.text) }
            },
        )
    }
    choice?.let { open ->
        val close = { choice = null }
        when (open) {
            Choice.RETENTION -> ChoiceDialog(
                "Keep chat history", RETENTION_LABELS, retention, close,
                note = "Chats older than this, counted from the last message, are cleared every day. Deleted chats can't be restored.",
            ) { v ->
                scope.launch {
                    val shorter = v > 0 && (retention <= 0 || v < retention)
                    val count = if (shorter) countExpired(v) else 0
                    if (count > 0) shorten = v to count else settings.setRetentionDays(v)
                }
            }
            Choice.ASSIST -> ChoiceDialog(
                "Press and hold side button", ASSIST_LABELS, assistAction, close,
                note = "‘Ideas for this screen’ sends the text on screen to a light model, which suggests things to do. Nothing happens before you press.",
            ) { v -> scope.launch { settings.setAssistAction(v) } }
            Choice.SPEED -> ChoiceDialog(
                "Control speed", SPEED_LABELS, speed, close,
                note = "How long it waits for the screen to change. If it keeps mis-tapping on a slow phone or app, try ‘Slow’.",
            ) { v -> scope.launch { settings.setControlSpeed(v) } }
            Choice.SUMMARY -> ChoiceDialog(
                "Daily summary", SUMMARY_OPTIONS.map { it to summaryLabel(it) }, summaryMinute, close,
                note = "Counts the day's notifications as replies, money and parcels.",
            ) { v -> scope.launch { settings.setSummaryMinute(v) } }
            Choice.QUIET -> ChoiceDialog(
                "Quiet hours", QUIET_OPTIONS.map { it to quietLabel(it) }, if (quiet.on) quiet else QUIET_OPTIONS.first(), close,
                note = "During this time, Jarvis notifications arrive without sound or vibration.",
            ) { v -> scope.launch { settings.setQuietHours(v) } }
            Choice.FONT -> ChoiceDialog("Text size", FONT_LABELS, fontSize, close) { v -> scope.launch { settings.setFontSize(v) } }
            Choice.UNFOLDED -> ChoiceDialog("On the unfolded screen", UNFOLDED_LABELS, unfolded, close) { v -> scope.launch { settings.setUnfoldedLayout(v) } }
            Choice.VOICE -> ChoiceDialog("Speak by voice", VOICE_LABELS, voice, close) { v -> scope.launch { settings.setVoiceLanguage(v) } }
            Choice.DICTATION_WAIT -> ChoiceDialog(
                "Dictation wait time", DICTATION_WAIT_LABELS, dictationWait, close,
                note = "How long the mic waits for your first word. In the chat box and the floating panel it also waits this long through a pause.",
            ) { seconds -> scope.launch { settings.setDictationWaitSeconds(seconds) } }
            Choice.SCREEN -> ChoiceDialog(
                "Screen content sent to the model", SCREEN_LABELS, screenContent, close,
                note = "With ‘Text only’, no screenshots are sent, just the text and structure of the screen. Screens made only of images get harder to handle.",
            ) { v -> scope.launch { settings.setScreenContent(v) } }
        }
    }
    shorten?.let { (days, count) ->
        AlertDialog(
            onDismissRequest = { shorten = null },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("Delete $count chats?", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Text(
                    "Shortening the retention to ‘${label(RETENTION_LABELS, days)}’ deletes $count older chats right away. This can't be undone.",
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.textSub,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    shorten = null
                    scope.launch { settings.setRetentionDays(days) }
                }) { Text("Delete and change", color = c.danger, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            },
            dismissButton = {
                TextButton(onClick = { shorten = null }) { Text("Cancel", color = c.text, fontSize = 15.sp) }
            },
        )
    }
    if (deleteAllDialog) {
        DeleteDialog(
            title = "Delete all chats and memory?",
            body = "Saved chats and messages, memories, app tips, 'About me', notification history, routines and usage will all be deleted. " +
                "This can't be undone. Sign-ins for connected services stay (you can disconnect them on the Connections screen).",
            confirm = "Delete all",
            onConfirm = {
                deleteAllDialog = false
                scope.launch {
                    val line = onDeleteAll()
                    Toast.makeText(context, line, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { deleteAllDialog = false },
        )
    }
    if (styleDialog) {
        StyleDialog(memory.personalization, onSave = { p -> scope.launch { settings.setPersonalization(p) } }, onDismiss = { styleDialog = false })
    }
    if (aboutDialog) {
        AboutDialog(memory.personalization.about, onSave = { text ->
            scope.launch { settings.setPersonalization(memory.personalization.copy(about = text)) }
        }, onDismiss = { aboutDialog = false })
    }
}

/** What the settings screen shows and changes about memory and personalization. */
data class MemorySettings(
    val enabled: Boolean = true,
    val autoRemember: Boolean = true,
    val count: Int = 0,
    val personalization: Personalization = Personalization(),
)

/** Board Settings' sub line, e.g. "‘지민님’ · 존댓말 · 짧게". */
fun styleSummary(p: Personalization): String =
    listOfNotNull(
        p.callName.trim().takeIf { it.isNotEmpty() }?.let { "‘$it’" },
        if (p.polite) "Formal" else "Casual",
        p.length.label,
    ).joinToString(" · ")

@Composable
private fun SubRow(title: String, sub: String, onClick: () -> Unit, first: Boolean = false) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 13.5.sp, color = c.textSub)
    }
}

@Composable
private fun DialogField(value: String, onChange: (String) -> Unit, placeholder: String, minHeight: Dp, singleLine: Boolean, label: String) {
    val c = pu
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .border(1.dp, c.inputBorder, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub)
        BasicTextField(
            value,
            onChange,
            singleLine = singleLine,
            textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, lineHeight = 22.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Composable
private fun StyleDialog(initial: Personalization, onSave: (Personalization) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var name by rememberSaveable { mutableStateOf(initial.callName) }
    var polite by rememberSaveable { mutableStateOf(initial.polite) }
    var length by rememberSaveable { mutableStateOf(initial.length) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Tone and name", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Name to call you", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                DialogField(name, { name = it.take(30) }, "e.g. Alex", 48.dp, singleLine = true, label = "Name to call you")
                Text("Tone", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(listOf(true to "Formal", false to "Casual"), polite, { polite = it })
                Text("Answer length", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = c.textSub)
                Segmented(AnswerLength.entries.map { it to it.label }, length, { length = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(initial.copy(callName = name.trim(), polite = polite, length = length))
                onDismiss()
            }) { Text("Save", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = c.text, fontSize = 15.sp) }
        },
    )
}

@Composable
private fun AboutDialog(initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val c = pu
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text("Tell me about you", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Always used when answering. Write only what you want me to know, like your job, where you live or your interests.", fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                DialogField(
                    text,
                    { text = it.take(Personalization.ABOUT_MAX) },
                    "e.g. I work as a developer in Seattle. I hike on weekends.",
                    140.dp,
                    singleLine = false,
                    label = "About you",
                )
                Text(
                    "${text.length} / ${Personalization.ABOUT_MAX}",
                    Modifier.fillMaxWidth(),
                    style = MonoStyle,
                    fontSize = 12.sp,
                    color = c.textSub,
                    textAlign = TextAlign.End,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(text.trim())
                onDismiss()
            }) { Text("Save", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = c.text, fontSize = 15.sp) }
        },
    )
}


@Composable
private fun AccountCard(
    settings: SettingsStore,
    http: OkHttpClient,
    account: AccountInfo,
    scope: CoroutineScope,
    onAccountChanged: () -> Unit,
    onOpenUsage: () -> Unit,
) {
    val c = pu
    val context = LocalContext.current
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var keyText by remember(account.mode) { mutableStateOf("") }
    var keySaved by remember(account.mode) { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    var planWelcome by rememberSaveable { mutableStateOf(false) }
    val planStore = remember(settings) { com.phoneuse.auth.SettingsPlanStore(settings) }
    val savedAccounts by androidx.compose.runtime.produceState(emptyList<com.phoneuse.auth.PlanRegistration>(), account, loginJob) {
        // Off the main thread: reading them decrypts with the Keystore.
        value = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { planStore.registrations() } }.getOrDefault(value)
    }
    LaunchedEffect(account.mode) {
        keyText = settings.providerKey(account.mode).first()
        keySaved = false
    }
    val openUsage = {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.phoneuse.auth.PlanConfig.MANAGE_USAGE_URL))) }
        Unit
    }
    // [chosen] null registers a new account; [consent] asks the signed-in account for the plan permission again.
    val startSignIn: (com.phoneuse.auth.PlanRegistration?, Boolean) -> Unit = { chosen, consent ->
        error = null
        loginJob = scope.launch {
            try {
                val current = if (consent) planStore.load() else null
                val selected = current?.let { com.phoneuse.auth.PlanRegistration(it.clientId, it.subject, it.email) } ?: chosen
                val signed = com.phoneuse.auth.PlanLogin(http, planStore).login(selected, consent, current?.idToken) { url ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (e: ActivityNotFoundException) {
                        // Ends the sign-in now; otherwise it waits for a callback that can't come until the loopback times out.
                        throw com.phoneuse.auth.AuthException("Couldn't open the browser")
                    }
                }
                // A run that started while the browser was up (a routine) doesn't go on under the new sign-in.
                if (account.chatGptSignedIn) com.phoneuse.app.AppGraph.runner.stop()
                onAccountChanged()
                if (signed.canUsePlan && settings.claimPlanWelcome()) planWelcome = true
                Toast.makeText(context, "Signed in", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: com.phoneuse.auth.AuthException) {
                error = e.message ?: "Couldn't sign in. Please try again."
            } catch (e: Exception) {
                error = "Couldn't sign in. Please try again."
            } finally {
                loginJob = null
            }
        }
    }

    if (planWelcome) {
        AlertDialog(
            onDismissRequest = { planWelcome = false },
            containerColor = c.surface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("You're using your ChatGPT plan", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
            text = {
                Text(
                    "Eligible AI requests in this app use your ChatGPT plan. You can manage usage in ChatGPT settings. " + backgroundUseNote(),
                    fontSize = 14.sp, lineHeight = 20.sp, color = c.text2,
                )
            },
            confirmButton = { TextButton(onClick = { planWelcome = false }) { Text("Got it", color = c.text, fontSize = 15.sp) } },
            dismissButton = { TextButton(onClick = openUsage) { Text("Manage usage", color = c.textSub, fontSize = 15.sp) } },
        )
    }

    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(shape)
            .background(c.surface)
            .border(1.dp, c.line, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val choose: (AuthMode) -> Unit = { mode ->
            scope.launch {
                settings.setAuthMode(mode)
                onAccountChanged()
            }
        }
        // OpenAI on the first row, the other providers (each with its own API key) on the second.
        Segmented(
            listOf(AuthMode.CHATGPT to "ChatGPT subscription", AuthMode.API_KEY to "OpenAI API key"),
            account.mode,
            choose,
        )
        Segmented(
            listOf(AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI).map { it to ModelProviders.label(it) } +
                (AuthMode.COMPATIBLE to "Other"),
            account.mode,
            choose,
        )
        when (account.mode) {
            AuthMode.CHATGPT -> {
                if (loginJob != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = c.text, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Approve in the browser on this phone, then return here. If access is denied, check the account and workspace.", Modifier.weight(1f), fontSize = 14.sp, color = c.text2)
                        PuButton("Cancel", { loginJob?.cancel() }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, fontSize = 14)
                    }
                } else if (account.chatGptSignedIn) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ChatGPT account", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                            Text(account.email ?: "Signed in", fontSize = 12.5.sp, color = c.textSub)
                            if (account.planEnabled) {
                                Text(
                                    "Using ChatGPT plan · Manage usage",
                                    Modifier.clickable { openUsage() },
                                    fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                                )
                            }
                            Text(
                                "Use a different account",
                                Modifier
                                    .clickable(enabled = !signingOut, role = Role.Button) {
                                        // Like Sign out, a run holding this sign-in stops. The sign-in itself stays
                                        // until the new one is done, and if that fails or is cancelled (PlanLogin).
                                        com.phoneuse.app.AppGraph.runner.stop()
                                        startSignIn(null, false)
                                    }
                                    .padding(vertical = 6.dp),
                                fontSize = 12.5.sp, color = c.textSub, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                            )
                        }
                        PuButton("Sign out", {
                            signingOut = true
                            // Not tied to this screen: the revocation ends in bounded time and its outcome must reach the user.
                            scope.launch(NonCancellable) {
                                // A run still holding the old sign-in stops; its refresh no longer saves back
                                // over an emptied store either (PlanAuth).
                                com.phoneuse.app.AppGraph.runner.stop()
                                // The account's registration stays, so signing in again does not register it again.
                                val confirmed = com.phoneuse.auth.PlanAuth(planStore, com.phoneuse.auth.PlanTokenClient(http)).signOut()
                                signingOut = false
                                onAccountChanged()
                                if (!confirmed) {
                                    val notice =
                                        "Signed out on this phone, but OpenAI didn't confirm it ended the session. You can disconnect the app in ChatGPT Settings."
                                    error = notice
                                    Toast.makeText(context, notice, Toast.LENGTH_LONG).show()
                                }
                            }
                        }, kind = ButtonKind.OUTLINE, height = 40.dp, radius = 12.dp, enabled = !signingOut, loading = signingOut, fontSize = 14)
                    }
                    if (!account.planEnabled) {
                        // Declined or not granted: the sign-in stays, and the choice is this or an API key above.
                        Text(
                            "ChatGPT plan use isn't allowed for this sign-in. Allow it, or choose an API key above.",
                            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                        )
                        PuButton("Allow ChatGPT plan use", { startSignIn(null, true) }, Modifier.fillMaxWidth(), enabled = !signingOut)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("ChatGPT account", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                        Text("Use your ChatGPT plan: the AI requests of this app use the usage included in your ChatGPT plan, managed in ChatGPT settings. You sign in in the browser." + " " + backgroundUseNote(), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                    }
                    // A saved account signs in under its own registration; any other account registers its own.
                    for (saved in savedAccounts) {
                        PuButton("Continue with ChatGPT" + " · " + saved.label(savedAccounts), { startSignIn(saved, false) }, Modifier.fillMaxWidth())
                    }
                    if (savedAccounts.isEmpty()) {
                        PuButton("Continue with ChatGPT", { startSignIn(null, false) }, Modifier.fillMaxWidth())
                    } else {
                        PuButton("Use a different ChatGPT account", { startSignIn(null, false) }, Modifier.fillMaxWidth(), kind = ButtonKind.OUTLINE)
                    }
                    // The consent page says this for every app registered through the open-source flow.
                    Text(
                        "This app registers itself with OpenAI the first time you sign in, so OpenAI's consent page may say it hasn't verified this app. Continue only if you trust it.",
                        fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
                    )
                }
                error?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
            }
            AuthMode.COMPATIBLE -> CompatibleServerFields(settings, account, scope, onAccountChanged)
            AuthMode.API_KEY, AuthMode.CLAUDE, AuthMode.GROK, AuthMode.GEMINI -> {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val title = if (account.mode == AuthMode.API_KEY) "OpenAI API key" else ModelProviders.label(account.mode) + " API key"
                    Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
                    Text("The key is stored encrypted on this device.", fontSize = 12.5.sp, color = c.textSub)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val fieldShape = RoundedCornerShape(14.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(fieldShape)
                            .border(1.dp, c.inputBorder, fieldShape)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (keyText.isEmpty()) Text(ModelProviders.keyHint(account.mode), fontSize = 15.sp, color = c.textSub)
                        BasicTextField(
                            keyText,
                            { keyText = it; keySaved = false },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
                            cursorBrush = SolidColor(c.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    PuButton(if (keySaved) "Saved" else "Save", {
                        scope.launch {
                            val entered = keyText.trim()
                            settings.setProviderKey(account.mode, entered)
                            keySaved = settings.providerKey(account.mode).first() == entered && keyText.trim() == entered
                            if (!keySaved) android.widget.Toast.makeText(context,
                                "Could not verify the saved key", android.widget.Toast.LENGTH_SHORT).show()
                            onAccountChanged()
                        }
                    }, height = 44.dp, radius = 12.dp, fontSize = 14)
                }
            }
        }
        // Board Settings: the way to the Usage screen.
        UsageSummary(onOpenUsage)
    }
}

/** Settings for [AuthMode.COMPATIBLE]: a known server or any address, and its key (none for a local server). */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CompatibleServerFields(settings: SettingsStore, account: AccountInfo, scope: CoroutineScope, onAccountChanged: () -> Unit) {
    val c = pu
    var urlText by remember { mutableStateOf(account.compatibleBaseUrl) }
    var keyText by remember(account.mode) { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        urlText = settings.compatibleBaseUrl.first()
        keyText = settings.providerKey(AuthMode.COMPATIBLE).first()
    }
    val preset = com.phoneuse.app.CompatibleEndpoints.PRESETS.firstOrNull { it.baseUrl == urlText.trim() }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("OpenAI-compatible API", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.text)
        Text(
            "Any server with an OpenAI-style API: pick one below or enter its address. The model must support tool calling. If it can't read images, set what is sent to the model to text only.",
            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
        )
    }
    val (hosted, onPhone) = com.phoneuse.app.CompatibleEndpoints.PRESETS.partition { it.needsKey }
    for ((title, group) in listOf("Online services" to hosted, "On this phone" to onPhone)) {
        Text(title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = c.textSub)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (p in group) {
                val on = p == preset
                val chipShape = RoundedCornerShape(10.dp)
                Text(
                    p.name,
                    Modifier
                        .clip(chipShape)
                        .background(if (on) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                        .border(1.dp, if (on) c.accentBorder else c.inputBorder, chipShape)
                        .clickable(role = Role.Button) {
                            if (urlText != p.baseUrl) keyText = ""
                            urlText = p.baseUrl
                            saved = false
                            urlError = null
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    fontSize = 13.5.sp, color = if (on) c.accentText else c.text2,
                )
            }
        }
    }
    CompatibleField(urlText, { if (urlText != it) keyText = ""; urlText = it; saved = false; urlError = null }, "https://…/v1", secret = false)
    CompatibleField(
        keyText, { keyText = it; saved = false },
        if (preset?.needsKey == false) "API key (leave empty for a local server)" else "API key",
        secret = true,
    )
    urlError?.let { Text(it, fontSize = 12.5.sp, color = c.danger) }
    PuButton(if (saved) "Saved" else "Save", {
        when (val parsed = com.phoneuse.app.CompatibleEndpoints.parse(urlText)) {
            is com.phoneuse.app.CompatibleEndpoints.Parsed.Ok -> scope.launch {
                val entered = keyText.trim()
                settings.saveCompatibleServer(parsed.baseUrl, entered)
                if (settings.compatibleCredentials() != (parsed.baseUrl to entered)) {
                    urlError = "Could not read back the saved server and key. Save again."
                    return@launch
                }
                urlText = parsed.baseUrl
                saved = true
                onAccountChanged()
            }
            com.phoneuse.app.CompatibleEndpoints.Parsed.NeedsHttps -> urlError =
                "Plain http works only for a server on this phone (localhost). Use https for other servers."
            com.phoneuse.app.CompatibleEndpoints.Parsed.Invalid -> urlError =
                "Enter the server address, e.g. https://openrouter.ai/api/v1"
        }
    }, Modifier.fillMaxWidth(), height = 44.dp, radius = 12.dp, fontSize = 14)
    if (account.compatibleBaseUrl.isNotBlank() && !account.hasModel) {
        Text(
            "Next, choose a model from the model menu on the chat screen.",
            fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub,
        )
    }
}

@Composable
private fun CompatibleField(value: String, onChange: (String) -> Unit, placeholder: String, secret: Boolean) {
    val c = pu
    val fieldShape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(fieldShape)
            .border(1.dp, c.inputBorder, fieldShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(placeholder, fontSize = 15.sp, color = c.textSub, maxLines = 1)
        BasicTextField(
            value,
            onChange,
            singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (secret) KeyboardType.Password else KeyboardType.Uri, autoCorrectEnabled = false),
            textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text),
            cursorBrush = SolidColor(c.accent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun UsageSummary(onOpenUsage: () -> Unit) {
    val c = pu
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "View usage", onClick = onOpenUsage)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Usage", Modifier.weight(1f), fontSize = 14.sp, color = c.text)
        Text("›", fontSize = 13.5.sp, color = c.textSub)
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        Modifier.padding(start = 6.dp, end = 6.dp, top = 18.dp, bottom = 6.dp),
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Bold,
        color = pu.textSub,
    )
}

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(pu.surface).border(1.dp, pu.line, shape),
        content = content,
    )
}

@Composable
private fun RowDivider(first: Boolean) {
    if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(pu.lineSoft))
}

/** A row with its current value on the right; [sub] goes under the title, [dot] before the value, [mono] for times. */
@Composable
private fun ValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    first: Boolean = false,
    sub: String? = null,
    dot: Color? = null,
    mono: Boolean = false,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            if (sub != null) Text(sub, fontSize = 12.5.sp, color = c.textSub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        if (dot != null) {
            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(dot))
            Spacer(Modifier.width(6.dp))
        }
        Text(value, style = if (mono) MonoStyle else TextStyle.Default, fontSize = 13.5.sp, color = c.textSub)
        Text(" ›", fontSize = 13.5.sp, color = c.textSub)
    }
}

/** Said wherever the ChatGPT plan is offered: a routine runs on its own schedule, with nobody tapping. */
private fun backgroundUseNote(): String =
    "Routines can also run in the background and use your plan without you tapping anything."

/** "폰 권한" (board Settings → 연결): each permission with what it is for and the way to grant it. */
@Composable
private fun PermissionsPage(permissions: List<PermissionStatus>, onBack: () -> Unit, modifier: Modifier) {
    val c = pu
    val context = LocalContext.current
    Column(modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 6.dp, end = 6.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(PuIcons.Back, "Back", onBack)
            Text("Phone permissions", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, textAlign = TextAlign.Center)
            Spacer(Modifier.width(44.dp))
        }
        Column(
            Modifier
                .weight(1f)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 24.dp),
        ) {
            Group {
                permissions.forEachIndexed { i, p ->
                    PermissionRow(p, first = i == 0) { Permissions.open(context, p.key) }
                }
            }
        }
    }
}

/** A choice list in a dialog: picking one saves it and closes; [note] explains the setting under the title. */
@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    note: String? = null,
    onSelect: (T) -> Unit,
) {
    val c = pu
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(22.dp),
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = c.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (note != null) {
                    Text(note, Modifier.padding(bottom = 8.dp), fontSize = 12.5.sp, lineHeight = 18.sp, color = c.textSub)
                }
                for ((value, label) in options) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onSelect(value)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PuRadio(value == selected)
                        Spacer(Modifier.width(12.dp))
                        Text(label, fontSize = 15.sp, color = c.text)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = c.text) }
        },
    )
}

@Composable
private fun SwitchRow(
    title: String,
    sub: String,
    checked: Boolean,
    first: Boolean = false,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text)
            Text(sub, fontSize = 12.5.sp, color = c.textSub)
        }
        PuSwitch(checked, onChange, title, enabled = enabled)
    }
}

@Composable
private fun LockRow(title: String, first: Boolean = false) {
    val c = pu
    RowDivider(first)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp, color = c.text)
        Text(
            "Always",
            Modifier.clip(RoundedCornerShape(6.dp)).background(c.sunken).padding(horizontal = 7.dp, vertical = 2.dp),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = c.textSub,
        )
    }
}

@Composable
private fun PermissionRow(p: PermissionStatus, first: Boolean, onOpen: () -> Unit) {
    val c = pu
    RowDivider(first)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (p.granted) PuIcons.Check else PuIcons.Alert,
                contentDescription = if (p.granted) "Allowed" else "Needed",
                tint = if (p.granted) c.success else c.accentText,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, fontSize = 15.sp, color = c.text)
                Text(
                    if (p.granted) "Allowed · ${p.purpose}" else p.purpose,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                    color = c.textSub,
                )
            }
            Spacer(Modifier.width(8.dp))
            PuButton("Open", onOpen, kind = if (p.granted) ButtonKind.OUTLINE else ButtonKind.PRIMARY, height = 36.dp, radius = 12.dp, fontSize = 13)
        }
        val hint = p.hint
        if (hint != null && (!p.granted || p.key == PermissionKey.ASSISTANT)) {
            Text(
                hint,
                Modifier
                    .padding(start = 28.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.sunken)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = c.text2,
            )
        }
    }
}
