package com.ambiance.hycross.afterglow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Music Sync works out of a song's lyrics: the word being sung, and where nobody sings. */
class LyricTimingTest {
    private val song = LrclibClient.parseLrc(
        """
        [00:10.00]one two three four
        [00:12.00]five six seven eight
        [00:14.00]
        [00:30.00]nine ten
        """.trimIndent()
    )

    @Test
    fun readsTheLinesAndTheirTimes() {
        assertEquals(listOf(10_000L, 12_000L, 14_000L, 30_000L), song.map { it.tMs })
        assertEquals("five six seven eight", song[1].text)
        assertEquals(-1, LrclibClient.lineAt(song, 9_999))
        assertEquals(0, LrclibClient.lineAt(song, 10_000))
        assertEquals(3, LrclibClient.lineAt(song, 99_000))
    }

    @Test
    fun spreadsALinesWordsOverItsTime() {
        assertEquals(0f, LyricTiming.wordAt(song, 0, 4, 10_000), 0.001f)
        assertEquals(2.5f, LyricTiming.wordAt(song, 0, 4, 11_250), 0.001f)
        // held on the last word, never past it
        assertEquals(2f, LyricTiming.wordAt(song, 3, 2, 60_000), 0.001f)
    }

    @Test
    fun knowsWhereNobodySings() {
        val ms = LyricTiming.wordMs(song)
        assertEquals(500L, ms)
        fun quiet(pos: Long, already: Boolean = false) =
            LyricTiming.quiet(song, LrclibClient.lineAt(song, pos), pos, 40_000, ms, already)
        assertTrue("the intro", quiet(1_000))
        assertFalse("just before the first line", quiet(8_000))
        assertTrue("but it does not flicker off there", quiet(8_000, already = true))
        assertFalse("mid-line", quiet(10_500))
        assertTrue("the blank line's break", quiet(15_000))
        assertFalse("no lyrics at all is not a gap", LyricTiming.quiet(emptyList(), -1, 5_000, 40_000, ms, false))
    }

    @Test
    fun tellsASlowSongFromAFastOne() {
        fun lines(words: Int, everyMs: Long) = List(10) { LrclibClient.Line(it * everyMs, List(words) { "la" }.joinToString(" ")) }
        assertEquals(0f, LyricTiming.songPace(lines(4, 5_000)), 0.001f)
        assertEquals(1f, LyricTiming.songPace(lines(8, 2_000)), 0.05f)
        assertEquals("nothing to go by", 0.5f, LyricTiming.songPace(emptyList()), 0f)
    }
}
