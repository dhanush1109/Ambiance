package com.ambiance.hycross.ui.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.sound.CarSound
import com.ambiance.hycross.sound.SoundState
import com.ambiance.hycross.sound.engine.Bars
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Level
import com.ambiance.hycross.ui.parts.Line
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.parts.SwitchRow
import com.ambiance.hycross.ui.settings.open
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import kotlin.math.abs
import kotlin.math.roundToInt

private val GUARD = listOf("Most bass", "More bass", "In between", "Less buzz", "Least buzz")
/** How near to a bar's end a finger takes hold of it. */
private val HOLD = 28.dp
/** This long on the row, a finger rests there. */
private const val RESTS_MS = 130L

/** The car's sound: one switch, what it is doing, and one slider. What few need comes with "More". */
@Composable
fun SoundCard(s: SoundState, lights: List<Color>) {
    val ctx = LocalContext.current
    val type = LocalType.current
    var more by rememberSaveable { mutableStateOf(false) }
    if (!s.ready) return
    Group {
        SwitchRow(
            "Car sound", if (s.on) s.status else "Each song sounds the way it should, and heavy bass buzzes less in the doors.", s.on, icon = Icon.Speaker,
        ) { CarSound.turn(it) }
        AnimatedVisibility(s.on, enter = expandVertically(Motion.smooth()) + fadeIn(), exit = shrinkVertically(Motion.smooth()) + fadeOut()) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), Arrangement.spacedBy(12.dp)) {
                if (s.help != null) Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    BasicText(s.help, Modifier.weight(1f), style = type.note.copy(color = Ink.Mid))
                    if (s.needsAccess) SmallButton("Allow") { open(ctx, MusicSyncBridge.accessSettings(ctx)) {} }
                    if (s.otherApp) SmallButton("Take over") { CarSound.takeOver() }
                }
                if (s.sound.isNotEmpty() || s.works) Column(Modifier.padding(horizontal = 4.dp)) {
                    BasicText(s.sound.ifEmpty { "One moment" }, style = type.head)
                    if (s.why.isNotEmpty()) BasicText(s.why, Modifier.padding(top = 2.dp), style = type.note.copy(color = Ink.Mid))
                }
                // away from the car they would be ten equal bars that say nothing
                if (s.works || s.own) Column {
                    Curve(s, lights)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.SpaceBetween) {
                        BasicText("Deep", style = type.note.copy(color = Ink.Mid))
                        BasicText("High", style = type.note.copy(color = Ink.Mid))
                    }
                }
                Level(s.guard, 1..5, "Bass", { GUARD[it - 1] }, Icon.Speaker, { lights }, Modifier.fillMaxWidth().height(48.dp), between = true) { v, _ -> CarSound.guard(v) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), Arrangement.SpaceBetween) {
                    BasicText("More bass", style = type.note.copy(color = Ink.Mid))
                    BasicText("Less buzz", style = type.note.copy(color = Ink.Mid))
                }
                BasicText(
                    if (s.holds) "With it the music is a little quieter. Turn the car up once." else "On this phone loud bass can only be turned down, not held back.",
                    Modifier.padding(horizontal = 6.dp), style = type.note.copy(color = Ink.Mid),
                )
            }
        }
        if (s.on) {
            Line()
            GoRow(if (more) "Less" else "More", if (more) null else "Your own sound, comparing, outside the car.") { more = !more }
            AnimatedVisibility(more, enter = expandVertically(Motion.smooth()) + fadeIn(), exit = shrinkVertically(Motion.smooth()) + fadeOut()) {
                Column {
                    Line()
                    SwitchRow("My own sound", "Pull the bars above. They then count for every song.", s.own) { CarSound.own(it) }
                    if (s.song != null && (s.own || s.kept)) {
                        Line()
                        if (s.own) GoRow("Keep it for this song only", "“${s.song.title}” always sounds like this. The others get their own again.", leads = false) { CarSound.keep() }
                        else GoRow("Forget this song’s own sound", "It gets one that suits it again.", leads = false) { CarSound.forget() }
                    }
                    if (s.audible) {
                        Line()
                        Hold()
                        Line()
                        GoRow("Check that it works", "The music gets quieter for a second.", leads = false) { CarSound.check() }
                    }
                    Line()
                    SwitchRow("Also outside the car", "To try it at home. It then changes earbuds and speakers too.", s.everywhere) { CarSound.everywhere(it) }
                    if (s.bluetooth.isNotEmpty()) for (name in s.bluetooth) {
                        Line()
                        SwitchRow("“$name” is my car", "The sound works when the music goes there.", s.car == name) { CarSound.car(if (it) name else null) }
                    }
                    Line()
                    SwitchRow("Simple sound", "Try this if bass sounds rough. Loud bass then buzzes more.", s.simple) { CarSound.simple(it) }
                }
            }
        }
    }
}

