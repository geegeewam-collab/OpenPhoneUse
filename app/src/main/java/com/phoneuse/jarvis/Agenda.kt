package com.phoneuse.jarvis

import com.phoneuse.memory.Confidence
import com.phoneuse.memory.Memory
import com.phoneuse.memory.MemoryKind
import com.phoneuse.phone.CalendarEvent
import com.phoneuse.proactive.MemoryDates
import com.phoneuse.routine.Reminder
import com.phoneuse.routine.Routine
import com.phoneuse.routine.Trigger
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

enum class AgendaKind(val label: String) { EVENT("Event"), REMINDER("Reminder"), ALARM("Alarm"), TODO("To-do"), ROUTINE("Routine"), BIRTHDAY("Date") }

/** One line of the wall calendar: [at] null means some time that day (an all-day event, a to-do). */
data class AgendaItem(val day: LocalDate, val at: LocalDateTime?, val title: String, val kind: AgendaKind, val place: String? = null)

/**
 * Everything with a date on it, in one list: the phone's calendars, Jarvis's reminders, the next alarm, routines that run
 * by the clock, to-dos with a due date and yearly dates he remembers. Plain Kotlin, so it can be tested.
 */
object Agenda {
    fun build(
        month: YearMonth, today: LocalDate, zone: ZoneId,
        events: List<CalendarEvent> = emptyList(), reminders: List<Reminder> = emptyList(), alarm: LocalDateTime? = null,
        routines: List<Routine> = emptyList(), memories: List<Memory> = emptyList(),
    ): List<AgendaItem> {
        val first = month.atDay(1); val last = month.atEndOfMonth()
        val out = ArrayList<AgendaItem>()
        for (e in events) {
            // An event that runs over several days shows on each; its end is exclusive.
            val to = (if (e.end.isAfter(e.start)) e.end.minusNanos(1) else e.start).toLocalDate()
            var d = maxOf(e.start.toLocalDate(), first)
            while (d <= minOf(to, last)) {
                out += AgendaItem(d, if (e.allDay || d != e.start.toLocalDate()) null else e.start, e.title, AgendaKind.EVENT, e.location?.takeIf { it.isNotBlank() })
                d = d.plusDays(1)
            }
        }
        for (r in reminders) {
            val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(r.at), zone)
            out += AgendaItem(at.toLocalDate(), at, r.text, AgendaKind.REMINDER)
        }
        alarm?.let { out += AgendaItem(it.toLocalDate(), it, "Alarm", AgendaKind.ALARM) }
        for (r in routines) {
            val t = r.trigger as? Trigger.Time ?: continue
            if (!r.enabled) continue
            // A routine repeats for ever; the coming week is enough to see it.
            for (k in 0..6) {
                val d = today.plusDays(k.toLong())
                if (t.days.isEmpty() || d.dayOfWeek in t.days) out += AgendaItem(d, d.atTime(t.hour, t.minute), r.title, AgendaKind.ROUTINE)
            }
        }
        for (m in memories) {
            if (m.confidence != Confidence.SURE) continue
            when (m.kind) {
                MemoryKind.TODO -> MemoryDates.due(m, zone)?.let { out += AgendaItem(it, null, m.text, AgendaKind.TODO) }
                MemoryKind.PERSON -> MemoryDates.monthDay(m)?.let { md ->
                    runCatching { md.atYear(month.year) }.getOrNull()?.let { out += AgendaItem(it, null, m.text, AgendaKind.BIRTHDAY) }
                }
                else -> Unit
            }
        }
        return out.filter { it.day in first..last }
            .distinctBy { Triple(it.day, it.at, it.title) }
            .sortedWith(compareBy({ it.day }, { it.at ?: it.day.atStartOfDay() }, { it.title }))
    }

    /** The wall calendar's dots. A routine or an alarm alone does not make a day busy. */
    fun month(today: LocalDate, items: List<AgendaItem>): RoomMonth {
        var busy = 0
        for (i in items) {
            if (i.kind != AgendaKind.ROUTINE && i.kind != AgendaKind.ALARM && YearMonth.from(i.day) == YearMonth.from(today)) busy = busy or (1 shl (i.day.dayOfMonth - 1))
        }
        val m = YearMonth.from(today)
        return RoomMonth(today.dayOfMonth, m.atDay(1).dayOfWeek.value - 1, m.lengthOfMonth(), busy)
    }

    /** The next timed thing from [now] on, routines left out. */
    fun next(items: List<AgendaItem>, now: LocalDateTime): AgendaItem? =
        items.filter { it.at != null && it.at.isAfter(now) && it.kind != AgendaKind.ROUTINE }.minByOrNull { it.at!! }
}
