package com.ambiance.hycross.afterglow

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The colours a song's cover gives, for the screen and the cabin. */
internal object SongColours {
    private const val GLOW_A = 0xFFE24B66.toInt()

    fun decode(jpeg: ByteArray?): Bitmap? =
        if (jpeg == null) null else try { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) } catch (_: Exception) { null }

    /** The accent, picked from cover art. */
    fun accent(cover: Bitmap?): Int {
        if (cover == null || cover.isRecycled) return GLOW_A
        return try {
            val small = Bitmap.createScaledBitmap(cover, 48, 48, true)
            val counts = LinkedHashMap<Int, Float>()
            val hsv = FloatArray(3)
            val px = IntArray(48 * 48)
            small.getPixels(px, 0, 48, 0, 0, 48, 48)
            if (small !== cover) small.recycle()
            for (p in px) {
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                Color.RGBToHSV(r, g, b, hsv)
                val weight = (1f + hsv[1] * 3.5f) * (if (hsv[2] > 0.22f && hsv[2] < 0.92f) 1.2f else 0.4f)
                val bucket = Color.rgb((r / 16) * 16, (g / 16) * 16, (b / 16) * 16)
                counts[bucket] = (counts[bucket] ?: 0f) + weight
            }
            var best = 0
            var bestW = -1f
            for ((k, v) in counts) if (v > bestW) { bestW = v; best = k }
            Color.RGBToHSV(Color.red(best), Color.green(best), Color.blue(best), hsv)
            Color.HSVToColor(floatArrayOf(hsv[0], max(hsv[1], 0.72f), max(hsv[2], 0.88f)))
        } catch (_: Exception) {
            GLOW_A
        }
    }

    /**
     * Four vivid colours: the cover's own strongest hues (at least 28° apart),
     * then neighbours and a complement of the first, so even a grey or
     * black-and-white cover gets a colourful screen.
     */
    fun vivid(cover: Bitmap?, accent: Int): IntArray {
        val hues = ArrayList<Float>()
        fun near(a: Float, b: Float) = abs(((a - b + 540f) % 360f) - 180f)
        if (cover != null && !cover.isRecycled) {
            try {
                val small = Bitmap.createScaledBitmap(cover, 32, 32, true)
                val px = IntArray(32 * 32)
                small.getPixels(px, 0, 32, 0, 0, 32, 32)
                if (small !== cover) small.recycle()
                val weight = FloatArray(12)
                val vx = FloatArray(12)
                val vy = FloatArray(12)
                val hsv = FloatArray(3)
                for (p in px) {
                    Color.colorToHSV(p, hsv)
                    if (hsv[1] < 0.25f || hsv[2] < 0.2f) continue
                    val wgt = hsv[1] * hsv[2]
                    val bin = (hsv[0] / 30f).toInt().coerceIn(0, 11)
                    val rad = Math.toRadians(hsv[0].toDouble())
                    weight[bin] += wgt
                    vx[bin] += (cos(rad) * wgt).toFloat()
                    vy[bin] += (sin(rad) * wgt).toFloat()
                }
                val total = weight.sum()
                for (bin in (0 until 12).sortedByDescending { weight[it] }) {
                    if (hues.size >= 4 || weight[bin] < total * 0.05f || weight[bin] <= 0f) break
                    val hue = ((Math.toDegrees(atan2(vy[bin], vx[bin]).toDouble()).toFloat()) + 360f) % 360f
                    if (hues.none { near(it, hue) < 28f }) hues += hue
                }
            } catch (_: Exception) {}
        }
        val hsv = FloatArray(3)
        Color.colorToHSV(accent, hsv)
        val base = hues.firstOrNull() ?: hsv[0]
        for (off in floatArrayOf(0f, 42f, -48f, 168f, 96f, -120f)) {
            if (hues.size >= 4) break
            val hue = (base + off + 360f) % 360f
            if (hues.none { near(it, hue) < 26f }) hues += hue
        }
        return IntArray(hues.size) { Color.HSVToColor(floatArrayOf(hues[it], 0.78f, 0.96f)) }
    }
}
