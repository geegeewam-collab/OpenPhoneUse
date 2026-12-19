package com.phoneuse.agent

import com.phoneuse.i18n.tr
import com.phoneuse.phone.PhoneReply
import com.phoneuse.phone.PhoneOutcome

/** User-facing results from the tool. Device facts omit private arguments and output; plan updates show their checklist. */
sealed class ActionFact(
    private val unverified: Boolean = false,
    open val canObserve: Boolean = false,
    open val repeatKey: Any? = null,
) {
    abstract fun detail(): String

    val uncertain: String? get() = if (unverified)
        "Jarvis couldn't confirm the outcome." else null

    object Unknown : ActionFact(unverified = true) {
        override fun detail() = "Jarvis tried this step."
    }

    /** This describes the operation's return, without making a claim about an external or lasting effect. */
    object Returned : ActionFact() {
        override fun detail() = "The step returned a result."
    }

    object Read : ActionFact() {
        override fun detail() = "Jarvis read the screen."
    }

    object Failed : ActionFact() {
        override fun detail() = "Jarvis couldn't complete this step."
    }

    object Declined : ActionFact() {
        override fun detail() = "You declined the confirmation."
    }

    object Permission : ActionFact() {
        override fun detail() = "Jarvis needed permission to continue."
    }

    object ScreenUnavailable : ActionFact() {
        override fun detail() = "Jarvis couldn't read the screen it needed."
    }

    object TargetChanged : ActionFact() {
        override fun detail() = "Jarvis stopped because the screen had changed."
    }

    object TargetMissing : ActionFact() {
        override fun detail() = "Jarvis couldn't find the requested control."
    }

    object Interrupted : ActionFact() {
        override fun detail() = "The step stopped when you took over the screen."
    }

    object Waited : ActionFact() {
        override fun detail() = "Jarvis waited before continuing."
    }

    data class FilesMoved(val moved: Int, val matched: Int) : ActionFact() {
        override fun detail() = when (matched) {
            0 -> "No files matched."
            1 -> if (moved == 1) "Moved the matching file."
                else "Couldn't move the matching file."
            else -> "Moved $moved of $matched matching files."
        }
    }

    data class ItemsTrashed(val moved: Int, val total: Int) : ActionFact() {
        override fun detail() = if (total == 1) "Moved the item to the trash."
            else "Moved $moved of $total items to the trash."
    }

    object TextSubmitFailed : ActionFact() {
        override fun detail() = "Jarvis entered the text and couldn't submit it."
    }

    class Native(private val outcome: PhoneOutcome) : ActionFact(unverified = outcome.unverified) {
        override fun detail() = outcome.text
    }

    /** [canObserve] requires an existing readable check after the action. A changed tree alone proves no effect. */
    class Dispatched(
        private val tool: String,
        override val canObserve: Boolean,
        override val repeatKey: Any? = null,
        /** Bounded control label for a delegated tap's tool output. Never part of the UI fact or instructions. */
        internal val helperTargetLabel: String? = null,
    ) : ActionFact(unverified = true) {
        override fun detail() = when (tool) {
            "tap" -> "Jarvis tapped the screen."
            "long_press" -> "Jarvis pressed and held the screen."
            "type_text" -> "Jarvis entered text."
            "media_control" -> PhoneOutcome.mediaReadback(null).text
            "scroll" -> "Jarvis sent the scroll action."
            "swipe", "pinch", "two_finger_swipe", "rotate" ->
                "Jarvis performed the gesture."
            "open_app", "open_route", "open_uri" -> "Jarvis sent the request to open it."
            else -> "Jarvis sent the action to the phone."
        }
    }

    object AppVisible : ActionFact() {
        override fun detail() = "Jarvis saw the requested app in front."
    }

    class Checked(private val on: Boolean, override val repeatKey: Any?) : ActionFact() {
        override fun detail() = if (on) "The control was checked afterward."
            else "The control was unchecked afterward."
    }

    /** [sent] counts only substeps whose invocation completed, even if a later action partially ran and failed. */
    class Batch(val sent: Int, val total: Int, private val stop: ActionFact?, readable: Boolean) :
        ActionFact(unverified = stop == null && sent > 0, canObserve = stop == null && sent > 0 && readable) {
        override fun detail(): String {
            val counts = "Jarvis carried out $sent of $total actions."
            return if (stop == null) counts else "$counts ${stop.detail()}"
        }
    }
}

internal fun PhoneReply.actionFact() = outcome?.let { ActionFact.Native(it) } ?: when (this) {
    is PhoneReply.Ok -> ActionFact.Returned
    is PhoneReply.Failed -> ActionFact.Failed
    is PhoneReply.PermissionNeeded -> ActionFact.Permission
    PhoneReply.Cancelled -> ActionFact.Declined
}
