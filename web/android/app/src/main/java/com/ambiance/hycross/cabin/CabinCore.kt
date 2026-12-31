package com.ambiance.hycross.cabin

import com.ambiance.hycross.car.CardiFrames
import com.ambiance.hycross.lights.LightsLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.min
import kotlin.math.roundToInt

/** How the lights stand, for the screens. */
enum class Link {
    /** Nobody asks for them. */
    IDLE,
    CONNECTING,
    ON,
    /** Out of reach, or without power. Tried again by itself. */
    AWAY,
    /** Not to be seen: no power, out of reach, or another phone has them. */
    TAKEN,
    BLUETOOTH_OFF,
    NOT_ALLOWED,
}

/** What the lights are doing by themselves, at the app's hand. */
enum class Auto { NONE, WELCOME, DRIFT }

data class CabinState(
    /** False until what was saved has been read. */
    val ready: Boolean = false,
    val scene: Scene = Scene(),
    val link: Link = Link.IDLE,
    /** The lights answered that they do not take a command. */
    val refused: Boolean = false,
    /** The music has the lights. */
    val music: Boolean = false,
    val auto: Auto = Auto.NONE,
    val settings: Settings = Settings(),
    val looks: List<SavedLook> = emptyList(),
    /** There is a look before this one to go back to. */
    val canGoBack: Boolean = false,
) {
    /** The light of the moment, if the owner keeps it already. */
    fun kept(): SavedLook? = looks.firstOrNull { it.front == scene.front && it.feet == scene.feet && it.effect?.id == scene.effect?.id }
}

/**
 * The lights, for the screens on the phone: the one place that knows what they show and what may change it.
 *
 * Each call shows at once and is sent at once; the link ([LightsLink]) paces it, keeps the newest, and holds it until
 * the lights answer. The rules are version 1's (web/src/services/controller.js, cabin.js, chosenLook.js):
 *
 * - What someone chooses by hand is kept ("ambiance.chosen"), and nothing automatic is. It comes back at the next
 *   drive and after the music, and the car's screen follows it.
 * - Reaching for a control ends whatever runs by itself: the welcome, the drift, the music.
 * - A link that opens is left as it is, unless a new drive begins (the cabin is faded up, once) or something was
 *   chosen while there was none.
 *
 * Main thread only.
 */
class CabinCore(private val phone: Phone) {

    /** What the core needs from the phone, apart from it so that the rules can be tested without one. */
    interface Phone {
        fun send(frame: ByteArray)
        /** Hold the lights for the screens, or let them go. */
        fun want(on: Boolean)
        /** Try again now rather than when it is due. */
        fun retry()
        /** True once a drive, to whoever asks first. */
        fun claimWelcome(): Boolean
        fun read(key: String): String?
        fun write(key: String, value: String)
        fun clock(): Long
        /** Runs [what] in [ms]; the answer takes it back. */
        fun later(ms: Long, what: () -> Unit): () -> Unit
        /** The most automatic light may be now: front, handles and feet. */
        fun ceiling(): IntArray
        fun isDark(): Boolean
        fun dayTheme(): DayTheme
        fun musicIsOn(): Boolean
        fun music(on: Boolean)
        /** The commands for an effect and its speed. */
        fun effect(family: String, index: Int, speed: Int): List<ByteArray>
        fun speed(speed: Int): List<ByteArray>
    }

    private val shown = MutableStateFlow(CabinState())
    val state: StateFlow<CabinState> = shown.asStateFlow()
    private var now: CabinState
        get() = shown.value
        set(v) { shown.value = v }

    /** Told of every choice by hand, on whichever screen (voice/VoiceSession.chosenByHand). */
    var onHand: () -> Unit = {}

    private var inFront = false
    /** A control was touched, or "try again": the lights are wanted even where they are not reached for by themselves. */
    private var asked = false
    private var lastLink = -1
    /** Chosen while the lights were not there: sent whole when they are. */
    private var waiting = false
    /** The music let them go: the owner's look is to come back. */
    private var repaint = false
    private var driftWaits = false

