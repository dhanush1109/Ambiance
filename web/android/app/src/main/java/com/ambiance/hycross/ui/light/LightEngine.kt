package com.ambiance.hycross.ui.light

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/**
 * The light on the screen as it moves: which colours, how strong, and how far each new one has spread.
 *
 * A new look does not fade in; it spreads as a wave from where it was asked for, over the one before. Up to three may be
 * on their way at once, so quick taps never wait. Brightness and the colour under a dragging finger follow by themselves,
 * without a wave. Nothing moves, and no frame is asked for, once all has arrived.
 *
 * Colours are linear light, 0 to 1 a channel. Pure, so it runs in a plain test; [LightField] hands it to the shader.
 */
class LightEngine {
    /** One look, and how far it has come. The oldest lies under the others and is everywhere. */
    class Wave(
        val front: FloatArray, val feet: FloatArray,
        /** Coloured by the running effect rather than by [front] and [feet]. */
        val moving: Boolean,
        val x: Float, val y: Float,
        /** Light arriving glows at its edge; darkness spreading does not. */
        val glow: Float,
        val reach: Float, val seconds: Float,
    ) {
        var age = 0f
        /** 0 at the finger, 1 past the farthest corner. */
        val part: Float get() = if (seconds <= 0f) 1f else (age / seconds).coerceIn(0f, 1f).let { 1f - (1f - it).pow(2.6f) }
        val radius: Float get() = part * reach
        val done: Boolean get() = age >= seconds
    }

    val waves = ArrayList<Wave>()

    /** As the lamps are lit, 0 to 1 on the scale of the maps, on their way to what was asked for. */
    var front = 0f; private set
    var feet = 0f; private set
    private var frontTo = 0f
    private var feetTo = 0f

    /** A touch answers: the part shines up for a moment. */
    var frontPulse = 0f; private set
    var feetPulse = 0f; private set

    /** Where the running effect is in its movement, in rounds. */
    var phase = 0f; private set
    /** Rounds a second; 0 stands still. */
    var pace = 0f

    /** The music's own light: colours that glide instead of spreading. */
    private var glideFront: FloatArray? = null
    private var glideFeet: FloatArray? = null

    val top: Wave? get() = waves.lastOrNull()

    /** All has arrived, and nothing goes round. */
    val resting: Boolean
        get() = waves.all { it.done && !(it.moving && pace > 0f) } && front == frontTo && feet == feetTo && frontPulse == 0f && feetPulse == 0f && glideFront == null && glideFeet == null

    /** Something moves because it was asked to, not only an effect going round. */
    var answering = false; private set

    /** [level] 0 to 9 as light: the steps of the car's lamps are even to the eye, not to a meter. */
    fun amount(level: Int): Float = (level.coerceIn(0, 9) / 9f).pow(1.6f)

    fun levels(front: Int, feet: Int, now: Boolean = false) {
        frontTo = amount(front)
        feetTo = amount(feet)
        if (now) {
            this.front = frontTo
            this.feet = feetTo
        }
    }

    /**
     * A new look spreads from ([x], [y]), as far as [reach]. [seconds] 0: it is simply there.
     */
    fun show(front: FloatArray, feet: FloatArray, moving: Boolean, x: Float, y: Float, reach: Float, seconds: Float) {
        glideFront = null
        glideFeet = null
        val was = waves.lastOrNull()
        val brighter = sum(front) + sum(feet) > 0.02f
        if (seconds <= 0f) waves.clear()
        else while (waves.size >= MOST) waves.removeAt(0) // the oldest is mostly covered by now
        waves += Wave(front.copyOf(), feet.copyOf(), moving, x, y, if (brighter && was != null) 1f else 0f, reach, seconds)
    }

    /** The finger drags a colour: it changes in place. */
    fun tint(front: FloatArray?, feet: FloatArray?) {
        val t = waves.lastOrNull() ?: return
        front?.copyInto(t.front)
        feet?.copyInto(t.feet)
    }

    /** The music's colours: glided to, from whatever is there. */
    fun glide(front: FloatArray, feet: FloatArray) {
        glideFront = front
        glideFeet = feet
    }

    fun pulse(front: Boolean, feet: Boolean) {
        if (front) frontPulse = 1f
        if (feet) feetPulse = 1f
    }

    /** The voice lifts the light, and never lets it down under what it is. */
    fun speak(level: Float) {
        val lift = 1.3f * level.coerceIn(0f, 1f)
        if (lift > frontPulse) frontPulse += (lift - frontPulse) * 0.5f
        if (lift > feetPulse) feetPulse += (lift - feetPulse) * 0.5f
    }

    /** Move on by [dt] seconds. True while there is more to come. */
    fun step(dt: Float): Boolean {
        var more = false
        for (w in waves) if (!w.done) {
            w.age += dt
            more = true
        }
        // everything under a wave that has arrived is hidden for good
        val arrived = waves.indexOfLast { it.done }
        repeat(arrived) { waves.removeAt(0) }

        front = near(front, frontTo, dt, LEVEL_RATE).also { if (it != frontTo) more = true }
        feet = near(feet, feetTo, dt, LEVEL_RATE).also { if (it != feetTo) more = true }
        frontPulse = near(frontPulse, 0f, dt, PULSE_RATE).also { if (it != 0f) more = true }
        feetPulse = near(feetPulse, 0f, dt, PULSE_RATE).also { if (it != 0f) more = true }

        val t = waves.lastOrNull()
        if (t != null) {
            glideFront?.let { if (glide(t.front, it, dt)) more = true else glideFront = null }
            glideFeet?.let { if (glide(t.feet, it, dt)) more = true else glideFeet = null }
        }
        answering = more
        if (pace > 0f && waves.any { it.moving }) {
            phase = (phase + pace * dt) % ROUNDS
            more = true
        }
        return more
    }

    private fun near(from: Float, to: Float, dt: Float, rate: Float): Float {
        val v = to + (from - to) * exp(-rate * dt)
        return if (abs(v - to) < 0.0015f) to else v
    }

    private fun glide(at: FloatArray, to: FloatArray, dt: Float): Boolean {
        var on = false
        for (i in 0..2) {
            at[i] = near(at[i], to[i], dt, GLIDE_RATE)
            if (at[i] != to[i]) on = true
        }
        return on
    }

    private fun sum(c: FloatArray) = c[0] + c[1] + c[2]

    companion object {
        const val MOST = 4
        /** Long enough that no effect is seen to begin again: every movement repeats in whole rounds. */
        const val ROUNDS = 840f
        private const val LEVEL_RATE = 14f
        private const val PULSE_RATE = 5.5f
        private const val GLIDE_RATE = 9f

        /** From ([x], [y]) to the farthest corner of a [w] by [h] screen. */
        fun reach(x: Float, y: Float, w: Float, h: Float): Float = hypot(max(x, w - x), max(y, h - y))

        /** One channel of an sRGB colour as linear light. */
        fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

        fun linear(hex: String): FloatArray = FloatArray(3) { linear(hex.substring(1 + it * 2, 3 + it * 2).toInt(16) / 255f) }
    }
}
