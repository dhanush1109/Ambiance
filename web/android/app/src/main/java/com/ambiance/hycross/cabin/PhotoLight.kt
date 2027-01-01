package com.ambiance.hycross.cabin

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Two colours for the cabin from a photo: what there is most of for the front, the next that is clearly another for the
 * handles and feet. The lamps show hues, not pastels and shadows, so each is taken at full strength: the cabin is in the
 * photo's mood, and no copy of it. Pure.
 */
object PhotoLight {
    private const val BINS = 24
    /** Two hues nearer than that are one colour to the eye. */
    private const val APART = 32f
    /** Less of the picture than that is a detail. */
    private const val LEAST = 0.06f

    /** The pixels as 0xAARRGGBB. Front and feet, "#rrggbb". */
    fun of(pixels: IntArray): Pair<String, String> {
        val weight = FloatArray(BINS)
        val x = FloatArray(BINS)
        val y = FloatArray(BINS)
        var grey = 0f
        var warmth = 0f
        for (p in pixels) {
            val r = (p shr 16 and 255) / 255f
            val g = (p shr 8 and 255) / 255f
            val b = (p and 255) / 255f
            val v = max(r, max(g, b))
            val c = v - min(r, min(g, b))
            val s = if (v == 0f) 0f else c / v
            if (s < 0.18f || v < 0.14f) {
                grey += v
                warmth += r - b
                continue
            }
            val h = hue(r, g, b, v, c)
            val w = s * v
            val bin = (h / 360f * BINS).toInt().coerceIn(0, BINS - 1)
            weight[bin] += w
            val a = Math.toRadians(h.toDouble())
            x[bin] += (cos(a) * w).toFloat()
            y[bin] += (sin(a) * w).toFloat()
        }
        // hues beside each other are one colour that lies on the line between two bins
        val sum = FloatArray(BINS) { weight[it] + 0.5f * (weight[(it + 1) % BINS] + weight[(it + BINS - 1) % BINS]) }
        val all = weight.sum()
        val hues = ArrayList<Float>()
        for (i in (0 until BINS).sortedByDescending { sum[it] }) {
            if (hues.size == 2) break
            if (weight[i] <= 0f || hues.isNotEmpty() && weight[i] < all * LEAST) continue // it only lies beside one that has much
            val h = (Math.toDegrees(atan2(y[i], x[i]).toDouble()).toFloat() + 360f) % 360f
            if (hues.none { gap(it, h) < APART }) hues += h
        }
        // a picture of snow, or in black and white
        if (hues.isEmpty() || all < grey * 0.04f) return if (warmth >= 0f) "#fff4e6" to "#ffb64a" else "#e6f1ff" to "#5f86c2"
        val front = strong(hues[0], 0.52f)
        return front to if (hues.size == 2) strong(hues[1], 0.45f) else strong(hues[0], 0.30f)
    }

    private fun gap(a: Float, b: Float) = abs((a - b + 540f) % 360f - 180f)

    private fun hue(r: Float, g: Float, b: Float, v: Float, c: Float): Float = ((when (v) {
        r -> (g - b) / c
        g -> (b - r) / c + 2
        else -> (r - g) / c + 4
    } * 60f) + 360f) % 360f

    /** That hue as a lamp can show it. */
    private fun strong(h: Float, l: Float): String {
        val s = 0.95f
        val a = s * min(l, 1 - l)
        fun part(n: Int): Int {
            val k = (n + h / 30f) % 12f
            return ((l - a * max(-1f, min(k - 3f, min(9f - k, 1f)))) * 255f + 0.5f).toInt()
        }
        return Hues.hex(part(0), part(8), part(4))
    }
}
