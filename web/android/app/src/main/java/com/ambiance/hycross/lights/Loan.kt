package com.ambiance.hycross.lights

import com.ambiance.hycross.cabin.Hues
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.car.CardiFrames
import java.util.EnumMap
import java.util.EnumSet
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A sign the cabin gives for a moment, at the handles and feet. [level] is how bright by day; after dark it keeps to what
 * light may be that comes by itself. Of two at once the one that [weighs] more is seen. It is over after [longestMs]
 * whatever becomes of whoever asked for it, unless it is asked for again.
 */
enum class Cue(val hex: String, val level: Int, internal val weighs: Int, val longestMs: Long) {
    /** Ambiance listens to someone: a wish, read in both languages, takes half a minute at the very most. */
    LISTENING("#fff4e6", 5, 1, 30_000L),
    /** The phone rings, or someone is on it. Asked for again as long as that lasts (smart/CallGlow). */
    CALL("#1fd18a", 5, 2, 75_000L),
}

/**
 * Light that is lent and always given back.
 *
 * A [Cue] lies over the handles and feet, whoever has the cabin: a screen, the music, the greeting. None of them has to
 * know. What they send for that part meanwhile is kept here ([pass]), and the newest of it is what comes back. So nothing
 * of a cue is ever taken for the owner's look, and a beat or a colour chosen in the meantime is not lost.
 *
 * It is not lent where it could not be given back: nothing is known yet of what the handles and feet show, the lights are
 * off, or one of the car's effects runs, which a colour for one part would end in all of them. Someone reaching for the
 * lights has it back at once ([handsOn]).
 *
 * One fade there and one back, never a pulse. Pure, and not thread-safe: the link's own thread ([LightsLink]).
 */
class Loan {
    /** What the handles and feet were told last, by whoever has the cabin; null while that is not known. */
    private var hex: String? = null
    private var level: Int? = null
    private var off = false
    private var moving = false

    /** Asked for, and until when. */
    private val asked = EnumMap<Cue, Long>(Cue::class.java)
    /** A hand ended these: not again until whoever asked is done with them. */
    private val ended = EnumSet.noneOf(Cue::class.java)

    /** What they show instead; null when they have their own light. */
    private var seen: Light? = null
    /** Where the fade goes; null is back to their own light. */
    var cue: Cue? = null
        private set
    private var from = Light("#000000", 0)
    private var step = 0
    private var most = 9

    /** The handles and feet are lent, or on their way back. */
    val lent: Boolean get() = seen != null

    private fun own(): Light? = hex?.let { h -> level?.let { Light(h, it) } }

    /** Something for the cabin is on its way: what of it goes out now. */
    fun pass(kind: Kind, frame: ByteArray): List<Pair<Kind, ByteArray>> {
        val all = listOf(kind to frame)
        when (kind) {
            Kind.COLOUR_REAR, Kind.COLOUR_ALL -> {
                moving = false
                hex = "#" + body(frame).substring(2).lowercase()
                if (lent) return if (kind == Kind.COLOUR_REAR) emptyList() else listOf(Kind.COLOUR_FRONT to colour(hex!!, CardiFrames.ZONE_FRONT))
            }
            Kind.BRIGHT_REAR, Kind.BRIGHT_ALL -> {
                level = body(frame).last().digitToInt()
                if (lent) return if (kind == Kind.BRIGHT_REAR) emptyList() else listOf(Kind.BRIGHT_FRONT to CardiFrames.brightness(level!!, CardiFrames.ZONE_FRONT))
            }
            Kind.COLOUR_FRONT -> moving = false
            // The controller keeps what each part was told last: it has to be their own light, for when the effect is over or they are on again
            Kind.POWER -> {
                off = !LightRules.on(frame)
                if (off) return handsOn() + all
            }
            Kind.MODE, Kind.MIC -> {
                moving = kind == Kind.MODE || LightRules.on(frame)
                if (moving) return handsOn() + all
            }
            else -> {}
        }
        return all
    }

    /** It would be lent now, as far as is known: worth opening the link for. */
    fun would(cue: Cue): Boolean = cue !in ended && !off && !moving

    /**
     * [cue] from now on, or still; [most] is how bright light may be that comes by itself. False where it cannot be lent.
     * What there is to send comes with [next].
     */
    fun ask(cue: Cue, now: Long, most: Int): Boolean {
        if (!would(cue) || own() == null) return false
        this.most = most
        asked[cue] = now + cue.longestMs
        aim()
        return true
    }

    /** Whoever asked for [cue] is done with it. */
    fun done(cue: Cue) {
        ended -= cue
        if (asked.remove(cue) != null) aim()
    }

    private fun aim() {
        val next = asked.keys.maxByOrNull { it.weighs }
        if (next == cue && lent == (next != null)) return
        val own = own() ?: return
        from = seen ?: own
        seen = from
        cue = next
        step = 0
    }

    private val steps get() = if (cue == null) BACK else THERE

    /** The next step of the fade, if there is one; to be asked again in [wait]. */
    fun next(now: Long): List<Pair<Kind, ByteArray>> {
        val was = seen ?: return emptyList()
        if (asked.values.removeAll { now >= it }) aim()
        if (step >= steps) return emptyList()
        step++
        val last = step == steps
        val to = cue?.let { Light(it.hex, min(it.level, most)) } ?: own()!!
        val t = step / steps.toFloat()
        val now0 = Light(
            // out of the dark, or into it: in one colour
            when {
                last || from.level == 0 -> to.hex
                to.level == 0 -> from.hex
                else -> Hues.mix(from.hex, to.hex, t)
            },
            if (last) to.level else (from.level + (to.level - from.level) * t).roundToInt(),
        )
        seen = now0.takeUnless { last && cue == null }
        return between(was, now0)
    }

    /** How long until [next] has something to say; null when it never will by itself. */
    fun wait(now: Long): Long? = when {
        !lent -> null
        step < steps -> STEP_MS
        else -> asked.values.minOrNull()?.let { (it - now).coerceAtLeast(0) }
    }

    /** Someone reached for the lights: their own light at once, and not this cue again for the same occasion. */
    fun handsOn(): List<Pair<Kind, ByteArray>> {
        ended += asked.keys
        return over()
    }

    /** The link is gone, and with the next one everything is told afresh. True if the handles and feet were lent. */
    fun lost(): Boolean = lent.also { over() }

    private fun over(): List<Pair<Kind, ByteArray>> {
        val was = seen
        asked.clear()
        seen = null
        cue = null
        step = 0
        return if (was == null) emptyList() else between(was, own()!!)
    }

    private fun between(was: Light, now: Light): List<Pair<Kind, ByteArray>> = listOfNotNull(
        if (now.hex != was.hex) Kind.COLOUR_REAR to colour(now.hex, CardiFrames.ZONE_REAR) else null,
        if (now.level != was.level) Kind.BRIGHT_REAR to CardiFrames.brightness(now.level, CardiFrames.ZONE_REAR) else null,
    )

    private fun body(frame: ByteArray) = String(frame, Charsets.US_ASCII).trim('<', '>')
    private fun colour(hex: String, zone: Int) = Hues.rgb(hex).let { CardiFrames.rgb(it[0], it[1], it[2], zone) }

    companion object {
        /** Two commands a step, 40 ms apart. */
        const val STEP_MS = 80L
        private const val THERE = 5
        private const val BACK = 8
    }
}
