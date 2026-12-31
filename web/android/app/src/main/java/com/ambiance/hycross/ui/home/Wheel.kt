package com.ambiance.hycross.ui.home

import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** A colour as Compose has it. */
fun colour(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

private const val WHEEL = """
    uniform float2 uMid;
    uniform float uR;
    uniform float uOn;
    half4 main(float2 p) {
        float2 v = (p - uMid) / uR;
        float far = length(v);
        float h = (atan(v.y, v.x) / 6.2831853 + 1.25) * 6.0;       // red at the top, clockwise
        float e = min(far, 1.0);
        float rich = e * e * 0.35 + e * 0.65;
        float3 k = mod(float3(5.0, 3.0, 1.0) + h, 6.0);
        float3 c = 1.0 - rich * max(float3(0.0), min(min(k, 4.0 - k), float3(1.0)));
        // light, not paint: fullest in the middle, and it does not end at the edge
        float body = smoothstep(1.0 + 1.2 / uR, 1.0 - 1.2 / uR, far);
        float halo = 0.42 * exp(-max(far - 1.0, 0.0) * 7.5) * (1.0 - body);
        c = mix(c, c * (0.86 + 0.14 * (1.0 - e * e)), 0.8);
        c += 0.22 * smoothstep(0.955, 1.0, far) * body;
        float a = clamp(body + halo, 0.0, 1.0) * uOn;
        return half4(half3(c) * half(a), half(a));
    }
"""

/**
 * The wheel of colours, grown out of the place that was touched. White in the middle, and every colour round it; the
 * finger goes over it and the car follows at once.
 *
 * @param from where it opens, and where it goes back to
 * @param other the colour of the part that is not being coloured, shown small for comparison
 * @param beside the screen was touched beside the wheel
 */
@Composable
fun Wheel(
    from: Offset, middle: Offset, radius: Float, hex: String, other: String?, open: Boolean, gone: () -> Unit, beside: (Offset) -> Unit,
    change: (String, moving: Boolean) -> Unit,
) {
    val grown = remember { Animatable(0f) }
    val still = LocalStill.current
    val touch = LocalTouch.current
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val place = Colours.place(hex).let { Offset(it.first, it.second) }
    val thumb = remember { Animatable(place, Offset.VectorConverter) }
    val big = remember { Animatable(0f) }
    val tell = rememberUpdatedState(change)
    val away = rememberUpdatedState(beside)
    LaunchedEffect(open) {
        if (open) grown.animateTo(1f, if (still) androidx.compose.animation.core.snap() else Motion.lively())
        else {
            grown.animateTo(0f, if (still) androidx.compose.animation.core.snap() else Motion.quick())
            gone()
        }
    }
    LaunchedEffect(place, held) { if (!held) thumb.animateTo(place, Motion.smooth()) }
    LaunchedEffect(held) { big.animateTo(if (held) 1f else 0f, Motion.lively()) }

    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(WHEEL) else null }
    val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val white = remember(middle, radius) { RadialGradient(middle.x, middle.y, radius, -1, 0x00FFFFFF, Shader.TileMode.CLAMP) }
    val hues = remember(middle) {
        SweepGradient(middle.x, middle.y, IntArray(13) { android.graphics.Color.HSVToColor(floatArrayOf((it * 30f + 90f) % 360f, 1f, 1f)) }, null)
    }

    Canvas(
        Modifier
            .fillMaxSize()
            .semantics { contentDescription = "Colour wheel. The colours below do the same." }
            .pointerInput(middle, radius, open) {
                if (!open) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(p: Offset) = (p - middle) / radius
                    if (at(down.position).getDistance() > 1.12f) {
                        // as the finger lifts: a swipe back from the edge begins here too, and Android then takes it away
                        waitForUpOrCancellation()?.let { away.value(down.position) }
                        return@awaitEachGesture
                    }
                    down.consume()
                    held = true
                    var hue = -1
                    fun go(p: Offset, moving: Boolean) {
                        val v = at(p)
                        val far = v.getDistance()
                        val inside = if (far > 1f) v / far else v
                        scope.launch { if (moving && (thumb.value - inside).getDistance() < 0.25f) thumb.snapTo(inside) else thumb.animateTo(inside, Motion.quick()) }
                        val next = Colours.at(inside.x, inside.y)
                        val step = if (far < 0.16f) 99 else (Colours.hueAndRichness(next).first / 20f).toInt()
                        if (hue >= 0 && step != hue) touch.tick(if (step == 99) 0.7f else 0.22f)
                        hue = step
                        tell.value(next, moving)
                    }
                    go(down.position, false)
                    touch.click()
                    var last = down.position
                    drag(down.id) { c ->
                        c.consume()
                        last = c.position
                        go(c.position, true)
                    }
                    held = false
                    if (hypot(last.x - down.position.x, last.y - down.position.y) > 1f) go(last, true)
                }
            },
    ) {
        val g = grown.value
        if (g <= 0.001f) return@Canvas
        val r = radius * g
        // it opens where the finger was and drifts to its place as it grows
        val mid = from + (middle - from) * g.coerceAtMost(1f)
        drawIntoCanvas { c ->
            if (shader != null && Build.VERSION.SDK_INT >= 33) {
                shader.setFloatUniform("uMid", mid.x, mid.y)
                shader.setFloatUniform("uR", r)
                shader.setFloatUniform("uOn", (g * 1.6f).coerceIn(0f, 1f))
                paint.shader = shader
                c.nativeCanvas.drawCircle(mid.x, mid.y, r * 1.7f, paint)
            } else {
                paint.alpha = (255 * g.coerceIn(0f, 1f)).toInt()
                paint.shader = hues
                c.nativeCanvas.drawCircle(mid.x, mid.y, r, paint)
                paint.shader = white
                c.nativeCanvas.drawCircle(mid.x, mid.y, r, paint)
            }
        }
        if (g < 0.5f) return@Canvas
        val seen = ((g - 0.5f) * 2f).coerceIn(0f, 1f)
        if (other != null) {
            val o = Colours.place(other)
            val at = mid + Offset(o.first, o.second) * r
            drawCircle(Color.Black.copy(alpha = 0.35f * seen), 9.dp.toPx(), at)
            drawCircle(Color.White.copy(alpha = 0.9f * seen), 7.dp.toPx(), at)
            drawCircle(colour(other).copy(alpha = seen), 5.dp.toPx(), at)
        }
        val at = mid + thumb.value * r
        val size = (15.dp.toPx() + 17.dp.toPx() * big.value) * seen
        drawCircle(Color.Black.copy(alpha = 0.28f), size + 3.dp.toPx(), at + Offset(0f, 1.5f.dp.toPx()))
        drawCircle(colour(hex), size, at)
        drawCircle(Color.White, size, at, style = Stroke(3.dp.toPx()))
    }
}
