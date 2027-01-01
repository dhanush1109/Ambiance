package com.ambiance.hycross.ui.moods

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.ui.home.Colours
import com.ambiance.hycross.ui.light.CabinPicture
import com.ambiance.hycross.ui.light.CabinView
import com.ambiance.hycross.ui.light.PictureClock
import com.ambiance.hycross.ui.light.View
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth
import kotlinx.coroutines.delay

/** Looks to choose from: the owner's own first, then the ready-made ones, those really used in front. */
@Composable
fun Moods(
    s: CabinState, core: CabinCore, catalogue: Catalogue, picture: CabinPicture?, favourites: List<String>, clock: PictureClock,
    list: LazyGridState, top: Dp, bottom: Dp, photo: () -> Unit = {}, more: (SavedLook) -> Unit,
) {
    val type = LocalType.current
    val touch = LocalTouch.current
    val say = LocalSay.current
    // the newest first: what was kept a moment ago is what is looked for
    val yours = remember(s.looks) { s.looks.asReversed() }
    val moods = remember(favourites) { catalogue.moods.sortedBy { m -> favourites.indexOf(m.id).let { if (it < 0) 99 else it } } }
    val c = s.scene
    val lit = c.power && !s.music
    val kept = s.kept()
    // made on the wheel and not kept: one tap on a mood would lose it
    val mine = lit && kept == null && c.moodId == null && c.effect == null
    fun offerBack(name: String) { if (mine) say(name, "Undo") { core.take(c, s.lit) } }
    clock.Run(!LocalStill.current && s.looks.any { it.effect != null })
    // the entrance is played as the page opens, and not again for what comes back into sight
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(700); arrived = true }

    LazyVerticalGrid(
        GridCells.Adaptive(138.dp), Modifier.fillMaxSize(), list, PaddingValues(16.dp, top, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "whole", span = { GridItemSpan(maxLineSpan) }) { WholeCabin(Modifier.padding(bottom = 8.dp)) }
        item(key = "yours", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                BasicText("Yours", Modifier.semantics { heading() }, style = type.head)
                val name = catalogue.caption(s)
                KeepButton(kept != null, lit) {
                    if (kept != null) say("You have this one already: ${kept.name}")
                    else {
                        val look = core.saveLook(name)
                        touch.thud()
                        say("Kept as “${look.name}”", "Rename") { more(look) }
                    }
                }
            }
        }
        if (yours.isEmpty()) item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
            BasicText(
                "When you like the light, tap the heart. It waits for you here.", Modifier.padding(horizontal = 4.dp).padding(bottom = 6.dp), style = type.label.copy(color = Ink.Mid),
            )
        } else itemsIndexed(yours, key = { _, l -> l.id }) { i, l ->
            LookCard(
                l.name, l.front, l.feet, l.effect, lit && kept?.id == l.id, if (arrived) 99 else i, picture, catalogue, clock, Modifier.animateItem(),
                more = { touch.click(); more(l) },
            ) { touch.click(); core.applyLook(l); offerBack(l.name) }
        }
        item(key = "photo", span = { GridItemSpan(maxLineSpan) }) {
            Group { GoRow("A light from a photo", "Its two main colours become your cabin.", Icon.Sparkle, go = photo) }
        }
        item(key = "ready", span = { GridItemSpan(maxLineSpan) }) {
            BasicText("Ready-made", Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() }, style = type.head)
        }
        itemsIndexed(moods, key = { _, m -> m.id }) { i, m ->
            LookCard(m.name, m.front, m.feet, null, lit && c.moodId == m.id, if (arrived) 99 else i, picture, catalogue, clock) {
                touch.click()
                core.look(m.front, m.feet, m.id)
                offerBack(m.name)
            }
        }
    }
}

