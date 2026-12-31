package com.ambiance.hycross.sound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What AutoEQ's answers mean to Ambiance. */
class AutoEqTest {
    private val rock = mapOf("v" to 1, "ready" to true, "on" to true, "works" to true, "status" to "Working on Spotify", "sound" to "Rock")
    private fun read(vararg other: Pair<String, Any?>) = AutoEq.Now.of((rock + other)::get)

    @Test fun saysHowItStands() {
        assertEquals(AutoEq.Now(here = true, on = true, works = true, status = "Working on Spotify", sound = "Rock"), read())
        val page = read()!!.json() // what the page gets (services/autoEq.js)
        assertEquals(setOf("here", "on", "works", "status", "sound"), page.keys().asSequence().toSet())
        assertEquals("Rock", page.getString("sound"))
        assertTrue(page.getBoolean("works"))
    }

    @Test fun isNoAnswerBeforeItHasReadItsSettings() {
        assertNull(read("ready" to false))
        assertNull(read("ready" to null))
    }

    @Test fun isNoAnswerFromSomethingElse() {
        assertNull(AutoEq.Now.of { null })
        assertNull(read("v" to 0))
        assertNull(read("v" to "1"))
    }

    @Test fun aLaterAgreementStillSaysTheseThings() = assertEquals("Rock", read("v" to 2, "more" to 5)!!.sound)

    @Test fun switchedOffOrWaitingItShapesNothing() {
        read("on" to false, "status" to "Switched off")!!.let {
            assertTrue(it.here)
            assertFalse(it.works)
            assertEquals("", it.sound)
            assertEquals("Switched off", it.status)
        }
        assertEquals("", read("works" to false, "status" to "Waiting for the car")!!.sound)
    }

    @Test fun oddTextDoesNoHarm() {
        assertEquals("", read("status" to 7)!!.status)
        assertEquals("", read("sound" to null)!!.sound)
        assertEquals(90, read("status" to "x".repeat(5_000))!!.status.length)
    }

    @Test fun notHereUntilItAnswers() = assertFalse(AutoEq.Now().here)
}
