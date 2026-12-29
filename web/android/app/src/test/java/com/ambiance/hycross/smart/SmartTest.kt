package com.ambiance.hycross.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Day and night, and what may be learned from a few weeks of choices. */
class SmartTest {
    private val india = TimeZone.getTimeZone("Asia/Kolkata")
    private fun at(month: Int, day: Int, hour: Int = 12, minute: Int = 0, zone: TimeZone = india) =
        Calendar.getInstance(zone).apply { clear(); set(2026, month - 1, day, hour, minute) }.timeInMillis
    private fun near(expected: Int, was: Int) = assertTrue("$was should be near $expected", kotlin.math.abs(expected - was) <= 5)

    @Test
    fun knowsWhenItGetsDarkInTheMiddleOfIndia() {
        // civil twilight for 22 N, 79 E (Seoni, Madhya Pradesh)
        val winter = Sun.day(at(12, 27), india)
        near(6 * 60 + 26, winter.dawn)
        near(18 * 60 + 5, winter.dusk)
        val summer = Sun.day(at(6, 21), india)
        near(5 * 60 + 3, summer.dawn)
        near(19 * 60 + 25, summer.dusk)
    }

    @Test
    fun believesTheCarAroundDuskAndTheClockOtherwise() {
        val d = Sun.Day(6 * 60, 18 * 60)
        assertFalse(Sun.dark(12 * 60, d, null))
        assertTrue(Sun.dark(21 * 60, d, null))
        assertTrue("its headlights are on", Sun.dark(17 * 60 + 30, d, true))
        assertFalse("still light where the car is", Sun.dark(18 * 60 + 30, d, false))
        assertFalse("a tunnel, or a screen that is always dark", Sun.dark(12 * 60, d, true))
        assertTrue("a screen that is always light", Sun.dark(23 * 60, d, false))
    }

    @Test
    fun namesThePartsOfTheDay() {
        val d = Sun.Day(6 * 60, 18 * 60)
        assertEquals(listOf("night", "morning", "day", "evening", "evening", "night"),
            listOf(5 * 60, 8 * 60, 14 * 60, 17 * 60 + 30, 21 * 60, 23 * 60).map { Sun.part(it, d) })
    }

    private fun picks(vararg p: Pair<Int, String>, part: String = "evening") = p.map { (day, key) -> Pick(at(12, day, 20), part, key) }
    private val now = at(12, 27, 20)
    private fun usual(p: List<Pick>, part: String = "evening") = HabitRules.usual(p, part, now, india)

    @Test
    fun offersALookOnlyWhenItIsReallyTheUsualOne() {
        assertNull(usual(emptyList()))
        assertNull("twice is no habit", usual(picks(20 to "mood:a", 21 to "mood:a")))
        assertNull("three times in one evening is one", usual(picks(20 to "mood:a", 20 to "mood:a", 20 to "mood:a")))
        assertEquals("mood:a", usual(picks(20 to "mood:a", 22 to "mood:a", 25 to "mood:a")))
        assertNull("half and half", usual(picks(20 to "mood:a", 21 to "mood:b", 22 to "mood:a", 23 to "mood:b", 24 to "mood:a", 25 to "mood:b")))
        assertNull("another time of day", usual(picks(20 to "mood:a", 22 to "mood:a", 25 to "mood:a"), "morning"))
        assertNull("long ago", HabitRules.usual(picks(1 to "mood:a", 2 to "mood:a", 3 to "mood:a"), "evening", at(12, 27) + 60L * 86_400_000, india))
    }

    @Test
    fun putsTheLooksReallyUsedFirst() {
        val p = picks(1 to "mood:old", 2 to "mood:old", 26 to "mood:new", 27 to "mood:new", 10 to "colour:123:456", 27 to "mood:once")
        assertEquals("today counts for more than weeks ago", listOf("new", "once", "old"), HabitRules.favourites(p, now))
    }

    @Test
    fun readsThePageSwitches() {
        val d = SmartSettings.parse(null)
        assertTrue(d.start && d.nightDim && d.learn)
        assertEquals(5, d.nightFront)
        val s = SmartSettings.parse("""{"state":{"startByItself":false,"nightLevel":{"1":3,"2":2},"musicLevel":4},"version":1}""")
        assertFalse(s.start)
        assertEquals(listOf(3, 2, 4), listOf(s.nightFront, s.nightRear, s.musicLevel))
        assertEquals("nonsense is no reason to stop", 9, SmartSettings.parse("{").musicLevel)
    }

    @Test
    fun remembersSongs() {
        SongMemory.read("""{"firework\nkaty perry":["warm",-65536,-16711936]}""")
        val text = SongMemory.write()
        SongMemory.read("half a fi")
        assertEquals("{}", SongMemory.write())
        SongMemory.read(text)
        assertTrue(SongMemory.write().contains("warm"))
        assertEquals("firework\nkaty perry", SongMemory.keyOf(" Firework ", "Katy Perry"))
    }
}