@Composable
private fun KeepButton(kept: Boolean, enabled: Boolean, press: () -> Unit) {
    val type = LocalType.current
    val beat = remember { Animatable(1f) }
    LaunchedEffect(kept) { if (kept) { beat.snapTo(0.6f); beat.animateTo(1f, Motion.lively()) } }
    Row(
        Modifier.press(enabled = enabled, press = press).graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .drawBehind { drawRoundRect(Color.White.copy(alpha = 0.13f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2)) }
            .padding(start = 12.dp, end = 16.dp, top = 11.dp, bottom = 11.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        Glyph(Icon.Heart, Modifier.graphicsLayer { scaleX = beat.value; scaleY = beat.value }, 20.dp, solid = kept)
        BasicText(if (kept) "Kept" else "Keep this light", style = type.label)
    }
}

/** The cabin in one light, and its name. */
@Composable
fun LookCard(
    name: String, front: Light, feet: Light, effect: Effect?, chosen: Boolean, place: Int, picture: CabinPicture?, catalogue: Catalogue, clock: PictureClock,
    modifier: Modifier = Modifier, more: (() -> Unit)? = null, press: () -> Unit,
) {
    val type = LocalType.current
    val still = LocalStill.current
    val ring by animateFloatAsState(if (chosen) 1f else 0f, Motion.lively(), label = "ring")
    val come = remember { Animatable(if (still || place > 7) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (come.value == 1f) return@LaunchedEffect
        delay(35L * place)
        come.animateTo(1f, Motion.smooth())
    }
    val shape = remember { Smooth(24.dp) }
    // what the picture shows, for who does not see it
    val words = remember(front, feet, effect) {
        if (effect != null) "moving light" else Colours.name(front.hex).let { a -> Colours.name(feet.hex).let { b -> if (a == b) a else "$a, ${b.lowercase()} at the feet" } }
    }
    Column(
        modifier.graphicsLayer { alpha = come.value; translationY = (1f - come.value) * 26.dp.toPx() }
            .press(give = 0.955f, press = press).semantics { contentDescription = name; selected = chosen; stateDescription = if (chosen) "$words, on now" else words },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1.24f).drawWithContent {
                drawContent()
                // chosen: a ring outside the picture, and a tick, so it does not depend on seeing the light
                if (ring > 0.01f) {
                    val o = shape.createOutline(size, layoutDirection, this)
                    drawOutline(o, Color.White.copy(alpha = ring.coerceIn(0f, 1f)), style = Stroke(2.5f.dp.toPx() * ring.coerceIn(0f, 1.2f)))
                }
            }.clip(shape).background(Ink.Black),
        ) {
            // a dim look is shown a little brighter than it will be: here it is chosen by its colours
            CabinView(
                picture, front.copy(level = maxOf(front.level, 6)), feet.copy(level = maxOf(feet.level, 4)), View.FRONT, Modifier.fillMaxSize(), effect?.let(catalogue::movement), { clock.time }, { 1.15f + 0.35f * ring },
            )
            Spacer(Modifier.fillMaxSize().background(Brush.verticalGradient(0.62f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.55f))))
            if (ring > 0.01f) Box(
                Modifier.align(Alignment.TopStart).padding(10.dp).size(26.dp).graphicsLayer { scaleX = ring; scaleY = ring }.drawBehind { drawCircle(Color.White) }, Alignment.Center,
            ) { Glyph(Icon.Check, size = 16.dp, colour = Color.Black, weight = 2.8f) }
            if (more != null) Box(
                Modifier.align(Alignment.TopEnd).press(give = 0.86f, press = more).semantics { contentDescription = "Rename or remove $name" }.size(48.dp).padding(9.dp).drawBehind { drawCircle(Color.Black.copy(alpha = 0.42f)) },
                Alignment.Center,
            ) { Glyph(Icon.Dots, size = 20.dp, weight = 2.6f) }
        }
        Spacer(Modifier.height(8.dp))
        BasicText(name, Modifier.padding(horizontal = 4.dp), style = type.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
