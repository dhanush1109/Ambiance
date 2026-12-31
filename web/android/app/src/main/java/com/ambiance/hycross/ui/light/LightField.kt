package com.ambiance.hycross.ui.light

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Hues
import com.ambiance.hycross.cabin.MusicLight
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.Scene
import kotlin.math.cos
import kotlin.math.sin

/** Where the car is on the screen, and how much of it is there. */
class Place(
    val x: Float, val y: Float,
    /** Screen px to one of the picture's. */
    val px: Float,
    /** Radians, clockwise: 0 with the nose up. */
    val turn: Float = 0f,
    val show: Float = 1f,
    val moon: Float = 0.9f,
    /** How much of its light the room catches. */
    val room: Float = 0.055f,
) {
    /** A point of the screen, in the picture's own measure. */
    fun inPicture(p: Offset, w: Int, h: Int): Offset {
        val vx = (p.x - x) / px
        val vy = (p.y - y) / px
        val c = cos(turn)
        val s = sin(turn)
        return Offset((vx * c + vy * s) / w + 0.5f, (vy * c - vx * s) / h + 0.5f)
    }
}

/** The colours of an effect and how it moves, for the shaders. */
class Movement(val kind: Int, colours: List<String>) {
    val count = colours.size.coerceAtLeast(1)

    /** The colours in a ring, 256 wide: each blends into the next, and the last into the first. */
    val ring: Bitmap = Bitmap.createBitmap(256, 1, Bitmap.Config.ARGB_8888).also { b ->
        val rgb = colours.ifEmpty { listOf("#ffffff") }.map(Hues::rgb)
        for (i in 0 until 256) {
            val at = (i + 0.5f) / 256 * rgb.size - 0.5f
            val k = kotlin.math.floor(at).toInt()
            val t = at - k
            val p = rgb[Math.floorMod(k, rgb.size)]
            val q = rgb[Math.floorMod(k + 1, rgb.size)]
            fun c(n: Int) = (p[n] + (q[n] - p[n]) * t).toInt()
            b.setPixel(i, 0, android.graphics.Color.rgb(c(0), c(1), c(2)))
        }
    }

    /** One of its colours, for a picture that does not move. */
    fun middle(n: Int): String = ring.getPixel(((n + 0.5f) / count * 256).toInt() % 256, 0).let { Hues.hex((it shr 16) and 0xFF, (it shr 8) and 0xFF, it and 0xFF) }

    companion object {
        private val KINDS = listOf("still", "flow", "wave", "trail", "breathe", "jump", "flash")
        fun kind(motion: String): Int = KINDS.indexOf(motion).coerceAtLeast(0).let { if (it == 0) 1 else it }
        /** Rounds a second at the car's six speeds. The quick ones flash no more than two and a half times a second. */
        private val PACE = floatArrayOf(0.08f, 0.14f, 0.22f, 0.33f, 0.48f, 0.66f)
        fun pace(speed: Int): Float = PACE[speed.coerceIn(1, 6) - 1]
    }
}

/** The light of the whole screen. Tell it what the cabin shows; it moves there by itself, and rests when it has. */
@Stable
class LightState {
    val engine = LightEngine()
    internal var frame by mutableIntStateOf(0)
    private var awake = false
    private var rounds by mutableIntStateOf(0)
    internal var movement: Movement? = null
    private var size = Size.Zero
    private var shown: Look? = null
    /** Nothing has been lit yet: the first light comes up out of the dark, and takes its time. */
    private var dark = true
    /** No waves: things are simply there ("remove animations"). */
    var still = false

    /** Where the next change was asked for, if a finger asked for it. */
    private var from: Offset? = null
    private var fromAt = 0L

    private data class Look(val power: Boolean, val front: String, val feet: String, val effect: String?)

    /** A finger is here: a change that follows spreads from it. */
    fun touched(at: Offset) {
        from = at
        fromAt = android.os.SystemClock.uptimeMillis()
    }

    fun sized(s: Size) { size = s }

    /** What the cabin shows by itself or because of a control. [centre]: where the car is, for a change nobody touched the screen for. */
    fun show(scene: Scene, movement: (Effect) -> Movement?, centre: Offset, drag: Boolean) {
        val look = Look(scene.power, scene.front.hex, scene.feet.hex, scene.effect?.id)
        engine.pace = if (scene.effect != null && scene.power && !still) Movement.pace(scene.speed) else 0f
        engine.levels(scene.front.level, scene.feet.level, now = dark)
        val was = shown
        if (look != was) {
            shown = look
            val lit = if (scene.power) 1f else 0f
            fun light(hex: String) = LightEngine.linear(hex).also { for (i in 0..2) it[i] *= lit }
            val same = was != null && was.power == look.power && was.effect == look.effect
            if (drag && same && scene.effect == null) engine.tint(light(look.front), light(look.feet))
            else {
                scene.effect?.let { e -> if (was?.effect != e.id) this.movement = movement(e) }
                val at = from.takeIf { android.os.SystemClock.uptimeMillis() - fromAt < TOUCH_MS } ?: centre
                val quiet = still || size == Size.Zero
                val black = FloatArray(3)
                if (dark && !quiet) engine.show(black, black, false, at.x, at.y, 1f, 0f)
                val reach = LightEngine.reach(at.x, at.y, size.width, size.height) * 1.25f
                engine.show(
                    light(look.front), light(look.feet), scene.effect != null && scene.power, at.x, at.y, reach,
                    if (quiet) 0f else if (dark) FIRST_S else if (scene.power) LIGHT_S else DARK_S,
                )
                dark = false
            }
        }
        wake()
    }

