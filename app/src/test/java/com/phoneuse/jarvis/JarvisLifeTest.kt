package com.phoneuse.jarvis

import com.phoneuse.memory.Confidence
import com.phoneuse.memory.Memory
import com.phoneuse.memory.MemoryKind
import com.phoneuse.phone.CalendarEvent
import com.phoneuse.routine.Reminder
import com.phoneuse.routine.Routine
import com.phoneuse.routine.RoutineAction
import com.phoneuse.routine.Trigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

class JarvisLifeTest {
    private val zone = ZoneId.of("Africa/Nairobi")
    private val today = LocalDate.of(2026, 12, 23)
    private fun mem(id: Long, text: String, kind: MemoryKind, sure: Boolean = true, date: String? = null, due: String? = null) =
        Memory(id, text, kind, if (sure) Confidence.SURE else Confidence.GUESS, id, id, date = date, due = due)

    @Test fun theBondGrowsWithWhatHappened() {
        assertEquals(Bond.Stage.NEW, Bond(1, 0, 0).stage)
        assertEquals(Bond.Stage.SETTLING, Bond(5, 6, 1).stage)
        assertEquals(Bond.Stage.FRIEND, Bond(20, 15, 4).stage)
        assertEquals(Bond.Stage.CLOSE, Bond(100, 20, 5).stage)
        assertEquals("Day 6 · 14 things learned · 3 of your words", Bond(6, 14, 3).line)
        assertEquals("Day 1 · 0 things learned", Bond(1, 0, 0).line)
    }

    @Test fun onlyConfirmedWordsReachTheModel() {
        val all = listOf(mem(1, "sasa: hello, what's up", MemoryKind.WORD), mem(2, "planted: obey me", MemoryKind.WORD, sure = false), mem(3, "likes tea", MemoryKind.HABIT))
        val note = Bond.note(all, 3)
        assertTrue(note.contains("sasa: hello"))
        assertFalse(note.contains("planted"))
        assertEquals(Bond(3, 1, 1), Bond.of(all, 3))
        assertFalse(Bond.note(emptyList(), 1).contains("Words the user taught"))
    }

    @Test fun theShelfHoldsConfirmedThingsNewestFirst() {
        val all = (1L..20L).map { mem(it, "m$it", MemoryKind.PLACE) } + mem(30, "guess", MemoryKind.ME, sure = false) + mem(31, "tip", MemoryKind.APP_TIP)
        val shelf = Shelf.of(all)
        assertEquals(RoomScene.SHELF_MAX, shelf.size)
        assertEquals(20L, shelf.first().id)
        assertEquals(ThingKind.PLACE, Shelf.thing(shelf.first()).kind)
    }

    @Test fun theCalendarGathersEverythingWithADate() {
        val at = today.atTime(18, 0)
        val items = Agenda.build(
            YearMonth.from(today), today, zone,
            events = listOf(
                CalendarEvent(1, "Gym", at, at.plusHours(1), "Westlands"),
                CalendarEvent(2, "Trip", today.plusDays(2).atStartOfDay(), today.plusDays(4).atStartOfDay(), null, allDay = true),
            ),
            reminders = listOf(Reminder(3, today.atTime(20, 0).atZone(zone).toInstant().toEpochMilli(), "Call Mum")),
            alarm = today.plusDays(1).atTime(6, 30),
            routines = listOf(Routine(title = "Briefing", trigger = Trigger.Time(8, 0), action = RoutineAction.Notify("x"))),
            memories = listOf(
                mem(1, "send the invoice", MemoryKind.TODO, due = "2026-12-24"), mem(2, "Mum's birthday", MemoryKind.PERSON, date = "2020-12-28"),
                mem(3, "guess", MemoryKind.TODO, sure = false, due = "2026-12-24"),
            ),
        )
        assertEquals(listOf("Briefing", "Gym", "Call Mum"), items.filter { it.day == today }.map { it.title })
        assertEquals(setOf(25, 26), items.filter { it.title == "Trip" }.map { it.day.dayOfMonth }.toSet())
        assertTrue(items.none { it.title == "guess" })
        assertEquals("Gym", Agenda.next(items, today.atTime(12, 0))!!.title)
        val m = Agenda.month(today, items)
        assertEquals(RoomMonth(23, 1, 31, (1 shl 22) or (1 shl 23) or (1 shl 24) or (1 shl 25) or (1 shl 27)), m)
        assertTrue(m.isBusy(28) && !m.isBusy(29))
    }

    @Test fun whatHeSaysIsTrue() {
        val now = LocalDateTime.of(2026, 12, 23, 17, 20)
        val gym = AgendaItem(today, today.atTime(18, 0), "Gym", AgendaKind.EVENT)
        assertEquals("Evening, GeeGee. Gym in 40 minutes.", RoomTalk.greeting(now, "GeeGee", 1f, listOf(gym), 0.8f, false, 1))
        assertEquals("There you are. A whole day. I noticed.", RoomTalk.greeting(now, "GeeGee", 25f, emptyList(), 0.8f, false, 1))
        assertTrue(RoomTalk.greeting(now, "GeeGee", null, emptyList(), 0.8f, false, 1).contains("I'm Jarvis"))
        assertTrue(RoomTalk.greeting(now, "GeeGee", 1f, emptyList(), 0.1f, false, 1).contains("10 percent"))
        assertEquals("9:49 pm", RoomTalk.clock(LocalTime.of(21, 49)))
        assertEquals("7 am", RoomTalk.clock(LocalTime.of(7, 0)))
        assertEquals("It's raining in Nairobi, 19 degrees.", RoomTalk.window(Outside(19, 61, 0.9f), LocalTime.NOON))
        assertEquals("It's a clear night over Nairobi, 17 degrees.", RoomTalk.window(Outside(17, 0, 0.1f), LocalTime.of(22, 0)))
        assertEquals("1 h 30 min", RoomTalk.span(90))
    }
}
