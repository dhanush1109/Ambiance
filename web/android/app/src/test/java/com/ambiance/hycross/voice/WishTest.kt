package com.ambiance.hycross.voice

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the steering wheel's voice button leaves of "Play … on Car Lights", read with the real word list. */
class WishTest {
    private val list = JSONObject(File("src/main/assets/wishes.json").readText())
    private val saved = JSONArray("""[{"name":"Look 1","z1":{"hex":"#9d572c","brightness":3},"z2":{"hex":"#111111","brightness":2},"mode":null}]""")
    private val now = JSONObject("""{"power":true,"zones":{"1":{"hex":"#ff0000","brightness":4},"2":{"hex":"#00ff00","brightness":2}},"mode":null,"moodId":"x"}""")
    private fun read(s: String) = Wish.of(list, saved).read(s, now)
    private fun shows(s: String) = read(s)!!.look!!.let { l ->
        val z = l.getJSONObject("zones")
        listOf("1", "2").joinToString(" ") { z.getJSONObject(it).getString("hex") + " " + z.getJSONObject(it).getInt("brightness") } + if (l.getBoolean("power")) "" else " off"
    }

    @Test fun aColourKeepsTheBrightness() {
        for (s in listOf("blue", "Blue", "turn it blue", "blue on Car Lights", "the colour blue in car lights", "blew", "नीला", "neela karo")) assertEquals(s, "#1c55ff 4 #1c55ff 2", shows(s))
    }

    @Test fun twoColoursGoToTheTwoZones() {
        assertEquals("#ff1a2e 4 #1c55ff 2", shows("red and blue"))
        assertEquals("#ff1a2e 4 #12e060 2", shows("front red and handles green"))
        assertEquals("#ff0000 4 #1c55ff 2", shows("blue on the handles"))
    }

    @Test fun moodsIdeasAndTheOwnersOwnLooks() {
        assertEquals("#ff7a2a 6 #c2185b 4", shows("sunset"))
        assertEquals("#9d572c 3 #111111 2", shows("look 1"))
        assertEquals("velvet-hour", read("velvet hour")!!.look!!.getString("moodId"))
        assertTrue(read("blue")!!.look!!.isNull("moodId"))
    }

    @Test fun brightWhiteIsALookByItselfAndAColourBesideAnother() {
        for (s in listOf("bright white", "bright white on Car Lights", "clear cabin")) {
            assertEquals(s, "#fff4e6 9 #ffe9cc 8", shows(s))
            assertEquals(s, "clear-cabin", read(s)!!.look!!.getString("moodId"))
        }
        assertEquals("#fff4e6 9 #1c55ff 8", shows("bright white and blue"))
        assertEquals("#1c55ff 9 #fff4e6 8", shows("blue and bright white"))
        assertEquals("#fff4e6 9 #1c55ff 8", shows("front bright white and handles blue"))
    }

    @Test fun brighterDimmerOnAndOff() {
        assertEquals("#ff0000 6 #00ff00 4", shows("brighter"))
        assertEquals("#ff0000 2 #00ff00 1", shows("dimmer")) // never out: that is "off"
        assertEquals("#ff0000 4 #00ff00 2 off", shows("lights off"))
        assertEquals("#ff0000 4 #00ff00 2", shows("lights on"))
        assertTrue(read("lights on on car lights")!!.look!!.getBoolean("power"))
    }

    /** After dark the cabin is held below what was chosen: a colour is no wish for more light, and "dimmer" counts from what is there. */
    @Test fun atNightItStartsFromTheLightThatIsThere() {
        fun at(s: String) = Wish.of(list, saved).read(s, now, intArrayOf(2, 1))!!
        assertEquals("the look keeps its own brightness", 4, at("blue").look!!.getJSONObject("zones").getJSONObject("1").getInt("brightness"))
        assertEquals("but is shown no brighter than it was", listOf(2, 1), at("blue").most.toList())
        assertEquals(1, at("dimmer").look!!.getJSONObject("zones").getJSONObject("1").getInt("brightness"))
        assertEquals(4, at("brighter").look!!.getJSONObject("zones").getJSONObject("1").getInt("brightness"))
        for (s in listOf("brighter", "sunset", "look 1")) assertEquals(s, listOf(9, 9), at(s).most.toList())
    }

    @Test fun musicTakesOver() { assertTrue(read("music")!!.music) }

    @Test fun whatIsNotUnderstoodChangesNothing() {
        assertNull(read(""))
        assertNull(read("shape of you"))
    }

    @Test fun worksWithNothingEverChosen() {
        assertEquals("#1c55ff", Wish.of(list).read("blue", null)!!.look!!.getJSONObject("zones").getJSONObject("1").getString("hex"))
    }
}
