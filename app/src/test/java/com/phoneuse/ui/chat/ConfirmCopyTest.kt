package com.phoneuse.ui.chat

import com.phoneuse.i18n.Lang
import com.phoneuse.phone.AlarmTool
import com.phoneuse.phone.CallTool
import com.phoneuse.phone.ContactAdder
import com.phoneuse.phone.Recipient
import com.phoneuse.phone.SmsTool
import com.phoneuse.risk.RiskCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek

class ConfirmCopyTest {
    @Test
    fun trashSummaryBecomesPathList() {
        val copy = confirmCopy(RiskCategory.DELETE, "휴지통으로 Move: Download/a.apk, Download/b.apk")
        assertEquals("Confirm delete", copy.kicker)
        assertEquals("Move 2 files to the trash?", copy.question)
        assertEquals(listOf("Download/a.apk", "Download/b.apk"), copy.details)
        assertTrue(copy.monoDetails)
        assertEquals("Move to trash", copy.allowLabel)
    }

    @Test
    fun trashSummaryCountsHiddenPaths() {
        val copy = confirmCopy(RiskCategory.DELETE, "휴지통으로 Move: a, b(and 3)")
        assertEquals("Move 5 files to the trash?", copy.question)
        assertEquals(listOf("a", "b", "and 3"), copy.details)
    }

    @Test
    fun trashSummaryParsesInBothLanguages() {
        for (s in listOf("휴지통으로 Move: a.txt, b.txt(and 3)", "Move to trash: a.txt, b.txt (+3 more)")) {
            val c = confirmCopy(RiskCategory.DELETE, s)
            assertEquals(listOf("a.txt", "b.txt", "and 3"), c.details)
            assertTrue(c.question.contains("5"))
        }
    }

    @Test
    fun trashSummaryParsesInBothLanguagesUnderEnglish() {
        val saved = Lang.korean
        Lang.korean = false
        try {
            for (s in listOf("휴지통으로 Move: a.txt, b.txt(and 3)", "Move to trash: a.txt, b.txt (+3 more)")) {
                val c = confirmCopy(RiskCategory.DELETE, s)
                assertEquals(listOf("a.txt", "b.txt", "3 more"), c.details)
                assertTrue(c.question.contains("5"))
            }
        } finally {
            Lang.korean = saved
        }
    }

    @Test
    fun oversizedTrashCountStillGivesADeleteCard() {
        for (s in listOf("휴지통으로 Move: a.txt(and 99999999999)", "Move to trash: a.txt (+99999999999 more)")) {
            val c = confirmCopy(RiskCategory.DELETE, s)
            assertTrue(c.monoDetails)
            assertEquals(listOf(s.substringAfter(": ")), c.details)
            assertTrue(c.details.first().startsWith("a.txt"))
        }
    }

    @Test
    fun otherSummariesShownVerbatim() {
        val copy = confirmCopy(RiskCategory.MONEY, "tap: Payment하기")
        assertEquals("Confirm payment", copy.kicker)
        assertEquals(listOf("tap: Payment하기"), copy.details)
        assertFalse(copy.monoDetails)
        assertEquals("Allow payment", copy.allowLabel)
        assertEquals("Send", confirmCopy(RiskCategory.SEND, "Type and send: \"hi\"").allowLabel)
    }

    @Test
    fun smsSendShowsTheNumberAndTheWholeText() {
        val body = "첫 줄\n" + "가".repeat(200) + "\n마지막 줄"
        val copy = confirmCopy(RiskCategory.SEND, com.phoneuse.phone.SmsTool.confirmSummary("01012345678", body))
        assertEquals("01012345678에 이 SMS를 보낼까요?", copy.question)
        assertEquals(listOf(body), copy.details)
        assertFalse(copy.monoDetails)
        assertEquals("Send", copy.allowLabel)
    }

    @Test
    fun onlyTheSmsToolsMarkedSummaryIsAnSmsCard() {
        val plain = confirmCopy(RiskCategory.SEND, "Send text → 01099998888\n안녕")
        assertEquals("Send this as is?", plain.question)
    }

    @Test
    fun smsToAContactNamesThePerson() {
        val c = confirmCopy(RiskCategory.SEND, SmsTool.confirmSummary("김민Wed (01012345678)", "곧 가"))
        assertEquals("김민Wed (01012345678)에게 이 SMS를 보낼까요?", c.question)
        assertEquals(listOf("곧 가"), c.details)
        assertEquals("받는 사람 김민Wed (01012345678) ,  3자", c.note)
    }

    @Test
    fun callCardNamesWhoIsCalled() {
        val named = confirmCopy(RiskCategory.SEND, CallTool.confirmSummary(Recipient.Found("01012345678", "김민Wed", "민Wed")))
        assertEquals("Confirm call", named.kicker)
        assertEquals("김민Wed에게 전Tue할까요?", named.question)
        assertEquals(listOf("01012345678"), named.details)
        assertEquals("Make call", named.allowLabel)
        val bare = confirmCopy(RiskCategory.SEND, CallTool.confirmSummary(Recipient.Found("01012345678")))
        assertEquals("01012345678에 전Tue할까요?", bare.question)
        assertTrue(bare.details.isEmpty())
        // The marker belongs to SEND: the same summary under another category is the plain card.
        assertEquals("Confirm change", confirmCopy(RiskCategory.CHANGE, CallTool.confirmSummary(Recipient.Found("01012345678"))).kicker)
    }

    @Test
    fun alarmAndTimerCardsSayWhatWillBeSet() {
        val alarm = confirmCopy(RiskCategory.CHANGE, AlarmTool.alarmSummary("07:00", listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), "기상"))
        assertEquals("Confirm alarm", alarm.kicker)
        assertEquals("07:00에 Alarm을 맞출까요?", alarm.question)
        assertEquals(listOf("매주 Mon, Fri", "기상"), alarm.details)
        assertEquals("Set", alarm.allowLabel)
        assertTrue(confirmCopy(RiskCategory.CHANGE, AlarmTool.alarmSummary("07:00", emptyList(), "")).details.isEmpty())

        val timer = confirmCopy(RiskCategory.CHANGE, AlarmTool.timerSummary(180, "라면"))
        assertEquals("Confirm timer", timer.kicker)
        assertEquals("3분 타이머를 Start할까요?", timer.question)
        assertEquals(listOf("라면"), timer.details)
        assertEquals("Start", timer.allowLabel)

        // Only the tool's own marked summary: the same words typed by anything else stay the plain card.
        assertEquals("Confirm change", confirmCopy(RiskCategory.CHANGE, "Set alarm: 07:00").kicker)
    }

    @Test
    fun newContactCardShowsTheNameAndNumber() {
        val c = confirmCopy(RiskCategory.CHANGE, ContactAdder.confirmSummary("김민Wed", "01012345678"))
        assertEquals("Confirm new contact", c.kicker)
        assertEquals("Save this contact?", c.question)
        assertEquals(listOf("김민Wed", "01012345678"), c.details)
        assertEquals("Save", c.allowLabel)
        // An email is one more line.
        val mail = confirmCopy(RiskCategory.CHANGE, ContactAdder.confirmSummary("김민Wed", "01012345678", "ms@example.com"))
        assertEquals(listOf("김민Wed", "01012345678", "ms@example.com"), mail.details)
    }
}
