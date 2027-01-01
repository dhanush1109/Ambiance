package com.ambiance.hycross.smart

import com.ambiance.hycross.cabin.Hues
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.SceneJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Special days: the day's light once, and the owner's own look back. */
class DayRulesTest {
    private val own = """{"power":true,"zones":{"1":{"hex":"#2e6bff","brightness":6},"2":{"hex":"#0b2b8a","brightness":3}},"mode":null,"moodId":"cobalt-cruise","speed":4,"at":5}"""
    private val other = own.replace("#2e6bff", "#ff0000").replace("\"at\":5", "\"at\":9")
    private val diwali = TodaysLight("diwali", "Diwali", Light("#ffb01f", 8), Light("#c2185b", 6))
    private val day = LocalDate.of(2027, 10, 29)
    /** Hours after anything was chosen. */
    private val noon = 50_000_000L

    private fun front(s: String?) = SceneJson.read(s)!!.scene.front.hex
    private fun isOwn(s: String?) = assertEquals(SceneJson.read(own)!!.scene, SceneJson.read(s)!!.scene)

    @Test
    fun theDaysLightIsTheFirstThingSeenAndTheNextDayAllIsAsItWas() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        assertEquals("#ffb01f", front(k.chosen))
        assertEquals("diwali", JSONObject(k.chosen!!).getString("day"))
        assertTrue(DayRules.isOn(k))
        assertEquals("no habit is made of it", "greeting", JSONObject(k.chosen).getString("by"))
        assertEquals("its moving light goes as fast as theirs did", 4, SceneJson.read(k.chosen)!!.scene.speed)
        assertEquals("the second drive of the day begins with it too", k, DayRules.drive(k, day, diwali, noon + 3_600_000))
        assertEquals("and so does opening the app", k, DayRules.begin(k, day))
        val after = DayRules.drive(k, day.plusDays(1), null, noon + 90_000_000)
        isOwn(after.chosen)
        assertNull(after.aside)
        isOwn(DayRules.begin(k, day.plusDays(40)).chosen)
    }

    @Test
    fun whatIsChosenOnTheDayStays() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon).copy(chosen = other)
        assertEquals("the next drive of that day", other, DayRules.drive(k, day, diwali, noon + 3_600_000).chosen)
        assertEquals("and the day after", other, DayRules.drive(k, day.plusDays(1), null, noon + 90_000_000).chosen)
    }

    /** An effect, a mood or another colour for an hour, and then back to the day's colours by hand: still it is only for that day. */
    @Test
    fun whateverTheyDoWithItThatDayTheirOwnLookIsNotLost() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        val festive = SceneJson.read(k.chosen)!!.scene
        fun chosen(s: com.ambiance.hycross.cabin.Scene, at: Long) = SceneJson.write(s, at)
        val rainbow = chosen(festive.copy(effect = com.ambiance.hycross.cabin.Effect("rgb", 1, "Rainbow")), noon + 1_000)
        for (between in listOf(rainbow, other)) {
            var now = k.copy(chosen = between)
            now = DayRules.begin(now, day) // Android ended Ambiance and began it again
            now = DayRules.drive(now, day, diwali, noon + 3_600_000)
            assertEquals("theirs for now", between, now.chosen)
            now = now.copy(chosen = chosen(festive, noon + 3_700_000)) // the effect ended, or "go back"
            isOwn(DayRules.begin(now, day.plusDays(1)).chosen)
            isOwn(DayRules.drive(now, day.plusDays(1), null, noon + 90_000_000).chosen)
        }
        isOwn(DayRules.begin(k.copy(chosen = rainbow), day.plusDays(1)).chosen)
        val no = DayRules.notToday(k)
        isOwn(no.chosen)
        isOwn(DayRules.begin(no.copy(chosen = chosen(festive, 3_000)), day.plusDays(1)).chosen) // "not today", and then "go back"
    }

    /** The day after it is the greeting's to light as on any day: nobody has just chosen it. */
    @Test
    fun whatComesBackIsNotTakenForAChoiceByHand() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        for (back in listOf(DayRules.begin(k, day.plusDays(1)), DayRules.notToday(k), DayRules.drive(k, day, null, noon + 3_600_000))) assertEquals("greeting", SceneJson.read(back.chosen)!!.by)
    }

    @Test
    fun whatTheyTapAsTheyGetInIsNotSweptAside() {
        val off = own.replace("\"power\":true", "\"power\":false").replace("\"at\":5", "\"at\":1000000")
        val now = DayRules.drive(DayRules.Kept(off), day, diwali, 1_000_000 + 2 * 60_000)
        assertEquals(off, now.chosen)
        assertEquals("and at the next drive of the day it is Diwali", "#ffb01f", front(DayRules.drive(now, day, diwali, 1_000_000 + 3_600_000).chosen))
    }

    @Test
    fun switchedOffInTheSettingsItIsOverAtTheNextDrive() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        isOwn(DayRules.drive(k, day, null, noon + 3_600_000).chosen)
        val theirs = k.copy(chosen = other)
        assertEquals(other, DayRules.drive(theirs, day, null, noon + 3_600_000).chosen)
    }

    /** A finger on the brightness makes the look the owner's, in the store; but nobody means to have Diwali for good by that. */
    @Test
    fun dimmedOnTheDayItIsStillTheDaysLight() {
        val k = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        val dimmed = k.copy(chosen = SceneJson.write(SceneJson.read(k.chosen)!!.scene.copy(front = Light("#ffb01f", 2)), 1_500))
        assertTrue(DayRules.isOn(dimmed))
        assertEquals(dimmed, DayRules.drive(dimmed, day, diwali, noon + 3_600_000))
        isOwn(DayRules.begin(dimmed, day.plusDays(1)).chosen)
        isOwn(DayRules.notToday(dimmed).chosen)
    }

    @Test
    fun notTodayIsForAllOfToday() {
        val k = DayRules.notToday(DayRules.drive(DayRules.Kept(own), day, diwali, noon))
        isOwn(k.chosen)
        isOwn(DayRules.drive(k, day, diwali, noon + 3_600_000).chosen)
        assertEquals("with no such light there is nothing to do", k, DayRules.notToday(k))
        assertEquals("but next year it is there again", "#ffb01f", front(DayRules.drive(k, day.plusYears(1), diwali, noon + 90_000_000).chosen))
    }

    @Test
    fun twoSuchDaysInARowNeverLayTheFirstOnesLightAside() {
        val a = DayRules.drive(DayRules.Kept(own), day, diwali, noon)
        val b = DayRules.drive(a, day.plusDays(1), TodaysLight("asha", "Asha’s birthday", Light("#ff4fa5", 7), Light("#ffb300", 5)), noon + 3_600_000)
        assertEquals("#ff4fa5", front(b.chosen))
        isOwn(b.aside)
        isOwn(DayRules.begin(b, day.plusDays(2)).chosen)
    }

    @Test
    fun onAPhoneWhereNothingWasEverChosenNothingIsPretended() {
        val k = DayRules.drive(DayRules.Kept(null), day, diwali, noon)
        assertEquals("#ffb01f", front(k.chosen))
        assertNull(DayRules.begin(k, day.plusDays(1)).chosen)
        assertFalse(DayRules.isOn(DayRules.Kept("{", null, null, "#ffb01f,#c2185b")))
    }

    // ------------------------------------------------------------ the table

    private fun of(id: String) = DayTable.ALL.first { it.id == id }

    @Test
    fun everyDayHasItsDateForTheYearsToCome() {
        for (d in DayTable.ALL) for (y in 2027..2031) {
            val at = d.dates(y)
            assertEquals("${d.id} $y", if (d.id == "janmashtami") 2 else 1, at.size)
            assertTrue("${d.id} $y", at.all { it.year == y })
            assertEquals(at, at.sorted())
        }
        assertEquals("one name each", DayTable.ALL.size, DayTable.ALL.map { it.id }.toSet().size)
        assertEquals("and after the last of them, none but those that stand still", listOf("newyear", "republic", "independence", "christmas"), DayTable.ALL.filter { it.dates(2032).isNotEmpty() }.map { it.id })
    }

    /** What is known of each without a calendar: a slip of the finger in the table would be outside of it. */
    @Test
    fun theDatesAreWhereTheyCanBe() {
        val can = mapOf(
            "pongal" to ("01-14" to "01-15"), "holi" to ("03-01" to "03-31"), "rakhi" to ("08-02" to "08-31"), "janmashtami" to ("08-09" to "09-08"),
            "ganesh" to ("08-21" to "09-21"), "onam" to ("08-20" to "09-17"), "dussehra" to ("09-26" to "10-26"), "diwali" to ("10-16" to "11-15"), "gurunanak" to ("11-01" to "11-30"),
        )
        for ((id, span) in can) for (y in 2027..2031) for (at in of(id).dates(y)) {
            assertTrue("$id $at", !at.isBefore(LocalDate.parse("$y-${span.first}")) && !at.isAfter(LocalDate.parse("$y-${span.second}")))
        }
        fun day(id: String, y: Int) = of(id).dates(y).first().toEpochDay()
        for (y in 2027..2031) {
            assertTrue("Diwali is some twenty days after Dussehra, $y", day("diwali", y) - day("dussehra", y) in 18..22)
            assertTrue("Guru Nanak's day is the full moon after Diwali, $y", day("gurunanak", y) - day("diwali", y) in 13..17)
            assertTrue("Janmashtami is eight days after Rakhi, $y", day("janmashtami", y) - day("rakhi", y) in 6..9)
            assertTrue("Bakrid is some seventy days after Eid, $y", day("bakrid", y) - day("eid", y) in 67..71)
            if (y > 2027) assertTrue("Eid comes some eleven days earlier each year, $y", day("eid", y) - day("eid", y - 1) in 352..357)
        }
    }

    @Test
    fun noDaysLightLooksLikeAPoliceCar() {
        for (d in DayTable.ALL) {
            fun hue(l: Light): Pair<Float, Float> = Hues.rgb(l.hex).let { (r, g, b) ->
                val max = maxOf(r, g, b); val min = minOf(r, g, b); val c = (max - min).toFloat()
                val h = when { c == 0f -> 0f; max == r -> ((g - b) / c).mod(6f); max == g -> (b - r) / c + 2; else -> (r - g) / c + 4 } * 60
                h to (if (max == 0) 0f else c / max)
            }
            fun red(l: Light) = hue(l).let { (h, s) -> s > 0.6f && (h < 15 || h > 345) }
            fun blue(l: Light) = hue(l).let { (h, s) -> s > 0.6f && h in 205f..260f }
            assertFalse(d.id, red(d.front) && blue(d.feet) || blue(d.front) && red(d.feet))
        }
    }

    @Test
    fun theOwnersOwnDays() {
        val leap = OwnDay("a", "Leap", 2, 29, diwali.front, diwali.feet)
        assertEquals(LocalDate.of(2027, 2, 28), leap.next(LocalDate.of(2027, 1, 1)))
        assertEquals(LocalDate.of(2028, 2, 29), leap.next(LocalDate.of(2027, 3, 1)))
        val b = OwnDay("b", "Asha", 1, 5, diwali.front, diwali.feet)
        assertEquals("today is today", LocalDate.of(2027, 1, 5), b.next(LocalDate.of(2027, 1, 5)))
        assertEquals(LocalDate.of(2028, 1, 5), b.next(LocalDate.of(2027, 1, 6)))
        assertEquals(LocalDate.of(2028, 1, 1), of("newyear").next(LocalDate.of(2027, 1, 2)))
    }
}
