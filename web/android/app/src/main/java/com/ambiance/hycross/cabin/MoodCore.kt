package com.ambiance.hycross.cabin

import com.ambiance.hycross.afterglow.AfterglowDesigns
import com.ambiance.hycross.sound.brain.Style
import org.json.JSONException
import org.json.JSONObject

/**
 * A mood of the whole cabin: its light, what moves behind Afterglow's words, and the sound, set with one tap or one word.
 * The colours are those the same word has when it is said to the lights (voice/Words.IDEAS), so "party mode off" finds its
 * way out of both.
 */
enum class CabinMood(
    val id: String, val title: String, val front: Light, val feet: Light, val design: String,
    /** One of the styles that were measured in the car; never anything else. */
    val style: Style,
    /** The lights follow the music, where Ambiance may see it. */
    val dances: Boolean = false,
) {
    RELAX("relax", "Relax", Light("#4f7dff", 4), Light("#5b2f8a", 2), AfterglowDesigns.GALAXY, Style.LOFI),
    ENERGISE("energise", "Energise", Light("#ff2436", 9), Light("#ffb300", 7), AfterglowDesigns.GLOW, Style.POP),
    DRIVE("drive", "Long drive", Light("#dfe9ff", 6), Light("#5f86c2", 3), AfterglowDesigns.AURORA, Style.FILM),
    PARTY("party", "Party", Light("#ff1fb0", 9), Light("#2b3cff", 7), AfterglowDesigns.ALL, Style.EDM, dances = true),
    ;

    companion object {
        fun of(id: String?): CabinMood? = entries.firstOrNull { it.id == id }
    }
}

/**
 * What a [CabinMood] takes over, and gives back.
 *
 * Its light is a choice like any other: it is kept. The design and the sound are only lent, until that light gives way to
 * another, or the drive is over: then they are again what the owner had, unless they chose otherwise meanwhile. Pure;
 * [CabinMoods] has the real parts. Main thread only.
 */
class MoodCore(private val car: Parts) {
    interface Parts {
        val cabin: CabinState
        /** The look the owner has chosen, as it is kept: what the cabin has may be the hour's, or dimmer for the night. */
        val chosen: Scene?
        /** When the lights were there last (wall clock), 0: never. */
        val lastThere: Long
        /** Android Auto is connected now. */
        val inCar: Boolean
        /** That light, no brighter than light may be that nobody has asked for bright. */
        fun light(scene: Scene)
        fun goBack()
        /** Ambiance may see what plays. */
        val seesMusic: Boolean
        fun music(on: Boolean)
        var design: String
        /** The sound of [mood] for now; null: the owner's own again. */
        fun sound(mood: CabinMood?)
        var saved: String?
        fun clock(): Long
        /** [now] has changed. */
        fun changed()
    }

    /** What there was before the first mood, and what of that still has to come back. */
    private class Before(val design: String, val music: Boolean, val light: Scene?)

    var now: CabinMood? = null
        private set
    private var before: Before? = null
    /** When the car went away with the mood on; 0 while it is there, or was not since. */
    private var gone = 0L
    /** The car has been there with it. */
    private var rode = false

    /** As the process begins: a mood may have been on when Android ended it. */
    fun begin() {
        val o = try { car.saved?.let(::JSONObject) } catch (_: JSONException) { null } ?: return
        now = CabinMood.of(o.optString("id")) ?: return
        before = Before(o.optString("design", AfterglowDesigns.ALL), o.optBoolean("music"), SceneJson.read(o.optString("light"))?.scene)
        gone = o.optLong("gone")
        rode = o.optBoolean("rode")
        // ended in the car, and nobody could write down when it went: no later than the lights were there
        if (rode && gone == 0L) gone = car.lastThere
        if (over()) return end()
        car.sound(now)
        car.changed()
    }

    fun choose(mood: CabinMood) {
        val s = car.cabin
        // from one mood to the next: what there was before the first is what is to come back
        val was = before ?: Before(car.design, s.music, car.chosen ?: s.scene.at(s.lit))
        now = null // what follows is its own doing
        car.light(Scene(power = true, front = mood.front, feet = mood.feet, speed = s.scene.speed))
        if (mood.dances && car.seesMusic) car.music(true)
        car.design = mood.design
        car.sound(mood)
        before = was
        now = mood
        gone = 0L
        rode = car.inCar
        write()
    }

    /** Away with it: the light there was before it, too. */
    fun undo() {
        if (now == null) return
        val was = before
        end()
        was?.light?.let(car::light) ?: car.goBack()
        if (was?.music == true) car.music(true)
    }

    /** What the cabin shows has changed. Another colour, or an effect, is another choice, and the mood is over. */
    fun cabinIs(s: CabinState) {
        val m = now ?: return
        if (s.scene.effect != null || !s.scene.front.hex.equals(m.front.hex, true) || !s.scene.feet.hex.equals(m.feet.hex, true)) end()
    }

    /** Android Auto is there, or gone. Back within [SAME_MS] it is the same drive. */
    fun riding(on: Boolean) {
        if (now == null) return
        if (on) {
            if (over()) return end()
            gone = 0L
            rode = true
        } else gone = car.clock()
        write()
    }

    /** Asked [SAME_MS] after the car went. */
    fun look() { if (now != null && over()) end() }

    private fun over() = gone != 0L && car.clock() - gone >= SAME_MS

    private fun end() {
        val m = now ?: return
        val was = before
        now = null
        before = null
        gone = 0L
        rode = false
        if (was != null) {
            if (car.design == m.design) car.design = was.design // else they chose one meanwhile
            if (m.dances && !was.music && car.cabin.music) car.music(false)
        }
        car.sound(null)
        write()
    }

    private fun write() {
        car.saved = now?.let { JSONObject().put("id", it.id).put("design", before?.design).put("music", before?.music == true).put("gone", gone).put("rode", rode)
            .put("light", before?.light?.let { l -> SceneJson.write(l, 0) } ?: "").toString() }
        car.changed()
    }

    companion object {
        /** A stop on the way (lights/LightRules, Drive). */
        const val SAME_MS = 20 * 60_000L
    }
}
