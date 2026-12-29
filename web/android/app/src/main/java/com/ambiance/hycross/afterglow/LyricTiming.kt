package com.ambiance.hycross.afterglow

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Reading time out of a song's lyrics. LRCLIB says when each line starts and nothing else, so how
 * fast the song is sung, which word is being sung and where nobody sings are all worked out here.
 * No Android types: it runs on a plain JVM.
 */
internal object LyricTiming {
    /** Lyrics lead the sound by this much, so a word lands as it is heard. */
    const val OFFSET_MS = 200L
    private const val LAST_LINE_MS = 4000L
    private const val GAP_MIN_MS = 3500L // shorter gaps are left alone
    private const val HELD_MS = 2000L    // a last note held after the words
    private val WS = Regex("\\s+")
    private val QUIET_LINE = Regex("^[\\s♪♫♬♩·.…~*-]*$") // a line with nothing to sing

    fun words(text: String): List<String> = text.split(WS).filter { it.isNotEmpty() }

    private fun endOf(lines: List<LrclibClient.Line>, i: Int): Long =
        if (i + 1 < lines.size) lines[i + 1].tMs else lines[i].tMs + LAST_LINE_MS

    /** Which of [n] words in line [li] is sung at [pos], and how far into it: 2.4 is 40 % into the third. */
    fun wordAt(lines: List<LrclibClient.Line>, li: Int, n: Int, pos: Long): Float {
        val start = lines[li].tMs
        val step = max(400L, endOf(lines, li) - start).toFloat() / max(1, n)
        return ((pos - start) / step).coerceIn(0f, n.toFloat())
    }

    /**
     * The song's pace, 0–1: words a second over its sung lines (a long gap counts as 6 s at most).
     * About 1 word a second (a slow ballad) is 0, about 3.6 is 1.
     */
    fun songPace(lines: List<LrclibClient.Line>): Float {
        var words = 0
        var secs = 0f
        for (i in lines.indices) {
            val n = words(lines[i].text).size
            if (n == 0) continue
            words += n
            secs += ((endOf(lines, i) - lines[i].tMs) / 1000f).coerceIn(0.4f, 6f)
        }
        if (words == 0 || secs < 5f) return 0.5f
        return ((words / secs - 1f) / 2.6f).coerceIn(0f, 1f)
    }

    /**
     * How long a word takes in this song, ms: the median over lines sung one after another (a line
     * followed by a break doesn't count), 250–900.
     */
    fun wordMs(lines: List<LrclibClient.Line>): Long {
        val per = ArrayList<Float>()
        for (i in 0 until lines.size - 1) {
            val n = words(lines[i].text).size
            if (n == 0) continue
            val span = lines[i + 1].tMs - lines[i].tMs
            if (span in 1 until 8000) per.add(span / n.toFloat())
        }
        if (per.isEmpty()) return 600L
        per.sort()
        return per[per.size / 2].coerceIn(250f, 900f).roundToLong()
    }

    /**
     * Nobody sings at [pos] for a while: before the first line, a break between lines, a solo, a
     * blank or ♪ line, or after a line has had time to be sung (its words at the song's pace and a
     * held last note), with at least [GAP_MIN_MS] to the next line. Once quiet ([already]) it stays
     * so until the next line.
     */
    fun quiet(lines: List<LrclibClient.Line>, li: Int, pos: Long, durMs: Long, wordMs: Long, already: Boolean): Boolean {
        if (lines.isEmpty()) return false
        val until = (if (li + 1 < lines.size) lines[li + 1].tMs else durMs) - pos
        if (until <= 0 || (!already && until < GAP_MIN_MS)) return false
        if (li < 0) return true
        val n = words(lines[li].text).size
        if (n == 0 || QUIET_LINE.matches(lines[li].text)) return true
        return pos - lines[li].tMs > n * wordMs + HELD_MS
    }

    /** How busy a line is, 0–1: its words a second, over 4. */
    fun energy(lines: List<LrclibClient.Line>, li: Int, words: Int): Float {
        if (li !in lines.indices) return 0.3f
        val span = max(0.6f, (endOf(lines, li) - lines[li].tMs) / 1000f)
        return min(1f, words / span / 4f)
    }
}
