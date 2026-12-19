package com.phoneuse.chat


enum class PlanStatus(val wire: String, val mark: String, val en: String, val ko: String) {
    PENDING("pending", "[ ]", "Pending", "대기 중"),
    IN_PROGRESS("in_progress", "[>]", "In progress", "진행 중"),
    DONE("done", "[x]", "Done", "완료");

    val label get() = en
}

data class PlanItem(val text: String, val status: PlanStatus) {
    val label get() = text.ifBlank { "Untitled step" }
    val line get() = "${status.label} · $label"
}

data class PlanRevision(val items: List<PlanItem>) {
    val currentItem get() = items.firstOrNull { it.status == PlanStatus.IN_PROGRESS && it.text.isNotBlank() }?.text
    val checklist get() = items.joinToString("\n") { it.line }
    val heading get() = currentItem?.let { "Plan · $it" } ?: "Plan update"

    fun asStep() = StepLog(heading, checklist)
}
