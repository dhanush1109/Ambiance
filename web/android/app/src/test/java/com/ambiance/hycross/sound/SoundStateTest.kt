package com.ambiance.hycross.sound

import com.ambiance.hycross.afterglow.PlayerSounds
import com.ambiance.hycross.sound.brain.Decision
import com.ambiance.hycross.sound.brain.From
import com.ambiance.hycross.sound.brain.Style
import com.ambiance.hycross.sound.engine.Curve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a screen says about the car's sound: never more than is true. */
class SoundStateTest {
    private val song = Song("com.spotify.music", "Kesariya", "Arijit Singh", "", true)

    @Test
    fun changesNoSoundBeforeItIsSetUpNorOutsideTheCar() {
        fun at(on: Boolean = true, otherApp: Boolean? = false, access: Boolean = true, everywhere: Boolean = false, inCar: Boolean = false) =
            Reach.atWork(on, otherApp, access, everywhere, inCar)
        assertFalse(at(access = false, inCar = true))
        assertFalse(at(access = false, everywhere = true))
        assertFalse(at(on = false, inCar = true))
        assertFalse("earbuds stay as they are", at())
        assertFalse("AutoEQ has it", at(otherApp = true, inCar = true))
        assertFalse("nobody knows yet", at(otherApp = null, inCar = true))
        assertTrue(at(inCar = true) && at(everywhere = true))
    }

    @Test
    fun neverClaimsMoreThanIsTrue() {
        fun reach(
            sure: Boolean? = true, works: Boolean? = true, active: Boolean = true, s: Song? = song, otherApp: Boolean? = false,
            access: Boolean = true, sees: Boolean = true, on: Boolean = true,
        ) = Reach.of(on, otherApp, access, sees, active, s, sure?.let { PlayerSounds.Stream(7, it) }, works)
        assertEquals(Reach.WORKS, reach())
        assertEquals(Reach.UNSURE, reach(sure = false))
        assertEquals(Reach.TAKEN, reach(works = false))
        assertEquals(Reach.LOST, reach(works = null))
        assertEquals(Reach.LOST, reach(sure = null, works = null))
        // a player that only waits has nothing wrong with it: many open their stream as they begin to play
        assertEquals(Reach.QUIET, reach(sure = null, works = null, s = song.copy(playing = false)))
        assertEquals(Reach.WORKS, reach(s = song.copy(playing = false)))
        assertEquals(Reach.AWAY, reach(active = false))
        assertEquals(Reach.QUIET, reach(s = null))
        assertEquals(Reach.STARTING, reach(sees = false))
        assertEquals(Reach.STARTING, reach(otherApp = null))
        assertEquals(Reach.NO_ACCESS, reach(access = false))
        assertEquals(Reach.OTHER_APP, reach(otherApp = true))
        assertEquals("the other app needs none of ours", Reach.OTHER_APP, reach(otherApp = true, access = false))
        assertEquals(Reach.OFF, reach(on = false, otherApp = true))
    }

    @Test
    fun knowsTheCarFromEarbuds() {
        val buds = BluetoothOutput("Buds", saysCar = false)
        val moco = BluetoothOutput("MOCO", saysCar = true)
        assertFalse(inCar(false, listOf(buds), null))
        assertTrue(inCar(true, listOf(buds), null))
        assertTrue(inCar(false, listOf(buds, moco), null))
        assertFalse("the owner says it is another one", inCar(false, listOf(moco), "Hycross"))
        assertFalse("or none", inCar(false, listOf(moco), ""))
        assertEquals(listOf("MOCO", "Buds", null, null), listOf(null, "Buds", "", null).zip(listOf(listOf(buds, moco), listOf(moco), listOf(moco), listOf(buds))) { marked, all -> carOf(all, marked) })
        assertTrue(inCar(false, listOf(BluetoothOutput("Hycross", saysCar = false)), "Hycross"))
        assertTrue("Android Auto is always the car", inCar(true, emptyList(), "Hycross"))
        assertFalse(inCar(false, emptyList(), null))
    }

    @Test
    fun aSongIsTheSameWhetherItPlaysOrNot() {
        assertTrue(song.sameAs(song.copy(playing = false, album = "Brahmastra")))
        assertFalse(song.sameAs(null) || song.sameAs(song.copy(title = "Deva Deva")) || song.sameAs(song.copy(pkg = "com.other")))
    }

