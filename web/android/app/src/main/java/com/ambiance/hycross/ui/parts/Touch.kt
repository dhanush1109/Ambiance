package com.ambiance.hycross.ui.parts

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.Motion
import kotlinx.coroutines.launch

/** What the phone lets the finger feel. Short and dry; nothing for what the finger did not do. */
class Touch(ctx: Context) {
    private val motor: Vibrator? = ctx.getSystemService(Vibrator::class.java)?.takeIf { it.hasVibrator() }
    private val fine = Build.VERSION.SDK_INT >= 30 && motor?.areAllPrimitivesSupported(
        VibrationEffect.Composition.PRIMITIVE_TICK, VibrationEffect.Composition.PRIMITIVE_CLICK,
    ) == true
    var on = true
    private var last = 0L

    private fun play(primitive: Int, scale: Float, plain: Int) {
        val m = motor ?: return
        val now = SystemClock.uptimeMillis()
        if (!on || now - last < 25) return
        last = now
        val e = if (fine && Build.VERSION.SDK_INT >= 30) VibrationEffect.startComposition().addPrimitive(primitive, scale).compose()
        else if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(plain)
        else return
        if (Build.VERSION.SDK_INT >= 33) m.vibrate(e, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)) else m.vibrate(e)
    }

    /** One step of a slider, or a hue gone past. */
    fun tick(strength: Float = 0.45f) = play(TICK, strength, 2 /* EFFECT_TICK */)
    /** Something was chosen. */
    fun click() = play(CLICK, 0.55f, 0 /* EFFECT_CLICK */)
    /** Something large: the lights went on or off. */
    fun thud() = play(CLICK, 0.95f, 5 /* EFFECT_HEAVY_CLICK */)

    private companion object {
        const val TICK = 7 // VibrationEffect.Composition.PRIMITIVE_TICK
        const val CLICK = 1 // VibrationEffect.Composition.PRIMITIVE_CLICK
    }
}

val LocalTouch = staticCompositionLocalOf<Touch> { error("no touch") }

/**
 * Something to press: it gives way under the finger at once, and springs back. [press] runs when the finger lifts on it.
 *
 * @param verb what a double tap does, for a screen reader, where the name alone does not say: "turn off"
 */
@Composable
fun Modifier.press(verb: String? = null, enabled: Boolean = true, give: Float = 0.94f, role: Role = Role.Button, press: () -> Unit): Modifier {
    val scope = rememberCoroutineScope()
    val down = remember { Animatable(0f) }
    val act = rememberUpdatedState(press)
    val still = LocalStill.current
    return this
        .graphicsLayer {
            val s = 1f - (1f - give) * down.value
            scaleX = s
            scaleY = s
        }
        .semantics(mergeDescendants = true) {
            this.role = role
            if (enabled) onClick(verb) { act.value(); true } else disabled()
        }
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                awaitFirstDown()
                if (!still) scope.launch { down.animateTo(1f, Motion.quick()) }
                val up = waitForUpOrCancellation()
                if (!still) scope.launch { down.animateTo(0f, Motion.lively()) }
                if (up != null) {
                    up.consume()
                    act.value()
                }
            }
        }
}
