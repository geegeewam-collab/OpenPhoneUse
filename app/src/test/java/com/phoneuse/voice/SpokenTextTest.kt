package com.phoneuse.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTextTest {
    @Test fun sentencesAreSpokenOneByOne() {
        assertEquals(listOf("Done, GeeGee.", "The alarm is set for 7 am."), SpokenText.pieces("Done, GeeGee. The alarm is set for 7 am."))
    }

    @Test fun whatCannotBeSaidIsLeftOut() {
        val t = SpokenText.pieces("Here you go 🎉 https://example.com/a?b=c\n---\nIt costs KSh 1,000.").joinToString(" ")
        assertEquals("Here you go It costs Kenya shillings 1,000.", t)
    }

    @Test fun aLongSentenceIsCutAndLosesNothing() {
        val long = (1..80).joinToString(" ") { "word$it" }
        val p = SpokenText.pieces(long)
        assertTrue(p.size > 1 && p.all { it.length <= SpokenText.MAX_PIECE + 1 })
        assertEquals(long, p.joinToString(" "))
    }

    @Test fun aLongAnswerIsStartedAndTheRestIsOnTheScreen() {
        val answer = (1..30).joinToString(" ") { "This is sentence number $it." }
        val s = SpokenText.short(answer)
        assertTrue(s.endsWith(SpokenText.REST) && s.length < SpokenText.SHORT_MAX + 60)
        assertFalse(SpokenText.short("Short one.").contains(SpokenText.REST))
    }

    @Test fun loudnessFollowsTheSound() {
        val quiet = FloatArray(4096); val loud = FloatArray(4096) { if (it % 2 == 0) 0.5f else -0.5f }
        val e = SpokenText.envelope(quiet + loud, 512)
        assertEquals(16, e.size)
        assertEquals(0f, e[4], 0.001f)
        assertTrue(e[15] > 0.8f && e.all { it in 0f..1f })
    }
}