    private var saving: (() -> Unit)? = null
    private var newest = 0L
    private val earlier = ArrayList<Scene>()

    private var running: (() -> Unit)? = null // takes the next step of the welcome or the drift back
    private var after: (() -> Unit)? = null
    private var dayClock: (() -> Unit)? = null
    private var touchedSinceLinked = false

    // ---------------------------------------------------------------- life --

    /** Read what is saved. The first thing, once. */
    fun begin() {
        now = now.copy(
            settings = Settings.read(phone.read(SETTINGS)), looks = LooksJson.read(phone.read(LOOKS)), music = phone.musicIsOn(), ready = true,
        )
        recall(news = false)
    }

    /** The screens can be seen, or no longer. */
    fun inFront(on: Boolean) {
        if (on == inFront) return
        inFront = on
        if (on) {
            musicIs(phone.musicIsOn())
            recall(news = true)
        } else {
            stop(Why.HIDDEN)
            if (saving != null) save()
            asked = false
        }
        hold()
    }

    /** Someone taps the state at the top: look for the lights now. */
    fun tryAgain() {
        if (now.music) return phone.retry()
        asked = true
        now = now.copy(link = if (now.link == Link.ON) Link.ON else Link.CONNECTING)
        hold()
        phone.retry()
    }

    private fun hold() = phone.want(inFront && !now.music && (now.settings.autoReconnect || asked))

    /** Something was saved elsewhere: the car's screen, the greeting, today's page. */
    fun savedElsewhere(key: String?) {
        when (key) {
            CHOSEN -> recall(news = true)
            LOOKS -> now = now.copy(looks = LooksJson.read(phone.read(LOOKS)))
            SETTINGS -> {
                val was = now.settings
                now = now.copy(settings = Settings.read(phone.read(SETTINGS)))
                if (was.autoReconnect != now.settings.autoReconnect) hold()
            }
        }
    }

    // ---------------------------------------------------------------- link --

    fun onLights(state: LightsLink.State, trouble: String?, link: Int) {
        val was = now.link
        val next = when (state) {
            LightsLink.State.READY -> Link.ON
            // it goes on trying by itself: "not there" stays until it is there, or it would flicker
            LightsLink.State.CONNECTING -> if (was == Link.AWAY || was == Link.TAKEN) was else Link.CONNECTING
            LightsLink.State.IDLE -> Link.IDLE
            LightsLink.State.FAILED -> when (trouble) {
                LightsLink.TAKEN -> Link.TAKEN
                LightsLink.BLUETOOTH_OFF -> Link.BLUETOOTH_OFF
                LightsLink.NOT_ALLOWED -> Link.NOT_ALLOWED
                else -> Link.AWAY
            }
        }
        now = now.copy(link = next, refused = next == Link.ON && trouble == LightsLink.REFUSED)
        if (next == Link.ON) {
            if (link == lastLink) return // told about again, no new one
            lastLink = link
            linked()
        } else if (was == Link.ON) {
            stop(Why.LINK_LOST)
            dayClock?.invoke()
            dayClock = null
        }
    }

    private fun linked() {
        if (now.music) return // the music paints
        touchedSinceLinked = false
        watchTheDay()
        if (waiting) {
            waiting = false
            repaint = false
            show()
            if (driftWaits) startDrift()
            return
        }
        recall(news = false) // the car's screen may have chosen since
        val fresh = phone.claimWelcome()
        val back = repaint
        repaint = false
        val s = now.settings
        val plain = now.scene.power && now.scene.effect == null
        if (fresh && s.welcomeAnimation && plain) welcome()
        else if (back || (fresh && s.restoreLastState)) show(auto = !back)
        if (fresh && s.timeOfDayTheme && plain) {
            // after the fade, not instead of it
            if (now.auto == Auto.WELCOME) after = ::theDay else theDay()
        }
        if (driftWaits) startDrift()
    }

    // ------------------------------------------------------------- by hand --