/** What the song gains and loses from deep to high, as bars of light. With the owner's own sound they can be pulled. */
@Composable
private fun Curve(s: SoundState, lights: List<Color>) {
    val touch = LocalTouch.current
    val still = LocalStill.current
    val own = s.own
    val at = remember { List(Bars.HZ.size) { Animatable(0f) } }
    val now = rememberUpdatedState(s.bars)
    var held by remember { mutableStateOf(-1) }
    val lit by animateFloatAsState(if (s.works || own) 1f else 0.35f, Motion.smooth(), label = "lit")
    for (i in Bars.HZ.indices) LaunchedEffect(s.bars[i]) { if (still || held == i) at[i].snapTo(s.bars[i]) else at[i].animateTo(s.bars[i], Motion.lively()) }
    Row(Modifier.fillMaxWidth().height(116.dp)) {
        for (i in Bars.HZ.indices) Canvas(
            Modifier.weight(1f).height(116.dp)
                .semantics {
                    contentDescription = "${Bars.LABELS[i]} hertz"
                    stateDescription = "%+.0f".format(now.value[i])
                    if (own) {
                        progressBarRangeInfo = ProgressBarRangeInfo(now.value[i], Bars.MIN..Bars.highest(i))
                        setProgress { v -> CarSound.draw(now.value.with(i, v)); true }
                    }
                }
                .pointerInput(own) {
                    if (!own) return@pointerInput
                    awaitEachGesture {
                        // Only the end of a bar can be taken hold of: anywhere else a finger is about to scroll the page.
                        // And the bar moves by as much as the finger, rather than jumping to it.
                        val down = awaitFirstDown()
                        val span = Bars.MAX - Bars.MIN
                        val off = (Bars.MAX - now.value[i]) / span * size.height - down.position.y
                        if (abs(off) > HOLD.toPx()) return@awaitEachGesture
                        down.consume()
                        held = i
                        var step = now.value[i].roundToInt()
                        fun go(y: Float) {
                            val v = (Bars.MAX - (y + off) / size.height * span).coerceIn(Bars.MIN, Bars.highest(i))
                            if (v.roundToInt() != step) {
                                step = v.roundToInt()
                                touch.tick()
                            }
                            CarSound.draw(now.value.with(i, v))
                        }
                        drag(down.id) { c ->
                            c.consume()
                            go(c.position.y)
                        }
                        held = -1
                    }
                },
        ) {
            val w = 14.dp.toPx()
            val x = (size.width - w) / 2
            val r = CornerRadius(w / 2)
            drawRoundRect(Color.White.copy(alpha = 0.06f), Offset(x, 0f), Size(w, size.height), r)
            // from the bottom up: a bar in the middle changes nothing
            val part = (at[i].value - Bars.MIN) / (Bars.MAX - Bars.MIN)
            val h = w + (size.height - w) * part
            val c = lerp(lights.first(), lights.last(), i / 9f)
            drawRoundRect(Brush.verticalGradient(listOf(lerp(c, Color.White, 0.45f), c), size.height - h, size.height), Offset(x, size.height - h), Size(w, h), r, alpha = lit)
        }
    }
}

/** The song without its sound, for as long as a finger is on it. */
@Composable
private fun Hold() {
    val type = LocalType.current
    val touch = LocalTouch.current
    var down by remember { mutableStateOf(false) }
    val lit by animateFloatAsState(if (down) 1f else 0f, Motion.quick(), label = "hold")
    Box(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .drawBehind { drawRect(Color.White.copy(alpha = 0.10f * lit)) }
            .semantics { contentDescription = "Hold to hear the song without it" }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    // a finger that only begins to scroll here does not mean it
                    if (withTimeoutOrNull(RESTS_MS) { waitForUpOrCancellation(); true } != null) return@awaitEachGesture
                    try {
                        down = true
                        touch.click()
                        CarSound.compare(true)
                        waitForUpOrCancellation()
                    } finally { // also when the row goes away under the finger
                        down = false
                        CarSound.compare(false)
                    }
                }
            }.padding(horizontal = 18.dp, vertical = 11.dp),
        Alignment.CenterStart,
    ) {
        Column {
            BasicText("Hear the difference", style = type.body)
            Spacer(Modifier.height(2.dp))
            BasicText(if (down) "This is how it was" else "Hold your finger here to hear the song as it was.", Modifier.graphicsLayer {}, style = type.note.copy(color = Ink.Mid))
        }
    }
}
