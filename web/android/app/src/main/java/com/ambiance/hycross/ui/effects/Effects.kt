package com.ambiance.hycross.ui.effects

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.Auto
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.glass.takesTouches
import com.ambiance.hycross.ui.home.Choice
import com.ambiance.hycross.ui.home.PowerButton
import com.ambiance.hycross.ui.home.colour
import com.ambiance.hycross.ui.light.CabinPicture
import com.ambiance.hycross.ui.light.CabinView
import com.ambiance.hycross.ui.light.PictureClock
import com.ambiance.hycross.ui.light.View
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Level
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.ui.stage.Moving
import com.ambiance.hycross.ui.stage.Shade
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth
import kotlinx.coroutines.delay

/** The effects with this colour. One in every colour is not a blue one; those only blue come first. */
fun inShade(effects: List<Moving>, shade: Shade?): List<Moving> {
    if (shade == null || shade.has.isEmpty()) return effects
    return effects.filter { e -> e.has.size < 9 && shade.has.any { it in e.has } }.sortedBy { it.has.size }
}

/**
 * Light that moves. Two questions, both answered by looking: how should it feel, and which colour. Each is shown on a
 * small car as it goes, eight to begin with, the rest a tap away.
 */
@Composable
fun Effects(
    s: CabinState, core: CabinCore, catalogue: Catalogue, picture: CabinPicture?, clock: PictureClock, list: LazyGridState, top: Dp, bottom: Dp,
) {
    val type = LocalType.current
    val touch = LocalTouch.current
    var kind by rememberSaveable { mutableStateOf(0) }
    var tint by rememberSaveable { mutableStateOf("any") }
    var all by rememberSaveable { mutableStateOf(false) }
    val group = catalogue.groups[kind]
    val shade = catalogue.shades.firstOrNull { it.key == tint && it.has.isNotEmpty() }
    val found = remember(kind, tint) { inShade(group.effects, shade) }
    val few = found.size <= catalogue.first + 4
    val shown = if (few || all) found else found.take(catalogue.first)
    val on = if (s.scene.power && !s.music) s.scene.effect else null
    clock.Run(!LocalStill.current)
    // the entrance is played as a list opens, and not again for what comes back into sight
    var arrived by remember(kind, tint) { mutableStateOf(false) }
    LaunchedEffect(kind, tint) { delay(700); arrived = true }
    LaunchedEffect(list.isScrollInProgress) { clock.touch() }

    LazyVerticalGrid(
        GridCells.Adaptive(138.dp), Modifier.fillMaxSize(), list, PaddingValues(16.dp, top, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "kind", span = { GridItemSpan(maxLineSpan) }) {
            Choice(catalogue.groups.map { if (it.key == "music") "Listening" else it.title }, kind, Modifier.widthIn(max = 560.dp).fillMaxWidth().height(48.dp)) {
                touch.click()
                clock.touch()
                kind = it
                all = false
                if (inShade(catalogue.groups[it].effects, shade).isEmpty()) tint = "any"
            }
        }
        item(key = "about", span = { GridItemSpan(maxLineSpan) }) {
            BasicText(group.about, Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), style = type.note.copy(color = Ink.Mid, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
        }
        item(key = "shades", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().height(48.dp)) {
                for (h in catalogue.shades) {
                    val there = remember(kind) { inShade(group.effects, h.takeIf { it.has.isNotEmpty() }).isNotEmpty() }
                    Dot(h, (shade?.key ?: "any") == h.key, there, Modifier.weight(1f).fillMaxHeight()) {
                        touch.click()
                        clock.touch()
                        tint = if (tint == h.key) "any" else h.key
                        all = false
                    }
                }
            }
        }
        if (group.key == "calm") item(key = "drift", span = { GridItemSpan(maxLineSpan) }) {
            Wide(Icon.Sparkle, "Wander", "Your own colours change slowly, by themselves.", s.auto == Auto.DRIFT) {
                touch.click()
                core.drift(s.auto != Auto.DRIFT)
            }
        }
        if (group.key == "music") item(key = "listen", span = { GridItemSpan(maxLineSpan) }) {
            Wide(Icon.Mic, "Let the lights listen", "They move with any sound in the car: music, a clap, your voice.", on?.listens == true) {
                touch.click()
                if (on?.listens == true) core.still() else core.effect(Effect.LISTEN)
            }
        }
        itemsIndexed(shown, key = { _, e -> e.effect.id }) { i, e ->
            Tile(e, on?.id == e.effect.id, if (arrived) 99 else i, picture, catalogue, clock, Modifier.animateItem()) {
                touch.click()
                clock.touch()
                if (on?.id == e.effect.id) core.still() else core.effect(e.effect)
            }
        }
        if (!few && !all) item(key = "all", span = { GridItemSpan(maxLineSpan) }) {
            Box(Modifier.fillMaxWidth().padding(top = 4.dp), Alignment.Center) { SmallButton("Show all ${found.size}") { clock.touch(); all = true } }
        }
    }
}

@Composable
private fun Dot(shade: Shade, chosen: Boolean, there: Boolean, modifier: Modifier, press: () -> Unit) {
    val ring by animateFloatAsState(if (chosen) 1f else 0f, Motion.lively(), label = shade.name)
    Spacer(
        modifier.press(enabled = there, give = 0.8f, press = press).semantics { contentDescription = shade.name; selected = chosen }.graphicsLayer { alpha = if (there) 1f else 0.22f }
            .drawBehind {
                val r = 12.dp.toPx()
                if (shade.hex == null) drawCircle(
                    Brush.sweepGradient(listOf("#ff2d2d", "#ffd426", "#26e06b", "#22e0e8", "#2e6bff", "#a855f7", "#ff2d2d").map(::colour)), r,
                ) else drawCircle(colour(shade.hex), r)
                if (ring > 0.01f) drawCircle(Color.White.copy(alpha = ring.coerceIn(0f, 1f)), r + 5.dp.toPx() * ring, style = Stroke(2.dp.toPx()))
            },
    )
}