    /** On again after both parts were dimmed to nothing: with some light, or the button would seem to do nothing. */
    fun power(on: Boolean) {
        val s = now.scene
        if (on && s.front.level == 0 && s.feet.level == 0) return take(s.copy(power = true, front = s.front.copy(level = 5), feet = s.feet.copy(level = 5)))
        byHand({ it.copy(power = on) }) { phone.send(CardiFrames.power(on)) }
    }

    fun togglePower() = power(!now.scene.power)

    /** A colour with the lights off means "show me": they come on for it. */
    fun colour(part: Part, hex: String) = byHand({
        it.with(part) { l -> l.copy(hex = hex.lowercase()) }.copy(power = true, effect = null, moodId = null)
    }) { phone.send(rgb(part, hex)) }

    fun level(part: Part, level: Int) {
        val l = level.coerceIn(0, 9)
        // How bright someone wants it at night, by their own hand: automatic light keeps to that from now on
        if (l > 0 && phone.isDark()) {
            val s = now.settings
            settings(
                when (part) {
                    Part.ALL -> s.copy(nightFront = l, nightFeet = min(l, s.nightFeet))
                    Part.FRONT -> s.copy(nightFront = l)
                    Part.FEET -> s.copy(nightFeet = l)
                },
            )
        }
        byHand({ it.with(part) { x -> x.copy(level = l) } }) { phone.send(CardiFrames.brightness(l, part.zone)) }
    }

    /** Each part its own brightness, at once: one slider for both keeps the balance between them. */
    fun levels(front: Int, feet: Int) {
        val f = front.coerceIn(0, 9)
        val g = feet.coerceIn(0, 9)
        if (f > 0 && phone.isDark()) settings(now.settings.copy(nightFront = f, nightFeet = g.coerceAtLeast(1)))
        byHand({ it.copy(front = it.front.copy(level = f), feet = it.feet.copy(level = g)) }) {
            phone.send(CardiFrames.brightness(f, Part.FRONT.zone))
            phone.send(CardiFrames.brightness(g, Part.FEET.zone))
        }
    }

    /** A pair of colours. With [part], only that half of it. */
    fun look(front: Light, feet: Light, moodId: String? = null, effect: Effect? = null, part: Part = Part.ALL) = byHand({
        it.copy(
            power = true, front = if (part == Part.FEET) it.front else front, feet = if (part == Part.FRONT) it.feet else feet,
            effect = effect, moodId = if (effect == null) moodId else null,
        )
    }) {
        for (p in listOf(Part.FRONT, Part.FEET)) if (part == Part.ALL || part == p) paint(p, now.scene.light(p))
        effect?.let(::run)
    }

    fun effect(effect: Effect) = byHand({ it.copy(power = true, effect = effect, moodId = null) }) { run(effect) }

    /** End the effect: the colours as they were before it. */
    fun still() = byHand({ it.copy(effect = null) }) {}

    fun speed(speed: Int) {
        val v = speed.coerceIn(1, 6)
        byHand({ it.copy(speed = v) }) { phone.speed(v).forEach(phone::send) }
    }

    /** The whole of [scene] at once: a taught phrase, going back. */
    fun take(scene: Scene) = byHand({ scene }) { show() }

    /** The look before this one. False when there is none. */
    fun goBack(): Boolean {
        if (saving != null) save()
        if (earlier.size < 2) return false
        earlier.removeAt(earlier.size - 1)
        take(earlier.last())
        save()
        return true
    }

    private fun byHand(change: (Scene) -> Scene, send: () -> Unit) {
        stop(Why.HAND)
        touchedSinceLinked = true
        driftWaits = false
        val fromMusic = now.music
        if (fromMusic) musicOff()
        if (earlier.isEmpty()) earlier += now.scene // the look this one takes over from
        val was = now.scene
        now = now.copy(scene = change(was))
        asked = true
        hold()
        when {
            // The lights may show anything by now: all of it. The link keeps it until they answer.
            fromMusic || now.link != Link.ON -> {
                waiting = now.link != Link.ON
                show()
                // a last beat may have been on its way when the music was told to stop
                if (fromMusic) phone.later(SETTLE_MS) { if (!now.music) show() }
            }
            // On again: the whole look, for they may have forgotten it, or been told something else since
            now.scene.power && !was.power -> show()
            else -> {
                // A colour for one part ends the effect in all of them: the other part gets its own back
                if (was.effect != null && now.scene.effect == null) {
                    phone.send(rgb(Part.FRONT, now.scene.front.hex))
                    phone.send(rgb(Part.FEET, now.scene.feet.hex))
                }
                send()
            }
        }
        keep()
        onHand()
    }

