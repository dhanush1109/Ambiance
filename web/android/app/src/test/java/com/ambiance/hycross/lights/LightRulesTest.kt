package com.ambiance.hycross.lights

import com.ambiance.hycross.car.CardiFrames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the light link sends, in which order, and when it tries again. */
class LightRulesTest {
    private fun f(s: String) = "<$s>".toByteArray()
    private fun kind(s: String) = LightRules.kindOf(f(s))
    private fun SendQueue.add(vararg frames: String) = frames.forEach { put(kind(it)!!, f(it)) }
    private fun SendQueue.all() = generateSequence { poll() }.joinToString(" ") { String(it.second).trim('<', '>') }
    private fun Shown.tell(vararg frames: String) = frames.forEach { note(kind(it)!!, f(it)) }
    private fun Shown.said() = again().joinToString(" ") { String(it.second).trim('<', '>') }

    @Test
    fun knowsItsOwnCommands() {
        assertEquals(Kind.POWER, LightRules.kindOf(CardiFrames.power(true)))
        assertEquals(Kind.COLOUR_FRONT, LightRules.kindOf(CardiFrames.rgb(255, 0, 171, CardiFrames.ZONE_FRONT)))
        assertEquals(Kind.COLOUR_REAR, LightRules.kindOf(CardiFrames.rgb(1, 2, 3, CardiFrames.ZONE_REAR)))
        assertEquals(Kind.COLOUR_ALL, LightRules.kindOf(CardiFrames.rgb(1, 2, 3, CardiFrames.ZONE_ALL)))
        assertEquals(Kind.BRIGHT_FRONT, LightRules.kindOf(CardiFrames.brightness(9, CardiFrames.ZONE_FRONT)))
        assertEquals(Kind.BRIGHT_REAR, LightRules.kindOf(CardiFrames.brightness(0, CardiFrames.ZONE_REAR)))
        assertEquals(Kind.BRIGHT_ALL, LightRules.kindOf(CardiFrames.brightness(5, CardiFrames.ZONE_ALL)))
        assertEquals(Kind.MIC, LightRules.kindOf(CardiFrames.mic(false)))
        assertEquals(Kind.MODE, kind("040018"))
        assertEquals(Kind.MODE, kind("28013A"))
        assertEquals(Kind.SPEED_RGB, kind("3e0a"))
        assertEquals(Kind.SPEED_SYMPHONY, kind("0b01"))
    }

    @Test
    fun refusesTheFactoryPageAndNonsense() {
        // factory mode, LED counts, wiring, reset, model switches
        for (s in listOf("2101", "2100", "4200", "0F0030", "130030", "1D0030", "2f01", "2301", "2d00", "200000000000000000", "", "070")) {
            assertNull(s, LightRules.kindOf(f(s)))
        }
        assertNull(LightRules.kindOf("+DISCID\r\n".toByteArray()))
        assertNull(LightRules.kindOf(ByteArray(0)))
    }

    @Test
    fun keepsOnlyTheNewestOfEach() {
        val q = SendQueue()
        q.add("10ff0000", "010105", "1000ff00", "010106")
        assertEquals("1000ff00 010106", q.all())
    }

    @Test
    fun endsShowingWhatWasAskedLast() {
        val q = SendQueue()
        q.add("10ff0000", "060000ff")
        assertEquals("the whole cabin replaces a part", "060000ff", q.all())
        q.add("060000ff", "10ff0000")
        assertEquals("a part after the whole stays after it", "060000ff 10ff0000", q.all())
        q.add("040003", "10ff0000", "0900ff00")
        assertEquals("a colour ends an effect still waiting", "10ff0000 0900ff00", q.all())
        q.add("040003", "3e04", "10ff0000", "040007")
        assertEquals("an effect asked for after a colour goes after it", "3e04 10ff0000 040007", q.all())
        q.add("10ff0000", "0701")
        assertEquals("on comes first", "0701 10ff0000", q.all())
        q.add("0701", "10ff0000", "0700")
        assertEquals("off comes last", "10ff0000 0700", q.all())
        q.add("040501", "10ff0000")
        assertEquals("a colour replaces listening", "10ff0000", q.all())
    }

    @Test
    fun putsBackWhatDidNotGo() {
        val q = SendQueue()
        q.add("10ff0000", "0900ff00")
        val (k, b) = q.poll()!!
        q.putBack(k, b)
        assertEquals("10ff0000 0900ff00", q.all())
        q.add("10ff0000")
        q.poll()
        q.add("100000ff")
        q.putBack(k, b)
        assertEquals("a newer one wins", "100000ff", q.all())
        q.add("0701", "10ff0000")
        q.putFirst(Kind.MIC, f("040500"))
        assertEquals("after the power", "0701 040500 10ff0000", q.all())
    }

