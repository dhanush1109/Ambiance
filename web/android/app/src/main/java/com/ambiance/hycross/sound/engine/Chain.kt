package com.ambiance.hycross.sound.engine

import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The fine bands behind the ten bars.
 *
 * Android's DynamicsProcessing works on blocks of sound, and takes a band's number as its **upper edge**,
 * not its middle. With its usual 10 ms the blocks are so short that 31 and 62 Hz fall into the same slot,
 * and bass notes come out rough. [FRAME_MS] gives blocks of 4096 samples at 44.1 and 48 kHz: a slot every
 * 11.7 Hz. Low down there is one band per slot; above, four to an octave.
 */
object Grid {
    const val FRAME_MS = 84f
    private const val SLOT_HZ = 48_000f / 4096f
    private const val LOW_BANDS = 17 // up to 199 Hz
    private const val FILTER_BANDS = 20 // up to 234 Hz: no filter step reaches further
    /** Above every song, and below half the sample rate of a 44.1 kHz stream. */
    private const val TOP_HZ = 22_000f

    private val STEP = 2f.pow(0.25f) // before the lists that use it

    /** Upper edges for the curve and the punch. */
    val PRE: FloatArray = buildList {
        for (i in 1..LOW_BANDS) add(i * SLOT_HZ)
        while (last() * STEP < 20_000f) add(last() * STEP)
        add(TOP_HZ)
    }.toFloatArray()

    /** Upper edges for the filter, which comes after the hold so that the hold hears the whole bass. */
    val POST: FloatArray = buildList {
        for (i in 1..FILTER_BANDS) add(i * SLOT_HZ)
        add(TOP_HZ)
    }.toFloatArray()

    /** The pitch that stands for a band: its slot where it has only one, else its middle. */
    fun middle(edges: FloatArray, band: Int): Float =
        if (band == 0 || edges[band] - edges[band - 1] < 1.5f * SLOT_HZ) edges[band] else sqrt(edges[band - 1] * edges[band])
}

/** All the sound effect is told, in dB. Free of Android types, so it can be tested on a plain JVM. */
class Chain(
    /** Turned down before anything is turned up, so a boost cannot distort. */
    val headroom: Float,
    val pre: FloatArray,
    val hold: Float,
    val post: FloatArray,
    /** For the simple engine only. */
    val fixedCut: Float,
) {
    /** The curve, punch and filter around [hz], as wide as a simple equaliser's band. */
    fun broad(hz: Float): Float {
        var sum = 0f
        var weight = 0f
        for (i in -6..6) {
            val f = hz * 2f.pow(i / 8f)
            val w = 1f - kotlin.math.abs(i) / 7f
            sum += w * (gain(Grid.PRE, pre, f) + gain(Grid.POST, post, f))
            weight += w
        }
        return sum / weight
    }

    private fun gain(edges: FloatArray, gains: FloatArray, hz: Float): Float {
        val i = edges.indexOfFirst { it >= hz }
        return gains[if (i < 0) gains.lastIndex else i]
    }

    companion object {
        private const val HEADROOM = 6f

        /** For one's own curve once a bar goes above [OWN_HIGH]. Loud, already clipped songs stay clean with these. */
        private const val OWN_HEADROOM = 8f
        private const val OWN_HIGH = 4f

        /** The sound of [curve] over [guard]. In one's [own] curve the punch is left out: the bars are what is heard. */
        fun of(curve: Curve, guard: BuzzGuard, own: Boolean = false): Chain = Chain(
            headroom = if (own && curve.top > OWN_HIGH) OWN_HEADROOM else HEADROOM,
            pre = FloatArray(Grid.PRE.size) { b ->
                val hz = Grid.middle(Grid.PRE, b)
                tenth(curve.at(hz) + if (own) 0f else guard.punchAt(hz))
            },
            hold = guard.holdDb,
            post = FloatArray(Grid.POST.size) { b -> tenth(if (b == Grid.POST.lastIndex) 0f else guard.filterAt(Grid.middle(Grid.POST, b))) },
            fixedCut = guard.fixedCutDb,
        )

        /** What the ten bars show for it: curve and punch together, which is what is heard. */
        fun bars(curve: Curve, guard: BuzzGuard, own: Boolean = false): Curve =
            if (own) curve else Curve.of(FloatArray(Bars.HZ.size) { tenth(curve[it] + guard.punchAt(Bars.HZ[it])) })

        /** The sound part of the way from [a] to [b]. */
        fun between(a: Chain, b: Chain, part: Float): Chain {
            if (part <= 0f) return a
            if (part >= 1f) return b
            fun mix(x: Float, y: Float) = tenth(x + (y - x) * part)
            return Chain(
                mix(a.headroom, b.headroom),
                FloatArray(a.pre.size) { mix(a.pre[it], b.pre[it]) },
                mix(a.hold, b.hold),
                FloatArray(a.post.size) { mix(a.post[it], b.post[it]) },
                mix(a.fixedCut, b.fixedCut),
            )
        }

        /** To a tenth of a dB, which nobody hears: fewer bands then have to be sent again. */
        private fun tenth(db: Float): Float = max(-40f, (db * 10f).roundToInt() / 10f)
    }
}
