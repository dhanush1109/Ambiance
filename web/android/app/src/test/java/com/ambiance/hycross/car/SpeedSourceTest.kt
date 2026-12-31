package com.ambiance.hycross.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedSourceTest {
    private val s = SpeedSource()

    @Test
    fun aCarThatGivesItsSpeedIsBelieved() {
        s.phone(12f, 0)
        s.car(13f)
        assertFalse(s.needsPhone)
        assertEquals(13f, s.at(100), 0f)
        assertEquals("a steady speed is not said again", 13f, s.at(600_000), 0f)
        s.car(0f)
        assertEquals("it stopped", 0f, s.at(700_000), 0f)
    }

    @Test
    fun withoutOneThePhoneIs() {
        assertTrue(s.at(0).isNaN())
        s.phone(16.7f, 1_000)
        assertEquals(16.7f, s.at(2_000), 0f)
        s.phone(0.5f, 3_000)
        assertEquals("a parked phone wanders", 0f, s.at(3_000), 0f)
    }

    @Test
    fun aZeroThatNeverMovesIsNotBelieved() {
        s.car(0f)
        assertEquals(0f, s.at(0), 0f)
        for (t in 1..3) s.phone(14f, t * 1_000L)
        assertEquals(14f, s.at(3_500), 0f)
        s.car(0f) // it says so again
        assertEquals(14f, s.at(3_600), 0f)
        assertTrue("in a tunnel: nobody knows", s.at(20_000).isNaN())
        s.car(12f) // it does work after all
        assertEquals(12f, s.at(20_100), 0f)
    }

    @Test
    fun aCarStandingInTrafficIsNoLiar() {
        s.car(0f)
        s.phone(0.3f, 1_000)
        assertEquals(0f, s.at(1_000), 0f)
        assertEquals("the phone lost its GPS", 0f, s.at(60_000), 0f)
    }

    @Test
    fun metresBetweenTwoPlaces() {
        assertEquals(111_195.0, SpeedSource.metres(50.0, 10.0, 51.0, 10.0), 50.0)
        assertEquals(16.7, SpeedSource.metres(50.0, 10.0, 50.00015, 10.0), 0.1)
    }
}
