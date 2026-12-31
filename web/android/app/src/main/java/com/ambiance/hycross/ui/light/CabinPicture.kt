package com.ambiance.hycross.ui.light

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.cabin.Part
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import kotlin.math.hypot

/** One lamp of the car, in the picture's own measure (0 to 1 each way). */
class Lamp(val id: String, val part: Part, val path: List<Pair<Float, Float>>)

/**
 * The picture of the car (assets/cabin, rendered by tools/cabin-render): not a photograph but maps of light, one for each
 * group of lamps, all white. The app adds them up in the colours of the moment.
 */
class CabinPicture(
    val width: Int, val height: Int,
    val a: Bitmap, val b: Bitmap,
    val smallA: Bitmap, val smallB: Bitmap,
    val scaleA: FloatArray, val scaleB: FloatArray,
    val lamps: List<Lamp>, val outline: List<Pair<Float, Float>>,
    /** left, top, right, bottom of the body. */
    val car: FloatArray,
) {
    /** The lamps that light the room, for the shader: px from the picture's middle. */
    val lines: FloatArray by lazy {
        val ids = listOf("dash-l", "dash-r", "line-fl", "line-fr", "line-rl", "line-rr", "foot-fl", "foot-fr", "foot-row2")
        FloatArray(ids.size * 4).also { out ->
            ids.forEachIndexed { i, id ->
                val path = lamps.first { it.id == id }.path
                out[i * 4] = (path.first().first - 0.5f) * width
                out[i * 4 + 1] = (path.first().second - 0.5f) * height
                out[i * 4 + 2] = (path.last().first - 0.5f) * width
                out[i * 4 + 3] = (path.last().second - 0.5f) * height
            }
        }
    }

    /** Whose lamps are nearest to a point of the picture; null well outside the car. */
    fun partAt(x: Float, y: Float): Part? {
        val slack = 0.05f
        if (x < car[0] - slack || x > car[2] + slack || y < car[1] - slack || y > car[3] + slack) return null
        val px = x * width
        val py = y * height
        return lamps.minByOrNull { lamp ->
            val pts = lamp.path
            if (pts.size == 1) hypot(pts[0].first * width - px, pts[0].second * height - py)
            else pts.zipWithNext().minOf { (p, q) -> toLine(px, py, p.first * width, p.second * height, q.first * width, q.second * height) }
        }?.part
    }

    private fun toLine(x: Float, y: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val t = (((x - x1) * dx + (y - y1) * dy) / (dx * dx + dy * dy).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return hypot(x - x1 - t * dx, y - y1 - t * dy)
    }

    companion object {
        private const val TAG = "AmbiancePicture"
        @Volatile private var loaded: CabinPicture? = null
        private val once = Mutex()
        /** The one that is there already, or null. */
        val now: CabinPicture? get() = loaded

        /** Null when it cannot be read (no memory left): then there is only the light in the room. */
        suspend fun load(ctx: Context): CabinPicture? = loaded ?: once.withLock { loaded ?: fetch(ctx).also { loaded = it } }

        private suspend fun fetch(ctx: Context): CabinPicture? = withContext(Dispatchers.IO) {
            val began = SystemClock.uptimeMillis()
            val assets = ctx.applicationContext.assets
            fun picture(name: String): Bitmap = assets.open("cabin/$name").use {
                // The shaders read them from the graphics memory: then they need not be in the app's as well
                val where = if (Build.VERSION.SDK_INT >= 33) Bitmap.Config.HARDWARE else Bitmap.Config.ARGB_8888
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inPreferredConfig = where; inScaled = false }) ?: throw IOException(name)
            }
            // side by side: the large ones take a moment, and the car should be there as the screen opens
            try {
                coroutineScope {
                    val o = JSONObject(assets.open("cabin/cabin.json").use { String(it.readBytes(), Charsets.UTF_8) })
                    val all = listOf("cabin_a.webp", "cabin_b.webp", "cabin_a_small.webp", "cabin_b_small.webp").map { n -> async { picture(n) } }.awaitAll()
                    read(o, all[0], all[1], all[2], all[3])
                }.also { Log.i(TAG, "there after ${SystemClock.uptimeMillis() - began} ms") }
            } catch (e: IOException) {
                Log.w(TAG, "the picture of the car could not be read", e)
                null
            }
        }

        private fun read(o: JSONObject, a: Bitmap, b: Bitmap, sa: Bitmap, sb: Bitmap): CabinPicture {
            fun points(key: String, from: JSONObject) = from.getJSONArray(key).let { l ->
                List(l.length()) { i -> l.getJSONArray(i).let { it.getDouble(0).toFloat() to it.getDouble(1).toFloat() } }
            }
            val s = o.getJSONObject("scale")
            fun scale(vararg k: String) = FloatArray(k.size) { s.getDouble(k[it]).toFloat() }
            val pieces = o.getJSONArray("pieces")
            val car = o.getJSONArray("car")
            return CabinPicture(
                a.width, a.height, a, b, sa, sb, scale("z1", "z2", "base"), scale("core1", "core2"),
                List(pieces.length()) { i ->
                    val p = pieces.getJSONObject(i)
                    Lamp(p.getString("id"), if (p.getInt("zone") == 2) Part.FEET else Part.FRONT, points("path", p))
                },
                points("outline", o), FloatArray(4) { car.getDouble(it).toFloat() },
            )
        }
    }
}
