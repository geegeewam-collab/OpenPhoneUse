package com.phoneuse.app

import com.phoneuse.i18n.tr
import com.phoneuse.agent.AgentEvent
import com.phoneuse.model.WebSearchCall
import com.phoneuse.overlay.AgentPhase
import com.phoneuse.overlay.AgentUiState

private const val MAX_LINES = 3

/** Appends [line], keeping only the most recent lines the dock can show. */
fun withLine(state: AgentUiState, line: String): AgentUiState =
    state.copy(lines = (state.lines + line).takeLast(MAX_LINES))

/** Maps one loop event onto the overlay state. Cancellation is not an event; the runner handles it. */
fun reduce(state: AgentUiState, event: AgentEvent): AgentUiState = when (event) {
    AgentEvent.Thinking -> state.copy(phase = AgentPhase.THINKING)
    is AgentEvent.Acting -> withLine(state.copy(phase = AgentPhase.ACTING), event.description)
    is AgentEvent.PlanUpdated -> withLine(state.copy(phase = AgentPhase.ACTING), event.plan.heading)
    is AgentEvent.StepDetail, is AgentEvent.StepObserved -> state
    is AgentEvent.Log -> withLine(state, event.text)
    is AgentEvent.Usage -> state
    is AgentEvent.Card -> state
    is AgentEvent.Searching -> withLine(state, searchLine(event.call))
    is AgentEvent.Sources -> state
    is AgentEvent.Remembered -> withLine(state, "Remembered: ${event.memory.text}")
    is AgentEvent.Forgot -> withLine(state, "Forgot: ${event.memory.text}")
    is AgentEvent.DeviceTaskDone -> state
    is AgentEvent.TextDelta -> state
    AgentEvent.TextReset -> state
    AgentEvent.DeviceUse -> state
    is AgentEvent.Finished -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), "Done: ${event.summary}")
    is AgentEvent.Failed -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), "Failed: ${event.message}")
    AgentEvent.Cancelled -> withLine(state.copy(phase = AgentPhase.IDLE, card = null), "Stopped")
}

/** A search shows its first query. Opening a page or finding text in it is not counted as a search, so it says so. */
private fun searchLine(call: WebSearchCall): String =
    if (!call.isSearch) "Read a web page"
    else "Web search" + (call.queries.firstOrNull()?.let { ": $it" } ?: "")
