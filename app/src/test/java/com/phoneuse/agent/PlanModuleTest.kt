package com.phoneuse.agent

import com.phoneuse.i18n.Lang
import com.phoneuse.model.InputItem
import com.phoneuse.screen.ScreenSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanModuleTest {
    private val ex = ToolExecutor(FakeDeviceController(listOf(ScreenSnapshot("com.app", 1080, 2400, emptyList()))), FakeUserGate())
    private val steps = """{"steps":[{"text":"Open Settings","status":"done"},{"text":"Turn on DND","status":"in_progress"},{"text":"Check the tile","status":"pending"}]}"""

    @Test fun offeredAndEchoesThePlanAsAChecklist() = runTest {
        assertTrue(ex.specs.any { it.name == "update_plan" })
        val result = ex.execute(InputItem.FunctionCall("c", "update_plan", steps), null)
        assertEquals("OK: plan updated (1/3 done)\n[x] Open Settings\n[>] Turn on DND\n[ ] Check the tile", result.output)
        assertEquals("Done ,  Open Settings\nIn progress ,  Turn on DND\nWaiting ,  Check the tile", result.plan!!.checklist)
    }

    @Test fun emptyPlanIsAnError() = runTest {
        assertEquals("ERROR: steps required", ex.execute(InputItem.FunctionCall("c", "update_plan", """{"steps":[]}"""), null).output)
    }

    @Test fun headingNamesTheCurrentItemOrLabelsTheUpdate() = runTest {
        val current = ex.execute(InputItem.FunctionCall("c", "update_plan", steps), null).plan!!
        val pending = ex.execute(InputItem.FunctionCall("p", "update_plan", """{"steps":[{"text":"a","status":"pending"}]}"""), null).plan!!
        val saved = Lang.korean
        try {
            Lang.korean = false
            assertEquals("Plan ,  Turn on DND", current.heading)
            assertEquals("Plan update", pending.heading)
            Lang.korean = true
            assertEquals("계획 ,  Turn on DND", current.heading)
            assertEquals("Plan update", pending.heading)
        } finally {
            Lang.korean = saved
        }
    }

    @Test fun nonStringItemTextUsesTheUntitledFallback() = runTest {
        val raw = """{"steps":[{"text":null,"status":"in_progress"},{"text":8,"status":"pending"}]}"""
        val result = ex.execute(InputItem.FunctionCall("c", "update_plan", raw), null)
        assertEquals(null, result.plan!!.currentItem)
        assertEquals("In progress ,  Untitled step\nWaiting ,  Untitled step", result.plan.checklist)
    }

    @Test fun successiveUpdatesKeepTheirOwnOrderedChecklist() = runTest {
        val saved = Lang.korean
        Lang.korean = false
        try {
            val original = ex.execute(InputItem.FunctionCall("first", "update_plan", steps), null)
            val revised = """{"steps":[{"text":"Check the tile","status":"in_progress"},{"text":"Turn on DND","status":"done"}]}"""
            val next = ex.execute(InputItem.FunctionCall("next", "update_plan", revised), null)
            assertEquals("In progress ,  Check the tile\nDone ,  Turn on DND", next.plan!!.checklist)
            assertEquals("Done ,  Open Settings\nIn progress ,  Turn on DND\nPending ,  Check the tile", original.plan!!.checklist)
        } finally {
            Lang.korean = saved
        }
    }
}