/** One that is not a picture, across both columns. */
@Composable
private fun Wide(icon: Icon, name: String, about: String, on: Boolean, press: () -> Unit) {
    val type = LocalType.current
    val lit by animateFloatAsState(if (on) 1f else 0f, Motion.smooth(), label = name)
    Row(
        Modifier.fillMaxWidth().press(if (on) "stop" else null, give = 0.975f, press = press).semantics { selected = on }.clip(Smooth(22.dp))
            .background(androidx.compose.ui.graphics.lerp(Color.White.copy(alpha = 0.08f), Color.White, lit)).padding(16.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        val ink = androidx.compose.ui.graphics.lerp(Ink.High, Color.Black, lit)
        Glyph(icon, size = 26.dp, colour = ink)
        Column(Modifier.weight(1f)) {
            BasicText(name, style = type.head.copy(color = ink))
            Spacer(Modifier.height(2.dp))
            BasicText(about, style = type.note.copy(color = androidx.compose.ui.graphics.lerp(Ink.Mid, Color(0xFF3A3A40), lit)))
        }
        if (on) Glyph(Icon.Check, size = 20.dp, colour = ink, weight = 2.4f)
    }
}

@Composable
private fun Tile(
    e: Moving, on: Boolean, place: Int, picture: CabinPicture?, catalogue: Catalogue, clock: PictureClock, modifier: Modifier, press: () -> Unit,
) {
    val type = LocalType.current
    val still = LocalStill.current
    val ring by animateFloatAsState(if (on) 1f else 0f, Motion.lively(), label = e.label)
    val come = remember { Animatable(if (still || place > 9) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (come.value == 1f) return@LaunchedEffect
        delay(30L * place)
        come.animateTo(1f, Motion.smooth())
    }
    val shape = remember { Smooth(20.dp) }
    val movement = remember(e) { catalogue.movement(e.effect) }
    // each begins somewhere else, or a page of them would all beat together
    val off = remember(e) { (e.effect.index * 37 % 100) / 100f }
    Column(
        modifier.graphicsLayer { alpha = come.value; translationY = (1f - come.value) * 22.dp.toPx() }
            .press(if (on) "stop it" else null, give = 0.955f, press = press).semantics { contentDescription = e.label; selected = on },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.95f).drawWithContent {
                drawContent()
                drawOutline(shape.createOutline(size, layoutDirection, this), Color.White.copy(alpha = 0.10f + 0.90f * ring.coerceIn(0f, 1f)), style = Stroke((1f + 1.5f * ring.coerceIn(0f, 1.2f)).dp.toPx()))
            }.clip(shape).background(Ink.Black),
        ) {
            CabinView(
                picture, com.ambiance.hycross.cabin.Light("#ffffff", 7), com.ambiance.hycross.cabin.Light("#ffffff", 5), View.LYING, Modifier.fillMaxSize().padding(horizontal = 6.dp), movement,
                { off + clock.time * PREVIEW_PACE }, { 1.7f + 0.5f * ring },
            )
            if (ring > 0.01f) Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).graphicsLayer { scaleX = ring; scaleY = ring }.drawBehind { drawCircle(Color.White) }, Alignment.Center,
            ) { Glyph(Icon.Check, size = 15.dp, colour = Color.Black, weight = 2.8f) }
        }
        Spacer(Modifier.height(7.dp))
        BasicText(e.label, Modifier.padding(horizontal = 4.dp), style = type.note.copy(color = Ink.High), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private const val PREVIEW_PACE = 0.24f

/** While an effect runs: stop it, or change how fast it goes. */
@Composable
fun EffectBar(s: CabinState, core: CabinCore, lights: List<Color>, modifier: Modifier = Modifier) {
    val touch = LocalTouch.current
    val type = LocalType.current
    val on = s.scene.power && !s.music && (s.scene.effect != null || s.auto == Auto.DRIFT)
    AnimatedVisibility(
        on, modifier, enter = fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 2 }, exit = fadeOut(Motion.quick()) + slideOutVertically(Motion.smooth()) { it / 2 },
    ) {
        Column {
            Row(Modifier.fillMaxWidth().takesTouches().glass(36.dp).padding(10.dp), Arrangement.spacedBy(10.dp), Alignment.Top) {
                Box(
                    Modifier.size(52.dp).press(give = 0.86f) {
                        touch.click()
                        if (s.auto == Auto.DRIFT) core.drift(false) else core.still()
                    }.semantics { contentDescription = "Stop the effect" }.drawBehind { drawCircle(Color.White.copy(alpha = 0.14f)) },
                    Alignment.Center,
                ) { Glyph(Icon.Stop, size = 22.dp) }
                val paced = s.scene.effect?.listens == false
                if (paced) Column(Modifier.weight(1f)) {
                    Level(s.scene.speed, 1..6, "Speed", { "$it of 6" }, Icon.Effects, { lights }, Modifier.fillMaxWidth().height(52.dp), between = true) { v, _ -> core.speed(v) }
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp), Arrangement.SpaceBetween) {
                        BasicText("Slower", style = type.note.copy(color = Ink.Mid))
                        BasicText("Faster", style = type.note.copy(color = Ink.Mid))
                    }
                }
                else Spacer(Modifier.weight(1f))
                PowerButton(true, lights.first()) { touch.thud(); core.power(false) }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
