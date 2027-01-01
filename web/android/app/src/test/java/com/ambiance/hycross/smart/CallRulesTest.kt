package com.ambiance.hycross.smart

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a call is worth a light at the feet, by nothing but the mode the phone's sound is in. */
class CallRulesTest {
    private val rules = CallRules()

    @Test
    fun itRingsIsTakenAndIsOver() {
        assertFalse(rules.due(AudioManager.MODE_NORMAL, 0))
        assertTrue(rules.due(AudioManager.MODE_RINGTONE, 1_000))
        assertTrue(rules.due(AudioManager.MODE_IN_CALL, 9_000))
        assertTrue("for as long as it lasts", rules.due(AudioManager.MODE_IN_CALL, 3_600_000))
        assertFalse(rules.due(AudioManager.MODE_NORMAL, 3_601_000))
        assertNull("nothing to look for", rules.again(AudioManager.MODE_NORMAL, 3_601_000))
    }

    @Test
    fun aPhoneThatIsLeftRingingIsNotLitForEver() {
        assertTrue(rules.due(AudioManager.MODE_RINGTONE, 1_000))
        assertEquals(CallRules.RINGS_MS - 9_000, rules.again(AudioManager.MODE_RINGTONE, 10_000))
        assertTrue(rules.due(AudioManager.MODE_RINGTONE, 1_000 + CallRules.RINGS_MS - 1))
        assertFalse(rules.due(AudioManager.MODE_RINGTONE, 1_000 + CallRules.RINGS_MS))
        assertNull(rules.again(AudioManager.MODE_RINGTONE, 1_000 + CallRules.RINGS_MS))
        assertTrue("the next one is", rules.due(AudioManager.MODE_NORMAL, 70_000).not() && rules.due(AudioManager.MODE_RINGTONE, 71_000))
    }

    @Test
    fun anAssistantThatSpeaksForAMomentIsNoCall() {
        assertFalse(rules.due(AudioManager.MODE_IN_COMMUNICATION, 1_000))
        assertEquals(CallRules.SURE_MS, rules.again(AudioManager.MODE_IN_COMMUNICATION, 1_000))
        assertFalse(rules.due(AudioManager.MODE_NORMAL, 1_800))
        assertFalse("counted afresh", rules.due(AudioManager.MODE_IN_COMMUNICATION, 5_000))
        assertTrue(rules.due(AudioManager.MODE_IN_COMMUNICATION, 5_000 + CallRules.SURE_MS))
        assertTrue("and looked after: Android may not say that it is over", rules.again(AudioManager.MODE_IN_COMMUNICATION, 9_000)!! > 0)
    }
}
