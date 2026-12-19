package com.phoneuse.app

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FullWipeTest {
    @Test fun everyPartRunsAndFailuresAreReported() = runTest {
        // One broken store never keeps the rest, and the result says what could not be wiped.
        val ran = mutableListOf<String>()
        val failed = FullWipe.runParts(
            listOf(
                "Chat" to { ran += "Chat" },
                "Memory" to { throw IllegalStateException("disk") },
                "Routines" to { ran += "Routines" },
            ),
        )
        assertEquals(listOf("Chat", "Routines"), ran)
        assertEquals(listOf("Memory"), failed)
        assertEquals("Erased all chats and memories", FullWipe.resultText(emptyList()))
        assertEquals("Sun부를 지우지 못했어요: Memory, Routines", FullWipe.resultText(listOf("Memory", "Routines")))
    }
}
