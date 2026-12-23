package com.phoneuse.jarvis

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phoneuse.ui.theme.ButtonKind
import com.phoneuse.ui.theme.IconBtn
import com.phoneuse.ui.theme.MonoStyle
import com.phoneuse.ui.theme.PlexSans
import com.phoneuse.ui.theme.PuButton
import com.phoneuse.ui.theme.PuIcons
import com.phoneuse.ui.theme.SendCircle
import com.phoneuse.ui.theme.pu
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.TextStyle as NameStyle
import java.util.Locale

/**
 * The wall calendar, taken down and opened: a month to move through, and for the chosen day everything Jarvis knows of
 * (the phone's calendars, reminders, alarms, to-dos, dates and clock routines). [onAdd] hands a plan in plain words to
 * Jarvis, who shows a card to confirm before anything is saved.
 */
@Composable
fun ScheduleSheet(today: LocalDate, onAdd: (LocalDate, String) -> Boolean, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = pu
    val context = LocalContext.current
    var offset by rememberSaveable { mutableIntStateOf(0) }
    var picked by rememberSaveable { mutableStateOf(today.toString()) }
    var readable by remember { mutableStateOf(JarvisLife.canReadCalendar(context)) }
    val month = remember(offset, today) { YearMonth.from(today).plusMonths(offset.toLong()) }
    val items by produceState<List<AgendaItem>?>(null, month, readable) { value = JarvisLife.agenda(context, month) }
    val day = runCatching { LocalDate.parse(picked) }.getOrDefault(today)
    val allow = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { readable = JarvisLife.canReadCalendar(context) }
    val byDay = remember(items) { items.orEmpty().groupBy { it.day } }

    Column(modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(RoomTalk.monthTitle(month.atDay(1)), Modifier.weight(1f).padding(start = 6.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text)
            IconBtn(PuIcons.Back, "Previous month", { offset-- })
            IconBtn(PuIcons.ChevronRight, "Next month", { offset++ })
            IconBtn(PuIcons.Close, "Close", onClose, tint = c.textSub, iconSize = 18.dp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            for (d in listOf("M", "T", "W", "T", "F", "S", "S")) Text(d, Modifier.weight(1f), textAlign = TextAlign.Center, fontSize = 12.sp, color = c.textSub)
        }
        val first = month.atDay(1).dayOfWeek.value - 1
        val weeks = (first + month.lengthOfMonth() + 6) / 7
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth()) {
                for (k in 0 until 7) {
                    val n = w * 7 + k - first + 1
                    if (n !in 1..month.lengthOfMonth()) {
                        Spacer(Modifier.weight(1f))
                    } else {
                        val d = month.atDay(n)
                        DayCell(d, d == today, d == day, byDay[d].orEmpty(), Modifier.weight(1f)) { picked = d.toString() }
                    }
                }
            }
        }

        if (!readable) {
            Column(
                Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.accentSoft).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Let me see your phone's calendar and I'll keep all your plans on my wall.", fontSize = 14.5.sp, lineHeight = 21.sp, color = c.text)
                PuButton("Allow calendar", { allow.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) }, Modifier.fillMaxWidth(), ButtonKind.PRIMARY)
            }
        }

        Text(
            when (day) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> "${day.dayOfWeek.getDisplayName(NameStyle.FULL, Locale.ENGLISH)} ${day.dayOfMonth} ${day.month.getDisplayName(NameStyle.SHORT, Locale.ENGLISH)}"
            },
            Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text,
        )
        val plans = byDay[day]
        when {
            items == null -> Unit
            plans.isNullOrEmpty() -> Text("Nothing planned.", Modifier.padding(start = 6.dp), fontSize = 14.5.sp, color = c.textSub)
            else -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface)) {
                plans.forEachIndexed { i, p ->
                    if (i > 0) Box(Modifier.padding(start = 86.dp).fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(c.line))
                    PlanRow(p, past = day < today || (day == today && p.at != null && p.at.toLocalTime() < LocalTime.now()))
                }
            }
        }
        AddPlan(day, today, onAdd)
    }
}

@Composable
private fun DayCell(d: LocalDate, isToday: Boolean, isPicked: Boolean, plans: List<AgendaItem>, modifier: Modifier, onClick: () -> Unit) {
    val c = pu
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (isToday) c.accent else if (isPicked) c.sunken else androidx.compose.ui.graphics.Color.Transparent)
                .then(if (isPicked) Modifier.border(1.5.dp, if (isToday) c.text else c.accent, CircleShape) else Modifier)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "${d.dayOfMonth} ${d.month.name.lowercase()}, ${plans.size} plans" },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("${d.dayOfMonth}", style = MonoStyle, fontSize = 14.sp, lineHeight = 16.sp, fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal, color = if (isToday) c.bg else c.text)
            // Up to three dots for what is on; routines, which repeat, are left out.
            val dots = plans.count { it.kind != AgendaKind.ROUTINE && it.kind != AgendaKind.ALARM }.coerceAtMost(3)
            Row(Modifier.padding(top = 2.dp).heightIn(min = 4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(dots) { Box(Modifier.size(4.dp).clip(CircleShape).background(if (isToday) c.bg else c.accent)) }
            }
        }
    }
}

@Composable
private fun PlanRow(p: AgendaItem, past: Boolean) {
    val c = pu
    Row(Modifier.fillMaxWidth().alpha(if (past) 0.5f else 1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Text(p.at?.let { RoomTalk.clock(it.toLocalTime()) } ?: "All day", Modifier.width(72.dp).padding(top = 1.dp), style = MonoStyle, fontSize = 13.sp, color = if (past) c.textSub else c.accentText)
        Column(Modifier.weight(1f)) {
            Text(p.title, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = c.text)
            val sub = listOfNotNull(p.kind.label.takeIf { p.kind != AgendaKind.EVENT }, p.place).joinToString(" · ")
            if (sub.isNotEmpty()) Text(sub, fontSize = 13.sp, lineHeight = 18.sp, color = c.textSub)
        }
    }
}

@Composable
private fun AddPlan(day: LocalDate, today: LocalDate, onAdd: (LocalDate, String) -> Boolean) {
    val c = pu
    var text by rememberSaveable { mutableStateOf("") }
    fun send() { if (text.isNotBlank() && onAdd(day, text.trim())) text = "" }
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.surface).border(1.dp, c.inputBorder, RoundedCornerShape(26.dp)).padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hint = if (day == today) "Add a plan, e.g. gym at 6pm" else "Add a plan for this day"
        Box(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 11.dp)) {
            if (text.isEmpty()) Text(hint, fontSize = 15.sp, color = c.textSub, maxLines = 1)
            BasicTextField(
                text, { text = it }, Modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = true,
                textStyle = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, color = c.text), cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { send() }),
            )
        }
        SendCircle({ send() }, enabled = text.isNotBlank(), size = 42.dp)
    }
}
