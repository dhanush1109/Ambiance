package com.ambiance.hycross.ui.light

import android.graphics.Bitmap
import com.ambiance.hycross.cabin.Light
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** The shader's sums in plain code: for the small pictures of the looks, and for phones without shaders. Any thread. */
object CabinPainter {
    private const val FINE = 4096
    /** Linear light, 0 to 8, to a screen's byte, looked up by its root: finest in the dark, where steps would show as rings. */
    private val develop = ByteArray(FINE + 1) { i -> (i.toDouble() / FINE).let { r -> (255 * (1 - exp(-1.15 * 8 * r * r)).pow(0.4545) + 0.5).toInt().coerceIn(0, 255).toByte() } }
    private val square = FloatArray(256) { (it / 255f) * (it / 255f) }

    private fun byte(v: Float): Int = develop[(sqrt(max(v, 0f) * 0.125f) * FINE).toInt().coerceAtMost(FINE)].toInt() and 0xFF

    private fun pixel(r: Float, g: Float, b: Float): Int {
        val m = max(r, max(g, b))
        val t = ((m - 1.2f) / 4.8f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) } * 0.55f
        return (0xFF shl 24) or (byte(r + (m - r) * t) shl 16) or (byte(g + (m - g) * t) shl 8) or byte(b + (m - b) * t)
    }

    private fun lit(l: Light, power: Boolean): FloatArray =
        LightEngine.linear(l.hex).also { c -> val k = if (power) (l.level / 9f).pow(1.6f) else 0f; for (i in 0..2) c[i] *= k }

    /**
     * A picture of the cabin in one look, as [w] by [h]: the part of the car that begins at ([left], [top]) and is [wide]
     * wide, in the picture's own measure (0 to 1).
     */
    fun look(picture: CabinPicture, front: Light, feet: Light, w: Int, h: Int, left: Float, top: Float, wide: Float): Bitmap {
        val a = picture.smallA
        val b = picture.smallB
        val f = lit(front, true)
        val g = lit(feet, true)
        val out = IntArray(w * h)
        val rowA = IntArray(a.width)
        val rowB = IntArray(b.width)
        val step = wide * a.width / w
        var row = -1
        val sa = picture.scaleA
        val sb = picture.scaleB
        for (y in 0 until h) {
            val sy = (top * a.height + y * step).toInt()
            if (sy < 0 || sy >= a.height) { out.fill(0xFF000000.toInt(), y * w, y * w + w); continue }
            if (sy != row) {
                row = sy
                a.getPixels(rowA, 0, a.width, 0, sy, a.width, 1)
                b.getPixels(rowB, 0, b.width, 0, sy, b.width, 1)
            }
            for (x in 0 until w) {
                val sx = (left * a.width + x * step).toInt()
                if (sx < 0 || sx >= a.width) { out[y * w + x] = 0xFF000000.toInt(); continue }
                val pa = rowA[sx]
                val pb = rowB[sx]
                val l1 = square[(pa shr 16) and 0xFF] * sa[0] + 0.6f * square[(pb shr 8) and 0xFF] * sb[0]
                val l2 = square[(pa shr 8) and 0xFF] * sa[1] + 0.6f * square[pb and 0xFF] * sb[1]
                val m = square[pa and 0xFF] * sa[2] * 0.9f
                out[y * w + x] = pixel(l1 * f[0] + l2 * g[0] + m * 0.55f, l1 * f[1] + l2 * g[1] + m * 0.63f, l1 * f[2] + l2 * g[2] + m * 0.78f)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    /** An upright picture laid on its side, nose to the right. */
    fun lying(b: Bitmap): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(90f) }, true)

    /** The whole screen, [zoom] screen px to one of [out]'s. Moving light is shown by the colours it goes through, without the way it moves. */
    internal fun stage(out: Bitmap, zoom: Float, light: LightState, picture: CabinPicture?, place: Place) {
        val e = light.engine
        val w = out.width
        val h = out.height
        val px = IntArray(w * h)
        val small = picture?.smallA
        val smallB = picture?.smallB
        val a = small?.let { IntArray(it.width * it.height).also { o -> it.getPixels(o, 0, it.width, 0, 0, it.width, it.height) } }
        val b = smallB?.let { IntArray(it.width * it.height).also { o -> it.getPixels(o, 0, it.width, 0, 0, it.width, it.height) } }
        val c = cos(place.turn)
        val s = sin(place.turn)
        val m = light.movement
        val moving = FloatArray(3)
        if (m != null) {
            val p = m.ring.getPixel(((e.phase % 1f) * 255).toInt(), 0)
            for (i in 0..2) moving[i] = LightEngine.linear(((p shr (16 - 8 * i)) and 0xFF) / 255f)
        }
        val waves = e.waves.toList()
        val lines = picture?.lines
        val f = FloatArray(3)
        val g = FloatArray(3)
        for (y in 0 until h) for (x in 0 until w) {
            val sx = (x + 0.5f) * zoom
            val sy = (y + 0.5f) * zoom
            for (i in waves.indices) {
                val v = waves[i]
                val soft = w * zoom * 0.16f + v.radius * 0.32f
                val k = if (i == 0) 1f else 1f - ((hypot(sx - v.x, sy - v.y) - v.radius + soft) / (1.35f * soft)).coerceIn(0f, 1f)
                for (n in 0..2) {
                    f[n] += ((if (v.moving) moving[n] else v.front[n]) - f[n]) * k
                    g[n] += ((if (v.moving) moving[n] else v.feet[n]) - g[n]) * k
                }
            }
            val vx = (sx - place.x) / place.px
            val vy = (sy - place.y) / place.px
            val qx = vx * c + vy * s
            val qy = vy * c - vx * s
            var l1 = 0f
            var l2 = 0f
            var moon = 0f
            var covered = 0f
            if (picture != null && a != null && b != null && small != null) {
                val ix = ((qx / picture.width + 0.5f) * small.width).toInt()
                val iy = ((qy / picture.height + 0.5f) * small.height).toInt()
                if (ix in 0 until small.width && iy in 0 until small.height) {
                    val pa = a[iy * small.width + ix]
                    val pb = b[iy * small.width + ix]
                    l1 = (square[(pa shr 16) and 0xFF] * picture.scaleA[0] + 0.6f * square[(pb shr 8) and 0xFF] * picture.scaleB[0]) * place.show
                    l2 = (square[(pa shr 8) and 0xFF] * picture.scaleA[1] + 0.6f * square[pb and 0xFF] * picture.scaleB[1]) * place.show
                    moon = square[pa and 0xFF] * picture.scaleA[2] * place.moon * place.show
                    covered = ((pb shr 16) and 0xFF) / 255f * place.show
                }
                if (lines != null) {
                    var rf = 0f
                    var rg = 0f
                    for (i in 0 until 9) {
                        val near = near(qx, qy, lines, i * 4, (if (i < 6) 0.23f else 0.2f) * picture.width)
                        if (i < 6) rf += near else rg += near
                    }
                    val room = place.room * (1 - 0.86f * covered)
                    l1 += rf * room
                    l2 += 1.3f * rg * room
                }
            }
            val p1 = l1 * e.front * (1 + 1.1f * e.frontPulse)
            val p2 = l2 * e.feet * (1 + 1.1f * e.feetPulse)
            px[y * w + x] = pixel(p1 * f[0] + p2 * g[0] + moon * 0.55f, p1 * f[1] + p2 * g[1] + moon * 0.63f, p1 * f[2] + p2 * g[2] + moon * 0.78f)
        }
        out.setPixels(px, 0, w, 0, 0, w, h)
    }

    /** The maps at half their size, each px the mean of those it stands for: thin lamps stay whole. */
    private class Half(val of: CabinPicture, val w: Int, val h: Int, val a: IntArray, val b: IntArray)
    @Volatile private var half: Half? = null

    private fun half(p: CabinPicture): Half = half?.takeIf { it.of === p } ?: run {
        val w = p.width / 2
        val h = p.height / 2
        fun read(m: Bitmap) = Bitmap.createScaledBitmap(m, w, h, true).let { s -> IntArray(w * h).also { s.getPixels(it, 0, w, 0, 0, w, h) } }
        Half(p, w, h, read(p.a), read(p.b)).also { half = it }
    }

    /**
     * A light that stands still over a screen of [width] by [height], as sharp as a [w] wide picture can be. [light]: the front's
     * colour and the feet's, as strong as they are. It takes a tenth of a second: not on the main thread. Null without the memory for it.
     */
    internal fun still(w: Int, width: Float, height: Float, light: List<Float>, picture: CabinPicture, place: Place): Bitmap? = try {
        val zoom = width / w
        val h = (height / zoom).toInt().coerceAtLeast(1)
        val m = half(picture)
        val px = IntArray(w * h)
        val c = cos(place.turn)
        val s = sin(place.turn)
        val lines = picture.lines
        val sa = picture.scaleA
        val sb = picture.scaleB
        for (y in 0 until h) for (x in 0 until w) {
            val vx = ((x + 0.5f) * zoom - place.x) / place.px
            val vy = ((y + 0.5f) * zoom - place.y) / place.px
            val qx = vx * c + vy * s
            val qy = vy * c - vx * s
            var l1 = 0f
            var l2 = 0f
            var moon = 0f
            var covered = 0f
            val ix = ((qx / picture.width + 0.5f) * m.w).toInt()
            val iy = ((qy / picture.height + 0.5f) * m.h).toInt()
            if (ix in 0 until m.w && iy in 0 until m.h) {
                val pa = m.a[iy * m.w + ix]
                val pb = m.b[iy * m.w + ix]
                l1 = (square[(pa shr 16) and 0xFF] * sa[0] + 0.6f * square[(pb shr 8) and 0xFF] * sb[0]) * place.show
                l2 = (square[(pa shr 8) and 0xFF] * sa[1] + 0.6f * square[pb and 0xFF] * sb[1]) * place.show
                moon = square[pa and 0xFF] * sa[2] * place.moon * place.show
                covered = ((pb shr 16) and 0xFF) / 255f * place.show
            }
            var rf = 0f
            var rg = 0f
            for (i in 0 until 9) if (i < 6) rf += near(qx, qy, lines, i * 4, 0.23f * picture.width) else rg += near(qx, qy, lines, i * 4, 0.2f * picture.width)
            val room = place.room * (1 - 0.86f * covered)
            l1 += rf * room
            l2 += 1.3f * rg * room
            px[y * w + x] = pixel(
                l1 * light[0] + l2 * light[3] + moon * 0.55f, l1 * light[1] + l2 * light[4] + moon * 0.63f, l1 * light[2] + l2 * light[5] + moon * 0.78f,
            )
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    } catch (_: OutOfMemoryError) { null }

    private fun near(x: Float, y: Float, l: FloatArray, i: Int, r: Float): Float {
        val vx = l[i + 2] - l[i]
        val vy = l[i + 3] - l[i + 1]
        val t = (((x - l[i]) * vx + (y - l[i + 1]) * vy) / max(vx * vx + vy * vy, 1f)).coerceIn(0f, 1f)
        val dx = x - l[i] - vx * t
        val dy = y - l[i + 1] - vy * t
        val k = 1 + (dx * dx + dy * dy) / (r * r)
        return 1 / (k * sqrt(k))
    }
}
