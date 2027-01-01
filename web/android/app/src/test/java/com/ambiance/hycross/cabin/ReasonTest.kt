package com.ambiance.hycross.cabin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When Home says why the light is not just what was chosen. */
class ReasonTest {
    private val amber = Scene(true, Light("#ff8a3d", 7), Light("#c22f06", 4))
    private fun cabin(scene: Scene = amber, lit: Levels = scene.levels, link: Link = Link.ON, music: Boolean = false, auto: Auto = Auto.NONE, nightDim: Boolean = true) =
        CabinState(ready = true, scene = scene, lit = lit, link = link, music = music, auto = auto, settings = Settings(nightDim = nightDim))

    private fun why(s: CabinState, hour: Boolean = false, usual: Boolean = false, dark: Boolean = true) = Reason.of(s, hour, usual, dark)

    @Test fun justWhatWasChosenNeedsNoReason() {
        assertNull(why(cabin()))
        assertNull(why(cabin(), dark = false))
    }

    @Test fun lowerThanChosenAfterDark() {
        assertEquals(Reason.DARK, why(cabin(lit = Levels(5, 3))))
        assertEquals("one part is enough", Reason.DARK, why(cabin(lit = Levels(7, 3))))
        assertNull("by day it is something else", why(cabin(lit = Levels(5, 3)), dark = false))
        assertNull("nor if nothing is to be softer after dark", why(cabin(lit = Levels(5, 3), nightDim = false)))
    }

    @Test fun theMoreTellingOfTwo() {
        assertEquals(Reason.HOUR, why(cabin(lit = Levels(5, 3)), hour = true))
        assertEquals(Reason.USUAL, why(cabin(lit = Levels(5, 3)), usual = true))
        assertEquals(Reason.HOUR, why(cabin(), hour = true, usual = true))
        assertEquals("on Diwali it is Diwali", Reason.DAY, Reason.of(cabin(lit = Levels(5, 3)), true, true, true, day = true))
    }

    @Test fun notWhileThereIsMoreToSayOrTheLightSaysItItself() {
        val low = Levels(5, 3)
        for (s in listOf(
            cabin(lit = low, link = Link.AWAY), cabin(lit = low, link = Link.IDLE), cabin(lit = low, music = true),
            cabin(amber.copy(power = false), low), cabin(lit = low, auto = Auto.WELCOME), cabin(lit = low, auto = Auto.DRIFT),
        )) {
            assertNull("$s", why(s, hour = true, usual = true))
        }
    }
}
