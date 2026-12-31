package com.ambiance.hycross.afterglow

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which player Music Sync follows, and where its song is. */
class NowPlayingModelTest {
    private fun s(pkg: String, playing: Boolean = false, paused: Boolean = false, title: Boolean = true) =
        SessionFacts(pkg, playing, paused, title)

    private val track = Track("spotify", "Song", "Singer", "Album", true, 10_000, 200_000, 1.0, 1)

    @Test
    fun followsWhatPlaysThenWhatIsPaused() {
        assertEquals(1, NowPlayingModel.pick("me", listOf(s("a", paused = true), s("b", playing = true))))
        assertEquals(0, NowPlayingModel.pick("me", listOf(s("a", paused = true), s("b"))))
        assertEquals(-1, NowPlayingModel.pick("me", listOf(s("me", playing = true), s("a", playing = true, title = false))))
    }

    @Test
    fun aWishFromTheSteeringWheelIsNoSong() {
        val wish = s("com.ambiance.voicekey", playing = true)
        assertEquals("the song that is on goes on", 1, NowPlayingModel.pick("me", listOf(wish, s("spotify", playing = true))))
        assertEquals(1, NowPlayingModel.pick("me", listOf(wish, s("spotify", paused = true))))
        assertEquals(-1, NowPlayingModel.pick("me", listOf(wish)))
    }

    @Test
    fun countsThePositionOn() {
        assertEquals(12_000L, NowPlayingModel.advance(track, 1_000, 3_000)!!.posMs)
        assertEquals("never past the end", 200_000L, NowPlayingModel.advance(track, 0, 900_000)!!.posMs)
        assertEquals("paused stands still", 10_000L, NowPlayingModel.advance(track.copy(playing = false), 0, 9_000)!!.posMs)
        assertEquals("a player that does not know", 0L, NowPlayingModel.position(-1, 0, 5_000, 1f, true, 0))
    }

    @Test
    fun hearsNewsButNotRepeats() {
        assertFalse(NowPlayingModel.isNews(track, 0, track.copy(posMs = 11_000), 1_000))
        assertTrue("a seek", NowPlayingModel.isNews(track, 0, track.copy(posMs = 60_000), 1_000))
        assertTrue("a pause", NowPlayingModel.isNews(track, 0, track.copy(posMs = 11_000, playing = false), 1_000))
        assertTrue("its cover", NowPlayingModel.isNews(track, 0, track.copy(posMs = 11_000, artId = 2), 1_000))
        assertTrue(NowPlayingModel.isNews(track, 0, null, 0))
    }
}
