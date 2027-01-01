package com.ambiance.hycross.cabin

import com.ambiance.hycross.car.CardiFrames
import com.ambiance.hycross.lights.Kind
import com.ambiance.hycross.lights.LightRules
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
    /** What was chosen. */
    val scene: Scene = Scene(),
    /** How bright the cabin really is: after dark, light that comes by itself is held below what was chosen. */
    val lit: Levels = scene.levels,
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
    /** What the cabin shows, as bright as it is there. */
    val real: Scene get() = scene.at(lit)

    /** The light of the moment, if the owner keeps it already. */
    fun kept(): SavedLook? {
        val r = real
        return looks.firstOrNull { it.effect?.id == scene.effect?.id && (it.front == scene.front && it.feet == scene.feet || it.front == r.front && it.feet == r.feet) }
    }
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
 *   chosen while there was none. Out of sight, a new drive is the greeting's (smart/CarArrival).
 * - The lights are told [CabinState.lit], not how bright the look was chosen: "dimmer", and off and on again, start from
 *   what is really there. Only a brightness chosen by hand, or a look with its own, changes that.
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
        /** A drive has begun, and nobody has welcomed it yet. */
        fun newDrive(): Boolean
        /** True once a drive, to whoever asks first. */
        fun claimWelcome(): Boolean
        /** Out of sight someone else sees to the welcome: the greeting, which comes with Android Auto if the owner wants it. */
        fun greets(): Boolean
        /** The phone is in the car now (Android Auto). */
        fun inCar(): Boolean
        /** A drive begins: if today is a day with a light of its own, that is the one chosen now, and the answer is yes (smart/Days). */
        fun special(): Boolean = false
        /** If the owner said yes to a look for this time of the day, that is the one chosen now (smart/Habits). */
        fun keepPromise()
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
    /** Told when the cabin has been given the light of the hour ([hour]). */
    var onHour: () -> Unit = {}

    private var inFront = false
    /** A control was touched, or "try again": the lights are wanted even where they are not reached for by themselves. */
    private var asked = false
    private var lastLink = -1
    /** Chosen while the lights were not there, and when: sent whole when they are. */
    private var waiting = false
    private var waitsSince = 0L
    /** The same by a hand out of sight (the car's screen, the wheel, the quick switch), which has sent it or will: when it was. */
    private var chosenAway = -SOON_MS
    /** The music let them go: the owner's look is to come back. */
    private var repaint = false
    /** The link was lost in the middle of the fade; and the light of the hour was to follow it. */
    private var cut = false
    private var cutDay = false
    /** Wandering was asked for while the lights were not there. */
    private var driftWaits = false
    /** The link was lost while the colours wandered: for a while they go on once it is back. This ends the wait. */
    private var driftCut: (() -> Unit)? = null
    /** How bright was chosen while the lights were out of reach. */
    private var brightWaits = false
    /** The colours the lights were told last, by whichever screen; null until all of them are known. */
    private var heard: MusicLight? = null
    /** The greeting is fading the cabin up, or was a moment ago. */
    private var greetedAt = -GREETS_MS
    private fun greetsNow() = phone.clock() - greetedAt < GREETS_MS
    /** When the lights were last there, or the car. */
    private var lastOn = -DRIVE_MS
    /** The lights have been there since Android Auto connected. */
    private var onThisRide = false
    /** The cabin may still have the light it was given last. */
    private fun near() = now.link == Link.ON || phone.inCar() && onThisRide || phone.clock() - lastOn < DRIVE_MS
    /** The music was there first at this drive: what the screens show is still from the one before. */
    private var begunByMusic = false

    /** It was by day that the cabin was last told how bright. */
    private var byDay = false
    private fun setLit(l: Levels) {
        byDay = !phone.isDark()
        if (l != now.lit) now = now.copy(lit = l)
    }

    /** After dark the day's brightness is no measure: then the most that light may be by itself is. */
    private fun settle() { if (byDay && phone.isDark()) setLit(now.lit.atMost(phone.ceiling())) }

    private var saving: (() -> Unit)? = null
    private var newest = 0L
    /** The saved look as it was last read or written. */
    private var seen: String? = null
    private class Was(val scene: Scene, val lit: Levels)
    private val earlier = ArrayList<Was>()
    /** What there was before the finger that is at work now touched anything. */
    private var before: Scene? = null

    private var running: (() -> Unit)? = null // takes the next step of the welcome or the drift back
    private var after: (() -> Unit)? = null
    private var dayClock: (() -> Unit)? = null
    /** Someone has chosen on this drive: the hour has nothing to say. So it is in a process begun on the way too, which cannot know. */
    private var touchedSinceLinked = true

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
            // Long away from the lights, what they had gone on to by themselves is over: the hour's, or where colours wandered
            val near = near()
            recall(news = near)
            if (!near) settle()
        } else {
            if (now.auto != Auto.DRIFT) stop(Why.HIDDEN) // colours that wander go on with the phone put away
            if (saving != null) save()
            asked = false
            // What was tried out of reach is kept, and the next drive begins with it gently, not at once in full
            waiting = false
            brightWaits = false
            repaint = false
            driftWaits = false
        }
        hold()
    }

    /** Android Auto has connected, or is gone: until then it is one drive, though the lights may have been let go long before. */
    fun riding(on: Boolean) {
        onThisRide = on && near()
        if (!on) lastOn = phone.clock()
    }

    /** Someone taps the state at the top: look for the lights now. */
    fun tryAgain() {
        if (now.music) return phone.retry()
        asked = true
        now = now.copy(link = if (now.link == Link.ON) Link.ON else Link.CONNECTING)
        hold()
        phone.retry()
    }

    private fun hold() = phone.want(!now.music && (now.auto == Auto.DRIFT || driftCut != null || inFront && (now.settings.autoReconnect || asked)))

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

    /** How bright each part is, for who counts from it: in the greeting's fade, what that is on its way to. */
    fun lit(): Levels = if (greetsNow()) now.scene.levels.atMost(phone.ceiling()) else now.lit

    /** Something else in Ambiance told the lights this: the car's screen, the old screens, or, [greeting], the closed app. */
    fun told(frame: ByteArray, greeting: Boolean) {
        val kind = LightRules.kindOf(frame)
        heard = heard?.after(frame)
        if (greeting) greetedAt = phone.clock()
        // The car's screen can let colours wander too, and keeps none of them: two at once would pull the cabin to and fro
        else if (now.auto == Auto.DRIFT && (kind == Kind.MODE || kind == Kind.MIC || kind != null && LightRules.isColour(kind))) {
            stop(Why.HAND_ELSEWHERE)
            SceneJson.read(phone.read(CHOSEN))?.let { now = now.copy(scene = it.scene) } // what that screen starts from
        }
        if (kind == Kind.BRIGHT_ALL || kind == Kind.BRIGHT_FRONT || kind == Kind.BRIGHT_REAR) {
            setLit(MusicLight("", "", now.lit.front, now.lit.feet).after(frame).let { Levels(it.frontLevel, it.feetLevel) })
            if (!greeting && now.link != Link.ON) brightWaits = true // the wheel's wish, which says how bright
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
            onThisRide = true
            linked()
        } else if (was == Link.ON) {
            lastOn = phone.clock()
            stop(Why.LINK_LOST)
            if (!phone.inCar()) endDay() // put away on the way, the phone lets them go: the day goes on all the same
        }
    }

    private fun linked() {
        if (now.music) { // the music paints
            if (phone.newDrive()) begunByMusic = true
            return
        }
        begunByMusic = false
        if (dayClock == null) watchTheDay() // a glance at Ambiance on the way does not put the next hour off
        val newDrive = phone.newDrive()
        // what a fade left half done belongs to the drive it was cut in: the next one begins gently again
        // and where the greeting waits, the look after the music is the greeting's too: by day it may have been far brighter
        val back = repaint && !(newDrive && phone.greets()) || cut && !newDrive
        val hour = cutDay && !newDrive
        val wanders = driftWaits || driftCut != null
        repaint = false
        cut = false
        cutDay = false
        endWait()
        // Long before this drive, it is only the last thing chosen: that comes gently, as on any drive
        if (waiting && newDrive && phone.clock() - waitsSince > SOON_MS) waiting = false
        val wished = brightWaits
        brightWaits = false
        if (waiting || newDrive && phone.clock() - chosenAway < SOON_MS) {
            waiting = false
            phone.claimWelcome() // what was just chosen is the welcome, off as well; not what was promised for the evening, nor the hour
            // but a colour is no brightness: the last one may have been by day
            if (newDrive && !wished) setLit(now.lit.atMost(phone.ceiling()))
            show()
            if (wanders) startDrift()
            return
        }
        val s = now.settings
        // Out of sight the greeting does it (smart/CarArrival), if it comes at all. It does not know the light of the hour,
        // but it lights lights that were switched off last, and then there is no hour to follow.
        val fresh = (inFront || s.timeOfDayTheme && now.scene.power && now.scene.effect == null || !phone.greets()) && phone.claimWelcome()
        if (newDrive && !fresh) recall(news = false) // what will be greeted with, not where the lights had wandered to
        // On Diwali the cabin has the light of Diwali, and not that of the evening: the hour has nothing to say on this drive
        val special = fresh && phone.special()
        if (fresh) {
            touchedSinceLinked = special
            if (!s.timeOfDayTheme && !special) phone.keepPromise()
            // The owner's look, wherever the lights had gone on to by themselves
            recall(news = false)
            setLit(now.scene.levels.atMost(phone.ceiling()))
        }
        val chosen = earlier.isNotEmpty() // on a phone new to it, the lights are left as they are
        val plain = now.scene.power && now.scene.effect == null
        if (fresh && s.welcomeAnimation && plain) welcome()
        else if (back || (fresh && s.restoreLastState && chosen)) show()
        if (fresh && s.timeOfDayTheme && plain && !special) {
            // after the fade, not instead of it
            if (now.auto == Auto.WELCOME) after = ::theDay
            else {
                send(CardiFrames.power(true)) // with neither the fade nor the last look, nobody has said so yet
                theDay()
            }
        } else if (hour && plain) theDay()
        if (wanders) if (fresh) hold() else startDrift() // the engine was started, no more: they wander on
    }

    // ------------------------------------------------------------- by hand --

    /** On again after both parts were dimmed to nothing: with some light, or the button would seem to do nothing. */
    fun power(on: Boolean) {
        if (on && now.lit.front == 0 && now.lit.feet == 0) return take(now.scene.at(Levels(5, 5)).copy(power = true))
        byHand({ it.copy(power = on) }) { send(CardiFrames.power(on)) }
    }

    fun togglePower() = power(!now.scene.power)

    /** A colour with the lights off means "show me": they come on for it. */
    fun colour(part: Part, hex: String) = byHand({
        it.with(part) { l -> l.copy(hex = hex.lowercase()) }.copy(power = true, effect = null, moodId = null)
    }) { send(rgb(part, hex)) }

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
        byHand({ it.with(part) { x -> x.copy(level = l) } }, { it.with(part, l) }) { send(CardiFrames.brightness(l, part.zone)) }
    }

    /** Each part its own brightness, at once: one slider for both keeps the balance between them. */
    fun levels(front: Int, feet: Int) {
        val f = front.coerceIn(0, 9)
        val g = feet.coerceIn(0, 9)
        if (f > 0 && phone.isDark()) settings(now.settings.copy(nightFront = f, nightFeet = g.coerceAtLeast(1)))
        byHand({ it.at(Levels(f, g)) }, { Levels(f, g) }) {
            send(CardiFrames.brightness(f, Part.FRONT.zone))
            send(CardiFrames.brightness(g, Part.FEET.zone))
        }
    }

    /** A pair of colours. With [part], only that half of it. */
    fun look(front: Light, feet: Light, moodId: String? = null, effect: Effect? = null, part: Part = Part.ALL) = byHand({
        it.copy(
            power = true, front = if (part == Part.FEET) it.front else front, feet = if (part == Part.FRONT) it.feet else feet,
            effect = effect, moodId = if (effect == null) moodId else null,
        )
    }, { Levels(if (part == Part.FEET) it.front else front.level, if (part == Part.FRONT) it.feet else feet.level) }) {
        for (p in listOf(Part.FRONT, Part.FEET)) if (part == Part.ALL || part == p) paint(p, now.real.light(p))
        effect?.let(::run)
    }

    fun effect(effect: Effect) = byHand({ it.copy(power = true, effect = effect, moodId = null) }) { run(effect) }

    /** End the effect: the colours as they were before it. Something that wanders on the car's screen stands still with it. */
    fun still() {
        if (now.scene.effect == null && !elsewhere()) return // nothing moves
        byHand({ it.copy(effect = null) }) { if (elsewhere()) show() }
    }

    /** The lights were told other colours last than the screen shows: by the car's screen, which wanders and keeps none of it. */
    private fun elsewhere(): Boolean {
        val s = now.scene
        return heard.let { it != null && (it.front != s.front.hex || it.feet != s.feet.hex) } && s.power && s.effect == null && now.link == Link.ON && !now.music
    }

    fun speed(speed: Int) {
        val v = speed.coerceIn(1, 6)
        byHand({ it.copy(speed = v) }) { phone.speed(v).forEach(::send) }
    }

    /** The whole of [scene] at once: a taught phrase, going back to how it was. */
    fun take(scene: Scene, lit: Levels = scene.levels) = byHand({ scene }, { lit }) { show() }

    /** The owner's own look, in place of one that came by itself ([hour]): a choice like any other, but nobody has just asked for it bright. */
    fun mine() {
        val own = SceneJson.read(phone.read(CHOSEN))?.scene ?: return
        take(own, own.levels.atMost(phone.ceiling()))
    }

    /** The look before this one. False when there is none. */
    fun goBack(): Boolean {
        if (saving != null) save()
        if (earlier.size < 2) return false
        earlier.removeAt(earlier.size - 1)
        earlier.last().let { take(it.scene, it.lit) }
        save()
        return true
    }

    /** @param bright how bright it is then: as it was, unless the change is about that */
    private fun byHand(change: (Scene) -> Scene, bright: (Levels) -> Levels = { it }, tell: () -> Unit) {
        stop(Why.HAND)
        endWait()
        val fromMusic = now.music
        if (fromMusic) {
            musicOff()
            catchUp()
        }
        touchedSinceLinked = true
        if (saving == null) before = now.scene
        // The greeting stands down for a hand, wherever its fade has got to
        val greets = greetsNow()
        greetedAt = -GREETS_MS
        if (greets) setLit(now.scene.levels.atMost(phone.ceiling())) else if (!near()) settle()
        if (earlier.isEmpty()) earlier += Was(now.scene, now.lit) // the look this one takes over from
        val was = if (fromMusic) now.scene.copy(power = true) else now.scene // the music had them on
        val lit = bright(now.lit)
        if (lit != now.lit) brightWaits = now.link != Link.ON
        if (lit != now.lit || now.link == Link.ON) byDay = !phone.isDark() // it is wanted so, or there to be seen and left so
        now = now.copy(scene = change(was), lit = lit)
        if (!inFront && now.link != Link.ON) chosenAway = phone.clock()
        asked = true
        hold()
        when {
            // The lights may show anything by now: all of it. The link keeps it until they answer.
            fromMusic || greets || now.link != Link.ON -> {
                waiting = inFront && now.link != Link.ON
                waitsSince = phone.clock()
                show()
                // a last beat may have been on its way when the music was told to stop
                if (fromMusic) phone.later(SETTLE_MS) { if (!now.music) show() }
            }
            // On again: the whole look, for they may have forgotten it, or been told something else since
            now.scene.power && !was.power -> show()
            else -> {
                // A colour for one part ends the effect in all of them: the other part gets its own back
                if (was.effect != null && now.scene.effect == null) {
                    send(rgb(Part.FRONT, now.scene.front.hex))
                    send(rgb(Part.FEET, now.scene.feet.hex))
                }
                tell()
            }
        }
        keep()
        onHand()
    }

    // ------------------------------------------------------------- sending --

    private fun send(frame: ByteArray) {
        heard = heard?.after(frame)
        phone.send(frame)
    }

    private fun rgb(part: Part, hex: String) = Hues.rgb(hex).let { CardiFrames.rgb(it[0], it[1], it[2], part.zone) }

    private fun paint(part: Part, light: Light) {
        send(rgb(part, light.hex))
        send(CardiFrames.brightness(light.level, part.zone))
    }

    private fun run(effect: Effect) {
        if (effect.listens) send(CardiFrames.mic(true))
        else phone.effect(effect.family, effect.index, now.scene.speed).forEach(::send)
    }

    /** Everything there is to show, an effect and "off" included. */
    private fun show() {
        val s = now.real
        send(CardiFrames.power(s.power))
        if (!s.power) return
        paint(Part.FRONT, s.front)
        paint(Part.FEET, s.feet)
        heard = MusicLight(s.front.hex, s.feet.hex, s.front.level, s.feet.level)
        s.effect?.let(::run)
    }

    // -------------------------------------------------------------- keeping --

    /** Keep what was chosen, once the finger has stopped. */
    private fun keep() {
        saving?.invoke()
        saving = phone.later(SAVE_MS) { save() }
        now = now.copy(canGoBack = earlier.size > 1 || (earlier.size == 1 && earlier[0].scene != now.scene))
    }

    private fun save() {
        saving?.invoke()
        saving = null
        joinOthers()
        val at = phone.clock()
        newest = at
        // the same light, brighter or dimmer than it was: as it is now
        if (earlier.lastOrNull()?.scene == now.scene) earlier.removeAt(earlier.size - 1)
        enter()
        SceneJson.write(now.scene, at).let {
            seen = it
            phone.write(CHOSEN, it)
        }
    }

    /** One more to go back to. */
    private fun enter() {
        earlier += Was(now.scene, now.lit)
        while (earlier.size > EARLIER) earlier.removeAt(0)
        now = now.copy(canGoBack = earlier.size > 1)
    }

    /**
     * A light chosen in the car while a finger here was only at how bright or how fast it goes: that light, as bright and
     * as fast as the finger has left it. A colour chosen here stands against it, as the later one of two.
     */
    private fun joinOthers() {
        val was = before ?: return
        before = null
        val saved = phone.read(CHOSEN)
        if (saved == seen) return
        val theirs = SceneJson.read(saved)?.takeIf { it.by != GREETING }?.scene ?: return
        val s = now.scene
        if (s.power != was.power || s.front.hex != was.front.hex || s.feet.hex != was.feet.hex || s.effect?.id != was.effect?.id) return
        now = now.copy(scene = theirs.at(now.lit).copy(speed = if (s.speed != was.speed) s.speed else theirs.speed))
    }

    /**
     * Take over the saved look, sending nothing. [news]: only what was chosen on another screen meanwhile, which is a hand
     * on the lights too. With none, the screen goes on showing what the lights were told last, by the hour or the wandering.
     */
    private fun recall(news: Boolean) {
        if (saving != null) return // chosen here a moment ago: this is the newer one
        val saved = phone.read(CHOSEN)
        if (news && saved == seen) return
        seen = saved
        val c = SceneJson.read(saved) ?: return
        val hand = news && c.at != newest && c.by != GREETING
        val ran = now.auto != Auto.NONE
        if (news && c.at != newest) stop(Why.HAND_ELSEWHERE)
        if (hand) {
            touchedSinceLinked = true
            if (!inFront && now.link != Link.ON) chosenAway = phone.clock()
            endWait()
        }
        newest = c.at
        // how bright it is, the link tells ([told]); read for the first time, or again after something else, it is a guess
        val known = news || c.scene == now.scene
        if (!known) byDay = !phone.isDark()
        now = now.copy(scene = c.scene, lit = if (known) now.lit else c.scene.levels.atMost(phone.ceiling()))
        if (earlier.lastOrNull()?.scene != c.scene) enter()
        // A step of the fade may have gone out over what was tapped there, or left it half bright. And that screen only
        // knows what was chosen: a part it did not touch may still be in the light of the hour. All of it once more.
        if (hand && (ran || elsewhere())) show()
        if (hand && now.ready) onHand()
    }

    // -------------------------------------------------------------- music --

    /** Light the cabin with the music, or go back to the owner's look. */
    fun music(on: Boolean) {
        if (on == now.music) return
        if (on) {
            stop(Why.OTHER) // the rest of a fade first: there may be no song yet
            endWait()
            if (saving != null) save()
            waiting = false
            now = now.copy(music = true)
            remember(now.settings.copy(musicSync = true))
            phone.music(true)
            hold()
        } else {
            musicOff()
            hold()
            // Nothing was ever chosen on this phone: they are on, and a warm light is a better beginning than none
            if (earlier.isEmpty()) now = now.copy(scene = now.scene.copy(power = true))
            if (now.link == Link.ON) {
                catchUp()
                show()
                if (followed()) theDay()
            } else repaint = true
        }
    }

    private fun musicOff() {
        now = now.copy(music = false)
        settle() // it may have led from daylight into the dark, and nobody has lowered the owner's own light meanwhile
        remember(now.settings.copy(musicSync = false))
        phone.music(false)
    }

    /** What the start of this drive left out, for the music was there first: from now on it is as if there had been none. */
    private fun catchUp() {
        if (begunByMusic) {
            begunByMusic = false
            touchedSinceLinked = phone.special()
            recall(news = false)
            setLit(now.scene.levels.atMost(phone.ceiling()))
        }
        if (dayClock == null) watchTheDay()
    }

    /** The car's screen turned the music on or off, or it was on already. It has seen to the lights itself. */
    fun musicIs(on: Boolean) {
        if (on == now.music) return
        if (on) {
            stop(Why.MUSIC)
            endWait()
        } else settle()
        now = now.copy(music = on)
        if (now.settings.musicSync != on) remember(now.settings.copy(musicSync = on))
        if (!on && now.link == Link.ON) {
            catchUp()
            if (followed()) theDay() // which that screen cannot know; it hears of it ([onHour])
        }
        hold()
    }

    // --------------------------------------------------------- by themselves --

    private enum class Why { HAND, HAND_ELSEWHERE, MUSIC, LINK_LOST, HIDDEN, OTHER, OVER }

    private fun stop(why: Why) {
        val auto = now.auto
        val then = if (why == Why.OVER || why == Why.HIDDEN) after else null
        if (auto == Auto.WELCOME && why == Why.LINK_LOST) cutDay = after != null
        after = null
        running?.invoke()
        running = null
        if (auto != Auto.NONE) now = now.copy(auto = Auto.NONE)
        // Cut short, a fade would leave the cabin half lit: the rest of the look still arrives
        if (auto == Auto.WELCOME && why != Why.OVER) when (why) {
            Why.LINK_LOST -> cut = true
            Why.HAND_ELSEWHERE, Why.MUSIC -> {} // whoever took over paints
            else -> show()
        }
        if (auto == Auto.DRIFT) {
            if (why == Why.LINK_LOST) driftCut = phone.later(DRIFT_BACK_MS) {
                driftCut = null
                recall(news = false) // the drive is over, and with it the wandering
                cut = true // or it was a stop on the way: the lights come back as they were told last, somewhere on the wheel
                hold()
            }
            hold() // it held the lights by itself with the phone put away
        }
        then?.invoke()
    }

    /** The cabin wakes: from a warm glow to the owner's look. Only the lights see it; what is kept stays as it is. */
    private fun welcome() {
        val (front, feet) = now.real.let { it.front to it.feet }
        now = now.copy(auto = Auto.WELCOME)
        send(CardiFrames.power(true))
        send(CardiFrames.brightness(1, Part.FRONT.zone))
        send(CardiFrames.brightness(1, Part.FEET.zone))
        fun step(i: Int) {
            running = phone.later(WELCOME_STEP_MS) {
                val t = i / WELCOME_STEPS.toFloat()
                paint(Part.FRONT, Light(Hues.mix(EMBER, front.hex, t), (1 + (front.level - 1) * t).roundToInt()))
                paint(Part.FEET, Light(Hues.mix(EMBER, feet.hex, t), (1 + (feet.level - 1) * t).roundToInt()))
                if (i < WELCOME_STEPS) step(i + 1)
                else {
                    running = null
                    setLit(Levels(front.level, feet.level)) // the last word, whatever the car's screen said meanwhile
                    stop(Why.OVER)
                }
            }
        }
        step(1)
    }

    /** Both colours wander slowly round the wheel, until someone reaches for a control. The phone may be put away. */
    fun drift(on: Boolean) {
        if (!on) {
            endWait()
            if (now.auto == Auto.DRIFT) stop(Why.OTHER) else hold()
            return
        }
        if (now.auto == Auto.DRIFT) return
        if (now.music || now.scene.effect != null || !now.scene.power || now.link != Link.ON) byHand({ it.copy(power = true, effect = null) }) { show() }
        if (now.link == Link.ON) startDrift() else driftWaits = true
    }

    private fun endWait() {
        driftWaits = false
        driftCut?.invoke()
        driftCut = null
    }

    private fun startDrift() {
        endWait()
        if (now.auto != Auto.NONE) stop(Why.OTHER)
        now = now.copy(auto = Auto.DRIFT)
        hold()
        fun step() {
            running = phone.later(DRIFT_MS) {
                val s = now.scene
                now = now.copy(
                    scene = s.copy(
                        front = s.front.copy(hex = Hues.rotate(s.front.hex, DRIFT_DEGREES)),
                        feet = s.feet.copy(hex = Hues.rotate(s.feet.hex, DRIFT_DEGREES)), moodId = null,
                    ),
                )
                send(rgb(Part.FRONT, now.scene.front.hex))
                send(rgb(Part.FEET, now.scene.feet.hex))
                step()
            }
        }
        step()
    }

    /** The light of the hour, once. */
    private fun theDay() {
        val t = phone.dayTheme()
        val s = now.scene.copy(front = t.front, feet = t.feet, moodId = null)
        now = now.copy(scene = s, lit = s.levels.atMost(phone.ceiling()))
        byDay = !phone.isDark()
        byHour = s
        paint(Part.FRONT, now.real.front)
        paint(Part.FEET, now.real.feet)
        heard = MusicLight(s.front.hex, s.feet.hex, 0, 0)
        onHour()
    }

    @Volatile private var byHour: Scene? = null

    /** The light of the hour as it is in the cabin, for the car's screen, which only knows what was chosen; null if that is what is there. Any thread. */
    fun hour(): Scene? = now.real.takeIf { byHour == now.scene && !now.music && now.auto == Auto.NONE }

    /** The hour has the cabin, as far as the owner goes. */
    private fun followed() = now.settings.timeOfDayTheme && !touchedSinceLinked && now.scene.power && now.scene.effect == null

    /** Dusk may come on the way, with the phone put away too. Not once someone has chosen for themselves, or lets colours wander. */
    private fun watchTheDay() {
        endDay()
        dayClock = phone.later(DAY_MS) {
            dayClock = null
            val s = now
            val riding = phone.inCar()
            if (s.link != Link.ON && !riding) return@later
            if (followed() && (inFront || riding) && !s.music && s.auto == Auto.NONE && !elsewhere()) {
                // The same light still: nothing to open the link for
                val t = phone.dayTheme()
                val same = s.scene.front == t.front && s.scene.feet == t.feet && s.lit == s.scene.levels.atMost(phone.ceiling())
                if (!same || byHour != s.scene) theDay()
            }
            watchTheDay()
        }
    }

    private fun endDay() {
        dayClock?.invoke()
        dayClock = null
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

    /** Keep what the lights show now under [name], as bright as it is there. */
    fun saveLook(name: String): SavedLook {
        val s = now.real
        val at = phone.clock()
        val looks = LooksJson.read(phone.read(LOOKS))
        val look = SavedLook("fav-${at.toString(36)}-n", free(name.trim().ifEmpty { "Look ${looks.size + 1}" }, looks), s.front, s.feet, s.effect, at)
        looks(looks + look)
        return look
    }

    /** Two of one name could not be told apart: "Blue", "Blue 2". */
    private fun free(wish: String, looks: List<SavedLook>) =
        generateSequence(1) { it + 1 }.map { if (it == 1) wish else "$wish $it" }.first { n -> looks.none { it.name.equals(n, ignoreCase = true) } }

    /** Looks from another phone ([LooksFile]): those that are not here yet, behind the owner's. How many they were. */
    fun addLooks(more: List<SavedLook>): Int {
        val at = phone.clock()
        val was = LooksJson.read(phone.read(LOOKS))
        val all = was.toMutableList()
        for (l in more) {
            if (all.any { it.front == l.front && it.feet == l.feet && it.effect?.id == l.effect?.id }) continue
            all += l.copy(id = "fav-${at.toString(36)}-s${all.size}", name = free(l.name, all), at = at)
        }
        if (all.size > was.size) looks(all)
        return all.size - was.size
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
        endWait()
        if (saving != null) save()
        if (now.music) musicOff()
        waiting = false
        tryAgain()
    }

    /** Something plain to see, for "Test my lights": not kept, not shown on the screen. */
    fun demonstrate(front: Light, feet: Light) {
        stop(Why.OTHER) // the link may just have opened for the test, and the fade begun
        send(CardiFrames.power(true))
        paint(Part.FRONT, front)
        paint(Part.FEET, feet)
    }

    fun demonstrateListening() = send(CardiFrames.mic(true))

    /** The owner's look again, after [demonstrate]. */
    fun endDemonstration() {
        recall(news = false)
        show()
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
        /** The lights are without power for a few seconds as the engine starts. */
        private const val DRIFT_BACK_MS = 3 * 60_000L
        /** A step of the greeting's fade, and a little (smart/CarArrival). */
        private const val GREETS_MS = 450L
        /** So long without the lights, it is another drive (lights/LightRules, Drive). */
        private const val DRIVE_MS = 20 * 60_000L
        /** From tapping a colour as one gets in to the lights answering: the car has to be switched on between. */
        private const val SOON_MS = 5 * 60_000L
        private const val DAY_MS = 5 * 60_000L
    }
}
