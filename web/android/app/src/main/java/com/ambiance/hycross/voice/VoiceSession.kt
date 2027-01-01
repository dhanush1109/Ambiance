package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.cabin.Scene
import com.ambiance.hycross.voice.VoiceState.Phase
import com.ambiance.hycross.voice.VoiceState.Teach
import com.ambiance.hycross.voice.VoiceState.Trouble
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Whoever hears for a [VoiceSession]: the phone ([PhoneEars]), or a test. Asked, and answers, on the main thread. */
interface VoiceEars {
    /** Listen for one wish in [lang] ("en-IN", "hi-IN"). It ends with what was heard or with a trouble, once. */
    fun listen(lang: String, to: Ears.Listener)

    /** The same recording once more, read in another language. */
    fun again(lang: String, to: Ears.Listener)

    fun stop()

    /** Someone is on the phone. */
    val inCall: Boolean

    fun languages(told: (Languages) -> Unit)

    /** Have Android fetch a language for good; it asks the owner first. */
    fun fetch(lang: String, told: (ok: Boolean) -> Unit)
}

/** [here]: this phone can listen without internet at all. [ready] it can hear now, [possible] after a download. */
data class Languages(val here: Boolean, val ready: List<String>, val possible: List<String>)

/** What the sheet shows. */
data class VoiceState(
    /** When it closes, the rest stays as it was: the sheet leaves with what it showed. */
    val open: Boolean = false,
    val phase: Phase = Phase.READY,
    /** How loud it is, 0–1, while it listens. */
    val level: Float = 0f,
    /** What was heard so far, or typed. */
    val text: String = "",
    /** With DONE: what was done, or why it was not ([failed]). */
    val reply: String = "",
    val failed: Boolean = false,
    /** With UNSURE: what it may have been. A tap on one goes to [VoiceSession.pick]. */
    val choices: List<Choice> = emptyList(),
    /** With TROUBLE. */
    val why: Trouble? = null,
    /** Null until the phone has said. */
    val can: Languages? = null,
    /** A question of its own, asked with the sheet closed. The answer goes to [VoiceSession.answerTeach]. */
    val teach: Teach? = null,
) {
    /** Someone is being listened to, or what they said is still being read. */
    val hears: Boolean get() = open && (phase == Phase.LISTENING || phase == Phase.THINKING)

    enum class Phase {
        /** Tap and speak, or type. */
        READY,
        LISTENING,
        /** Reading it again in the other language. */
        THINKING,
        DONE,
        UNSURE,
        TROUBLE,
        /** Show what can be said. */
        HELP,
    }

    /** Why it could not hear. */
    enum class Trouble(internal val why: String) {
        PERMISSION(Ears.NO_PERMISSION),
        /** Another app or a call has it. */
        MICROPHONE(Ears.NO_MICROPHONE),
        /** Nobody spoke. */
        NOTHING(Ears.NO_SPEECH),
        /** Its offline speech is missing: see [can]. */
        LANGUAGE(Ears.NO_LANGUAGE),
        /** This phone cannot listen without internet. Typing works. */
        UNSUPPORTED(Ears.NOT_HERE),
        FAILED(Ears.FAILED),
    }

    /** "Show this look when you say [text]?" [all]: the same words as each language heard them. */
    data class Teach(val text: String, val all: List<String>, val look: Scene)
}

/** What the fingers feel of it. */
enum class Buzz { TAP, SUCCESS, ERROR }

/**
 * Telling the lights what to do, by voice or by typing: web/src/services/voice.js, without what is only for the car's
 * screen.
 *
 * [ears] record one wish and write it down, on the phone, with no internet. [Understanding] makes sense of it and [Act]
 * does it. A wish may be in English or Hindi: when one language makes no sense of it, the same recording is read in the
 * other, so nobody has to say which they speak or say it twice.
 *
 * One for the app, on the main thread, and [scope] too. The song is held back while someone speaks: [Ears] sees to that.
 *
 * [saved]: the owner's own looks. [language]: the page's setting voiceLanguage, [BOTH] or one of [LANGUAGES]. [stay]: how
 * long something stays that goes away by itself, for a phone that is asked for more time (Accessibility, "Time to take action").
 */
