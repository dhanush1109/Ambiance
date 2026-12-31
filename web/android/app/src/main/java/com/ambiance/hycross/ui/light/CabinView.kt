package com.ambiance.hycross.ui.light

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntSize
import com.ambiance.hycross.cabin.Light
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.math.pow

/** Which part of the car a small picture shows. */
enum class View {
    /** The dash and the front seats. */
    FRONT,
    /** The whole car on its side, nose to the right. */
    LYING,
}

/**
 * The time that small moving pictures share. It runs only while one of them is on the screen, and stops for good some
 * time after the last touch: a phone left lying in the car should not be drawing for nobody.
 */
@Stable
class PictureClock {
    var time by mutableFloatStateOf(0f); private set
    private var touched by mutableIntStateOf(0)

    fun touch() { touched++ }

    @Composable
    fun Run(on: Boolean) {
        LaunchedEffect(on, touched) {
            if (!on) return@LaunchedEffect
            val slow = slowness()
            var last = withFrameNanos { it }
            var left = AWAKE_S
            while (left > 0f) withFrameNanos { t ->
                val dt = ((t - last) / 1e9f / slow).coerceIn(0f, 0.1f)
                last = t
                left -= dt
                time = (time + dt * (left / 1.5f).coerceIn(0f, 1f)) % 840f // it comes to rest rather than freezing
            }
        }
    }

    private companion object {
        const val AWAKE_S = 25f
    }
}

/** How much slower the phone is set to show movement (its developer options): what moves by the clock follows it as well. */
internal suspend fun slowness(): Float = currentCoroutineContext()[MotionDurationScale]?.scaleFactor?.takeIf { it > 0f } ?: 1f

/** The cabin in one light. [glow] 1 is as it will look; a little more while it is pressed. */
@Composable
fun CabinView(
    picture: CabinPicture?, front: Light, feet: Light, view: View, modifier: Modifier = Modifier,
    movement: Movement? = null, time: () -> Float = { 0f }, glow: () -> Float = { 1f },
) {
    if (picture == null) return Spacer(modifier)
    if (Build.VERSION.SDK_INT >= 33) {
        val painter = remember(picture) { LookShader.of(picture) }
        Spacer(modifier.drawBehind { painter.draw(this, front, feet, view, movement, time(), glow()) })
    } else {
        val still by produceState<Bitmap?>(null, picture, front, feet, view, movement) {
            value = withContext(Dispatchers.Default) {
                val f = movement?.let { Light(it.middle(0), 7) } ?: front
                val g = movement?.let { Light(it.middle(1), 5) } ?: feet
                val (mid, wide) = where(picture, view)
                if (view == View.FRONT) CabinPainter.look(picture, f, g, 240, 190, (mid.first / picture.width) - wide / 2, (mid.second / picture.height) - wide * picture.width / picture.height * 190 / 240 / 2, wide)
                else CabinPainter.lying(CabinPainter.look(picture, f, g, 104, 225, 0f, 0f, 1f))
            }
        }
        Spacer(
            modifier.drawBehind {
                still?.let { drawImage(it.asImageBitmap(), dstSize = IntSize(size.width.toInt(), size.height.toInt())) }
            },
        )
    }
}

/** The middle of a view in the picture's px, and how much of the picture's width (or height, lying) it shows. */
private fun where(p: CabinPicture, view: View): Pair<Pair<Float, Float>, Float> {
    if (view == View.LYING) return (p.width / 2f to (p.car[1] + p.car[3]) / 2 * p.height) to (p.car[3] - p.car[1]) * 1.05f
    val dash = p.lamps.first { it.id == "dash-l" }.path.map { it.second }.average().toFloat()
    return (p.width / 2f to (dash + 0.105f) * p.height) to 0.84f
}

/**
 * One for all the small pictures: a page of them would else prepare the same program eight times over. What is drawn keeps
 * the numbers it was drawn with.
 */
@RequiresApi(33)
private class LookShader private constructor(private val picture: CabinPicture) {
    private val shader = RuntimeShader(Shaders.LOOK)
    private val paint = Paint().also { it.shader = shader }
    private var small: Boolean? = null
    private var moved: Movement? = null

    companion object {
        private var last: LookShader? = null
        fun of(picture: CabinPicture): LookShader = last?.takeIf { it.picture === picture } ?: LookShader(picture).also { last = it }
    }

    private fun raw(b: Bitmap, tile: Shader.TileMode = Shader.TileMode.CLAMP) =
        BitmapShader(b, tile, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

    init {
        shader.setInputBuffer("uPal", raw(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        shader.setFloatUniform("uCount", 1f)
        shader.setFloatUniform("uKind", 1f)
        shader.setFloatUniform("uScaleA", picture.scaleA)
        shader.setFloatUniform("uScaleB", picture.scaleB)
    }

    fun draw(scope: DrawScope, front: Light, feet: Light, view: View, movement: Movement?, time: Float, glow: Float) {
        val s: Size = scope.size
        if (s.minDimension <= 0f) return
        val (mid, part) = where(picture, view)
        val per = if (view == View.LYING) maxOf(part * picture.height / s.width, 0.86f * picture.width / s.height) else part * picture.width / s.width
        // the small maps where they are fine enough: fewer px to read for the same picture
        val little = per > picture.width.toFloat() / picture.smallA.width * 0.62f
        if (little != small) {
            small = little
            val a = if (little) picture.smallA else picture.a
            val b = if (little) picture.smallB else picture.b
            shader.setInputBuffer("uA", raw(a))
            shader.setInputBuffer("uB", raw(b))
            shader.setFloatUniform("uImg", a.width.toFloat(), a.height.toFloat())
        }
        val k = if (little) picture.smallA.width.toFloat() / picture.width else 1f
        if (movement != null && movement !== moved) {
            moved = movement
            shader.setInputBuffer("uPal", raw(movement.ring, Shader.TileMode.REPEAT))
            shader.setFloatUniform("uCount", movement.count.toFloat())
            shader.setFloatUniform("uKind", movement.kind.toFloat())
        }
        fun light(l: Light) = LightEngine.linear(l.hex).also { c -> val p = (l.level / 9f).pow(1.6f); for (i in 0..2) c[i] *= p }
        shader.setFloatUniform("uFront", light(front))
        shader.setFloatUniform("uFeet", light(feet))
        shader.setFloatUniform("uMoves", if (movement != null) 1f else 0f)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uGlow", glow)
        shader.setFloatUniform("uSize", s.width, s.height)
        shader.setFloatUniform("uMid", mid.first * k, mid.second * k)
        shader.setFloatUniform("uPer", per * k)
        shader.setFloatUniform("uLying", if (view == View.LYING) 1f else 0f)
        scope.drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, s.width, s.height, paint) }
    }
}
