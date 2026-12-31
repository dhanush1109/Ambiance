package com.ambiance.hycross.sound.brain

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DeciderTest {
    private val saved = HashMap<String, Decision>()
    private val told = ArrayList<Pair<Long, Decision>>()
    private var asked = 0
    private val song = SongName("Some Song", "Someone")
    private val edm = Decision(Style.EDM, From.GENRE)

    private fun TestScope.decider(genre: suspend () -> GenreLookup.Answer? = { null }) =
        Decider(this, { saved[it] }, { s, d -> saved[s.key] = d }, { asked++; genre() })

    private fun TestScope.tell(d: Decision) { told += currentTime to d }

    @Test
    fun `a song heard before has its sound at once, and nobody is asked`() = runTest {
        saved[song.key] = Decision(Style.ROCK, From.GENRE)
        decider { GenreLookup.Answer(Style.EDM, true) }.decide(song) { tell(it) }
        assertEquals(listOf(0L to Decision(Style.ROCK, From.GENRE)), told)
        assertEquals(0, asked)
    }

    @Test
    fun `clear words in the title are enough`() = runTest {
        val s = SongName("Tum Hi Ho (Unplugged)", "Arijit Singh")
        decider { GenreLookup.Answer(Style.EDM, true) }.decide(s) { tell(it) }
        assertEquals(Style.ACOUSTIC, told.single().second.style)
        assertEquals(0, asked)
        assertEquals(From.TITLE, saved[s.key]?.from)
    }

    @Test
    fun `the first guess is there at once, a better one follows`() = runTest {
        decider { delay(1_200); GenreLookup.Answer(Style.EDM, true) }.decide(song) { tell(it) }
        assertEquals(listOf(0L to Decision(Style.NEUTRAL, From.NOTHING), 1_200L to edm), told)
        assertEquals(edm, saved[song.key])
    }

    @Test
    fun `an answer that takes too long is not waited for, but kept for the next time`() = runTest {
        decider { delay(15_000); GenreLookup.Answer(Style.EDM, true) }.decide(song) { tell(it) }
        assertEquals(Decider.PATIENCE_MS, currentTime)
        advanceUntilIdle()
        assertEquals(listOf(0L), told.map { it.first }) // the sound does not change in the middle of the song
        assertEquals(edm, saved[song.key])
    }

    @Test
    fun `without internet the guess stays and is not saved, so it is asked again`() = runTest {
        val s = SongName("New Song", "Arijit Singh")
        val d = decider { throw IOException() }
        d.decide(s) { tell(it) }
        d.decide(s) { tell(it) }
        assertTrue(told.all { it.second == Decision(Style.FILM, From.ARTIST) } && told.size == 2)
        assertEquals(2, asked)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `who sings says more than where a song is from`() = runTest {
        decider { GenreLookup.Answer(Style.DANCE, sound = false) }.decide(SongName("295", "Sidhu Moose Wala")) { tell(it) }
        assertEquals(listOf(Decision(Style.HIPHOP, From.ARTIST)), told.map { it.second })
        told.clear()
        decider { GenreLookup.Answer(Style.POP, sound = true) }.decide(SongName("Lover", "Diljit Dosanjh")) { tell(it) }
        assertEquals(Style.POP, told.last().second.style)
    }

    @Test
    fun `a song skipped while it is asked about is asked only once`() = runTest {
        val d = decider { delay(3_000); GenreLookup.Answer(Style.EDM, true) }
        val first = launch { d.decide(song) { tell(it) } }
        advanceTimeBy(1_000)
        first.cancel()
        d.decide(song) { tell(it) } // back to it
        advanceUntilIdle()
        assertEquals(1, asked)
        assertEquals(edm, told.last().second)
        assertEquals(edm, saved[song.key])
    }
}
