package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.cabin.Scene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** From what was understood to what the lights are told. */
class ActTest {
    private val hands = FakeHands()
    private val offered = ArrayList<List<String>>()
    private val act = Act(hands) { offered += it; it.first() }

    /** What the lights are told, and what is said of it. */
    private fun say(text: String): String {
        hands.begin()
        val r = Understanding.understand(text, WishContext(now = hands.now()))
        return "${act.act(r.did, r.say)}: ${hands.told.joinToString(", ")}"
    }

    @Test
    fun aMoodOfTheWholeCabinAndOutOfItAgain() {
        val hands = FakeHands()
        val act = Act(hands)
        assertEquals("Party", act.act(listOf(Action.Cabin("party")), "Party"))
        assertEquals(listOf("cabin party"), hands.told)
        hands.begin()
        hands.cabinIs = "#ff1fb0" to "#2b3cff"
        act.act(listOf(Action.Leave("#ff1fb0", "#2b3cff")), "Back to the look before")
        assertEquals("all of it ends at once, not only the light", listOf("cabin over"), hands.told)
    }

    @Test
    fun paintsOnePartAfterTheOther() {
        assertEquals("Red, front · Green, feet: FRONT #ff1a2e, FEET #12e060", say("front red and handles green"))
        assertEquals("Red: ALL #ff1a2e, ALL 9", say("bright red"))
        assertEquals("Romantic: FRONT #ff3f7f, FRONT 4, FEET #7a1250, FEET 2", say("something romantic"))
    }

    @Test
    fun goesBrighterAndDimmerFromWhatEachPartHas() {
        assertEquals("Dimmer: FRONT 5, FEET 4", say("a little dimmer"))
        assertEquals("Brighter, feet: FEET 6", say("brighter at the back"))
        assertEquals("Brightness 3: FRONT 3, FEET 3", say("brightness 3"))
        assertEquals("dimmer is never off", "Dimmer: FRONT 1, FEET 1", say("much dimmer"))
        assertEquals("Off, feet: FEET 0", say("turn off the back lights"))
        assertEquals("and they come back", "Lights on, feet: on, FEET 5", say("turn on the back lights"))
        hands.scene = hands.scene.copy(front = Light("#112233", 8))
        assertEquals("nor more than there is", "Brighter, front: FRONT 9", say("front brighter"))
    }

    @Test
    fun turnsTheLightsOnForABrightnessAskedForInTheDark() {
        fun dark() { hands.scene = hands.scene.copy(power = false) }
        dark()
        assertEquals("Full brightness: FRONT 9, FEET 9, on", say("full brightness"))
        dark()
        assertEquals("Brighter, feet: FEET 9, on", say("brighter at the back"))
        dark()
        assertEquals("less light is no wish for light", "Dimmer: FRONT 7, FEET 7", say("dimmer"))
        assertEquals("Off, front: FRONT 0", say("turn off the front"))
        hands.musicLeads = true
        assertEquals("the music has the lights", "Brighter: ", say("brighter"))
    }

    @Test
    fun dimsTheMusicsLightRatherThanEndingIt() {
        hands.musicLeads = true
        assertEquals("Dimmer: ", say("too bright"))
        assertEquals(6, hands.musicLevel)
        say("minimum brightness")
        assertEquals("the music is never without light", 2, hands.musicLevel)
        say("full brightness")
        say("brighter")
        assertEquals(9, hands.musicLevel)
        assertTrue(hands.musicLeads)
        assertEquals("a colour is for the lights as ever", "Blue: ALL #1c55ff", say("blue"))
    }

    @Test
    fun standsStillWhateverMoves() {
        assertEquals("nothing moves here, but perhaps on the car's screen", "Still again: no drift, still", say("stop"))
        hands.scene = hands.scene.copy(effect = Effect("rgb", 1, "Rainbow"))
        assertEquals("Still again: no drift, still", say("stop"))
        hands.musicLeads = true
        assertEquals("Still again: no drift, no music", say("stop"))
    }

    @Test
    fun keepsTheSpeedWithinWhatThereIs() {
        assertEquals("Faster: speed 4", say("faster"))
        assertEquals("Faster: speed 6", say("much faster"))
        assertEquals("Faster: speed 6", say("faster"))
        hands.scene = hands.scene.copy(speed = 1)
        assertEquals("Slower: speed 1", say("slower"))
    }