    // ------------------------------------------------------------- sending --

    private fun rgb(part: Part, hex: String) = Hues.rgb(hex).let { CardiFrames.rgb(it[0], it[1], it[2], part.zone) }

    private fun paint(part: Part, light: Light) {
        phone.send(rgb(part, light.hex))
        phone.send(CardiFrames.brightness(light.level, part.zone))
    }

    private fun run(effect: Effect) {
        if (effect.listens) phone.send(CardiFrames.mic(true))
        else phone.effect(effect.family, effect.index, now.scene.speed).forEach(phone::send)
    }

    /**
     * Everything the scene says, an effect and "off" included.
     * @param auto the lights come on by themselves, so after dark no brighter than the owner wants it at night
     */
    private fun show(auto: Boolean = false) {
        val s = now.scene
        phone.send(CardiFrames.power(s.power))
        if (!s.power) return
        val most = if (auto) phone.ceiling() else intArrayOf(9, 9)
        paint(Part.FRONT, s.front.copy(level = min(s.front.level, most[0])))
        paint(Part.FEET, s.feet.copy(level = min(s.feet.level, most[1])))
        s.effect?.let(::run)
    }

    // -------------------------------------------------------------- keeping --

    /** Keep what was chosen, once the finger has stopped. */
    private fun keep() {
        saving?.invoke()
        saving = phone.later(SAVE_MS) { save() }
        now = now.copy(canGoBack = earlier.size > 1 || (earlier.size == 1 && earlier[0] != now.scene))
    }

    private fun save() {
        saving?.invoke()
        saving = null
        val at = phone.clock()
        newest = at
        if (earlier.lastOrNull() != now.scene) earlier += now.scene
        while (earlier.size > EARLIER) earlier.removeAt(0)
        now = now.copy(canGoBack = earlier.size > 1)
        phone.write(CHOSEN, SceneJson.write(now.scene, at))
    }

    /** Take over the saved look, sending nothing. [news]: chosen on another screen just now, which is a hand on the lights too. */
    private fun recall(news: Boolean) {
        if (saving != null) return // chosen here a moment ago: this is the newer one
        val c = SceneJson.read(phone.read(CHOSEN)) ?: return
        if (news && c.at != newest) {
            stop(Why.HAND_ELSEWHERE)
            if (c.by != GREETING) touchedSinceLinked = true
        }
        val byHand = news && c.at != newest && c.by != GREETING && now.ready
        newest = c.at
        now = now.copy(scene = c.scene)
        if (earlier.isEmpty()) earlier += c.scene
        if (byHand) onHand()
    }

    // -------------------------------------------------------------- music --

    /** Light the cabin with the music, or go back to the owner's look. */
    fun music(on: Boolean) {
        if (on == now.music) return
        if (on) {
            stop(Why.MUSIC)
            if (saving != null) save()
            waiting = false
            now = now.copy(music = true)
            remember(now.settings.copy(musicSync = true))
            phone.music(true)
            hold()
        } else {
            musicOff()
            hold()
            if (now.link == Link.ON) show() else repaint = true
        }
    }

    private fun musicOff() {
        now = now.copy(music = false)
        remember(now.settings.copy(musicSync = false))
        phone.music(false)
    }

    /** The car's screen turned the music on or off, or it was on already. It has seen to the lights itself. */
    fun musicIs(on: Boolean) {
        if (on == now.music) return
        if (on) stop(Why.MUSIC)
        now = now.copy(music = on)
        if (now.settings.musicSync != on) remember(now.settings.copy(musicSync = on))
        hold()
    }

