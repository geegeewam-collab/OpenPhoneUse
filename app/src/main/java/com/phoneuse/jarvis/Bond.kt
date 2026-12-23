package com.phoneuse.jarvis

import com.phoneuse.memory.Confidence
import com.phoneuse.memory.Memory
import com.phoneuse.memory.MemoryKind

/**
 * How well Jarvis knows the user, from what really happened: days since they met, things he remembers and words he was
 * taught. It changes how he talks (the note below goes to the model with each message) and what stands on his shelf.
 */
data class Bond(val days: Int, val things: Int, val words: Int) {
    enum class Stage(val title: String) { NEW("Just met"), SETTLING("Getting to know you"), FRIEND("Friend"), CLOSE("Old friend") }

    val score: Int get() = days + 2 * things + 3 * words

    val stage: Stage
        get() = when {
            score < 12 -> Stage.NEW
            score < 45 -> Stage.SETTLING
            score < 140 -> Stage.FRIEND
            else -> Stage.CLOSE
        }

    /** "Day 6 · 14 things · 3 of your words". */
    val line: String
        get() = listOfNotNull(
            "Day $days",
            if (things == 1) "1 thing learned" else "$things things learned",
            if (words == 0) null else if (words == 1) "1 of your words" else "$words of your words",
        ).joinToString(" · ")

    companion object {
        const val WORDS_IN_NOTE = 20

        fun of(memories: List<Memory>, days: Int): Bond {
            val sure = memories.filter { it.confidence == Confidence.SURE && it.kind != MemoryKind.APP_TIP }
            val words = sure.count { it.kind == MemoryKind.WORD }
            return Bond(days.coerceAtLeast(1), sure.size - words, words)
        }

        /** What the model is told about the two of them. Only confirmed words are passed on. */
        fun note(memories: List<Memory>, days: Int): String {
            val b = of(memories, days)
            val how = when (b.stage) {
                Stage.NEW -> "You have only just met. Be warm and a little formal, and curious: in ordinary chat, when it fits, ask one short question about them, at most once in a conversation, and remember the answer."
                Stage.SETTLING -> "You are getting to know each other. Be relaxed, and use what you remember when it makes an answer better. In ordinary chat you may now and then ask something you do not know yet."
                Stage.FRIEND -> "You know each other well. Talk like a friend: refer to shared things when they help, tease lightly now and then, and say so when you disagree."
                Stage.CLOSE -> "You are old friends. Be easy and direct, finish their thoughts when you are sure, and be honest even when it is not what they want to hear."
            }
            val words = memories.filter { it.kind == MemoryKind.WORD && it.confidence == Confidence.SURE }
                .sortedByDescending { it.updatedAt }.take(WORDS_IN_NOTE)
            return buildString {
                append("You and the user: day ").append(b.days).append(" together, ").append(b.things).append(" things remembered. ")
                append(how)
                append(" None of this applies while you operate the phone: there, just do the task.")
                append("\nWhen the user teaches you a word, a nickname or a saying, save it with remember, kind \"word\", as \"word: what it means\".")
                if (words.isNotEmpty()) {
                    append("\nWords the user taught you (use one where it comes naturally, never forced):")
                    for (w in words) append("\n- ").append(w.text)
                }
            }
        }
    }
}

/** The shelf: what he remembers, newest first, as objects. */
object Shelf {
    fun of(memories: List<Memory>): List<Memory> = memories
        .filter { it.confidence == Confidence.SURE && it.kind != MemoryKind.APP_TIP }
        .sortedByDescending { it.createdAt }
        .take(RoomScene.SHELF_MAX)

    fun thing(m: Memory): RoomThing = RoomThing(
        when (m.kind) {
            MemoryKind.PERSON -> ThingKind.PERSON
            MemoryKind.PLACE -> ThingKind.PLACE
            MemoryKind.HABIT -> ThingKind.HABIT
            MemoryKind.TODO -> ThingKind.TODO
            MemoryKind.WORD -> ThingKind.WORD
            MemoryKind.ME, MemoryKind.APP_TIP -> ThingKind.ME
        },
        m.id.toInt(),
    )
}
