package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.Scene

/** It was understood and cannot be done. [message] says why, in words for whoever asked. */
class CannotDo(override val message: String) : Exception(message)

/**
 * What a wish can do to the car: what a finger can do on the screens, through the same calls, so a wish behaves like a
 * touch. It is kept as chosen by hand, it takes the lights back from the music, and it goes out when the lights answer
 * where they do not yet. Main thread. [now] knows at once of what was just set, and what cannot be done throws [CannotDo].
 */
interface LightHands {
    /** What the lights show. */
    fun now(): Scene

    /** How bright a part really is: after dark, light that came by itself is held below what was chosen. */
    fun lit(part: Part): Int = now().light(part).level

    fun power(on: Boolean)

    /**
     * Turns the lights on and ends moving light, as [mood], [saved] and [effect] do too. With [level] it is as bright as that;
     * but "party" and "bright red" say how bright this light is, and not, as [level] does, how bright nights are to be.
     */
    fun colour(part: Part, hex: String, level: Int? = null)

    /** 0–9. Turns nothing on, and leaves moving light running. */
    fun level(part: Part, level: Int)

    /** The ready-made look with this id ([Words.MOODS]); of a single part only its half. */
    fun mood(id: String, part: Part)

    /** A mood of the whole cabin: light, Afterglow and sound (cabin/CabinMood). */
    fun cabin(id: String)

    /** The one with these colours is over, and all is as it was before it. False when it is not on. */
    fun cabinOver(front: String, feet: String): Boolean = false

    /** A look the owner saved. Nothing happens for one that is gone by now. */
    fun saved(id: String)

    /** All of [scene] at once, its moving light and "off" included. */
    fun take(scene: Scene)

    /** Also [Effect.LISTEN]. */
    fun effect(effect: Effect)

    /** How fast moving light goes, 1–6. */
    fun speed(speed: Int)

    /** Moving light stands still again, in the colours of [now]. */
    fun still()

    /** The look before this one. False when there is none. */
    fun goBack(): Boolean

    /** The music has the lights. */
    val musicLeads: Boolean

    /** The brightest the music may make them, 2–9. */
    var musicLevel: Int

    fun music(on: Boolean)

    /** The colours wander slowly by themselves. */
    fun drift(on: Boolean)

    /** Opens Afterglow. */
    fun afterglow()

    /** Afterglow's design and its theme, by the ids they are saved under. */
    fun design(id: String)
    fun theme(id: String)
}

/** Doing what was understood ([Understanding]): web/src/voice/act.js. [draw] picks the look for "surprise me". */
class Act(private val hands: LightHands, private val draw: (List<String>) -> String = { it.random() }) {

    /** Does [did] in the order it was said, and gives the reply: [say], and before it what only the doing tells. */
    fun act(did: List<Action>, say: String): String =
        (did.mapNotNull(::one) + say).filter { it.isNotEmpty() }.joinToString(" · ")

    private fun one(d: Action): String? {
        when (d) {
            is Action.Colour -> hands.colour(d.part, d.hex, d.level)
            is Action.Bright -> bright(d)
            is Action.Power -> hands.power(d.on)
            is Action.Mood -> hands.mood(d.id, d.part)
            is Action.Cabin -> hands.cabin(d.id)
            is Action.Saved -> hands.saved(d.id)
            is Action.Take -> hands.take(d.scene)
            is Action.Surprise -> return surprise(d.part)
            is Action.Run -> hands.effect(d.effect)
            is Action.Speed -> hands.speed((hands.now().speed + d.by).coerceIn(1, 6))
            is Action.Still -> {
                hands.drift(false)
                if (hands.musicLeads) hands.music(false) else hands.still() // it may be the car's screen that lets them wander
            }
            is Action.Drift -> hands.drift(d.on)
            is Action.Music -> hands.music(d.on)
            is Action.Afterglow -> hands.afterglow()
            is Action.Design -> hands.design(d.id)
            is Action.Theme -> hands.theme(d.id)
            is Action.Undo -> if (!hands.goBack()) throw CannotDo(NO_EARLIER)
            is Action.Leave -> if (!hands.cabinOver(d.front, d.feet)) leave(d)
            is Action.Help, is Action.None -> {}
        }
        return null
    }

    private fun bright(d: Action.Bright) {
        // The music has the lights: it is the music's light that is too bright, not a reason to end it
        if (hands.musicLeads) {
            hands.musicLevel = (d.to ?: (hands.musicLevel + d.by)).coerceIn(2, 9)
            return
        }
        // "dimmer" is never "off"
        for (part in d.part.each) hands.level(part, (d.to ?: maxOf(1, hands.lit(part) + d.by)).coerceIn(0, 9))
        // "full brightness" in a dark car
        if (!hands.now().power && (d.by > 0 || (d.to ?: 0) > 0)) hands.power(true)
    }

    /**
     * One step back may still be that look: after "party mode" and "too bright" it is the party, only brighter. So back until
     * it is behind, and over what was changed in it since. With nothing before it, all is put back as it was.
     */
    private fun leave(d: Action.Leave) {
        // as bright as it really is: with the brightness that was chosen it would flare up after dark
        val was = hands.now().run { copy(front = front.copy(level = hands.lit(Part.FRONT)), feet = feet.copy(level = hands.lit(Part.FEET))) }
        var been = d.isIt(was)
        var moved = false
        do {
            if (!hands.goBack()) {
                if (moved) hands.take(was)
                throw CannotDo(NO_EARLIER)
            }
            moved = true
            val at = hands.now()
            val isIt = d.isIt(at)
            been = been || isIt
        } while (isIt || !been && d.isIn(at))
    }

    /** A ready-made look, and not the one there is. Not the bright white one either: that is for finding things. */
    private fun surprise(part: Part): String {
        val id = draw(Words.MOODS.keys.filter { it != hands.now().moodId && it != "clear-cabin" })
        hands.mood(id, part)
        return Words.MOODS.getValue(id).name
    }

    private companion object {
        const val NO_EARLIER = "There is no earlier look to go back to"
    }
}
