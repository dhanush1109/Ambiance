package com.ambiance.hycross.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The drive report: a minute in a line, and only the last drives. */
class DriveTest {
    @Test
    fun aMinuteWithMapsInFrontForHalfOfIt() {
        val t = Tally()
        t.begin(1_000)
        t.screen(true, 1_000)
        repeat(29) { t.speed() }
        t.screen(false, 31_000)
        assertEquals("Ambiance in front 30 s, 29 speeds; another app in front 30 s, 0 speeds", t.take(61_000))
        t.speed()
        assertEquals("it goes on from where it was", "another app in front 60 s, 1 speeds", t.take(121_000))
    }

    @Test
    fun whatIsOnTheScreenBeforeTheFirstMinuteCounts() {
        val t = Tally()
        t.screen(true, 5_000) // Ambiance was there before the car was told of
        t.begin(9_000)
        assertEquals("Ambiance in front 60 s, 0 speeds", t.take(69_000))
    }

    @Test
    fun nothingAtAllIsNoLine() {
        val t = Tally()
        t.begin(1_000)
        assertEquals("", t.take(1_200))
    }

    private fun drive(n: Int) = "== $n Jan 2027, 08:00:00: the car connected\n08:01:00  one\n08:02:00  two ${"x".repeat(40)}\n"

    @Test
    fun onlyTheLastDrivesAreKept() {
        val all = (1..5).joinToString("") { drive(it) }
        assertEquals(drive(4) + drive(5), Drives.trim(all, 2, 10_000))
        assertEquals(drive(1), Drives.trim(drive(1), 2, 10_000))
        assertEquals("", Drives.trim("", 2, 10_000))
    }

    @Test
    fun aDriveThatNeverEndsLosesItsOldestLines() {
        val long = drive(1) + (1..500).joinToString("") { "08:03:00  line $it\n" }
        val kept = Drives.trim(long, 3, 1_000)
        assertTrue(kept.length <= 1_000)
        assertTrue(kept.startsWith("08:03:00  line "))
        assertTrue(kept.endsWith("line 500\n"))
    }
}
