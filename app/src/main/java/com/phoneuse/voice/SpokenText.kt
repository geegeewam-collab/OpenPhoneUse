package com.phoneuse.voice

/** Turns an answer into what is said aloud. Plain Kotlin, so it can be tested. */
object SpokenText {
    /** Longest piece handed to the voice at once; shorter pieces start sooner. */
    const val MAX_PIECE = 220

    /** Most of a long answer is better read than heard: this much is spoken, then he points at the screen. */
    const val SHORT_MAX = 420
    const val REST = "The rest is on your screen."

    private val END = Regex("""(?<=[.!?…])["')\]]*\s+|\n+""")
    private val SYMBOLS = Regex("""[\p{So}\p{Sk}\p{Cs}\uFE0F\u200D•·]""")
    private val URL = Regex("""https?://\S+""")

    /** [plain] with what cannot be said taken out: emoji, bare links, table rules. */
    fun clean(plain: String): String = plain
        .replace(URL, " ")
        .replace(SYMBOLS, " ")
        .replace(Regex("""(?m)^[\s:|\-–—]+$"""), "")
        .replace(Regex("""\bKSh\.?\s*(\d)"""), "Kenya shillings $1")
        .replace(Regex("""[ \t]{2,}"""), " ")
        .trim()

    /** Sentences, long ones cut at a comma or a space. */
    fun pieces(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in clean(text).split(END)) {
            var s = raw.trim()
            while (s.length > MAX_PIECE) {
                val cut = s.lastIndexOfAny(charArrayOf(',', ';', ':'), MAX_PIECE).takeIf { it > 60 } ?: s.lastIndexOf(' ', MAX_PIECE).takeIf { it > 0 } ?: MAX_PIECE
                out += s.take(cut + 1).trim()
                s = s.drop(cut + 1).trim()
            }
            if (s.any { it.isLetterOrDigit() }) out += s
        }
        return out
    }

    /** The start of a long answer, whole sentences only, then [REST]; a short answer as it is. */
    fun short(text: String): String {
        val all = pieces(text)
        if (all.sumOf { it.length } <= SHORT_MAX) return all.joinToString(" ")
        val out = ArrayList<String>()
        var used = 0
        for (p in all) {
            if (out.isNotEmpty() && used + p.length > SHORT_MAX) break
            out += p
            used += p.length
        }
        return (out + REST).joinToString(" ")
    }

    /** Loudness, 0..1, of each [step] samples, eased so a light that follows it does not flicker. */
    fun envelope(samples: FloatArray, step: Int): FloatArray {
        val out = FloatArray((samples.size + step - 1) / step)
        var prev = 0f
        for (i in out.indices) {
            var sum = 0f
            val from = i * step
            val to = minOf(samples.size, from + step)
            for (k in from until to) sum += samples[k] * samples[k]
            val rms = kotlin.math.sqrt(sum / (to - from).coerceAtLeast(1))
            val now = (rms * 3.6f).coerceIn(0f, 1f)
            prev += (now - prev) * if (now > prev) 0.7f else 0.35f
            out[i] = prev
        }
        return out
    }
}
