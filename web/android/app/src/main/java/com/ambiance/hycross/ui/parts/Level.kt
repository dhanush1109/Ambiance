package com.ambiance.hycross.ui.parts

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A thick slider in whole steps, filled with light. The fill follows the finger without steps, and the finger feels each
 * step go by; let go, it settles on the nearest. Pushed past either end, the whole slider gives a little.
 *
 * @param value the step it stands on
 * @param between a choice between two ends rather than an amount: a knob, and no fill
 * @param change told of each new step; [moving] while the finger is still on it
 */
@Composable
fun Level(
    value: Int, steps: IntRange, name: String, say: (Int) -> String, icon: Icon, light: () -> List<Color>, modifier: Modifier = Modifier,
    enabled: Boolean = true, between: Boolean = false, change: (Int, moving: Boolean) -> Unit,
) {
    val span = (steps.last - steps.first).toFloat()
    fun part(v: Int) = (v - steps.first) / span
    val at = remember { Animatable(part(value)) }
    val over = remember { Animatable(0f) }
    var held by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val touch = LocalTouch.current
    val still = LocalStill.current
    val tell = rememberUpdatedState(change)
    val now = rememberUpdatedState(value)
    LaunchedEffect(value, steps, held) { if (!held) if (still) at.snapTo(part(value)) else at.animateTo(part(value), Motion.smooth()) }

    Canvas(
        modifier
            .graphicsLayer {
                val o = over.value
                scaleX = 1f + 0.045f * kotlin.math.abs(o)
                scaleY = 1f - 0.05f * kotlin.math.abs(o)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (o < 0) 1f else 0f, 0.5f)
            }
            .semantics {
                contentDescription = name
                stateDescription = say(now.value)
                progressBarRangeInfo = ProgressBarRangeInfo(now.value.toFloat(), steps.first.toFloat()..steps.last.toFloat(), steps.last - steps.first - 1)
                if (enabled) setProgress { v -> tell.value(v.roundToInt().coerceIn(steps), false); true }
            }
            .pointerInput(enabled, steps) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown() // one that only stops a rolling page is the page's
                    var step = now.value
                    fun go(x: Float, moving: Boolean) {
                        val inside = x.coerceIn(0f, 1f)
                        scope.launch { at.snapTo(inside) }
                        val past = if (x < 0f) x else if (x > 1f) x - 1f else 0f
                        scope.launch { over.snapTo((past * 2.2f).coerceIn(-1f, 1f)) }
                        val next = steps.first + (inside * span).roundToInt()
                        if (next != step) {
                            step = next
                            touch.tick(0.25f + 0.5f * inside)
                            tell.value(next, moving)
                        }
                    }
                    val start = at.value
                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                    if (first != null) {
                        // dragged from wherever the finger is: the fill moves with it rather than jumping under it
                        held = true
                        val from = down.position.x
                        go(start + (first.position.x - from) / size.width, true)
                        horizontalDrag(first.id) { c ->
                            if (c.positionChange() != Offset.Zero) c.consume()
                            go(start + (c.position.x - from) / size.width, true)
                        }
                        held = false
                        scope.launch { over.animateTo(0f, Motion.lively()) }
                        tell.value(step, false)
                    } else if (currentEvent.changes.none { it.pressed } && currentEvent.changes.none { it.isConsumed }) {
                        // tapped: there
                        val next = steps.first + ((down.position.x / size.width).coerceIn(0f, 1f) * span).roundToInt()
                        if (next != step) {
                            touch.tick()
                            tell.value(next, false)
                        }
                    }
                }
            },
    ) {
        val r = CornerRadius(size.height / 2)
        val pill = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), r)) }
        clipPath(pill) {
            drawRect(Color.White.copy(alpha = 0.09f))
            val x = at.value
            if (between) {
                val g = 4.dp.toPx()
                val wide = size.height * 1.5f
                for (i in 0..(steps.last - steps.first)) drawCircle(Color.White.copy(alpha = 0.22f), 2.dp.toPx(), Offset(g + wide / 2 + (size.width - 2 * g - wide) * i / span, size.height / 2))
                val left = g + (size.width - 2 * g - wide) * x
                drawRoundRect(Color.White, Offset(left, g), Size(wide, size.height - 2 * g), CornerRadius(size.height / 2 - g))
                inset(left + wide / 2 - 11.dp.toPx(), (size.height - 22.dp.toPx()) / 2, size.width - left - wide / 2 - 11.dp.toPx(), (size.height - 22.dp.toPx()) / 2) {
                    icon(icon, Color.Black.copy(alpha = 0.8f), weight = 1.9f)
                }
                return@clipPath
            }
            val end = size.height * 0.5f + (size.width - size.height * 0.5f) * x
            val cols = light()
            // the light itself, a little lifted so that deep blues are still seen on black
            fun lit(c: Color) = lerp(c, Color.White, if (c.luminance() < 0.08f) 0.22f else 0.06f)
            val shape = CornerRadius(size.height * 0.28f)
            if (x > 0.001f) {
                val seen = 0.4f + 0.6f * (x * 1.6f).coerceAtMost(1f)
                drawRoundRect(Brush.horizontalGradient(cols.map(::lit), 0f, end), size = Size(end, size.height), cornerRadius = shape, alpha = seen)
                drawRoundRect(
                    Brush.verticalGradient(0f to Color.White.copy(alpha = 0.30f), 0.5f to Color.White.copy(alpha = 0.04f), 1f to Color.Transparent),
                    size = Size(end, size.height), cornerRadius = shape, alpha = seen,
                )
            }
            val onLight = x > 0.11f && lit(cols.first()).luminance() > 0.16f
            val s = 22.dp.toPx() * (0.86f + 0.2f * x)
            inset(16.dp.toPx() + (22.dp.toPx() - s) / 2, (size.height - s) / 2, size.width - 16.dp.toPx() - (22.dp.toPx() + s) / 2, (size.height - s) / 2) {
                icon(icon, if (onLight) Color.Black.copy(alpha = 0.78f) else Ink.High, weight = 1.9f)
            }
        }
    }
}
