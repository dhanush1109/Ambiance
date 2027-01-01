package com.ambiance.hycross.cabin

import com.ambiance.hycross.afterglow.AfterglowDesigns
import com.ambiance.hycross.voice.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A mood of the whole cabin: what it takes over, and that all of it comes back. */
class MoodCoreTest {
    private val amber = Scene(true, Light("#ff8a3d", 7), Light("#c22f06", 4))

    /** The car as far as a mood goes. Like the real one, it tells of a change a moment later ([tell]). */
    private inner class Fake : MoodCore.Parts {
        var state = CabinState(ready = true, scene = amber, lit = amber.levels)
        val looks = arrayListOf(amber)
        /** As it is kept: what the cabin has may be dimmer. */
        override var chosen: Scene? = amber
        override var lastThere = 0L
        override var inCar = false
        override val cabin get() = state
        override fun light(scene: Scene) {
            looks += scene
            chosen = scene
            state = state.copy(scene = scene, lit = scene.levels, music = false) // a hand on the lights ends the music
        }
            override fun goBack() {
            if (looks.size < 2) return
            looks.removeAt(looks.size - 1)
            state = state.copy(scene = looks.last(), music = false)
        }
        /** Android ended Ambiance: what is only in memory is gone. */
        fun restart() {
            looks.clear()
            looks += state.scene
            sound = null
        }
        override var seesMusic = true
        override fun music(on: Boolean) { state = state.copy(music = on) }
        override var design = "words"
        var sound: CabinMood? = null
        override fun sound(mood: CabinMood?) { sound = mood }
        override var saved: String? = null
        var time = 1_000L
        override fun clock() = time
        override fun changed() {}
    }

    private val car = Fake()
    private var core = MoodCore(car)
    private fun tell() = core.cabinIs(car.state)
    private fun choose(m: CabinMood) { core.choose(m); tell() }

    @Test fun oneTapSetsAllOfIt() {
        choose(CabinMood.RELAX)
        assertEquals("#4f7dff" to "#5b2f8a", car.state.scene.run { front.hex to feet.hex })
        assertEquals(AfterglowDesigns.GALAXY, car.design)
        assertEquals(CabinMood.RELAX, car.sound)
        assertEquals(CabinMood.RELAX, core.now)
        assertFalse(car.state.music)
    }

    @Test fun anotherLightEndsItAndTheRestComesBackButNotTheLight() {
        choose(CabinMood.RELAX)
        car.light(Scene(true, Light("#ff0000", 5), Light("#ff0000", 5)))
        tell()
        assertNull(core.now)
        assertEquals("words", car.design)
        assertNull(car.sound)
        assertEquals("#ff0000", car.state.scene.front.hex)
        assertNull(car.saved)
    }

    @Test fun brighterDimmerOrOffItIsStillThatMood() {
        choose(CabinMood.RELAX)
        car.state = car.state.copy(scene = car.state.scene.at(Levels(9, 9)))
        tell()
        car.state = car.state.copy(scene = car.state.scene.copy(power = false))
        tell()
        assertEquals(CabinMood.RELAX, core.now)
        car.state = car.state.copy(scene = car.state.scene.copy(power = true, effect = Effect("rgb", 1, "Rainbow")))
        tell()
        assertNull("but an effect is something else", core.now)
    }

    @Test fun undoneTheLightIsBackAsWell() {
        choose(CabinMood.ENERGISE)
        core.undo()
        tell()
        assertEquals(amber, car.state.scene)
        assertEquals("words" to null, car.design to car.sound)
        core.undo()
        assertEquals("nothing to undo", amber, car.state.scene)
    }

    @Test fun fromOneMoodToTheNextWhatWasThereBeforeTheFirstComesBack() {
        choose(CabinMood.RELAX)
        choose(CabinMood.DRIVE)
        assertEquals(AfterglowDesigns.AURORA to CabinMood.DRIVE, car.design to car.sound)
        core.undo()
        assertEquals("words", car.design)
        assertEquals(amber, car.state.scene)
    }

    @Test fun aDesignChosenMeanwhileStays() {
        choose(CabinMood.RELAX)
        car.design = "waves"
        core.undo()
        assertEquals("waves", car.design)
    }

    @Test fun thePartyDancesAndStopsWithIt() {
        choose(CabinMood.PARTY)
        assertTrue(car.state.music)
        tell()
        assertEquals(CabinMood.PARTY, core.now)
        core.undo()
        assertFalse("the music had not led before", car.state.music)
        assertEquals(amber, car.state.scene)
    }

