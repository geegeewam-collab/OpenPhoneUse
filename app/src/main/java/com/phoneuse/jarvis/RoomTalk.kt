package com.phoneuse.jarvis

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** The weather outside his window. [code] is the WMO weather code Open-Meteo reports. */
data class Outside(val celsius: Int, val code: Int, val cloud: Float) {
    val rain: Float
        get() = when (code) {
            51, 53, 56, 61, 66, 80 -> 0.35f
            55, 57, 63, 67, 81 -> 0.6f
            65, 82 -> 0.9f
            95, 96, 99 -> 1f
            else -> 0f
        }
}

/**
 * The short things he says at home, about what is really there: the time, the plans, the weather, the battery and how
 * long the user was away. Plain Kotlin, so it can be tested.
 */
object RoomTalk {
    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)

    fun clock(t: LocalTime): String = t.format(TIME).lowercase().replace(":00 ", " ")

    /** What he says when the user comes in. [awayHours] is null the first time ever. */
    fun greeting(
        now: LocalDateTime, name: String, awayHours: Float?, today: List<AgendaItem>, battery: Float, charging: Boolean, pick: Int,
    ): String {
        val h = now.hour
        val hello = when (h) {
            in 5..11 -> "Morning, $name."
            in 12..16 -> "Afternoon, $name."
            in 17..21 -> "Evening, $name."
            else -> "Still up, $name?"
        }
        if (awayHours == null) return "Hello, $name. I'm Jarvis. This is my place."
        val next = Agenda.next(today, now)
        val soon = next?.at?.let { Duration.between(now, it).toMinutes() }
        if (soon != null && soon <= 90) return "$hello ${next.title} in ${span(soon)}."
        if (awayHours >= 20f) {
            val days = (awayHours / 24f + 0.4f).toInt().coerceAtLeast(1)
            return when {
                days >= 4 -> "There you are. $days days. I counted."
                days >= 2 -> "$days days without you. The room got quiet."
                else -> "There you are. A whole day. I noticed."
            }
        }
        if (battery < 0.16f && !charging) return "$hello We're at ${(battery * 100).toInt()} percent. I'm fading a little."
        val plans = today.count { it.day == now.toLocalDate() && it.kind != AgendaKind.ROUTINE && it.kind != AgendaKind.ALARM && (it.at == null || it.at.isAfter(now)) }
        if (awayHours >= 5f || pick % 3 == 0) {
            if (plans > 0) return "$hello ${if (plans == 1) "One thing" else "$plans things"} left today."
            if (h in 5..11) return "$hello Nothing on the wall today."
        }
        return when (pick % 5) {
            0 -> hello
            1 -> "$hello What are we doing?"
            2 -> if (h >= 22 || h < 5) "$hello I'll keep the light low." else "$hello I'm listening."
            3 -> "Back again. Good."
            else -> hello
        }
    }

    fun span(minutes: Long): String = when {
        minutes < 1 -> "a moment"
        minutes == 1L -> "1 minute"
        minutes < 60 -> "$minutes minutes"
        minutes % 60 == 0L -> if (minutes == 60L) "an hour" else "${minutes / 60} hours"
        else -> "${minutes / 60} h ${minutes % 60} min"
    }

    /** The window, tapped. */
    fun window(w: Outside?, now: LocalTime): String {
        val night = now.hour >= 19 || now.hour < 6
        if (w == null) return if (night) "Quiet out there." else "Looks bright out there. I can't reach the weather right now."
        val sky = when {
            w.code >= 95 -> "There's a storm over Nairobi"
            w.rain >= 0.6f -> "It's pouring in Nairobi"
            w.rain > 0f -> "It's raining in Nairobi"
            w.code in 45..48 -> "It's foggy in Nairobi"
            w.cloud > 0.7f -> "It's cloudy over Nairobi"
            night -> "It's a clear night over Nairobi"
            else -> "It's a clear day in Nairobi"
        }
        return "$sky, ${w.celsius} degrees."
    }

    /** The lamp, tapped: it burns on the phone's battery, and so does he. */
    fun lamp(battery: Float, charging: Boolean): String {
        val p = (battery * 100).toInt()
        return when {
            charging && p >= 97 -> "Full. You can take me with you."
            charging -> "$p percent and rising. This is nice."
            p > 60 -> "$p percent. Plenty of light."
            p > 25 -> "$p percent. I've dimmed the lamp a little."
            else -> "$p percent. I'd like to sit in my dock soon."
        }
    }

    /** Something on the shelf, tapped. A word is said as he learned it. */
    fun thing(text: String, isWord: Boolean): String = if (isWord) "You taught me this one. $text" else text

    fun monthTitle(d: LocalDate): String = "${d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${d.year}"
}