    // --------------------------------------------------------- by themselves --

    private enum class Why { HAND, HAND_ELSEWHERE, MUSIC, LINK_LOST, HIDDEN, OTHER, OVER }

    private fun stop(why: Why) {
        val auto = now.auto
        val then = if (why == Why.OVER) after else null
        after = null
        running?.invoke()
        running = null
        if (auto != Auto.NONE) now = now.copy(auto = Auto.NONE)
        // Cut short, a fade would leave the cabin half lit: the rest of the look still arrives
        if (auto == Auto.WELCOME && why != Why.OVER) when (why) {
            Why.LINK_LOST -> repaint = true
            Why.HAND_ELSEWHERE, Why.MUSIC -> {} // whoever took over paints
            else -> show(auto = true)
        }
        then?.invoke()
    }

    /** The cabin wakes: from a warm glow to the owner's look. Only the lights see it; what is kept stays as it is. */
    private fun welcome() {
        val s = now.scene
        val most = phone.ceiling()
        val front = s.front.copy(level = min(s.front.level, most[0]))
        val feet = s.feet.copy(level = min(s.feet.level, most[1]))
        now = now.copy(auto = Auto.WELCOME)
        phone.send(CardiFrames.power(true))
        phone.send(CardiFrames.brightness(1, Part.FRONT.zone))
        phone.send(CardiFrames.brightness(1, Part.FEET.zone))
        fun step(i: Int) {
            running = phone.later(WELCOME_STEP_MS) {
                val t = i / WELCOME_STEPS.toFloat()
                paint(Part.FRONT, Light(Hues.mix(EMBER, front.hex, t), (1 + (front.level - 1) * t).roundToInt()))
                paint(Part.FEET, Light(Hues.mix(EMBER, feet.hex, t), (1 + (feet.level - 1) * t).roundToInt()))
                if (i < WELCOME_STEPS) step(i + 1) else { running = null; stop(Why.OVER) }
            }
        }
        step(1)
    }

    /** Both colours wander slowly round the wheel, until someone reaches for a control. */
    fun drift(on: Boolean) {
        if (!on) {
            driftWaits = false
            if (now.auto == Auto.DRIFT) stop(Why.OTHER)
            return
        }
        if (now.auto == Auto.DRIFT) return
        if (now.music || now.scene.effect != null || !now.scene.power) take(now.scene.copy(power = true, effect = null))
        else if (now.link != Link.ON) take(now.scene)
        if (now.link == Link.ON) startDrift() else driftWaits = true
    }

    private fun startDrift() {
        driftWaits = false
        if (now.auto != Auto.NONE) stop(Why.OTHER)
        now = now.copy(auto = Auto.DRIFT)
        fun step() {
            running = phone.later(DRIFT_MS) {
                val s = now.scene
                now = now.copy(
                    scene = s.copy(
                        front = s.front.copy(hex = Hues.rotate(s.front.hex, DRIFT_DEGREES)),
                        feet = s.feet.copy(hex = Hues.rotate(s.feet.hex, DRIFT_DEGREES)), moodId = null,
                    ),
                )
                phone.send(rgb(Part.FRONT, now.scene.front.hex))
                phone.send(rgb(Part.FEET, now.scene.feet.hex))
                step()
            }
        }
        step()
    }

    /** The light of the hour, once. */
    private fun theDay() {
        val t = phone.dayTheme()
        val most = phone.ceiling()
        val front = t.front.copy(level = min(t.front.level, most[0]))
        val feet = t.feet.copy(level = min(t.feet.level, most[1]))
        now = now.copy(scene = now.scene.copy(front = front, feet = feet, moodId = null))
        paint(Part.FRONT, front)
        paint(Part.FEET, feet)
    }

    /** Dusk may come on the way. Not once someone has chosen for themselves. */
    private fun watchTheDay() {
        dayClock?.invoke()
        dayClock = phone.later(DAY_MS) {
            dayClock = null
            val s = now
            if (s.link != Link.ON) return@later
            if (s.settings.timeOfDayTheme && inFront && !s.music && s.auto == Auto.NONE && s.scene.effect == null && s.scene.power && !touchedSinceLinked) theDay()
            watchTheDay()
        }
    }