    @Test
    fun saysItAllAgainAfterADrop() {
        val s = Shown()
        assertEquals("", s.said())
        s.tell("0701", "06112233", "020004", "10ff0000", "010107")
        assertEquals("0701 06112233 10ff0000 020004 010107", s.said())
        s.tell("040003", "3e04")
        assertEquals("0701 06112233 10ff0000 020004 010107 040003 3e04", s.said())
        s.tell("0900ff00")
        assertEquals("a colour ended the effect", "0701 06112233 10ff0000 0900ff00 020004 010107 3e04", s.said())
        s.tell("0700")
        assertEquals("off is only off", "0700", s.said())
        s.tell("0701", "040501")
        assertEquals(Kind.MIC, s.effect())
        s.tell("040500")
        assertNull(s.effect())
    }

    @Test
    fun saysTheLastOfARunOnceMoreButNotOverAnEffect() {
        val r = Repeat()
        fun go(s: String) = s.toByteArray().let { r.sent(LightRules.kindOf(it)!!, it) }
        fun words(l: List<Pair<Kind, ByteArray>>) = l.map { String(it.second) }
        go("<0701>"); go("<10ff0000>"); go("<010105>"); go("<1000ff00>"); go("<010107>"); go("<040500>")
        val once = r.take()
        assertEquals(listOf("<0701>", "<1000ff00>", "<010107>"), words(once))
        for ((k, f) in once) r.sent(k, f)
        assertEquals("a repeat is not repeated", emptyList<String>(), words(r.take()))
        go("<1000ff00>"); go("<06123456>")
        assertEquals("one for the whole cabin", listOf("<06123456>"), words(r.take()))
        go("<10ff0000>"); go("<040004>")
        assertEquals("a colour would end the effect", emptyList<String>(), words(r.take()))
        go("<010103>")
        assertEquals("it still runs", emptyList<String>(), words(r.take()))
        go("<10ff0000>")
        assertEquals(listOf("<10ff0000>"), words(r.take()))
    }

    @Test
    fun triesAgainQuicklyThenPatiently() {
        val r = RetryPlan()
        assertFalse(r.patient)
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 30_000L, 30_000L), List(7) { r.failed() })
        assertFalse(r.patient)
        r.failed()
        assertTrue(r.patient)
        repeat(100) { assertEquals(30_000L, r.failed()) }
        r.reset()
        assertEquals(1_000L, r.failed())
    }

    @Test
    fun aFuelStopIsTheSameDrive() {
        val now = 1_000_000_000L
        assertTrue(Drive.isNew(0, now))
        assertFalse(Drive.isNew(now - 5 * 60_000, now))
        assertTrue(Drive.isNew(now - 21 * 60_000, now))
        assertTrue("the clock was set back", Drive.isNew(now + 60_000, now))
    }

    @Test
    fun anHourOfMapsIsNoNewDrive() {
        val min = 60_000L
        val now = 1_000_000_000L
        val d = Drive()
        assertFalse(d.car(true, linked = false))
        assertFalse("nothing has shone yet", d.going)
        assertTrue("the first link of the drive", d.linked(now - 600 * min, now))
        assertFalse("let go for an hour, then a screen opens", d.linked(now, now + 60 * min))
        assertTrue("it lasted until the car went", d.car(false, linked = false))
        // Android Auto drops out for a moment
        d.car(true, linked = false)
        assertFalse(d.linked(now + 61 * min, now + 63 * min))
        d.car(false, linked = true)
        // the next morning
        d.car(true, linked = false)
        assertTrue(d.linked(now + 63 * min, now + 700 * min))
    }

    @Test
    fun withoutAndroidAutoTheLinkIsAllThereIsToGoBy() {
        val d = Drive()
        assertTrue(d.linked(0, 1_000_000_000L))
        assertTrue(d.linked(1_000_000_000L, 1_000_000_000L + 21 * 60_000))
        assertFalse(d.linked(1_000_000_000L, 1_000_000_000L + 19 * 60_000))
    }

    @Test
    fun lightsAlreadyLinkedAsAndroidAutoConnectsBelongToThisDrive() {
        val d = Drive()
        assertTrue(d.linked(0, 1_000_000_000L))
        d.car(true, linked = true)
        assertTrue(d.going)
        assertFalse(d.linked(1_000_000_000L, 1_000_000_000L + 50 * 60_000))
    }
}
