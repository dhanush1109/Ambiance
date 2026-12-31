package com.ambiance.hycross.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.MusicLight
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.glass.takesTouches
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Level
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.ui.theme.Bounded
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion

/** The colours anyone asks for, under the wheel. */
private val SWATCHES = listOf(
    "Warm white" to "#fff4e6", "Amber" to "#ff8a3d", "Red" to "#ff2436", "Pink" to "#ff3fb4",
    "Purple" to "#a341ff", "Blue" to "#2e6bff", "Sky blue" to "#1fc8ff", "Green" to "#63e6a4",
)

/** The colours the controls are lit with: what the cabin shows, all of them while an effect runs, or grey while it is dark. */
fun lights(s: CabinState, catalogue: Catalogue, music: MusicLight? = null): List<Color> = when {
    s.music && music != null -> listOf(colour(music.front), colour(music.feet))
    !s.scene.power && !s.music -> listOf(Color(0xFF6E6E76), Color(0xFF6E6E76))
    s.scene.effect != null && !s.music -> catalogue.colours(s.scene.effect).map(::colour).let { if (it.size == 1) it + it else it }
    else -> listOf(colour(s.scene.front.hex), colour(s.scene.feet.hex))
}

/**
 * The controls under the car: its colour, its brightness, on and off. While something is being coloured they make room
 * for what belongs to that: which part, a few ready colours, and how bright that part is.
 */
@Composable
fun Dock(s: CabinState, core: CabinCore, lights: List<Color>, painting: Part?, paint: (Part?) -> Unit, dragging: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val height by animateDpAsState(if (painting != null) 190.dp else 72.dp, Motion.smooth(), label = "dock")
    Box(modifier.fillMaxWidth().height(height).takesTouches().glass(36.dp)) {
        AnimatedContent(
            painting != null, Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter, label = "dock",
            transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) },
        ) { open -> if (open) Paints(s, core, lights, painting ?: Part.ALL, paint, dragging) else Plain(s, core, lights, paint, dragging) }
    }
}

@Composable
private fun Plain(s: CabinState, core: CabinCore, cols: List<Color>, paint: (Part?) -> Unit, dragging: (Boolean) -> Unit) {
    val touch = LocalTouch.current
    Row(Modifier.fillMaxWidth().height(72.dp).padding(10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(
            Modifier.size(52.dp).press("choose a colour", give = 0.88f) { touch.click(); paint(Part.ALL) }
                .semantics { contentDescription = "Colour"; stateDescription = Colours.name(s.scene.front.hex) },
        ) { Orb(cols) }
        Brightness(s, core, Part.ALL, cols, dragging, Modifier.weight(1f).height(52.dp), balanced = true)
        PowerButton(s.scene.power || s.music, cols.first()) {
            touch.thud()
            if (s.music) core.power(false) else core.togglePower()
        }
    }
}

/** Both colours in one drop of light. */
@Composable
fun Orb(cols: List<Color>, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val r = size.minDimension / 2 - 5.dp.toPx()
        val c = center
        if (cols.size > 2) drawCircle(Brush.sweepGradient(cols + cols.first(), c), r, c)
        else {
            drawCircle(cols.first(), r, c)
            drawCircle(
                Brush.radialGradient(0f to cols.last(), 0.55f to cols.last(), 1f to cols.last().copy(alpha = 0f), center = c + Offset(r * 0.55f, r * 0.7f), radius = r * 1.25f), r, c,
            )
        }
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.62f), Color.Transparent), c - Offset(r * 0.38f, r * 0.45f), r * 0.6f), r, c)
        drawCircle(Color.White.copy(alpha = 0.26f), size.minDimension / 2 - 1.dp.toPx(), c, style = Stroke(1.5f.dp.toPx()))
    }
}

/** [balanced]: both parts at once, each as bright beside the other as before. Otherwise [part], or both alike. */
@Composable
private fun Brightness(
    s: CabinState, core: CabinCore, part: Part, lights: List<Color>, dragging: (Boolean) -> Unit, modifier: Modifier, balanced: Boolean = false,
) {
    var start by remember { mutableStateOf<Balance?>(null) }
    val shown = when (part) {
        Part.ALL -> Balance(s.lit.front, s.lit.feet).shown
        else -> s.lit.of(part)
    }
    // Off is the button beside it: dimmed to nothing, the lights would be dark and still "on". A single part may go out.
    val least = if (part == Part.ALL) 1 else 0
    Level(
        shown.coerceAtLeast(least), least..9, "Brightness", { if (it == 0) "Off" else "$it of 9" }, Icon.Sun,
        { if (part == Part.FEET) listOf(lights.last(), lights.last()) else if (part == Part.FRONT) listOf(lights.first(), lights.first()) else lights },
        modifier,
    ) { level, moving ->
        dragging(moving)
        if (balanced) {
            val b = start ?: Balance(s.lit.front, s.lit.feet)
            start = if (moving) b else null
            val (front, feet) = b.at(level)
            core.levels(front, feet)
        } else core.level(part, level)
        if (!s.scene.power && !s.music && level > 0) core.power(true)
    }
}