    // ----------------------------------------------------------- settings --

    fun settings(next: Settings) {
        val was = now.settings
        if (next == was) return
        remember(next)
        if (next.autoReconnect != was.autoReconnect) hold()
        val s = now
        if (next.timeOfDayTheme && !was.timeOfDayTheme && s.link == Link.ON && !s.music && s.scene.power && s.scene.effect == null) {
            stop(Why.OTHER)
            touchedSinceLinked = false
            theDay()
        }
    }

    private fun remember(next: Settings) {
        val was = now.settings
        now = now.copy(settings = next)
        phone.write(SETTINGS, Settings.write(phone.read(SETTINGS), was, next))
    }

    // -------------------------------------------------------------- looks --

    /** Keep what the lights show now under [name]. */
    fun saveLook(name: String): SavedLook {
        val s = now.scene
        val at = phone.clock()
        val looks = LooksJson.read(phone.read(LOOKS))
        val wish = name.trim().ifEmpty { "Look ${looks.size + 1}" }
        // two of one name could not be told apart: "Blue", "Blue 2"
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) wish else "$wish $it" }.first { n -> looks.none { it.name.equals(n, ignoreCase = true) } }
        val look = SavedLook("fav-${at.toString(36)}-n", free, s.front, s.feet, s.effect, at)
        looks(looks + look)
        return look
    }

    fun renameLook(id: String, name: String) {
        if (name.isBlank()) return
        looks(LooksJson.read(phone.read(LOOKS)).map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    /** What was taken away, and where it stood, to put it back ([restoreLook]). */
    fun removeLook(id: String): Pair<SavedLook, Int>? {
        val looks = LooksJson.read(phone.read(LOOKS))
        val at = looks.indexOfFirst { it.id == id }
        if (at < 0) return null
        looks(looks.filterIndexed { i, _ -> i != at })
        return looks[at] to at
    }

    fun restoreLook(look: SavedLook, at: Int) {
        val looks = LooksJson.read(phone.read(LOOKS))
        if (looks.any { it.id == look.id }) return
        looks(looks.toMutableList().apply { add(at.coerceIn(0, size), look) })
    }

    fun applyLook(look: SavedLook) = look(look.front, look.feet, effect = look.effect)

    private fun looks(next: List<SavedLook>) {
        now = now.copy(looks = next)
        phone.write(LOOKS, LooksJson.write(phone.read(LOOKS), next))
    }

    // --------------------------------------------------- testing the lights --

    /** The lights are the test's now: from the music too, and wanted even if they are not reached for by themselves. */
    fun beginDemonstration() {
        stop(Why.OTHER)
        if (saving != null) save()
        if (now.music) musicOff()
        waiting = false
        tryAgain()
    }

    /** Something plain to see, for "Test my lights": not kept, not shown on the screen. */
    fun demonstrate(front: Light, feet: Light) {
        phone.send(CardiFrames.power(true))
        paint(Part.FRONT, front)
        paint(Part.FEET, feet)
    }

    fun demonstrateListening() = phone.send(CardiFrames.mic(true))

    /** The owner's look again, after [demonstrate]. */
    fun endDemonstration() {
        recall(news = false)
        show(auto = true)
    }

    companion object {
        const val CHOSEN = "ambiance.chosen"
        const val SETTINGS = "ambiance.settings"
        const val LOOKS = "ambiance.favorites"
        private const val GREETING = "greeting"
        private const val EARLIER = 10
        private const val SAVE_MS = 250L
        private const val SETTLE_MS = 200L
        private const val WELCOME_STEPS = 8
        private const val WELCOME_STEP_MS = 300L
        private const val EMBER = "#3a241a"
        private const val DRIFT_MS = 4_000L
        private const val DRIFT_DEGREES = 7
        private const val DAY_MS = 30 * 60_000L
    }
}
