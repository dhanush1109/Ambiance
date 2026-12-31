package com.ambiance.hycross.ui

import com.ambiance.hycross.afterglow.AfterglowDesigns
import com.ambiance.hycross.afterglow.AfterglowThemes
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Scene
import com.ambiance.hycross.ui.effects.inShade
import com.ambiance.hycross.ui.home.Balance
import com.ambiance.hycross.ui.home.Colours
import com.ambiance.hycross.ui.light.LightEngine
import com.ambiance.hycross.ui.music.Glow
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.voice.Words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** What the screens work out for themselves, without a screen. */
class LookTest {
    private val catalogue = Catalogue.parse(File("src/main/assets/ambiance.json").readText())

    @Test fun theWheelHasEveryColourWhereItIsLookedFor() {
        assertEquals("#ff0000", Colours.at(0f, -1f)) // red at the top
        assertEquals("#ffffff", Colours.at(0f, 0f))
        assertEquals("the rim goes on past the edge", Colours.at(1f, 0f), Colours.at(3f, 0f))
        for (hex in listOf("#ff8a3d", "#2e6bff", "#a341ff", "#1fc8ff", "#fff4e6", "#ff3fb4", "#63e6a4", "#ffffff", "#ff0000")) {
            val (x, y) = Colours.place(hex)
            val back = Colours.at(x, y)
            val (h1, s1) = Colours.hueAndRichness(hex)
            val (h2, s2) = Colours.hueAndRichness(back)
            assertTrue("$hex came back as $back", abs(s1 - s2) < 0.02f && (s1 < 0.05f || abs(h1 - h2) < 2f || abs(h1 - h2) > 358f))
        }
    }

    @Test fun coloursHaveNamesAnyoneUses() {
        for ((hex, name) in mapOf(
            "#ff0000" to "Red", "#ff8a3d" to "Amber", "#ff5a0a" to "Orange", "#ffd400" to "Yellow", "#00ff00" to "Green", "#1fc8ff" to "Sky blue", "#2e6bff" to "Blue",
            "#a341ff" to "Purple", "#ff3fb4" to "Pink", "#ffffff" to "White", "#fff4e6" to "Warm white", "#ffd9b0" to "Warm white", "#ff2436" to "Red",
            "#d8b34a" to "Gold", "#ffb3c6" to "Pale rose", "#ff8a00" to "Orange", "#b3d9ff" to "Pale blue", "#e8f4ff" to "White",
        )) assertEquals(hex, name, Colours.name(hex))
    }

    @Test fun everyWayAfterglowCanLookHasAName() {
        assertEquals("Aurora. In the car: Lyrics & speed.", Glow("aurora", "mix").words)
        for (d in AfterglowDesigns.IDS) for (t in AfterglowThemes.IDS) assertTrue(Glow(d, t).words.length > 15)
        // what can be said is what can be chosen
        assertEquals(AfterglowDesigns.IDS.toSet(), Words.DESIGNS.keys)
        assertEquals(AfterglowThemes.IDS.toSet(), Words.THEMES.keys + "music")
    }

    @Test fun oneSliderKeepsTheBalanceOfAMood() {
        val b = Balance(7, 4)
        assertEquals(7, b.shown)
        assertEquals(7 to 4, b.at(7))
        assertEquals(9 to 5, b.at(9))
        assertEquals("the feet never go dark before the front", 1 to 1, b.at(1))
        assertEquals(0 to 0, b.at(0))
        assertEquals("both off come on alike", 5 to 5, Balance(0, 0).at(5))
        assertEquals("a part that was off stays off", 4 to 0, Balance(6, 0).at(4))
        assertEquals(4 to 9, Balance(4, 9).at(9))
    }

    @Test fun everythingThereIsCanBeChosenOnce() {
        val all = catalogue.groups.flatMap { it.effects }
        assertEquals(199, all.size)
        assertEquals(199, all.map { it.effect.id }.toSet().size)
        assertEquals(14, catalogue.moods.size)
        for (g in catalogue.groups) assertEquals("two alike in ${g.key}", g.effects.size, g.effects.map { it.label }.toSet().size)
        for (m in all) assertTrue(m.label, m.colours.size in 2..8)
    }

