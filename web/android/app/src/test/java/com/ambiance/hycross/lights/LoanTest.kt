package com.ambiance.hycross.lights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sign at the handles and feet: lent, and always given back. */
class LoanTest {
    private val loan = Loan()
    private var t = 1_000L

    private fun f(s: String) = "<$s>".toByteArray()
    private fun List<Pair<Kind, ByteArray>>.said() = joinToString(" ") { String(it.second).trim('<', '>') }
    /** What goes out of [frames], told by whoever has the cabin. */
    private fun tell(vararg frames: String) = frames.flatMap { s -> f(s).let { loan.pass(LightRules.kindOf(it)!!, it) } }.said()

    /** What the link's clock does until there is nothing more to do within [ms]. */
    private fun run(ms: Long = 2_000): List<String> {
        val out = ArrayList<String>()
        val end = t + ms
        while (true) {
            val w = loan.wait(t) ?: break
            if (t + w > end) break
            t += w
            loan.next(t).said().takeIf { it.isNotEmpty() }?.let { out += it }
        }
        t = end
        return out
    }

    /** What the handles and feet show after [sent], from [colour] and [level]. */
    private fun shows(sent: List<String>, colour: String, level: Int): Pair<String, Int> {
        var c = colour
        var l = level
        for (s in sent.flatMap { it.split(" ") }) when {
            s.startsWith("09") -> c = s.substring(2)
            s.startsWith("01020") -> l = s.last().digitToInt()
        }
        return c to l
    }

    private fun blue() = tell("0701", "10ff8a3d", "010107", "090000ff", "010204")

    @Test
    fun itComesInOneFadeAndGoesInOne() {
        blue()
        assertTrue(loan.ask(Cue.LISTENING, t, 9))
        assertEquals(Cue.LISTENING, loan.cue)
        val there = run()
        assertEquals("fff4e6" to 5, shows(there, "0000ff", 4))
        assertEquals("one step after another, and no more", 5, there.size)
        assertEquals("then it stands still", emptyList<String>(), run(5_000))
        loan.done(Cue.LISTENING)
        assertNull(loan.cue)
        assertTrue("not back yet", loan.lent)
        val back = run()
        assertEquals("0000ff" to 4, shows(back, "fff4e6", 5))
        assertEquals(8, back.size)
        assertFalse(loan.lent)
        assertNull("and it is over", loan.wait(t))
    }

    @Test
    fun theFrontIsNeverTouched() {
        blue()
        loan.ask(Cue.CALL, t, 9)
        val all = run() + run()
        loan.done(Cue.CALL)
        assertTrue((all + run()).flatMap { it.split(" ") }.all { it.startsWith("09") || it.startsWith("01020") })
    }

