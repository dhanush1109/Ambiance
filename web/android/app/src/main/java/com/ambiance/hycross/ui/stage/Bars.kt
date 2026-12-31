package com.ambiance.hycross.ui.stage

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Link
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.glass.takesTouches
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import kotlin.math.abs

enum class Tab(val title: String, val icon: Icon) {
    HOME("Home", Icon.Car), MOODS("Moods", Icon.Moods), EFFECTS("Effects", Icon.Effects), MUSIC("Music", Icon.Music)
}

/** How the lights stand, in a word or two. */
fun statusWord(s: CabinState): String = when {
    s.music && s.link == Link.ON -> "Following the music"
    s.music && s.link == Link.IDLE -> "Waiting for a song"
    s.link == Link.ON -> if (s.scene.power) "On" else "Off"
    s.link == Link.CONNECTING -> "Connecting"
    s.link == Link.BLUETOOTH_OFF -> "Bluetooth is off"
    s.link == Link.NOT_ALLOWED -> "Needs your permission"
    else -> "Not connected"
}

/** The name of the screen, how the lights stand, and the two things that are always at hand: speaking, and Settings. */
@Composable
fun TopBar(title: String, s: CabinState, light: String, status: () -> Unit, listen: () -> Unit, settings: () -> Unit, modifier: Modifier = Modifier) {
    val type = LocalType.current
    val touch = LocalTouch.current
    val shade = Shadow(Color.Black.copy(alpha = 0.7f), Offset.Zero, 16f)
    Row(modifier.fillMaxWidth().height(60.dp).takesTouches().padding(start = 20.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        // the name and the state together are one button: large enough for a thumb
        Column(Modifier.weight(1f).press("see how the lights stand", give = 0.98f) { touch.tick(); status() }) {
            AnimatedContent(
                title, label = "title",
                transitionSpec = { (fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 3 }) togetherWith (fadeOut(Motion.quick()) + slideOutVertically(Motion.quick()) { -it / 3 }) },
            ) { BasicText(it, Modifier.semantics { heading() }, style = type.large.copy(shadow = shade), maxLines = 1) }
            // away from Home the car is small: its light is named here
            val word = statusWord(s) + if (light.isNotEmpty() && s.link == Link.ON) " · $light" else ""
            val alive by animateFloatAsState(if (s.link == Link.ON) 1f else 0f, Motion.smooth(), label = "dot")
            Row(
                Modifier.padding(vertical = 3.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
            ) {
                Spacer(
                    Modifier.size(8.dp).drawBehind {
                        drawCircle(Color.White.copy(alpha = 0.55f), size.minDimension / 2 - 1.dp.toPx(), style = Stroke(1.5f.dp.toPx()))
                        drawCircle(Color.White.copy(alpha = alive), size.minDimension / 2 * alive)
                    },
                )
                AnimatedContent(word, label = "status", transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) }) {
                    BasicText(it, style = type.note.copy(color = Ink.High.copy(alpha = 0.86f), shadow = shade), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        RoundGlass(Icon.Mic, "Speak to the lights", press = listen)
        Spacer(Modifier.width(10.dp))
        RoundGlass(Icon.Gear, "Settings", press = settings)
    }
}

@Composable
fun RoundGlass(icon: Icon, name: String, modifier: Modifier = Modifier, press: () -> Unit) {
    val touch = LocalTouch.current
    Box(
        modifier.press(give = 0.88f) { touch.click(); press() }.semantics { contentDescription = name }.size(48.dp).glass(24.dp, tint = 0.34f, blur = 14.dp),
        Alignment.Center,
    ) { Glyph(icon, size = 22.dp) }
}

/** Where to go. The lit pane slides to the chosen screen, and stretches a little on the way, as a drop would. */
@Composable
fun TabBar(tab: Tab, modifier: Modifier = Modifier, go: (Tab) -> Unit) {
    val type = LocalType.current
    val touch = LocalTouch.current
    val still = LocalStill.current
    val at = remember { Animatable(tab.ordinal.toFloat()) }
    LaunchedEffect(tab) { if (still) at.snapTo(tab.ordinal.toFloat()) else at.animateTo(tab.ordinal.toFloat(), Motion.lively()) }
    val n = Tab.entries.size
    Row(
        modifier.fillMaxWidth().height(64.dp).takesTouches().glass(32.dp).drawBehind {
            val g = 5.dp.toPx()
            val w = (size.width - 2 * g) / n
            val stretch = (abs(at.velocity) * 0.018f).coerceAtMost(0.45f)
            val h = size.height - 2 * g
            val wide = w * (1 + stretch)
            val high = h * (1 - stretch * 0.3f)
            val x = (g + w * at.value - (wide - w) / 2).coerceIn(g * 0.4f, size.width - wide - g * 0.4f)
            val y = (size.height - high) / 2
            val r = CornerRadius(high / 2)
            drawRoundRect(Color.White.copy(alpha = 0.15f), Offset(x, y), Size(wide, high), r)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.04f)), y, y + high),
                Offset(x + 0.5f, y + 0.5f), Size(wide - 1f, high - 1f), r, style = Stroke(1.dp.toPx()),
            )
        }.padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (t in Tab.entries) {
            val on by animateFloatAsState(if (t == tab) 1f else 0f, Motion.smooth(), label = t.title)
            Column(
                Modifier.weight(1f).fillMaxHeight().press(give = 0.9f, role = Role.Tab) { if (t != tab) touch.click(); go(t) }
                    .semantics { selected = t == tab },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Glyph(t.icon, size = 23.dp, colour = lerp(Ink.Mid, Ink.High, on), solid = t == tab)
                Spacer(Modifier.height(3.dp))
                BasicText(t.title, style = type.tab.copy(color = lerp(Ink.Mid, Ink.High, on)), maxLines = 1)
            }
        }
    }
}
