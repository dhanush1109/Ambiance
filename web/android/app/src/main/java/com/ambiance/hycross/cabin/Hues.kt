package com.ambiance.hycross.cabin

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Colour sums for light that changes by itself: the same as the page's (web/src/engine/color.js). */
object Hues {
    fun rgb(hex: String): IntArray = IntArray(3) { hex.substring(1 + it * 2, 3 + it * 2).toInt(16) }

    fun hex(r: Int, g: Int, b: Int): String =
        "#%02x%02x%02x".format(r.coerceIn(0, 255), g.coerceIn(0, 255), b.coerceIn(0, 255))

    /** From one colour to another, 0 to 1. */
    fun mix(a: String, b: String, t: Float): String {
        val x = rgb(a)
        val y = rgb(b)
        return hex(part(x[0], y[0], t), part(x[1], y[1], t), part(x[2], y[2], t))
    }

    private fun part(a: Int, b: Int, t: Float) = (a + (b - a) * t).roundToInt()

    /** Along the colour wheel, as rich and as light as it was: from red to blue without passing through grey. */
    fun rotate(hex: String, degrees: Int): String {
        val c = rgb(hex)
        val r = c[0] / 255.0
        val g = c[1] / 255.0
        val b = c[2] / 255.0
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val d = high - low
        var h = 0.0
        if (d != 0.0) {
            h = when (high) {
                r -> ((g - b) / d) % 6
                g -> (b - r) / d + 2
                else -> (r - g) / d + 4
            }
        }
        h = Math.round(h * 60).toDouble()
        if (h < 0) h += 360
        val l = (high + low) / 2
        val s = if (d != 0.0) d / (1 - abs(2 * l - 1)) else 0.0
        return fromHsl((h + degrees + 360) % 360, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): String {
        val a = s * min(l, 1 - l)
        fun f(n: Int): Int {
            val k = (n + h / 30) % 12
            return Math.round(255 * (l - a * max(-1.0, min(k - 3, min(9 - k, 1.0))))).toInt()
        }
        return hex(f(0), f(8), f(4))
    }
}
