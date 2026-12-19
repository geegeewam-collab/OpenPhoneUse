package com.phoneuse.phone

import com.phoneuse.cards.CardSpec
import com.phoneuse.i18n.tr

/** A phone tool's user-facing fact. Only these templates, counts and levels may reach the chat. */
class PhoneOutcome private constructor(val text: String, val unverified: Boolean = false) {
    companion object {
        val alarmRequested get() = PhoneOutcome("Jarvis asked the clock app to set the alarm.", true)
        val alarmVerified get() = PhoneOutcome("The phone showed an alarm at the requested time.")
        val timerRequested get() = PhoneOutcome("Jarvis asked the clock app to start the timer.", true)
        val callRequested get() = PhoneOutcome("Jarvis asked the phone to place the call.", true)
        val callStarted get() = PhoneOutcome("The phone reported that a call had started.")

        fun flashlightRequested(on: Boolean) = PhoneOutcome(
            if (on) "The phone accepted the request to turn on the flashlight."
            else "The phone accepted the request to turn off the flashlight.",
            unverified = true,
        )

        fun mediaReadback(playing: Boolean?): PhoneOutcome {
            val sent = "Jarvis sent the media button press."
            val state = when (playing) {
                true -> "The phone reported active playback afterward."
                false -> "The phone reported no active playback afterward."
                null -> null
            }
            return PhoneOutcome(listOfNotNull(sent, state).joinToString(" "), unverified = true)
        }

        fun photosCopied(copied: Int, total: Int) = PhoneOutcome(
            "Jarvis copied $copied of $total photos to the album.",
        )

        fun volumeReadback(
            level: Int?, requestedLevel: Int?, requestedRinger: RingerMode?, reportedRinger: RingerMode?,
        ): PhoneOutcome {
            val volume = when {
                level == null && requestedLevel != null -> "Jarvis requested $requestedLevel% volume."
                level == null -> null
                requestedLevel == null || level == requestedLevel -> "The phone reported $level% volume."
                else -> tr(
                    "Jarvis requested $requestedLevel% volume. The phone reported $level% afterward.",
                    "요청한 음량은 ${requestedLevel}%였고 조절 후 확인한 음량은 ${level}%였어요.",
                )
            }
            val ringer = when {
                requestedRinger == null -> null
                reportedRinger == null -> tr(
                    "Jarvis requested ${requestedRinger.id} mode.",
                    "${requestedRinger.label} 모드를 요청했어요.",
                )
                requestedRinger == reportedRinger -> "The phone reported ${reportedRinger.id} mode."
                else -> tr(
                    "Jarvis requested ${requestedRinger.id} mode. The phone reported ${reportedRinger.id} mode afterward.",
                    "${requestedRinger.label} 모드를 요청했지만 조절 후 확인한 벨 모드는 ${reportedRinger.label}였어요.",
                )
            }
            val unverified = (requestedLevel != null && level == null) || (requestedRinger != null && reportedRinger == null)
            return PhoneOutcome(listOfNotNull(volume, ringer).joinToString(" "), unverified)
        }

        fun ringerBeforeVolumeFailure(mode: RingerMode, verified: Boolean) = if (verified) PhoneOutcome(
            "The phone reported ${mode.id} mode. Jarvis couldn't finish setting the volume.",
        ) else PhoneOutcome(
            "Jarvis requested ${mode.id} mode and couldn't finish setting the volume.",
            true,
        )
    }
}

/** What a phone data tool answers; [text] is the tool output. */
sealed interface PhoneReply {
    val text: String
    val outcome: PhoneOutcome? get() = null

    /** [card] is shown under the reply (an event preview, a photo grid). */
    data class Ok(override val text: String, val card: CardSpec? = null, override val outcome: PhoneOutcome? = null) : PhoneReply

    /** The app lacks a runtime permission; the chat shows a [Grant permission] card for [permissions]. */
    data class PermissionNeeded(val label: String, val permissions: List<String>) : PhoneReply {
        override val text get() = "권한 필요: $label"
    }

    data class Failed(val reason: String, override val outcome: PhoneOutcome? = null) : PhoneReply {
        override val text get() = "ERROR: $reason"
    }

    /** The user declined the confirmation card. */
    data object Cancelled : PhoneReply {
        override val text = "CANCELLED by user"
    }
}
