package com.ambiance.hycross.ui.moods

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinMood
import com.ambiance.hycross.cabin.CabinMoods
import com.ambiance.hycross.sound.CarSound
import com.ambiance.hycross.ui.home.Orb
import com.ambiance.hycross.ui.home.colour
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth

/** One tap for all of the cabin: its light, what moves behind Afterglow's words, and the sound, where that is switched on. */
@Composable
fun WholeCabin(modifier: Modifier = Modifier) {
    val type = LocalType.current
    val touch = LocalTouch.current
    val say = LocalSay.current
    val now by CabinMoods.now.collectAsState()
    val sound by CarSound.state.collectAsState()
    Column(modifier.fillMaxWidth()) {
        BasicText("The whole cabin", Modifier.padding(start = 4.dp).semantics { heading() }, style = type.head)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            for (m in CabinMood.entries) Tile(m, m == now, Modifier.weight(1f)) {
                touch.click()
                if (m == now) CabinMoods.undo()
                else {
                    CabinMoods.choose(m.id)
                    say(m.title, "Undo") { CabinMoods.undo() }
                }
            }
        }
        BasicText(
            if (sound.on) "The light, Afterglow and the sound together, for this drive." else "The light and Afterglow together, for this drive.",
            Modifier.padding(start = 4.dp, top = 8.dp), style = type.note.copy(color = Ink.Mid),
        )
    }
}

@Composable
private fun Tile(mood: CabinMood, on: Boolean, modifier: Modifier, press: () -> Unit) {
    val type = LocalType.current
    val ring by animateFloatAsState(if (on) 1f else 0f, Motion.lively(), label = "ring")
    val shape = remember { Smooth(20.dp) }
    Box(
        modifier.press(give = 0.94f, press = press)
            .semantics {
                contentDescription = mood.title
                selected = on
                if (on) stateDescription = "On now. Tap again to end it"
            }
            .drawWithContent {
                drawContent()
                if (ring > 0.01f) drawOutline(shape.createOutline(size, layoutDirection, this), Color.White.copy(alpha = ring.coerceIn(0f, 1f)), style = Stroke(2.5f.dp.toPx()))
            }.clip(shape).background(Color.White.copy(alpha = 0.075f)).heightIn(min = 96.dp).padding(horizontal = 4.dp, vertical = 12.dp),
        Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(44.dp)) { Orb(listOf(colour(mood.front.hex), colour(mood.feet.hex))) }
            BasicText(mood.title, style = type.note.copy(color = Ink.High, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
