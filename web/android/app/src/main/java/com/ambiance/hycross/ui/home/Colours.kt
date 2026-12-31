package com.ambiance.hycross.ui.home

import com.ambiance.hycross.cabin.Hues
import com.ambiance.hycross.cabin.Light
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Sums of the colour wheel: hue goes round, white is in the middle. Pure. */
object Colours {
    /** The colour at ([x], [y]) from the wheel's middle, 1 at its edge. The rim is easy to hit: past it is still the rim. */
    fun at(x: Float, y: Float): String {
        val far = hypot(x, y).coerceAtMost(1f)
        val hue = ((atan2(y, x) / (2 * PI).toFloat()) * 360f + 450f) % 360f // red at the top, clockwise
        return of(hue, ease(far))
    }

    /** Where [hex] is on the wheel. Its darkness has no place there: how bright it is, is the slider's. */
    fun place(hex: String): Pair<Float, Float> {
        val (hue, rich) = hueAndRichness(hex)
        val a = (hue - 90f) * PI.toFloat() / 180f
        val far = back(rich)
        return cos(a) * far to sin(a) * far
    }

    // a little more room for the pale colours, which the eye tells apart less well
    private fun ease(far: Float) = far * far * 0.35f + far * 0.65f
    private fun back(rich: Float): Float {
        var lo = 0f
        var hi = 1f
        repeat(14) { val m = (lo + hi) / 2; if (ease(m) < rich) lo = m else hi = m }
        return (lo + hi) / 2
    }

    fun of(hue: Float, rich: Float): String {
        val h = (hue % 360f + 360f) % 360f / 60f
        fun f(n: Float): Int {
            val k = (n + h) % 6f
            return (255 * (1 - rich * max(0f, min(min(k, 4 - k), 1f)))).roundToInt()
        }
        return Hues.hex(f(5f), f(3f), f(1f))
    }

    fun hueAndRichness(hex: String): Pair<Float, Float> {
        val (r, g, b) = Hues.rgb(hex).map { it / 255f }
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val d = high - low
        if (high <= 0f || d <= 0f) return 0f to 0f
        val h = when (high) {
            r -> ((g - b) / d + 6) % 6
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        return h * 60f to d / high
    }

    /** What anyone would call it, for a screen reader and for the line under the car. */
    fun name(hex: String): String {
        val (h, rich) = hueAndRichness(hex)
        if (rich < 0.1f) return "White"
        if (h > 15 && h < 70 && rich < 0.36f) return "Warm white"
        if (rich < 0.2f) return if (h < 70 || h > 330) "Warm white" else "Cool white"
        val n = when {
            h < 10 -> "Red"
            h < 20 -> if (rich < 0.7f) "Coral" else "Orange red"
            h < 42 -> if (rich < 0.85f) "Amber" else "Orange"
            h < 56 -> "Gold"
            h < 70 -> "Yellow"
            h < 95 -> "Lime"
            h < 150 -> "Green"
            h < 170 -> "Mint"
            h < 190 -> "Aqua"
            h < 208 -> "Sky blue"
            h < 246 -> "Blue"
            h < 266 -> "Indigo"
            h < 288 -> "Violet"
            h < 312 -> "Purple"
            h < 340 -> "Pink"
            h < 352 -> "Rose"
            else -> "Red"
        }
        return if (rich < 0.36f) "Pale ${n.lowercase()}" else n
    }
}

/**
 * One slider for a pair that is not equally bright: a mood is made with its feet dimmer than its front, and "dim it all"
 * keeps it so. [front] and [feet] as they were when the finger came down; the brighter of the two is what the slider shows.
 */
class Balance(private val front: Int, private val feet: Int) {
    val shown: Int get() = max(front, feet)

    fun at(level: Int): Pair<Int, Int> {
        if (shown == 0) return level to level
        fun part(of: Int) = if (level == 0) 0 else if (of == 0) 0 else (level * of / shown.toFloat()).roundToInt().coerceIn(1, 9)
        return part(front) to part(feet)
    }

    constructor(front: Light, feet: Light) : this(front.level, feet.level)
}
