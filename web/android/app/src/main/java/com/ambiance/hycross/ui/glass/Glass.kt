package com.ambiance.hycross.ui.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.light.Shaders
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What lies behind the glass: the screen without its controls, recorded as it is drawn ([behindGlass]) and drawn again,
 * blurred and bent, inside each pane ([glass]).
 *
 * @param watch reads whatever makes the screen behind change (its light, how far a page is scrolled). A pane has to be
 * told: Android passes a change on only to the first place a recording is drawn in.
 */
@Stable
class Backdrop(internal val layer: GraphicsLayer, internal val watch: () -> Unit) {
    internal var at = Offset.Zero
    /** Plain dark panes instead ("Reduce blur"). */
    var solid by mutableStateOf(false)
}

/** What lies on the screen takes the touches that land on it: a near miss of a button is not a tap on what is hidden below. */
fun Modifier.takesTouches(): Modifier = pointerInput(Unit) {}

val LocalBackdrop = staticCompositionLocalOf<Backdrop> { error("nothing behind the glass") }

@Composable
fun rememberBackdrop(watch: () -> Unit): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember { Backdrop(layer, watch) }
}

fun Modifier.behindGlass(b: Backdrop): Modifier = this
    .onGloballyPositioned { b.at = it.positionInRoot() }
    .graphicsLayer {}
    .drawWithContent {
        b.layer.record { this@drawWithContent.drawContent() }
        drawLayer(b.layer)
    }

/**
 * A pane of glass.
 *
 * @param round its corners; half its height or more makes a capsule
 * @param lift 0 to 1, lighter: pressed, or chosen
 * @param tint how dark, for words to stand on whatever light is behind
 */
@Composable
fun Modifier.glass(round: Dp, tint: Float = 0.42f, blur: Dp = 18.dp, lift: () -> Float = { 0f }): Modifier {
    val b = LocalBackdrop.current
    if (b.solid || Build.VERSION.SDK_INT < 31) return clip(RoundedCornerShape(round)).drawBehind { plain(round.toPx(), lift()) }
    val layer = rememberGraphicsLayer()
    val pane = remember { Pane() }
    return this
        .onGloballyPositioned {
            val p = it.positionInRoot()
            if (p != pane.at) pane.at = p
        }
        .graphicsLayer {}
        .drawBehind {
            b.watch()
            val pad = (blur.toPx() * 2.2f).roundToInt()
            val w = size.width.roundToInt()
            val h = size.height.roundToInt()
            if (w <= 0 || h <= 0) return@drawBehind
            pane.effect(this, w, h, pad, round.toPx(), blur.toPx(), tint, lift())?.let { layer.renderEffect = it }
            val at = pane.at - b.at
            layer.record(IntSize(w + 2 * pad, h + 2 * pad)) {
                translate(pad - at.x, pad - at.y) { drawLayer(b.layer) }
            }
            if (Build.VERSION.SDK_INT >= 33) translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
            else {
                // no lens before Android 13: only the blur, cut to shape
                val shape = androidx.compose.ui.graphics.Path().apply {
                    addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(min(round.toPx(), size.minDimension / 2))))
                }
                drawContext.canvas.save()
                drawContext.canvas.clipPath(shape)
                translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(layer) }
                drawRect(Color.Black.copy(alpha = tint))
                drawContext.canvas.restore()
                plain(round.toPx(), lift(), fill = false)
            }
        }
}

private class Pane {
    var at by mutableStateOf(Offset.Zero)
    private var made: List<Any>? = null
    private var shader: RuntimeShader? = null

    /** The blur and the lens for this size, or null when they are as before. */
    fun effect(scope: DrawScope, w: Int, h: Int, pad: Int, round: Float, blur: Float, tint: Float, lift: Float): androidx.compose.ui.graphics.RenderEffect? {
        val key = listOf(w, h, pad, round, blur, tint, lift)
        if (key == made || Build.VERSION.SDK_INT < 31) return null
        made = key
        val soft = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
        if (Build.VERSION.SDK_INT < 33) return soft.asComposeRenderEffect()
        val s = shader ?: RuntimeShader(Shaders.GLASS).also { shader = it }
        s.setFloatUniform("uAt", pad.toFloat(), pad.toFloat())
        s.setFloatUniform("uSize", w.toFloat(), h.toFloat())
        s.setFloatUniform("uRound", min(round, min(w, h) / 2f))
        s.setFloatUniform("uRim", with(scope) { min(13.dp.toPx(), min(w, h) * 0.36f) })
        s.setFloatUniform("uBend", with(scope) { 15.dp.toPx() })
        s.setFloatUniform("uTint", tint)
        s.setFloatUniform("uLift", lift)
        return RenderEffect.createChainEffect(RenderEffect.createRuntimeShaderEffect(s, "content"), soft).asComposeRenderEffect()
    }
}

/** Where there is no blur, or it is not wanted. */
private fun DrawScope.plain(round: Float, lift: Float, fill: Boolean = true) {
    val r = CornerRadius(min(round, size.minDimension / 2))
    if (fill) drawRoundRect(Color(0xF0141418), cornerRadius = r)
    if (lift > 0f) drawRoundRect(Color.White.copy(alpha = 0.08f * lift), cornerRadius = r)
    val line = 1.dp.toPx()
    drawRoundRect(
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))),
        topLeft = Offset(line / 2, line / 2), size = Size(size.width - line, size.height - line), cornerRadius = r, style = Stroke(line),
    )
}