    @Test fun whereAmbianceMayNotSeeTheSongThePartyIsALight() {
        car.seesMusic = false
        choose(CabinMood.PARTY)
        assertFalse(car.state.music)
        assertEquals("#ff1fb0", car.state.scene.front.hex)
        assertEquals(CabinMood.PARTY, core.now)
    }

    @Test fun theMusicThatLedBeforeLeadsAgain() {
        car.state = car.state.copy(music = true)
        choose(CabinMood.RELAX)
        assertFalse(car.state.music)
        core.undo()
        assertTrue(car.state.music)
        choose(CabinMood.PARTY)
        car.light(amber)
        tell()
        assertFalse("but a light chosen by hand is the owner's word", car.state.music)
    }

    @Test fun itLastsForADriveWithAStopOnTheWay() {
        choose(CabinMood.PARTY)
        core.riding(true)
        core.riding(false)
        car.time += 5 * 60_000
        core.look()
        core.riding(true)
        assertEquals(CabinMood.PARTY, core.now)
        core.riding(false)
        car.time += MoodCore.SAME_MS
        core.look()
        assertNull(core.now)
        assertEquals("words" to null, car.design to car.sound)
        assertFalse(car.state.music)
        assertEquals("its light was a choice, and is kept", "#ff1fb0", car.state.scene.front.hex)
    }

    @Test fun chosenAtHomeItWaitsForTheDrive() {
        choose(CabinMood.RELAX)
        car.time += 24 * 3_600_000
        core.look()
        core.riding(true)
        assertEquals(CabinMood.RELAX, core.now)
    }

    @Test fun androidEndsAmbianceOnTheWayAndItGoesOn() {
        choose(CabinMood.PARTY)
        core.riding(true)
        car.time += 3_600_000
        car.lastThere = car.time - 60_000
        car.restart()
        core = MoodCore(car)
        core.begin()
        core.riding(true)
        tell()
        assertEquals(CabinMood.PARTY to CabinMood.PARTY, core.now to car.sound)
        core.undo()
        assertEquals("the light from before it, too", "words" to amber, car.design to car.state.scene)
        assertFalse(car.state.music)
    }

    @Test fun androidEndsAmbianceInTheCarAndItBeginsAgainAtTheNextDrive() {
        for (chosenOnTheWay in listOf(false, true)) {
            car.light(amber)
            car.design = "words"
            car.inCar = chosenOnTheWay
            choose(CabinMood.PARTY)
            if (!chosenOnTheWay) core.riding(true)
            car.lastThere = car.time + 30 * 60_000
            car.time += 10 * 3_600_000
            car.restart()
            core = MoodCore(car)
            core.begin()
            assertNull("no party the morning after", core.now)
            assertEquals("words", car.design)
            assertFalse(car.state.music)
        }
    }

    @Test fun androidEndsAmbianceAfterTheDriveAndAllIsPutBackAtTheNextBeginning() {
        choose(CabinMood.DRIVE)
        core.riding(true)
        core.riding(false)
        car.time += 10 * 3_600_000
        core = MoodCore(car)
        core.begin()
        assertNull(core.now)
        assertEquals("words", car.design)
        assertNull(car.saved)
    }

    /** After dark the cabin has less than was chosen, and by the hour it may have something else altogether. */
    @Test fun undoneItIsTheLookThatWasChosenAndNotWhatTheCabinHappenedToHave() {
        car.state = car.state.copy(scene = Scene(true, Light("#c2571f", 3), Light("#5b2f8a", 2)), lit = Levels(3, 2))
        choose(CabinMood.RELAX)
        core.undo()
        assertEquals(amber, car.chosen)
    }

    @Test fun whatWasSavedByAnotherVersionIsNoTrouble() {
        for (s in listOf("", "{", "{}", """{"id":"gone"}""", "[]")) {
            car.saved = s
            core = MoodCore(car)
            core.begin()
            assertNull(core.now)
        }
    }

    /** "Party mode off" looks for the colours of the word (voice/Understanding, Leave). */
    @Test fun theColoursAreTheWordsOwn() {
        for ((mood, idea) in mapOf(CabinMood.RELAX to "relax", CabinMood.ENERGISE to "energy", CabinMood.DRIVE to "focus", CabinMood.PARTY to "party")) {
            val i = Words.IDEAS.getValue(idea)
            assertEquals(Light(i.front, i.frontLevel) to Light(i.feet, i.feetLevel), mood.front to mood.feet)
        }
    }
}
