package com.phoneuse.app

import com.phoneuse.chat.StepLog

/** The run and steer() share these rows. Publish under the same lock so live snapshots stay in order. */
internal class RunSteps(private val publish: (List<StepLog>) -> Unit) {
    private class Action(val row: Int, var direct: String? = null, var awaitingObservation: Boolean = false)

    private val rows = mutableListOf<StepLog>()
    private val actions = mutableMapOf<Int, Action>()
    private var finished = false

    fun append(text: String, stepId: Int? = null) = append(StepLog(text), stepId)

    @Synchronized
    fun append(step: StepLog, stepId: Int? = null) {
        if (finished) return
        rows += if (stepId == null) step else {
            actions[stepId] = Action(rows.size)
            step.copy(detail = "Waiting for the result.")
        }
        publish(rows.toList())
    }

    @Synchronized
    fun result(stepId: Int, direct: String, uncertain: String?) {
        val action = actions[stepId] ?: return
        action.direct = direct
        action.awaitingObservation = uncertain != null
        rows[action.row] = rows[action.row].copy(detail = listOfNotNull(direct, uncertain).joinToString(" "), observation = null)
        publish(rows.toList())
    }

    @Synchronized
    fun observed(stepId: Int, observation: String) {
        val action = actions[stepId] ?: return
        if (!action.awaitingObservation) return
        action.awaitingObservation = false
        // The app's own lines stay, the "couldn't confirm" one included. The model's sentence is kept beside them.
        rows[action.row] = rows[action.row].copy(observation = observation)
        publish(rows.toList())
    }

    /** A cancelled run or a lost service can end between announcing an action and receiving its result. */
    @Synchronized
    fun finish(): List<StepLog> {
        finished = true
        for (action in actions.values) {
            if (action.direct == null) {
                rows[action.row] = rows[action.row].copy(detail = "The run ended before Jarvis could confirm the outcome.")
            }
        }
        actions.clear()
        return rows.toList().also(publish)
    }
}
