package com.phoneuse.understand

import com.phoneuse.app.AuthMode
import com.phoneuse.app.ModelProviders

/** The words of Settings "알림 내용 분석" and its one-time notice. */
object UnderstandText {
    val TITLE: String get() = "Analyze notification content"

    private val EXPLAIN: String get() = "Sends notification text to your AI model to sort payments, parcels and messages that need a reply. Codes are hidden first."

    /** The switch's explanation; a provider without a light model analyses with the chosen model, and says so. */
    fun subtitle(mode: AuthMode): String =
        if (ModelProviders.lightModel(mode) == null) "$EXPLAIN " + "Uses your main model." else EXPLAIN

    val NOTICE_TITLE: String get() = "Notifications are sorted by AI"
    val KEEP: String get() = "OK"
    val TURN_OFF: String get() = "Turn off"

    /** The notice shows once, while notification access is on. */
    fun showNotice(accessOn: Boolean, shown: Boolean): Boolean = accessOn && !shown
}
