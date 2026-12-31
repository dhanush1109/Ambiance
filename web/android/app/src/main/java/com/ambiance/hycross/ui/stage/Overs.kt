package com.ambiance.hycross.ui.stage

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Link
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.settings.open
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Smooth

/** How the lights stand, in whole sentences, with the one thing to do about it. */
@Composable
fun ColumnScope.StatusBody(s: CabinState, core: CabinCore, allow: () -> Unit, test: () -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalType.current
    SheetBody {
        val text = when {
            s.music && s.link == Link.IDLE -> "The lights follow the music. Play a song, and they join in."
            s.music && s.link == Link.ON -> "The music has the lights. Choose a colour, and they are yours again."
            s.refused -> "Your lights are there, but they refused a command. If they do not follow, test them."
            s.link == Link.ON -> "This phone is talking to your car’s lights. Everything you choose is there at once."
            s.link == Link.CONNECTING -> "Reaching for your car’s lights. This takes a few seconds."
            s.link == Link.BLUETOOTH_OFF -> "The lights are reached by Bluetooth, and it is switched off."
            s.link == Link.NOT_ALLOWED -> "Android asks before an app may talk to things nearby, such as your lights. Ambiance needs that."
            s.link == Link.TAKEN -> "Ambiance cannot find the lights. The car is off, or another phone is using them: they take one phone at a time. Switch the car on, and close Ambiance and Cardi Magic on other phones."
            else -> "The lights are too far away, or have no power. Sit in the car and switch it on. Ambiance keeps looking, and what you choose now is there as soon as they answer."
        }
        BasicText(text, Modifier.fillMaxWidth(), style = type.body.copy(color = Ink.Mid))
        when {
            s.link == Link.BLUETOOTH_OFF -> BigButton("Turn Bluetooth on", Modifier.fillMaxWidth()) {
                open(ctx, Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) { open(ctx, Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) {} }
                close()
            }
            s.link == Link.NOT_ALLOWED -> BigButton("Allow", Modifier.fillMaxWidth()) { allow(); close() }
            s.link == Link.ON && !s.refused -> Unit
            s.link == Link.CONNECTING || s.music && s.link == Link.IDLE -> Unit
            else -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                BigButton("Test my lights", Modifier.weight(1f), quiet = true, press = test)
                BigButton("Try again", Modifier.weight(1f)) { core.tryAgain(); close() }
            }
        }
    }
}

/** Ambiance's own page in the phone's settings, where a permission refused for good is given. */
fun appPage(ctx: android.content.Context): Intent =
    Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))

/** One of the owner's own moods: its name, or away with it. */
@Composable
fun ColumnScope.LookBody(look: SavedLook, core: CabinCore, close: () -> Unit) {
    val say = LocalSay.current
    var name by remember(look.id) { mutableStateOf(TextFieldValue(look.name, TextRange(0, look.name.length))) }
    fun keep() {
        core.renameLook(look.id, name.text)
        close()
    }
    SheetBody {
        Field(name, "Name of this mood", ImeAction.Done, ::keep) { name = it.copy(text = it.text.take(40)) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            BigButton("Remove", Modifier.weight(1f), quiet = true) {
                core.removeLook(look.id)?.let { (gone, at) -> say("“${gone.name}” is gone", "Undo") { core.restoreLook(gone, at) } }
                close()
            }
            BigButton("Done", Modifier.weight(1f), name.text.isNotBlank(), press = ::keep)
        }
    }
}

/** A line to type in. */
@Composable
fun Field(
    value: TextFieldValue, name: String, action: ImeAction, done: () -> Unit, hint: String = "", focus: Boolean = true, change: (TextFieldValue) -> Unit,
) {
    val type = LocalType.current
    val ask = remember { FocusRequester() }
    if (focus) LaunchedEffect(Unit) { ask.requestFocus() }
    BasicTextField(
        value, change, Modifier.fillMaxWidth().focusRequester(ask).semantics { contentDescription = name }, textStyle = type.body, singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = action), keyboardActions = KeyboardActions { done() }, cursorBrush = SolidColor(Color.White),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(Smooth(18.dp)).background(Color.White.copy(alpha = 0.10f)).padding(horizontal = 18.dp), Alignment.CenterStart) {
                if (value.text.isEmpty() && hint.isNotEmpty()) BasicText(hint, style = type.body.copy(color = Ink.Low))
                inner()
            }
        },
    )
}