    @Test
    fun whatTheMusicSendsForTheFeetMeanwhileIsWhatComesBack() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        run()
        assertEquals("the front goes on", "10aa0000 010108", tell("10aa0000", "09bb0000", "010108", "010202"))
        assertEquals("1000cc00 010103", tell("0600cc00", "020003"))
        assertEquals("09112233 is kept too", "", tell("09112233", "010206"))
        loan.done(Cue.LISTENING)
        assertEquals("112233" to 6, shows(run(), "fff4e6", 5))
        assertEquals("from then on as always", "09445566 010201", tell("09445566", "010201"))
    }

    @Test
    fun itFadesBackToWhatTheyWouldShowByThenNotToWhatTheyShowedWhenItBeganToGoBack() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        run()
        loan.done(Cue.LISTENING)
        run(200)
        assertEquals("", tell("0900ff00", "010207"))
        assertEquals("00ff00" to 7, shows(run(), "fff4e6", 5))
    }

    @Test
    fun aHandHasThemBackAtOnce() {
        blue()
        loan.ask(Cue.CALL, t, 9)
        run()
        assertEquals("", tell("09ff0000"))
        assertEquals("09ff0000 010204", loan.handsOn().said())
        assertFalse(loan.lent)
        assertFalse("not again for the same call", loan.ask(Cue.CALL, t, 9))
        loan.done(Cue.CALL)
        assertTrue("but for the next", loan.ask(Cue.CALL, t, 9))
    }

    @Test
    fun aHandInTheMiddleOfTheFadeToo() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        val some = run(200)
        assertEquals(2, some.size)
        val rest = loan.handsOn().said()
        assertEquals("0000ff" to 4, shows(some + rest, "0000ff", 4))
        assertEquals("a hand with nothing lent", "", loan.handsOn().said())
    }

    @Test
    fun anEffectTakesTheWholeCabinAndTheirOwnLightGoesBeforeIt() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        run()
        assertEquals("090000ff 010204 040018", tell("040018"))
        assertFalse(loan.lent)
        assertFalse("nothing is lent from an effect: one colour would end it", loan.ask(Cue.CALL, t, 9))
        tell("10ff8a3d")
        assertTrue("it is over", loan.ask(Cue.CALL, t, 9))
    }

    @Test
    fun switchedOffInTheMiddleTheyKeepTheirOwnLightForLater() {
        blue()
        loan.ask(Cue.CALL, t, 9)
        run()
        assertEquals("090000ff 010204 0700", tell("0700"))
        assertFalse("nothing is lent from lights that are off", loan.ask(Cue.LISTENING, t, 9))
        tell("0701")
        assertTrue(loan.ask(Cue.LISTENING, t, 9))
    }

    @Test
    fun lightsThatListenAreAnEffectToo() {
        blue()
        tell("040501")
        assertFalse(loan.ask(Cue.LISTENING, t, 9))
        tell("040500")
        assertTrue(loan.ask(Cue.LISTENING, t, 9))
    }

    @Test
    fun nothingIsLentBeforeItIsKnownWhatToGiveBack() {
        assertFalse(loan.ask(Cue.LISTENING, t, 9))
        tell("090000ff")
        assertFalse(loan.ask(Cue.LISTENING, t, 9))
        tell("020004")
        assertTrue(loan.ask(Cue.LISTENING, t, 9))
    }

    @Test
    fun whoeverForgetsItLosesIt() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        run()
        assertEquals("0000ff" to 4, shows(run(Cue.LISTENING.longestMs + 1_000), "fff4e6", 5))
        assertFalse(loan.lent)
    }

    @Test
    fun askedForAgainItGoesOnWithoutANewFade() {
        blue()
        loan.ask(Cue.CALL, t, 9)
        run()
        repeat(6) {
            assertEquals(emptyList<String>(), run(60_000))
            assertTrue(loan.ask(Cue.CALL, t, 9))
        }
        assertEquals(Cue.CALL, loan.cue)
    }

    @Test
    fun aCallComesBeforeListeningAndListeningWaitsBehindIt() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        run()
        loan.ask(Cue.CALL, t, 9)
        assertEquals("1fd18a" to 5, shows(run(), "fff4e6", 5))
        loan.ask(Cue.LISTENING, t, 9)
        assertEquals("the call stands", emptyList<String>(), run())
        loan.done(Cue.CALL)
        assertEquals("fff4e6" to 5, shows(run(), "1fd18a", 5))
        loan.done(Cue.LISTENING)
        assertEquals("0000ff" to 4, shows(run(), "fff4e6", 5))
    }

    @Test
    fun afterDarkItIsNoBrighterThanLightMayBeByItself() {
        blue()
        loan.ask(Cue.LISTENING, t, 2)
        val there = run()
        assertEquals("fff4e6" to 2, shows(there, "0000ff", 4))
        loan.done(Cue.LISTENING)
        assertEquals("what was chosen brighter by hand is so again", "0000ff" to 4, shows(run(), "fff4e6", 2))
    }

    @Test
    fun feetThatAreDarkLightUpInOneColourAndGoOutInOne() {
        tell("0701", "10ff8a3d", "010107", "090000ff", "010200")
        loan.ask(Cue.LISTENING, t, 9)
        val there = run()
        assertEquals("no blue on the way", listOf("09fff4e6"), there.flatMap { it.split(" ") }.filter { it.startsWith("09") })
        assertEquals("fff4e6" to 5, shows(there, "0000ff", 0))
        loan.done(Cue.LISTENING)
        val back = run().flatMap { it.split(" ") }
        assertEquals("their colour comes once it is dark", listOf("090000ff", "010200"), back.takeLast(2))
        assertEquals(listOf("090000ff"), back.filter { it.startsWith("09") })
    }

    /** What a call may open the link for: one that could not be lent would only start the effect afresh, every twenty seconds. */
    @Test
    fun itSaysBeforehandWhetherItWouldBeLent() {
        assertTrue("nothing is known against it yet", loan.would(Cue.CALL))
        blue()
        assertTrue(loan.would(Cue.CALL))
        tell("040018")
        assertFalse("an effect", loan.would(Cue.CALL))
        tell("10ff8a3d", "0700")
        assertFalse("off", loan.would(Cue.CALL))
        tell("0701")
        loan.ask(Cue.CALL, t, 9)
        loan.handsOn()
        assertFalse("a hand has ended it", loan.would(Cue.CALL))
        assertTrue(loan.would(Cue.LISTENING))
        loan.done(Cue.CALL)
        assertTrue(loan.would(Cue.CALL))
    }

    @Test
    fun theLinkGoneItIsOver() {
        blue()
        loan.ask(Cue.CALL, t, 9)
        run(200)
        assertTrue(loan.lost())
        assertNull(loan.wait(t))
        assertFalse(loan.lost())
        assertEquals("the next link tells them everything", "090000ff 010204", tell("090000ff", "010204"))
        assertTrue("and the call may go on", loan.ask(Cue.CALL, t, 9))
    }

    @Test
    fun calledOffBeforeItHasBegunNothingIsSeen() {
        blue()
        loan.ask(Cue.LISTENING, t, 9)
        loan.done(Cue.LISTENING)
        assertEquals(emptyList<String>(), run())
        assertFalse(loan.lent)
        loan.done(Cue.LISTENING)
        assertFalse(loan.lent)
    }

    @Test
    fun aGreetingUnderItGoesOnAndIsWhatComesBack() {
        tell("0701", "103a241a", "093a241a", "010101", "010201")
        loan.ask(Cue.LISTENING, t, 9)
        var feet = ""
        for (i in 1..8) {
            feet += tell("10ff00%02x".format(i), "0900ff%02x".format(i), "01010$i", "01020${minOf(i, 4)}").split(" ").filter { it.startsWith("09") || it.startsWith("01020") }.joinToString(" ")
            run(300)
        }
        assertEquals("", feet)
        loan.done(Cue.LISTENING)
        assertEquals("00ff08" to 4, shows(run(), "fff4e6", 5))
    }

    @Test
    fun itNeverMovesMoreThanOnceThereAndOnceBack() {
        // watched as a level: up or down in one go, whatever it starts from
        for (own in 0..9) for (most in 1..9) {
            val l = Loan()
            for (s in listOf("0701", "090000ff", "01020$own")) f(s).let { l.pass(LightRules.kindOf(it)!!, it) }
            var now = 0L
            l.ask(Cue.LISTENING, now, most)
            val seen = ArrayList<Int>().apply { add(own) }
            fun go() {
                while (true) {
                    val w = l.wait(now) ?: break
                    if (w > Loan.STEP_MS) break
                    now += w
                    l.next(now).lastOrNull { it.first == Kind.BRIGHT_REAR }?.let { seen += String(it.second)[6].digitToInt() }
                }
            }
            go()
            assertEquals(minOf(5, most), seen.last())
            assertTrue("$seen", seen.zipWithNext().all { (a, b) -> if (own <= minOf(5, most)) b >= a else b <= a })
            val there = seen.size
            l.done(Cue.LISTENING)
            go()
            assertEquals(own, seen.last())
            assertTrue("$seen", seen.drop(there - 1).zipWithNext().all { (a, b) -> if (own >= minOf(5, most)) b >= a else b <= a })
        }
    }
}
