package com.phoneuse.ui.chat

import com.phoneuse.agent.FileModule
import com.phoneuse.i18n.tr
import com.phoneuse.phone.AlarmTool
import com.phoneuse.phone.CallTool
import com.phoneuse.phone.ContactAdder
import com.phoneuse.phone.SmsTool
import com.phoneuse.risk.RiskCategory

/** Wording of a confirmation card, shared by the chat screen and the overlay. */
data class ConfirmCopy(
    /** The small coloured label, e.g. "삭제 확인". */
    val kicker: String,
    val question: String,
    /** Detail lines for the grey box under the question. */
    val details: List<String>,
    /** Details are paths and are drawn in the mono font. */
    val monoDetails: Boolean,
    val note: String?,
    val allowLabel: String,
)

fun confirmCopy(category: RiskCategory, summary: String): ConfirmCopy {
    val trash = if (category == RiskCategory.DELETE) FileModule.parseTrash(summary) else null
    if (trash != null) {
        val (paths, extra) = trash
        val total = paths.size + extra
        return ConfirmCopy(
            kicker = "Confirm delete",
            question = "Move $total file${if (total == 1) "" else "s"} to the trash?",
            details = paths + listOfNotNull(if (extra > 0) "$extra more" else null),
            monoDetails = true,
            note = "Moves them to the app's trash folder (.PhoneUseTrash). You can restore them later.",
            allowLabel = "Move to trash",
        )
    }
    if (category == RiskCategory.SEND && summary.startsWith(SmsTool.CONFIRM_PREFIX)) {
        // Who it goes to (the number, or "name (number)"), then the whole text as it will go out (the details box scrolls).
        val rest = summary.removePrefix(SmsTool.CONFIRM_PREFIX)
        val to = rest.substringBefore('\n').trim()
        val named = to.any(Char::isLetter)
        val body = rest.substringAfter('\n', "")
        return ConfirmCopy(
            kicker = "Confirm text message",
            question = "Send this text to $to?",
            details = listOf(body),
            monoDetails = false,
            note = "To $to · ${body.length} characters",
            allowLabel = "Send",
        )
    }
    if (category == RiskCategory.SEND && summary.startsWith(CallTool.CONFIRM_PREFIX)) {
        val rest = summary.removePrefix(CallTool.CONFIRM_PREFIX)
        val number = rest.substringBefore('\n').trim()
        val name = rest.substringAfter('\n', "").trim()
        return ConfirmCopy(
            kicker = "Confirm call",
            question = if (name.isEmpty()) "Call $number?" else "Call $name?",
            details = if (name.isEmpty()) emptyList() else listOf(number),
            monoDetails = false,
            note = "The call starts right away.",
            allowLabel = "Call",
        )
    }
    if (category == RiskCategory.CHANGE && summary.startsWith(AlarmTool.ALARM_PREFIX)) {
        // The time, then the repeat days and the name when there are any.
        val lines = summary.removePrefix(AlarmTool.ALARM_PREFIX).split('\n').map { it.trim() }
        val time = lines.first()
        return ConfirmCopy(
            kicker = "Confirm alarm",
            question = "Set an alarm for $time?",
            details = lines.drop(1).filter { it.isNotEmpty() },
            monoDetails = false,
            note = null,
            allowLabel = "Set",
        )
    }
    if (category == RiskCategory.CHANGE && summary.startsWith(AlarmTool.TIMER_PREFIX)) {
        val lines = summary.removePrefix(AlarmTool.TIMER_PREFIX).split('\n').map { it.trim() }
        val length = lines.first()
        return ConfirmCopy(
            kicker = "Confirm timer",
            question = "Start a $length timer?",
            details = lines.drop(1).filter { it.isNotEmpty() },
            monoDetails = false,
            note = null,
            allowLabel = "Start",
        )
    }
    if (category == RiskCategory.CHANGE && summary.startsWith(ContactAdder.CONFIRM_PREFIX)) {
        return ConfirmCopy(
            kicker = "Confirm new contact",
            question = "Save this contact?",
            details = summary.removePrefix(ContactAdder.CONFIRM_PREFIX).split('\n').map { it.trim() }.filter { it.isNotEmpty() },
            monoDetails = false,
            note = null,
            allowLabel = "Save",
        )
    }
    val details = listOf(summary.trim()).filter { it.isNotEmpty() }
    return when (category) {
        RiskCategory.MONEY -> ConfirmCopy("Confirm payment", "This leads to a payment. Continue?", details, false, null, "Allow payment")
        RiskCategory.SECURITY -> ConfirmCopy("Confirm security action", "This affects your account or permissions. Continue?", details, false, null, "Allow")
        RiskCategory.DELETE -> ConfirmCopy("Confirm delete", "This deletes something. Continue?", details, false, null, "Allow delete")
        RiskCategory.SEND -> ConfirmCopy("Confirm send", "Send it as is?", details, false, null, "Send")
        RiskCategory.CHANGE -> ConfirmCopy("Confirm change", "This changes a phone setting. Go ahead?", details, false, null, "Continue")
    }
}