    /** The music's light, as the cabin gets it: gliding, never spreading. */
    fun show(music: MusicLight) {
        shown = null // whatever comes after the music is new
        dark = false
        engine.pace = 0f
        engine.levels(music.frontLevel, music.feetLevel)
        val f = LightEngine.linear(music.front)
        val g = LightEngine.linear(music.feet)
        if (engine.waves.isEmpty() || engine.top?.moving == true) engine.show(f, g, false, size.width / 2, size.height / 2, size.height, if (still) 0f else LIGHT_S)
        else engine.glide(f, g)
        wake()
    }

    /** Someone speaks: the cabin's light moves with the voice, 0 to 1. */
    fun voice(level: Float) {
        if (still || level < 0.04f) return
        engine.speak(level)
        wake()
    }

    /** Drawn once more, though nothing has moved. */
    internal fun again() { frame++ }

    /** For whoever draws the same light again: told when it moves on. */
    fun watch() { frame }

    fun pulse(part: Part) {
        if (!still) engine.pulse(part != Part.FEET, part != Part.FRONT)
        wake()
    }

    /** Out of rest begins a new round of [Run]: a loop that has just ended cannot be gone on with. */
    private fun wake() {
        frame++
        if (!awake) {
            awake = true
            rounds++
        }
    }

    /**
     * Runs only while something moves. What answers a finger is drawn as often as the screen can; an effect going round by
     * itself is as smooth at sixty a second, and at thirty once nobody has touched the phone for a while.
     */
    @Composable
    internal fun Run() {
        if (rounds == 0) return
        LaunchedEffect(rounds) {
            val slow = slowness()
            var last = withFrameNanos { it }
            while (awake) withFrameNanos { t ->
                val gone = (t - last) / 1e9f
                val rest = when {
                    engine.answering -> 0f
                    android.os.SystemClock.uptimeMillis() - fromAt > ALONE_MS -> 0.030f
                    else -> 0.0145f
                }
                if (gone < rest) return@withFrameNanos
                last = t
                // after a pause the light goes on from where it was, not from where it would be by now
                awake = engine.step((gone / slow).coerceIn(0f, 0.05f))
                frame++
            }
        }
    }

    companion object {
        private const val TOUCH_MS = 700L
        private const val ALONE_MS = 40_000L
        private const val LIGHT_S = 1.05f
        private const val DARK_S = 0.7f
        private const val FIRST_S = 1.6f
    }
}

/** Draws [light] over the whole screen, the car at [place]. */
@Composable
fun LightField(light: LightState, picture: CabinPicture?, place: () -> Place, modifier: Modifier = Modifier) {
    light.Run()
    val painter = remember { if (Build.VERSION.SDK_INT >= 33) ShaderStage() else PlainStage() }
    Spacer(
        modifier.drawBehind {
            light.frame // drawn again when it moves on
            painter.draw(this, light, picture, place())
        },
    )
}

internal interface StagePainter {
    fun draw(scope: DrawScope, light: LightState, picture: CabinPicture?, place: Place)
}

@RequiresApi(33)
private class ShaderStage : StagePainter {
    private val shader = RuntimeShader(Shaders.STAGE)
    private val paint = Paint().also { it.shader = shader }
    private var pictured: CabinPicture? = null
    private var moved: Movement? = null
    private val front = FloatArray(12)
    private val feet = FloatArray(12)
    private val wave = FloatArray(16)
    private val how = FloatArray(8)