class VoiceSession(
    private val scope: CoroutineScope,
    private val ears: VoiceEars,
    private val hands: LightHands,
    private val phrases: Phrases,
    private val saved: () -> List<SavedLook>,
    private val language: () -> String = { BOTH },
    private val buzz: (Buzz) -> Unit = {},
    private val stay: (Long) -> Long = { it },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(VoiceState())
    val state: StateFlow<VoiceState> = _state.asStateFlow()

    private val act = Act(hands)
    private var last = Last()
    private var first: String? = null // the language that made sense last time
    private var turn: Turn? = null
    private var missed: Missed? = null
    private var closing: Job? = null
    private var opening: Job? = null
    private var asking: Job? = null

    /** One wish, from the first word to what is made of it. [byItself]: nobody tapped, so no fuss when nothing is said. */
    private class Turn(var other: String?, val byItself: Boolean, val twice: Boolean) {
        var best: Heard? = null
    }

    /** [all]: as each language heard it, so a phrase that is taught is known in either. */
    private class Heard(val wish: Understood, val lang: String?, val all: List<String>)

    private class Missed(val text: String, val all: List<String>, val at: Long)

    private fun put(change: VoiceState.() -> VoiceState) = _state.update(change)

    /** The sheet, afresh. */
    private fun sheet(phase: Phase, why: Trouble? = null) {
        put { VoiceState(open = true, phase = phase, why = why, can = can) }
        scope.launch(Dispatchers.Default) { Understanding.prepare() }
    }

    // -------------------------------------------------------------- the ways in

    /** Once, as the app starts: which languages the phone can hear. */
    fun start() = ears.languages { can -> put { copy(can = can) } }

    /** The microphone button, here and on the sheet: listen, or stop listening. */
    fun talk() {
        if (state.value.hears) close()
        else listen(byItself = false)
    }

    /** The sheet, with nothing said yet: to type. */
    fun open() {
        begin()
        sheet(Phase.READY)
    }

    /** The sheet was put away. */
    fun close() {
        stop()
        put { copy(open = false, level = 0f) }
    }

    /** Typed instead of spoken. */
    fun type(text: String) {
        if (text.isBlank()) return
        open()
        settle(Heard(Understanding.understand(text, context()), null, listOf(text.trim())), byItself = false)
    }

    /** One of the things it might have been, tapped. It is remembered: next time it is done at once. */
    fun pick(choice: Choice) {
        val text = state.value.text
        begin()
        // only what a look can hold: "dimmer" is not this look, and "follow the music" is none
        if (perform(choice) && text.isNotEmpty() && choice.did.all { it.isLook }) phrases.teach(text, hands.now())
    }

    /**
     * Ambiance was opened by someone who means to speak ("Hey Google, open Ambiance"), and its opening is over: listen for
     * one wish with no tap. For those who asked for that in the settings, and never during a call. A touch in the meantime
     * is what they want instead ([touched]), and if nobody speaks it goes away without a word.
     */
    fun openedByVoice() {
        opening?.cancel()
        if (ears.inCall) return
        opening = scope.launch {
            delay(SAYING_MS)
            opening = null
            if (!state.value.open) listen(byItself = true)
        }
    }

    /** The screen was touched, anywhere. */
    fun touched() {
        opening?.cancel()
        opening = null
    }

    /** Ambiance left the front (onStop): nothing listens from behind. */
    fun left() {
        touched()
        if (turn != null) close()
    }

    /**
     * A look was chosen by hand, on any screen. Soon after a wish that was not understood it is probably what was meant:
     * ask, once, whether to remember it.
     */
    fun chosenByHand() {
        val m = missed ?: return
        if (clock() - m.at > TEACH_MS || m.text.isEmpty()) {
            missed = null
            return
        }
        if (state.value.open && state.value.phase == Phase.UNSURE) close() // it has its answer
        asking?.cancel()
        asking = scope.launch {
            delay(CHOOSING_MS) // the finger may still be on its way
            missed = null
            if (state.value.open) return@launch
            put { copy(teach = Teach(m.text, m.all, hands.now())) }
            delay(stay(ASKED_MS)) // a question nobody answers is a no
            put { copy(teach = null) }
        }
    }

    fun answerTeach(yes: Boolean) {
        val t = state.value.teach ?: return
        asking?.cancel()
        put { copy(teach = null) }
        if (yes) for (text in t.all) phrases.teach(text, t.look)
    }

    /** Ask Android to fetch [lang] for offline use. False when it would not. */
    suspend fun fetchLanguage(lang: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        ears.fetch(lang) { ok ->
            answer.complete(ok) // Android may say so twice: taken on, and there
            start()
        }
        return answer.await()
    }

    // ---------------------------------------------------------------- listening

    /** Whatever the sheet was at is over. */
    private fun stop() {
        closing?.cancel()
        touched()
        if (turn == null) return
        turn = null
        ears.stop()
    }

    /** Something new is asked: the question about an older wish is out of date, too. */
    private fun begin() {
        stop()
        if (asking?.isActive != true) return
        asking?.cancel()
        missed = null
        put { copy(teach = null) }
    }

    /** The languages to try, best first: the chosen one, or both with the one that worked last in front. */
    private fun languages(): List<String> {
        val want = language()
        val ready = state.value.can?.ready.orEmpty()
        val list = if (want in LANGUAGES) listOf(want) else (listOfNotNull(first) + LANGUAGES).distinct()
        return list.filter { ready.isEmpty() || it in ready }
    }

    private fun listen(byItself: Boolean, twice: Boolean = false) {
        begin()
        val langs = languages()
        val lang = langs.firstOrNull() ?: return sheet(Phase.TROUBLE, Trouble.LANGUAGE)
        if (!byItself) buzz(Buzz.TAP)
        sheet(Phase.LISTENING)
        val t = Turn(langs.getOrNull(1), byItself, twice)
        turn = t
        ears.listen(lang, listener(t))
    }

    /** What comes of [t], as long as it is the wish being listened to. */
    private fun listener(t: Turn) = object : Ears.Listener {
        override fun onListening() {}

        override fun onLevel(level: Float) {
            if (turn === t) put { copy(level = level) }
        }

        override fun onPartial(text: String) {
            if (turn === t) put { copy(text = text) }
        }

        override fun onHeard(guesses: List<String>, lang: String) {
            if (turn === t) make(t, guesses, lang)
        }

        override fun onTrouble(why: String) {
            if (turn === t) trouble(t, why)
        }
    }

    private fun trouble(t: Turn, why: String) {
        if (why == Ears.STOPPED) {
            // the other screen is being spoken to: nobody is listening here
            turn = null
            return close()
        }
        // the second language has nothing to say about it: what the first made of it stands
        t.best?.let { return settle(it, t.byItself) }
        turn = null
        val trouble = Trouble.entries.find { it.why == why } ?: Trouble.FAILED
        if (t.byItself && trouble != Trouble.PERMISSION && trouble != Trouble.LANGUAGE) close() else sorry(trouble)
    }

    private fun sorry(why: Trouble) {
        buzz(Buzz.ERROR)
        put { copy(phase = Phase.TROUBLE, why = why, level = 0f) }
    }

    private fun make(t: Turn, guesses: List<String>, lang: String) {
        if (t.byItself && !t.twice && guesses.any { SAYING.matches(it.trim()) }) return listen(byItself = true, twice = true)
        val r = Understanding.understand(guesses, context())
        val all = (t.best?.all.orEmpty() + r.text.trim()).filter { it.isNotEmpty() }
        val before = t.best
        val best =
            if (before == null || r.sure >= Understanding.SURE || r.sure > before.wish.sure + 0.1) Heard(r, lang, all)
            else Heard(before.wish, before.lang, all)
        val other = t.other
        if (r.sure >= Understanding.SURE || other == null) return settle(best, t.byItself)
        t.best = best
        t.other = null
        put { copy(phase = Phase.THINKING, level = 0f, text = best.wish.text.trim().ifEmpty { text }) }
        ears.again(other, listener(t))
    }

    private fun context() = WishContext(hands.now(), last, saved(), phrases.taught())

    // ------------------------------------------------------------- and doing it

    private fun settle(heard: Heard, byItself: Boolean) {
        turn = null
        val wish = heard.wish
        val text = wish.text.trim()
        val sure = wish.sure >= Understanding.SURE && wish.did.isNotEmpty()
        if (byItself && !sure) return close() // people talk in cars, and it was not to the lights
        if (text.isEmpty()) return sorry(Trouble.NOTHING) // a noise, and no words in either language
        put { copy(level = 0f, text = text) }
        if (Action.Help in wish.did) return put { copy(phase = Phase.HELP) }
        if (!sure) {
            buzz(Buzz.ERROR)
            missed = Missed(text, heard.all, clock())
            return put { copy(phase = Phase.UNSURE, choices = wish.choices, reply = "") }
        }
        if (heard.lang != null) first = heard.lang
        perform(Choice(wish.did, wish.say))
    }

    /** Do it, say so, and put the sheet away. False when it could not be done: then it says why. */
    private fun perform(wish: Choice): Boolean {
        missed = null
        var done = true
        val reply = try {
            act.act(wish.did, wish.say)
        } catch (e: CannotDo) {
            done = false
            e.message
        } catch (e: Exception) {
            e.printStackTrace() // into Android's log
            done = false
            "That did not work"
        }
        if (done) last = Understanding.remember(wish.did)
        buzz(if (done) Buzz.SUCCESS else Buzz.ERROR)
        put { copy(phase = Phase.DONE, failed = !done, reply = reply) }
        closing = scope.launch {
            delay(stay(if (done) DONE_MS else MISSED_MS))
            close()
        }
        return done
    }

    private val Action.isLook
        get() = this is Action.Colour || this is Action.Mood || this is Action.Saved || this is Action.Take || this is Action.Run

    companion object {
        /** The page's word for "English and Hindi". */
        const val BOTH = "both"
        val LANGUAGES = listOf("en-IN", "hi-IN")

        /** How long an answer stays before the sheet closes by itself. */
        private const val DONE_MS = 1_700L
        private const val MISSED_MS = 2_600L
        /** Opened by voice, Google says that it opens Ambiance: listening starts when it has. */
        private const val SAYING_MS = 1_500L
        /** ... and if it had not, those words are not a wish. */
        private val SAYING = Regex(
            "(ok(ay)?|sure|all ?right|got it)?[\\s,.]*(opening|open|launching|starting)( the| up)?( app)? ambi[A-Za-z0-9_]*( app)?[^A-Za-z0-9_]*",
            RegexOption.IGNORE_CASE,
        )
        /** A look chosen by hand this soon after a miss is probably what was meant. */
        private const val TEACH_MS = 45_000L
        private const val CHOOSING_MS = 1_500L
        /** How long the question stays. */
        private const val ASKED_MS = 9_000L
    }
}