    @Test
    fun goesBackOrSaysThatItCannot() {
        val before = hands.scene
        say("blue")
        assertEquals("Back to the look before: back", say("go back"))
        assertEquals(before, hands.scene)
        assertEquals("There is no earlier look to go back to", assertThrows(CannotDo::class.java) { say("go back") }.message)
    }

    @Test
    fun leavesALookForGoodHoweverMuchWasChangedInItSince() {
        for ((look, since) in listOf(
            "party" to emptyList(), "party" to listOf("too bright"), "party" to listOf("too bright", "faster", "dimmer"),
            "party" to listOf("front red"), "party" to listOf("front red", "a bit dimmer"), "velvet hour" to listOf("front red", "faster"),
        )) {
            say("blue")
            val before = hands.scene
            say(look)
            since.forEach(::say)
            assertEquals("$look, $since", "Back to the look before", say("$look off").substringBefore(": "))
            assertEquals("$look, $since", before, hands.scene)
        }
        // red is in "christmas", too, and is the look before it all the same
        say("red")
        val red = hands.scene
        say("christmas")
        say("dimmer")
        say("christmas off")
        assertEquals(red, hands.scene)
        // the colours of a party that wandered on are its own, and nobody chose them
        say("party")
        hands.scene = hands.scene.copy(front = Light("#ff1f80", 9), feet = Light("#5b2bff", 7))
        say("party mode off")
        assertEquals(red, hands.scene)
    }

    @Test
    fun changesNothingWhereThereIsNoLookBeforeTheOneThatIsToEnd() {
        val goa = SavedLook("f1", "Goa trip", Light("#0A0B00", 6), Light("#0c0d00", 3), null, 0)
        hands.scene = hands.scene.copy(front = goa.front, feet = goa.feet)
        say("too bright")
        val now = hands.scene
        val off = Understanding.understand("goa trip off", WishContext(now = now, saved = listOf(goa)))
        hands.begin()
        assertEquals("There is no earlier look to go back to", assertThrows(CannotDo::class.java) { act.act(off.did, off.say) }.message)
        assertEquals(now, hands.scene)
        hands.scene = now.copy(power = false)
        assertEquals("a dark car stays dark", "Left as it is: ", say("party mode off"))
    }

    @Test
    fun surprisesWithALookThatIsNotThereYet() {
        hands.scene = hands.scene.copy(moodId = "ember-drift")
        assertEquals("Copper Lounge: mood copper-lounge ALL", say("surprise me"))
        assertEquals(Words.MOODS.size - 2, offered.last().size)
        assertTrue("one it has, and one that is for finding things", offered.last().none { it == "ember-drift" || it == "clear-cabin" })
        assertEquals("Ember Drift · Dimmer: mood ember-drift ALL, FRONT 4, FEET 3", say("surprise me and dimmer"))
        assertEquals("Copper Lounge: mood copper-lounge FEET", say("surprise me at the back"))
    }

    @Test
    fun passesOnEverythingElse() {
        for ((text, told) in listOf(
            "lights off" to "off", "lights on" to "on", "velvet hour in front" to "mood velvet-hour FRONT", "rainbow" to "effect rgb:1",
            "listen" to "effect mic:1", "drift" to "drift", "stop the drift" to "no drift", "follow the music" to "music", "music off" to "no music",
            "afterglow" to "afterglow", "galaxy design" to "design galaxy", "speed theme" to "theme speed", "help" to "", "dont turn it off" to "",
        )) assertEquals(text, told, say(text).substringAfterLast(": "))
        val scene = Scene(power = false, front = Light("#010203", 4), feet = Light("#040506", 2))
        act.act(listOf(Action.Take(scene), Action.Saved("f1")), "")
        assertEquals("take #010203 #040506, saved f1", hands.told.joinToString(", "))
    }

    @Test
    fun theLightsAreDoneAsTheyAreSaid() {
        assertEquals("ALL #ff1a2e, FEET 3", say("red and dim the back").substringAfterLast(": "))
        assertEquals(Part.FEET, Understanding.remember(Understanding.understand("red and dim the back").did).part)
    }
}
