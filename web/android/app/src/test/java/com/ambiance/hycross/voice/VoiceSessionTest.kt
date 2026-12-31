package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.voice.VoiceState.Phase
import com.ambiance.hycross.voice.VoiceState.Trouble
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From the microphone button to the lights and back to the sheet, with stand-ins for the phone and for the car. */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceSessionTest {
    /** A phone that hears what the test says. */
    private class FakeEars : VoiceEars {
        val asked = ArrayList<String>()
        var to: Ears.Listener? = null
        var can = Languages(true, VoiceSession.LANGUAGES, emptyList())
        var fetched: ((Boolean) -> Unit)? = null
        override var inCall = false

        override fun listen(lang: String, to: Ears.Listener) {
            asked += "listen $lang"
            this.to = to
            to.onListening()
        }

        override fun again(lang: String, to: Ears.Listener) {
            asked += "again $lang"
            this.to = to
        }

        override fun stop() {
            asked += "stop"
            to?.onTrouble(Ears.STOPPED)
        }

        override fun languages(told: (Languages) -> Unit) = told(can)
        override fun fetch(lang: String, told: (ok: Boolean) -> Unit) { fetched = told }
        fun hear(lang: String, vararg guesses: String) = to!!.onHeard(guesses.toList(), lang)
        fun fail(why: String) = to!!.onTrouble(why)
    }

    private val ears = FakeEars()
    private val hands = FakeHands()
    private val felt = ArrayList<Buzz>()
    private var kept: String? = null
    private val phrases = Phrases({ kept }, { kept = it })
    private var saved = emptyList<SavedLook>()
    private var language = VoiceSession.BOTH
    private var stay = { ms: Long -> ms }
    private lateinit var session: VoiceSession
    private val now get() = session.state.value

    private fun test(what: TestScope.() -> Unit) = runTest {
        session = VoiceSession(backgroundScope, ears, hands, phrases, { saved }, { language }, { felt += it }, { stay(it) }, { testScheduler.currentTime })
        session.start()
        what()
    }

    private fun TestScope.later(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** Tap, and say it. [hindi] is what the other language makes of the same sound, where it comes to that. */
    private fun speak(english: String, hindi: String? = null) {
        ears.asked.clear()
        hands.told.clear()
        session.talk()
        ears.hear("en-IN", english)
        if (hindi != null) ears.hear("hi-IN", hindi)
    }

    // ------------------------------------------------------------ said and done

    @Test
    fun doesWhatIsSaidSaysWhatItDidAndPutsItselfAway() = test {
        session.talk()
        assertEquals(Phase.LISTENING, now.phase)
        assertTrue(now.open)
        ears.to!!.onLevel(0.4f)
        ears.to!!.onPartial("front red")
        assertEquals(0.4f, now.level)
        assertEquals("front red", now.text)
        ears.hear("en-IN", "front red and handles green")
        assertEquals(listOf("FRONT #ff1a2e", "FEET #12e060"), hands.told)
        assertEquals(Phase.DONE, now.phase)
        assertEquals("Red, front · Green, handles & feet", now.reply)
        assertEquals("front red and handles green", now.text)
        assertEquals(0f, now.level)
        assertEquals(listOf("listen en-IN"), ears.asked)
        assertEquals(listOf(Buzz.TAP, Buzz.SUCCESS), felt)
        later(1_699)
        assertTrue(now.open)
        later(1)
        assertFalse(now.open)
        assertEquals("it leaves with its answer on it", listOf(Phase.DONE, "Red, front · Green, handles & feet"), listOf(now.phase, now.reply))
        session.open()
        assertEquals("and comes back without", listOf(Phase.READY, "", ""), listOf(now.phase, now.reply, now.text))
    }

    @Test
    fun readsTheSameRecordingInHindiAndStartsWithHindiNextTime() = test {
        session.talk()
        ears.hear("en-IN", "light nearly car though")
        assertEquals(Phase.THINKING, now.phase)
        assertEquals("light nearly car though", now.text)
        ears.hear("hi-IN", "लाइट नीली कर दो", "लाइक नीली कर दो")
        assertEquals(listOf("listen en-IN", "again hi-IN"), ears.asked)
        assertEquals(listOf("ALL #1c55ff"), hands.told)
        ears.asked.clear()
        session.talk()
        ears.hear("hi-IN", "थोड़ा कम करो")
        assertEquals("Dimmer", now.reply)
        assertEquals(listOf("listen hi-IN"), ears.asked)
    }

    @Test
    fun takesTheLanguageThatMadeMoreSense() = test {
        speak("call my brother about the red car", "कॉल माय ब्रदर")
        assertEquals("neither: nothing is done", emptyList<String>(), hands.told)
        assertEquals("the first stands where the second is no better", "call my brother about the red car", now.text)
        // 0.56 and then 0.63: hardly better, but enough to be done, and the first was not
        speak("halka neela zxcv", "आगे लाल क्रिकेट")
        assertEquals(listOf("FRONT #ff1a2e"), hands.told)
    }

    @Test
    fun letsTheFirstLanguageStandWhenTheSecondHearsNothing() = test {
        speak("dep red")
        assertEquals(Phase.THINKING, now.phase)
        ears.fail(Ears.FAILED)
        assertEquals(Phase.UNSURE, now.phase)
        assertEquals("dep red", now.text)
        assertEquals(listOf("Red"), now.choices.map { it.say })
    }

    @Test
    fun keepsToTheLanguagesThatAreChosenAndThere() = test {
        language = "hi-IN"
        session.talk()
        ears.hear("hi-IN", "कल मौसम")
        assertEquals(listOf("listen hi-IN"), ears.asked)
        assertEquals(Phase.UNSURE, now.phase)

        language = VoiceSession.BOTH
        ears.can = Languages(true, listOf("hi-IN"), listOf("en-IN"))
        session.start()
        ears.asked.clear()
        session.talk()
        assertEquals("only Hindi is there", listOf("listen hi-IN"), ears.asked)
        session.close()

        language = "en-IN"
        ears.asked.clear()
        session.talk()
        assertEquals(emptyList<String>(), ears.asked)
        assertEquals(Phase.TROUBLE, now.phase)
        assertEquals(Trouble.LANGUAGE, now.why)
        assertEquals(listOf("en-IN"), now.can!!.possible)
    }

    @Test
    fun buildsOnWhatWasSaidBefore() = test {
        speak("a little dimmer")
        assertEquals(listOf("FRONT 5", "FEET 4"), hands.told)
        speak("a bit more")
        assertEquals(listOf("FRONT 4", "FEET 3"), hands.told)
        speak("front red")
        speak("the back too")
        assertEquals(listOf("FEET #ff1a2e"), hands.told)
        speak("go back")
        assertEquals("#445566", hands.scene.feet.hex)
    }

    @Test
    fun knowsTheOwnersOwnLooksByName() = test {
        saved = listOf(SavedLook("f1", "Red", Light("#000000", 1), Light("#000000", 1), null, 0))
        speak("red")
        assertEquals(listOf("saved f1"), hands.told)
        assertEquals("Red", now.reply)
    }

    @Test
    fun dimsTheMusicsLightRatherThanEndingIt() = test {
        speak("follow the music")
        assertTrue(hands.musicLeads)
        speak("too bright")
        assertTrue(hands.musicLeads)
        assertEquals(6, hands.musicLevel)
        assertEquals("Dimmer", now.reply)
    }

    @Test
    fun doesWhatIsTyped() = test {
        session.open()
        assertEquals(Phase.READY, now.phase)
        session.type("   ")
        assertEquals(Phase.READY, now.phase)
        session.type("aage laal peeche neela ")
        assertEquals(listOf("FRONT #ff1a2e", "FEET #1c55ff"), hands.told)
        assertEquals("aage laal peeche neela", now.text)
        assertEquals("nothing was listened to", emptyList<String>(), ears.asked)
        session.talk()
        session.type("blue")
        assertEquals("typing ends listening", listOf("listen en-IN", "stop"), ears.asked)
        assertEquals("Blue", now.reply)
    }

    @Test
    fun saysWhyWhenItCannotBeDone() = test {
        hands.fails = CannotDo("Allow Ambiance to see what is playing first")
        speak("follow the music")
        assertEquals(Phase.DONE, now.phase)
        assertTrue(now.failed)
        assertEquals("Allow Ambiance to see what is playing first", now.reply)
        assertEquals(Buzz.ERROR, felt.last())
        later(2_599)
        assertTrue("longer to read", now.open)
        later(1)
        assertFalse(now.open)
        hands.fails = IllegalStateException("gatt 133")
        speak("blue")
        assertEquals("nothing technical", "That did not work", now.reply)
        hands.fails = null
        speak("blue")
        assertFalse(now.failed)
    }

    @Test
    fun staysLongerForWhoNeedsIt() = test {
        stay = { 10_000 }
        speak("blue")
        later(9_999)
        assertTrue(now.open)
        later(1)
        assertFalse(now.open)
    }

    @Test
    fun showsWhatCanBeSaid() = test {
        speak("help")
        assertEquals(Phase.HELP, now.phase)
        later(60_000)
        assertTrue("until it is put away", now.open)
    }

    // ------------------------------------------------------- not heard, not sure

    @Test
    fun saysWhyItCannotHear() = test {
        for (why in Trouble.entries) {
            session.talk()
            ears.fail(why.why)
            assertEquals(Phase.TROUBLE, now.phase)
            assertEquals(why, now.why)
            assertEquals(Buzz.ERROR, felt.last())
        }
        session.talk()
        ears.fail("something new")
        assertEquals(Trouble.FAILED, now.why)
        later(60_000)
        assertTrue(now.open)
        speak("blue")
        assertNull("the next one starts afresh", now.why)
        assertEquals(Phase.DONE, now.phase)
    }

    @Test
    fun aNoiseWithNoWordsInItIsNothingHeard() = test {
        session.talk()
        ears.hear("en-IN")
        assertEquals(Phase.THINKING, now.phase)
        ears.hear("hi-IN")
        assertEquals(listOf(Phase.TROUBLE, Trouble.NOTHING), listOf(now.phase, now.why))
    }

    @Test
    fun putsItselfAwayWhenItIsCutOff() = test {
        session.talk()
        ears.fail(Ears.STOPPED)
        assertFalse("the car is being spoken to", now.open)
        assertEquals(listOf("listen en-IN"), ears.asked)
        session.talk()
        session.left()
        assertFalse(now.open)
        assertEquals(listOf("listen en-IN", "listen en-IN", "stop"), ears.asked)
        speak("blue")
        assertEquals("Blue", now.reply)
        session.left()
        assertTrue("an answer stays for its time", now.open)
    }

    @Test
    fun aSecondTapStopsListening() = test {
        session.talk()
        val old = ears.to!!
        session.talk()
        assertFalse(now.open)
        assertEquals(listOf("listen en-IN", "stop"), ears.asked)
        session.talk()
        old.onHeard(listOf("red"), "en-IN")
        old.onLevel(1f)
        old.onTrouble(Ears.STOPPED)
        assertEquals("what comes late is about the old one", emptyList<String>(), hands.told)
        assertEquals(Phase.LISTENING, now.phase)
        assertEquals(0f, now.level)
    }

    @Test
    fun aNewWishKeepsTheSheetOpen() = test {
        speak("blue")
        later(1_000)
        session.talk()
        later(5_000)
        assertTrue("the time of the last answer is over", now.open)
        assertEquals(Phase.LISTENING, now.phase)
        session.close()
        speak("blue")
        session.open()
        later(5_000)
        assertTrue(now.open)
    }

    @Test
    fun offersWhatItMayHaveBeenAndRemembersTheAnswer() = test {
        speak("purpel zxcv", "कल मौसम")
        assertEquals(Phase.UNSURE, now.phase)
        assertEquals(Buzz.ERROR, felt.last())
        assertEquals("Purple", now.choices.first().say)
        later(60_000)
        assertTrue("it waits for an answer", now.open)
        session.pick(now.choices.first())
        assertEquals(listOf("ALL #8a2bff"), hands.told)
        assertEquals("Purple", now.reply)
        speak("purpel zxcv")
        assertEquals("known by now", listOf("take #8a2bff #8a2bff"), hands.told)
        assertEquals("purpel zxcv", now.reply)
    }

    @Test
    fun remembersOnlyWhatALookCanHoldAndWhatWasDone() = test {
        speak("something else", "कुछ और बात")
        session.pick(Choice(listOf(Action.Bright(Part.ALL, by = -2)), "Dimmer"))
        assertEquals(listOf("FRONT 4", "FEET 3"), hands.told)
        assertNull("dimmer is not the look it led to", kept)
        speak("something else", "कुछ और बात")
        hands.fails = CannotDo("no")
        session.pick(Choice(listOf(Action.Colour(Part.ALL, "#1c55ff")), "Blue"))
        assertTrue(now.failed)
        assertNull(kept)
    }

    // -------------------------------------------------------------- put right by hand

    private fun TestScope.missAndChoose() {
        speak("nanis house", "नानी का घर")
        assertEquals(Phase.UNSURE, now.phase)
        session.close()
        later(10_000)
        hands.colour(Part.ALL, "#aabbcc")
        session.chosenByHand()
    }

    @Test
    fun isTaughtAPhraseByPuttingItRightByHand() = test {
        missAndChoose()
        later(1_000)
        session.chosenByHand() // still choosing
        later(1_499)
        assertNull(now.teach)
        later(1)
        assertEquals("as the language that made more of it wrote it", "नानी का घर", now.teach!!.text)
        assertFalse("a question of its own", now.open)
        session.answerTeach(true)
        assertNull(now.teach)
        hands.colour(Part.ALL, "#000001")
        speak("Nani’s house")
        assertEquals(listOf("take #aabbcc #aabbcc"), hands.told)
        assertEquals(setOf("nanis house", "नानी का घर"), phrases.taught().keys)
        speak("zxcv", "नानी का घर!")
        assertEquals("in either language", listOf("take #aabbcc #aabbcc"), hands.told)
    }

    @Test
    fun aLookChosenBesideTheSheetIsAnAnswerToo() = test {
        speak("nanis house", "नानी का घर")
        assertTrue(now.open)
        hands.colour(Part.ALL, "#aabbcc")
        session.chosenByHand()
        assertFalse(now.open)
        later(1_500)
        assertNotNull(now.teach)
    }

    @Test
    fun takesNoAnswerForANo() = test {
        missAndChoose()
        later(1_500)
        assertNotNull(now.teach)
        later(9_000)
        assertNull(now.teach)
        session.answerTeach(true) // too late
        assertNull(kept)
        session.chosenByHand()
        later(5_000)
        assertNull("asked once", now.teach)
        missAndChoose()
        later(1_500)
        session.answerTeach(false)
        assertNull(now.teach)
        assertNull(kept)
    }

    @Test
    fun asksOnlySoonAfterAMissAndNotWhileSomethingElseIsSaid() = test {
        session.chosenByHand()
        later(2_000)
        assertNull("nothing was missed", now.teach)

        speak("nanis house", "नानी का घर")
        session.close()
        later(45_001)
        session.chosenByHand()
        later(2_000)
        assertNull("too long ago", now.teach)

        missAndChoose()
        speak("blue")
        later(5_000)
        assertNull("said better meanwhile", now.teach)

        missAndChoose()
        later(1_500)
        session.talk()
        assertNull("the question gives way", now.teach)
        session.close()
        session.chosenByHand()
        later(5_000)
        assertNull(now.teach)
    }

    // -------------------------------------------------------------- opened by voice

    @Test
    fun listensAsItOpensOnceGoogleHasFinished() = test {
        session.openedByVoice()
        later(1_499)
        assertEquals(emptyList<String>(), ears.asked)
        later(1)
        assertEquals(listOf("listen en-IN"), ears.asked)
        assertTrue(now.open)
        assertEquals("nobody tapped", emptyList<Buzz>(), felt)
        ears.hear("en-IN", "make it blue")
        assertEquals(listOf("ALL #1c55ff"), hands.told)
        assertEquals(Phase.DONE, now.phase)
    }

    @Test
    fun leavesItToTheFingerThatTouchesFirst() = test {
        session.openedByVoice()
        later(500)
        session.touched()
        later(5_000)
        session.openedByVoice()
        session.left()
        later(5_000)
        session.openedByVoice()
        session.open()
        later(5_000)
        ears.inCall = true
        session.openedByVoice()
        later(5_000)
        assertEquals("touched, left, in use, on the phone", emptyList<String>(), ears.asked)
    }

    @Test
    fun goesAwayWithoutAWordWhenNobodySpeaksToIt() = test {
        for (nothing in listOf(Ears.NO_SPEECH, Ears.NO_MICROPHONE, Ears.FAILED)) {
            session.openedByVoice()
            later(1_500)
            ears.fail(nothing)
            assertFalse(now.open)
        }
        for ((english, hindi) in listOf("call my brother about the red car" to "कॉल माय ब्रदर", "can you help my brother with his homework" to "भाई का होमवर्क")) {
            session.openedByVoice()
            later(1_500)
            ears.hear("en-IN", english)
            ears.hear("hi-IN", hindi)
            assertFalse(english, now.open)
        }
        assertEquals(emptyList<Buzz>(), felt)
        assertEquals(emptyList<String>(), hands.told)
        session.chosenByHand()
        later(5_000)
        assertNull("and asks nothing about it later", now.teach)
    }

    @Test
    fun doesNotTakeGooglesOwnWordsForAWish() = test {
        for (google in listOf("opening ambience", "OK, opening Ambiance.", "Launching the app Ambiance", "open up ambiance app", "sure opening ambiance app")) {
            ears.asked.clear()
            session.openedByVoice()
            later(1_500)
            ears.hear("en-IN", google)
            assertEquals("$google: it listens once more", listOf("listen en-IN", "stop", "listen en-IN"), ears.asked)
            assertEquals(Phase.LISTENING, now.phase)
            session.close()
        }
        session.openedByVoice()
        later(1_500)
        ears.hear("en-IN", "opening ambience")
        ears.hear("en-IN", "make it green")
        assertEquals(listOf("ALL #12e060"), hands.told)
        ears.asked.clear()
        speak("open ambiance")
        assertEquals("said to the button it is what was said", listOf("listen en-IN", "again hi-IN"), ears.asked)
    }

    @Test
    fun saysSoWhenItMayNotListen() = test {
        session.openedByVoice()
        later(1_500)
        ears.fail(Ears.NO_PERMISSION)
        assertEquals(Trouble.PERMISSION, now.why)
        assertTrue(now.open)
    }

    // -------------------------------------------------------------- languages

    @Test
    fun fetchesALanguageAndLooksAgain() = test {
        ears.can = Languages(true, listOf("en-IN"), listOf("hi-IN"))
        session.start()
        val got = backgroundScope.async { session.fetchLanguage("hi-IN") }
        runCurrent()
        assertFalse(got.isCompleted)
        ears.fetched!!(true)
        ears.can = Languages(true, VoiceSession.LANGUAGES, emptyList())
        ears.fetched!!(true) // Android says so again when it has arrived
        runCurrent()
        assertTrue(got.isCompleted)
        assertEquals(VoiceSession.LANGUAGES, now.can!!.ready)
    }
}