@Composable
fun PowerButton(on: Boolean, light: Color, modifier: Modifier = Modifier, press: () -> Unit) {
    val lit by animateFloatAsState(if (on) 1f else 0f, Motion.smooth(), label = "power")
    Box(
        modifier.size(52.dp).press(if (on) "turn off" else "turn on", give = 0.86f, press = press)
            .semantics { contentDescription = "Lights"; stateDescription = if (on) "On" else "Off" }
            .drawBehind {
                val r = size.minDimension / 2
                drawCircle(lerp(Color.White.copy(alpha = 0.09f), Color.White, lit), r)
                if (lit > 0.02f) drawCircle(Brush.radialGradient(listOf(light.copy(alpha = 0.55f * lit), Color.Transparent), center, r * 1.7f), r * 1.7f)
                if (lit > 0.02f) drawCircle(Color.White.copy(alpha = 0.96f * lit), r)
            },
        Alignment.Center,
    ) { Glyph(Icon.Power, size = 24.dp, colour = lerp(Ink.High, Color.Black, lit), weight = 2f) }
}

@Composable
private fun Paints(s: CabinState, core: CabinCore, lights: List<Color>, part: Part, paint: (Part?) -> Unit, dragging: (Boolean) -> Unit) {
    val touch = LocalTouch.current
    Column(Modifier.fillMaxWidth().height(190.dp).padding(10.dp), Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().height(48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Choice(listOf("All", "Front", "Feet"), listOf(Part.ALL, Part.FRONT, Part.FEET).indexOf(part), Modifier.weight(1f).fillMaxHeight()) {
                touch.click()
                paint(listOf(Part.ALL, Part.FRONT, Part.FEET)[it])
            }
            Box(
                Modifier.size(48.dp).press(give = 0.88f) { touch.click(); paint(null) }.semantics { contentDescription = "Done" }
                    .drawBehind { drawCircle(Color.White) },
                Alignment.Center,
            ) { Glyph(Icon.Check, size = 22.dp, colour = Color.Black, weight = 2.4f) }
        }
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            val now = if (part == Part.ALL && s.scene.front.hex != s.scene.feet.hex) "" else s.scene.light(part).hex
            for ((name, hex) in SWATCHES) {
                val chosen = s.scene.power && s.scene.effect == null && hex == now
                val ring by animateFloatAsState(if (chosen) 1f else 0f, Motion.lively(), label = name)
                Box(
                    Modifier.weight(1f).fillMaxHeight().press(give = 0.8f) { touch.click(); core.colour(part, hex) }
                        .semantics { contentDescription = name; selected = chosen }
                        .drawBehind {
                            val r = 15.dp.toPx()
                            drawCircle(Brush.radialGradient(listOf(lerp(colour(hex), Color.White, 0.35f), colour(hex)), center - Offset(r * 0.3f, r * 0.35f), r * 1.3f), r)
                            if (ring > 0.01f) drawCircle(Color.White.copy(alpha = ring.coerceIn(0f, 1f)), r + 4.dp.toPx() * ring, style = Stroke(2.dp.toPx()))
                        },
                )
            }
        }
        Brightness(s, core, part, lights, dragging, Modifier.fillMaxWidth().height(52.dp))
    }
}

/** One of a few: the chosen one lies on a lighter pane that slides to it. Longer words have more room. */
@Composable
fun Choice(names: List<String>, chosen: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) = Bounded {
    val type = LocalType.current
    val room = remember(names) { names.map { it.length + 5f } }
    val all = remember(names) { room.sum() }
    val from by animateFloatAsState(room.take(chosen).sum() / all, Motion.smooth(), label = "from")
    val wide by animateFloatAsState(room[chosen] / all, Motion.smooth(), label = "wide")
    Row(
        modifier.drawBehind {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(Color.White.copy(alpha = 0.07f), cornerRadius = r)
            val g = 3.dp.toPx()
            drawRoundRect(
                Color.White.copy(alpha = 0.17f), Offset(size.width * from + g, g), Size(size.width * wide - 2 * g, size.height - 2 * g), CornerRadius(size.height / 2 - g),
            )
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        names.forEachIndexed { i, n ->
            Box(Modifier.weight(room[i]).fillMaxHeight().press(give = 0.96f) { if (i != chosen) choose(i) }.semantics { selected = i == chosen }, Alignment.Center) {
                BasicText(n, style = type.label.copy(color = if (i == chosen) Ink.High else Ink.Mid, textAlign = TextAlign.Center), maxLines = 1)
            }
        }
    }
}

/**
 * What the light is called, or what to do with the car, quietly above the controls; and a heart to keep it by.
 * @param kept null: there is nothing to keep
 */
@Composable
fun LightName(text: String, kept: Boolean?, modifier: Modifier = Modifier, keep: () -> Unit) {
    val type = LocalType.current
    AnimatedContent(
        text, modifier.fillMaxWidth(), contentAlignment = Alignment.Center, label = "name",
        transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) },
    ) { name ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 20.dp), Arrangement.Center, Alignment.CenterVertically) {
            BasicText(
                name, Modifier.weight(1f, fill = false), maxLines = 2,
                style = type.label.copy(textAlign = TextAlign.Center, shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset.Zero, 14f)),
            )
            if (kept != null) Box(
                Modifier.press(give = 0.8f, press = keep).size(44.dp, 48.dp).semantics { contentDescription = if (kept) "Kept" else "Keep this light" },
                Alignment.Center,
            ) { Glyph(Icon.Heart, size = 21.dp, solid = kept) }
        }
    }
}