    @Test fun aColourFilterLeavesOnlyThatColour() {
        val calm = catalogue.groups.first { it.key == "calm" }.effects
        val blue = catalogue.shades.first { it.key == "blue" }
        val found = inShade(calm, blue)
        assertTrue(found.isNotEmpty() && found.size < calm.size)
        assertTrue(found.all { "blue" in it.has || "cyan" in it.has })
        assertTrue("those only blue come first", found.first().has.size <= found.last().has.size)
        assertEquals(calm, inShade(calm, null))
    }

    @Test fun saysWhatTheLightIs() {
        fun say(s: Scene, music: Boolean = false) = catalogue.caption(CabinState(scene = s, music = music))
        val amber = Scene(true, Light("#ff8a3d", 7), Light("#c22f06", 4), moodId = "ember-drift")
        assertEquals("Ember Drift", say(amber))
        assertEquals("The lights are off", say(amber.copy(power = false)))
        assertEquals("The lights follow the music", say(amber, music = true))
        assertEquals("Blue", say(amber.copy(moodId = null, front = Light("#0000ff", 5), feet = Light("#0000ff", 5))))
        assertEquals("Blue, with red at the feet", say(amber.copy(moodId = null, front = Light("#0000ff", 5), feet = Light("#ff0000", 5))))
        assertEquals("Rainbow fade", say(amber.copy(effect = Effect("rgb", 1, "Rainbow Gradient"))))
        assertEquals("an effect not known here keeps its own name", "Something New", say(amber.copy(effect = Effect("rgb", 99, "Something New"))))
    }

    // ---------------------------------------------------------- the light on the screen

    private val red = floatArrayOf(1f, 0f, 0f)
    private val blue = floatArrayOf(0f, 0f, 1f)

    private fun LightEngine.rest(): Int {
        var frames = 0
        while (step(1 / 60f)) assertTrue("it never rests", ++frames < 2_000)
        return frames
    }

    @Test fun aNewLightSpreadsAndThenEverythingRests() {
        val e = LightEngine()
        e.levels(9, 9, now = true)
        e.show(red, red, false, 0f, 0f, 100f, 0f)
        assertEquals("there at once, and nothing to draw", 0, e.rest())
        e.show(blue, blue, false, 10f, 10f, 100f, 1f)
        assertEquals(2, e.waves.size)
        repeat(20) { e.step(1 / 60f) }
        assertTrue(e.waves.last().radius in 30f..99f)
        e.rest()
        assertEquals("what is covered is forgotten", 1, e.waves.size)
        assertEquals(1f, e.waves.single().front[2])
    }

    @Test fun quickTapsNeverPileUp() {
        val e = LightEngine()
        repeat(30) { e.show(if (it % 2 == 0) red else blue, blue, false, 0f, 0f, 100f, 1f); e.step(1 / 60f) }
        assertTrue(e.waves.size <= LightEngine.MOST)
        e.rest()
        assertEquals(1, e.waves.size)
    }

    @Test fun movingLightGoesOnUntilItIsStopped() {
        val e = LightEngine()
        e.pace = 0.5f
        e.show(red, red, true, 0f, 0f, 100f, 0f)
        repeat(600) { assertTrue(e.step(1 / 60f)) }
        assertEquals(5f, e.phase, 0.05f)
        e.show(red, red, false, 0f, 0f, 100f, 0.5f)
        e.pace = 0f
        e.rest()
        assertFalse(e.step(1 / 60f))
    }

    @Test fun brightnessGlidesAndTheMusicsColoursDoToo() {
        val e = LightEngine()
        e.levels(0, 0, now = true)
        e.show(red, red, false, 0f, 0f, 100f, 0f)
        e.levels(9, 4)
        e.step(1 / 60f)
        assertTrue(e.front in 0.05f..0.9f)
        e.glide(blue, red)
        e.rest()
        assertEquals(1f, e.front)
        assertEquals(1f, e.waves.single().front[2])
        assertEquals(0f, e.waves.single().front[0])
    }

    @Test fun coloursAreLightNotNumbers() {
        assertEquals(1f, LightEngine.linear(1f), 1e-6f)
        assertEquals(0.2140f, LightEngine.linear(0.5f), 1e-3f)
        assertEquals(0f, LightEngine.linear("#00ff00")[0])
    }
}
