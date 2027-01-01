package com.ambiance.hycross.lights

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Random

/**
 * Thousands of made-up drives, each played twice: once with signs at the feet, once without. Whatever happened on the way, once the
 * last sign is over the cabin looks as if there had never been one. And while one is there, the front never shows it.
 */
class LoanDrivesTest {
    /** What someone in the car sees: what the controller makes of each command. */
    private class Lamps {
        var on = false; var front = "ffffff"; var rear = "ffffff"; var f = 5; var r = 5; var effect = ""
        fun hear(s: String) = when {
            s == "0701" || s == "0700" -> on = s == "0701"
            s == "040501" || s == "040500" -> effect = if (s == "040501") "mic" else if (effect == "mic") "" else effect
            s.length == 6 && s.startsWith("04") -> effect = s
            s.startsWith("06") -> { front = s.substring(2); rear = front; effect = "" }
            s.startsWith("10") -> { front = s.substring(2); effect = "" }
            s.startsWith("09") -> { rear = s.substring(2); effect = "" }
            s.startsWith("02000") -> { f = s.last().digitToInt(); r = f }
            s.startsWith("01010") -> f = s.last().digitToInt()
            s.startsWith("01020") -> r = s.last().digitToInt()
            else -> {}
        }
        override fun toString() = if (!on) "off" else if (effect.isNotEmpty()) "$effect $f$r" else "$front@$f $rear@$r"
        fun frontOnly() = if (!on) "off" else if (effect.isNotEmpty()) effect else "$front@$f"
    }

    /** The link as LightsLink has it, as far as its queue goes. */
    private class Link(private val signs: Boolean) {
        val lamps = Lamps()
        val loan = Loan()
        private val queue = SendQueue()
        private val shown = Shown()
        private val repeat = Repeat()
        private var quietSince = 0L
        private var due = -1L
        var linked = true
        var music = false
        var now = 0L

        private fun kind(s: String) = LightRules.kindOf("<$s>".toByteArray())!!

        private fun put(s: String) { for ((k, f) in loan.pass(kind(s), "<$s>".toByteArray())) queue.put(k, f) }

        fun told(s: String, byMusic: Boolean) {
            if (byMusic && !linked) return // Music Sync speaks only to lights that are there
            if (!byMusic) shown.note(kind(s), "<$s>".toByteArray())
            put(s)
        }

        private fun fade() {
            for ((k, f) in loan.next(now)) queue.put(k, f)
            due = loan.wait(now)?.let { now + it } ?: -1L
        }

        fun ask(c: Cue, most: Int) { if (signs && linked && loan.ask(c, now, most)) fade() }
        fun done(c: Cue) { if (signs) { loan.done(c); fade() } }
        fun hand() { if (signs) for ((k, f) in loan.handsOn()) queue.put(k, f) }

        /** One command goes out every 40 ms, and what has been said is said once more when all is quiet. */
        fun pass(ms: Long) {
            val end = now + ms
            while (now < end) {
                now += 40
                if (due in 0..now) fade()
                if (!linked) continue
                val next = queue.poll()
                if (next != null) {
                    lamps.hear(String(next.second).trim('<', '>'))
                    if (music) repeat.clear() else repeat.sent(next.first, next.second)
                    quietSince = now
                } else if (now - quietSince >= 350) {
                    for ((k, f) in repeat.take()) queue.put(k, f)
                    quietSince = now
                }
            }
        }

        fun drop(forgets: Boolean) {
            if (!linked) return
            linked = false
            if (loan.lost()) queue.forget(Kind.COLOUR_REAR, Kind.BRIGHT_REAR)
            due = -1L
            repeat.clear()
            if (forgets) { lamps.on = false; lamps.front = "ffffff"; lamps.rear = "ffffff"; lamps.f = 5; lamps.r = 5; lamps.effect = "" }
        }

        fun open() {
            if (linked) return
            linked = true
            if (music) return // it paints for itself
            val since = generateSequence { queue.poll() }.toList()
            for ((_, f) in shown.again()) put(String(f).trim('<', '>'))
            for ((k, f) in since) queue.put(k, f)
        }
    }

    @Test
    fun whateverHappensTheCabinIsLeftAsIfThereHadBeenNoSign() {
        var signsSeen = 0
        for (seed in 1L..6_000L) {
            val roll = Random(seed)
            val with = Link(true)
            val without = Link(false)
            val both = listOf(with, without)
            val story = ArrayList<String>()
            fun colour() = "%06x".format(roll.nextInt(0x1000000))
            fun both(what: String, does: Link.() -> Unit) { story += "${with.now} $what"; both.forEach(does) }
            fun tell(byMusic: Boolean, vararg frames: String) = both((if (byMusic) "music " else "hand ") + frames.joinToString(" ")) { for (s in frames) told(s, byMusic); if (!byMusic) hand() }
            fun look() = arrayOf("10${colour()}", "01010${roll.nextInt(10)}", "09${colour()}", "01020${roll.nextInt(10)}")
            fun paint() = arrayOf("0701", *look())

            tell(false, *paint())
            repeat(3 + roll.nextInt(25)) {
                val music = with.music
                when (roll.nextInt(18)) {
                    0, 1, 2 -> Cue.entries[roll.nextInt(2)].let { c -> val most = 1 + roll.nextInt(9); both("ask $c, at most $most") { ask(c, most) } }
                    3, 4 -> Cue.entries[roll.nextInt(2)].let { c -> both("done $c") { done(c) } }
                    5 -> if (music) tell(true, "09${colour()}") else tell(false, "09${colour()}")
                    6 -> if (music) tell(true, "10${colour()}", "01010${roll.nextInt(10)}") else tell(false, "10${colour()}")
                    7 -> if (!music) tell(false, "01020${roll.nextInt(10)}") else tell(true, "01020${roll.nextInt(10)}")
                    8 -> if (!music) tell(false, "06${colour()}", "02000${roll.nextInt(10)}")
                    9 -> if (!music) tell(false, "0400%02x".format(1 + roll.nextInt(20)))
                    10 -> if (!music) tell(false, "0700")
                    11 -> if (!music) tell(false, *paint())
                    12 -> if (!music) tell(false, "040501")
                    13 -> { val f = roll.nextBoolean(); both("the link drops" + if (f) ", and its power" else "") { drop(f) } }
                    14 -> { both("linked again") { open() }; if (music) tell(true, "0701", *look()) }
                    15 -> if (with.linked && !music) { both("music on") { this.music = true }; tell(true, "0701", *look()) }
                    16 -> if (music) { both("music off") { this.music = false }; tell(false, *paint()) }
                    else -> {}
                }
                val ms = longArrayOf(0, 40, 80, 200, 400, 900, 3_000, 80_000)[roll.nextInt(8)]
                both("$ms ms") { pass(ms) }
                if (with.loan.lent) signsSeen++
                if (ms >= 900 && with.linked) assertEquals("the front, seed $seed: $story", without.lamps.frontOnly(), with.lamps.frontOnly())
            }
            both("linked at the end") { open() }
            if (with.music) tell(true, "0701", *look())
            both("all signs over") { for (c in Cue.entries) done(c) }
            both("4 s") { pass(4_000) }
            assertEquals("seed $seed: ${story.joinToString("; ")}", without.lamps.toString(), with.lamps.toString())
        }
        assert(signsSeen > 5_000) { "only $signsSeen moments with a sign" }
    }
}