    private fun raw(b: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP) =
        BitmapShader(b, tile, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

    init {
        val dark = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
        shader.setInputBuffer("uA", raw(dark))
        shader.setInputBuffer("uB", raw(dark))
        shader.setInputBuffer("uPal", raw(dark))
        shader.setFloatUniform("uImg", 1f, 1f)
        shader.setFloatUniform("uScaleA", 1f, 1f, 1f)
        shader.setFloatUniform("uScaleB", 1f, 1f)
        shader.setFloatUniform("uCount", 1f)
        shader.setFloatUniform("uLine", FloatArray(36))
    }

    override fun draw(scope: DrawScope, light: LightState, picture: CabinPicture?, place: Place) {
        if (picture != null && picture !== pictured) {
            pictured = picture
            shader.setInputBuffer("uA", raw(picture.a))
            shader.setInputBuffer("uB", raw(picture.b))
            shader.setFloatUniform("uImg", picture.width.toFloat(), picture.height.toFloat())
            shader.setFloatUniform("uScaleA", picture.scaleA)
            shader.setFloatUniform("uScaleB", picture.scaleB)
            shader.setFloatUniform("uLine", picture.lines)
        }
        val m = light.movement
        if (m != null && m !== moved) {
            moved = m
            shader.setInputBuffer("uPal", raw(m.ring, Shader.TileMode.REPEAT))
            shader.setFloatUniform("uCount", m.count.toFloat())
        }
        val e = light.engine
        for (i in 0 until 4) {
            val w = e.waves.getOrNull(i)
            for (c in 0..2) {
                front[i * 3 + c] = w?.front?.get(c) ?: 0f
                feet[i * 3 + c] = w?.feet?.get(c) ?: 0f
            }
            val soft = scope.size.width * 0.16f + (w?.radius ?: 0f) * 0.32f
            wave[i * 4] = w?.x ?: 0f
            wave[i * 4 + 1] = w?.y ?: 0f
            wave[i * 4 + 2] = w?.radius ?: -1e5f
            wave[i * 4 + 3] = soft
            how[i * 2] = if (w?.moving == true) 1f else 0f
            how[i * 2 + 1] = if (w == null) 0f else w.glow * (1f - w.part)
        }
        shader.setFloatUniform("uKind", if (m != null && e.waves.any { it.moving }) m.kind.toFloat() else 0f)
        shader.setFloatUniform("uFront", front)
        shader.setFloatUniform("uFeet", feet)
        shader.setFloatUniform("uWave", wave)
        shader.setFloatUniform("uHow", how)
        shader.setFloatUniform("uLit", e.front, e.feet)
        shader.setFloatUniform("uPulse", 1.1f * e.frontPulse, 1.1f * e.feetPulse)
        shader.setFloatUniform("uTime", e.phase)
        shader.setFloatUniform("uCar", place.x, place.y)
        shader.setFloatUniform("uTurn", cos(place.turn), sin(place.turn))
        shader.setFloatUniform("uPx", place.px)
        shader.setFloatUniform("uShow", if (picture == null) 0f else place.show)
        shader.setFloatUniform("uMoon", place.moon)
        shader.setFloatUniform("uRoom", place.room)
        scope.drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, scope.size.width, scope.size.height, paint) }
    }
}

/**
 * Android 12 and older: the same light added up in plain code, on a small picture stretched over the screen while anything
 * moves. Once all stands still, a sharp one is worked out beside, and takes its place.
 */
private class PlainStage : StagePainter {
    private data class Seen(val w: Float, val h: Float, val x: Float, val y: Float, val px: Float, val turn: Float, val show: Float, val room: Float, val light: List<Float>)

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var coarse: Bitmap? = null
    private var sharp: Pair<Seen, Bitmap>? = null
    private var asked: Seen? = null
    private val at = RectF()

    override fun draw(scope: DrawScope, light: LightState, picture: CabinPicture?, place: Place) {
        at.set(0f, 0f, scope.size.width, scope.size.height)
        val e = light.engine
        val top = e.top
        val seen = if (picture == null || top == null || top.moving || !e.resting) null
        else Seen(
            scope.size.width, scope.size.height, place.x, place.y, place.px, place.turn, place.show, place.room, top.front.map { it * e.front } + top.feet.map { it * e.feet },
        )
        val b = sharp?.takeIf { it.first == seen }?.second ?: coarse(scope, light, picture, place).also { if (seen != null && picture != null && seen != asked) sharpen(seen, light, picture, place) }
        scope.drawIntoCanvas { it.nativeCanvas.drawBitmap(b, null, at, paint) }
    }

    private fun coarse(scope: DrawScope, light: LightState, picture: CabinPicture?, place: Place): Bitmap {
        val w = 162
        val h = (w * scope.size.height / scope.size.width).toInt().coerceIn(1, 420)
        val b = coarse?.takeIf { it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { coarse = it }
        CabinPainter.stage(b, scope.size.width / w, light, picture, place)
        return b
    }

    private fun sharpen(seen: Seen, light: LightState, picture: CabinPicture, place: Place) {
        asked = seen
        main.removeCallbacksAndMessages(this)
        // a page that turns or a list that rolls asks at every step: only the last one is worked out
        main.postAtTime({
            worker.execute {
                val b = CabinPainter.still(540, seen.w, seen.h, seen.light, picture, place)
                main.post {
                    if (asked == seen && b != null) {
                        sharp = seen to b
                        light.again()
                    }
                }
            }
        }, this, android.os.SystemClock.uptimeMillis() + 90)
    }

    private companion object {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        val worker: java.util.concurrent.Executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    }
}