    @Test
    fun hasPlainWordsForEverything() {
        for (r in Reach.entries) {
            val all = listOfNotNull(SoundWords.status(r, "Spotify"), SoundWords.help(r, "Spotify", true, false), SoundWords.help(r, "Spotify", true, true))
            for (words in all) {
                assertTrue("$r: $words", words.isNotBlank() && words.first().isUpperCase() && !words.endsWith(" "))
                assertFalse("$r: $words", Regex("stream|session|effect|listener|\\bEQ\\b|null").containsMatchIn(words))
            }
            assertTrue("one short line: ${all[0]}", all[0].length <= 42)
        }
        assertNull("a song that waits proves nothing", SoundWords.help(Reach.UNSURE, "Spotify", playing = false, canSearch = false))
        assertTrue("computer" in SoundWords.help(Reach.LOST, "YouTube", true, canSearch = false)!!)
        assertFalse("computer" in SoundWords.help(Reach.LOST, "YouTube", true, canSearch = true)!!)
    }

    @Test
    fun saysWhyASongSoundsAsItDoes() {
        assertEquals("Rock: clear guitars. Looked up", SoundWords.why(false, Decision(Style.ROCK, From.GENRE)))
        assertEquals("Film song: clear voice. From the artist", SoundWords.why(false, Decision(Style.FILM, From.ARTIST)))
        assertEquals("Balanced", SoundWords.why(false, Decision(Style.NEUTRAL, From.NOTHING)))
        assertEquals("not decided yet", "", SoundWords.why(false, null))
        val mine = Decision(Style.ROCK, From.OWN, Curve.FLAT)
        assertEquals("Your own sound for this song", SoundWords.why(false, mine))
        assertEquals("Your own bars, for every song", SoundWords.why(true, mine))
        assertEquals(listOf("Rock", "Your own", "Your own", ""), listOf(
            SoundWords.sound(false, Decision(Style.ROCK, From.TITLE)), SoundWords.sound(false, mine), SoundWords.sound(true, null), SoundWords.sound(false, null),
        ))
    }

    @Test
    fun showsHowItWasLeftBeforeAnythingRuns() {
        val off = SoundState.resting(SoundSettings(guard = 4))
        assertTrue(off.ready && !off.on && !off.works && !off.otherApp && !off.needsAccess)
        assertEquals(Triple(Reach.OFF, "Switched off", 4), Triple(off.reach, off.status, off.guard))
        assertEquals(Curve.FLAT, off.bars)
        val bars = Curve.FLAT.with(3, 2f)
        val on = SoundState.resting(SoundSettings(on = true, own = true, ownBars = bars, everywhere = true, car = "MOCO"))
        assertEquals(Reach.STARTING to "Starting", on.reach to on.status)
        assertEquals(listOf(true, bars, true, "MOCO"), listOf(on.own, on.bars, on.everywhere, on.car))
        assertFalse(SoundState().ready)
    }

    @Test
    fun thePageSeesOneSwitchForWhoeverHasTheSound() {
        val nobody = AutoEq.Now()
        val other = AutoEq.Now(here = true, on = true, works = true, status = "Working on Spotify", sound = "Rock")
        val works = SoundState(ready = true, on = true, reach = Reach.WORKS, status = "Working on Spotify", sound = "Film song")

        assertEquals(AutoEq.Now(here = true, on = true, works = true, status = "Working on Spotify", sound = "Film song"), SoundCard.of(works, nobody))
        assertEquals("one that is off counts for nothing", SoundCard.of(works, nobody), SoundCard.of(works, other.copy(on = false, works = false)))
        val away = works.copy(reach = Reach.AWAY, status = "Waiting for the car")
        assertEquals("no sound's name while none is heard", AutoEq.Now(true, true, false, "Waiting for the car", ""), SoundCard.of(away, nobody))
        assertEquals(AutoEq.Now(true, false, false, "Switched off", ""), SoundCard.of(SoundState.resting(SoundSettings()), nobody))
        assertFalse("not before it has been read", SoundCard.of(SoundState(), nobody).here)

        for (own in listOf(SoundState.resting(SoundSettings()), works.copy(reach = Reach.OTHER_APP))) {
            assertEquals("AutoEQ has it, and the switch is on", other.copy(status = "AutoEQ app: Working on Spotify"), SoundCard.of(own, other))
        }
        assertEquals("AutoEQ does not answer", SoundCard.of(works, other.copy(works = false, status = "AutoEQ does not answer", sound = "")).status)
    }
}
