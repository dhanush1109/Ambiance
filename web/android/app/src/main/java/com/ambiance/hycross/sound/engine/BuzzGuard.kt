package com.ambiance.hycross.sound.engine

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow

/**
 * What keeps the door speakers from buzzing, and still gives them punch. It is always on, under every
 * song's curve, and works in three parts:
 *
 * - **punch**: a smooth lift around 105 Hz, the lowest bass a door speaker plays well;
 * - **hold**: once the bass together gets louder than [holdDb], it is held back. A thin song keeps the
 *   whole lift; a heavy one loses it, and more. This is what a fixed curve cannot do;
 * - **filter**: a gentle one against the rumble below [filterHz], which moves the speaker and is hardly heard.
 *
 * The values come from a simulation of Android's own algorithm with made-up songs (tools/simulate.py).
 * How loud the car plays is not known to the phone, so the step is chosen by ear, in the car.
 */
class BuzzGuard private constructor(val filterHz: Float, val holdDb: Float, val punchDb: Float, val fixedCutDb: Float) {

    /** 12 dB an octave. A steeper one makes bass notes rough in Android's effect. */
    fun filterAt(hz: Float): Float = max(FLOOR, -10f * log10(1f + (filterHz / max(hz, 1f)).pow(4)))

    fun punchAt(hz: Float): Float = punchDb * exp(-0.5f * (log2(max(hz, 1f) / PUNCH_HZ) / PUNCH_WIDTH).pow(2))

    companion object {
        private const val FLOOR = -40f
        private const val PUNCH_HZ = 105f
        private const val PUNCH_WIDTH = 0.42f // octaves

        /** The bass is held below this. Few long notes sit here, and an edge is where the effect is least clean. */
        const val SPLIT_HZ = 129f
        const val RATIO = 3f
        const val KNEE_DB = 8f
        const val ATTACK_MS = 20f
        const val RELEASE_MS = 200f

        const val FIRST = 1
        const val LAST = 5

        /** With the head unit's own bass filter on, as this car has it: a stronger one would cut the bass twice. */
        const val START = 2

        // The last number is for the simple engine only, which cannot hold: there the deep bass is cut for good.
        private val STEPS = listOf(
            BuzzGuard(35f, -16f, 3.5f, -1f), // more bass
            BuzzGuard(45f, -18.5f, 3f, -3f),
            BuzzGuard(55f, -21f, 3f, -5f),
            BuzzGuard(70f, -23.5f, 2f, -8f),
            BuzzGuard(85f, -26f, 1f, -12f), // less buzz
        )

        fun step(step: Int): BuzzGuard = STEPS[step.coerceIn(FIRST, LAST) - 1]
    }
}
