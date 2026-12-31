package com.ambiance.hycross.ui.parts

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth

/** The one thing to do: white, across. */
@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false, press: () -> Unit) {
    val touch = LocalTouch.current
    val type = LocalType.current
    Box(
        modifier.press(enabled = enabled, give = 0.97f) { touch.click(); press() }.heightIn(min = 52.dp).clip(CircleShape)
            .background(if (quiet) Ink.FillStrong else if (enabled) Color.White else Color.White.copy(alpha = 0.35f)).padding(horizontal = 22.dp, vertical = 14.dp),
        Alignment.Center,
    ) { BasicText(text, style = type.head.copy(color = if (quiet) Ink.High else Color.Black, textAlign = TextAlign.Center)) }
}

@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, press: () -> Unit) {
    val touch = LocalTouch.current
    val type = LocalType.current
    // small to the eye, not to the thumb
    Box(modifier.press(enabled = enabled) { touch.click(); press() }.heightIn(min = 48.dp), Alignment.Center) {
        Box(Modifier.heightIn(min = 36.dp).clip(CircleShape).background(Color.White.copy(alpha = if (enabled) 0.18f else 0.07f)).padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
            BasicText(text, style = type.label.copy(color = if (enabled) Ink.High else Ink.Low), maxLines = 1)
        }
    }
}

/** Something that cannot be taken back: the first tap asks, the second does it. */
@Composable
fun SureRow(title: String, sure: String, about: String, done: String, act: () -> Unit) {
    var step by remember { mutableIntStateOf(0) }
    GoRow(when (step) { 0 -> title; 1 -> sure; else -> done }, about, leads = false) {
        if (step == 1) act()
        if (step < 2) step++
    }
}

/** On or off, for a row that is pressed as a whole ([SwitchRow]). */
@Composable
fun Switch(on: Boolean, modifier: Modifier = Modifier) {
    val at by animateFloatAsState(if (on) 1f else 0f, Motion.smooth(), label = "switch")
    Canvas(modifier.size(52.dp, 32.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(lerp(Color(0xFF39393F), Color.White, at), cornerRadius = r)
        val g = 3.dp.toPx()
        val d = size.height - 2 * g
        val wide = d + 5.dp.toPx() * (1 - kotlin.math.abs(2 * at - 1)) // it stretches on the way, as a drop would
        val x = g + (size.width - 2 * g - wide) * at
        drawRoundRect(lerp(Color.White, Color.Black, at), Offset(x, g), Size(wide, d), CornerRadius(d / 2))
    }
}

/** Rows that belong together, on one pane. */
@Composable
fun Group(title: String? = null, modifier: Modifier = Modifier, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val type = LocalType.current
    Column(modifier.fillMaxWidth()) {
        if (title != null) BasicText(title, Modifier.padding(start = 18.dp, bottom = 8.dp).semantics { heading() }, style = type.note.copy(color = Ink.Mid))
        Column(Modifier.fillMaxWidth().clip(Smooth(22.dp)).background(Color.White.copy(alpha = 0.075f)), content = content)
        if (note != null) BasicText(note, Modifier.padding(horizontal = 18.dp, vertical = 8.dp), style = type.note.copy(color = Ink.Mid))
    }
}

@Composable
fun Line() = Spacer(Modifier.padding(start = 18.dp).fillMaxWidth().height(1.dp).background(Ink.Hair))

/** A line of a [Group]: what it is, a word about it, and something at its end. */
@Composable
fun RowScopeLine(title: String, about: String? = null, icon: Icon? = null, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    val type = LocalType.current
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 18.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, size = 24.dp, colour = Ink.High)
        Column(Modifier.weight(1f)) {
            BasicText(title, style = type.body)
            if (!about.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                BasicText(about, style = type.note.copy(color = Ink.Mid))
            }
        }
        end()
    }
}

@Composable
fun SwitchRow(title: String, about: String? = null, on: Boolean, enabled: Boolean = true, icon: Icon? = null, change: (Boolean) -> Unit) {
    val touch = LocalTouch.current
    RowScopeLine(
        title, about, icon,
        Modifier.press(enabled = enabled, give = 1f, role = Role.Switch) { touch.click(); change(!on) }.semantics { toggleableState = if (on) ToggleableState.On else ToggleableState.Off },
    ) { Switch(on) }
}

/** A line that leads somewhere. Without [leads] it does something on the spot, and has no arrow. */
@Composable
fun GoRow(title: String, about: String? = null, icon: Icon? = null, value: String? = null, leads: Boolean = true, go: () -> Unit) {
    val touch = LocalTouch.current
    val type = LocalType.current
    RowScopeLine(title, about, icon, Modifier.press(give = 0.985f) { touch.click(); go() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (value != null) {
                BasicText(value, style = type.label.copy(color = Ink.Mid), maxLines = 1)
                Spacer(Modifier.width(6.dp))
            }
            if (leads) Glyph(Icon.Next, size = 18.dp, colour = Ink.Low, weight = 2.2f)
        }
    }
}
