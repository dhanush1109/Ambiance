package com.ambiance.hycross.drive

/**
 * A minute of a drive in one line: how long Ambiance was on the car's screen and how long another app was, and how often the
 * phone told a speed in each. Whether it does while Maps is in front is not to be read anywhere. Pure.
 */
class Tally {
    private class Side { var ms = 0L; var speeds = 0 }

    private val ours = Side()
    private val other = Side()
    private var front = false
    private var since = 0L

    private fun side() = if (front) ours else other

    private fun count(now: Long) {
        side().ms += (now - since).coerceAtLeast(0)
        since = now
    }

    fun begin(now: Long) {
        take(now)
    }

    /** Ambiance is on the car's screen, or something else is. */
    fun screen(on: Boolean, now: Long) {
        count(now)
        front = on
    }

    fun speed() { side().speeds++ }

    /** What there was since the last time, in words; and begin afresh. */
    fun take(now: Long): String {
        count(now)
        val line = listOf(ours to "Ambiance in front", other to "another app in front").filter { (s, _) -> s.ms >= 1_000 || s.speeds > 0 }
            .joinToString("; ") { (s, what) -> "$what ${(s.ms + 500) / 1000} s, ${s.speeds} speeds" }
        for (s in listOf(ours, other)) {
            s.ms = 0
            s.speeds = 0
        }
        return line
    }
}

/** The report is a file of drives, each under a line that begins with [HEAD]; only the last few are kept. Pure. */
object Drives {
    const val HEAD = "== "

    /** [text] with its last [drives] only, and no longer than [most] characters: then the oldest lines go. */
    fun trim(text: String, drives: Int, most: Int): String {
        val heads = Regex("(?m)^" + Regex.escape(HEAD)).findAll(text).map { it.range.first }.toList()
        val some = if (heads.size > drives) text.substring(heads[heads.size - drives]) else text
        if (some.length <= most) return some
        val cut = some.substring(some.length - most)
        return cut.substring(cut.indexOf('\n') + 1)
    }
}
