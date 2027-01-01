package com.ambiance.hycross.ui.settings

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.smart.DayTable
import com.ambiance.hycross.smart.Days
import com.ambiance.hycross.smart.OwnDay
import com.ambiance.hycross.ui.home.Choice
import com.ambiance.hycross.ui.home.Colours
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Line
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.RowScopeLine
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.parts.SwitchRow
import com.ambiance.hycross.ui.stage.Field
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DATE = DateTimeFormatter.ofPattern("EEE d MMMM yyyy", Locale.ENGLISH)
private val EVERY = DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH)

/** The next day with a light of its own, in words: "Republic Day, 26 January". */
fun nextDay(ctx: android.content.Context): String? {
    val today = LocalDate.now()
    return Days.next(ctx, today)?.let { (name, at) -> if (at == today) "$name, today" else "$name, ${EVERY.format(at)}" }
}

private fun pair(front: Light, feet: Light): String = Colours.name(front.hex).let { a -> Colours.name(feet.hex).let { b -> if (a == b) a.lowercase() else "${a.lowercase()} and ${b.lowercase()}" } }

/** The days whose light greets the owner: the country's, the next one first, and their own. */
@Composable
fun ColumnScope.DaysBody(s: CabinState) {
    val ctx = LocalContext.current
    val touch = LocalTouch.current
    val say = LocalSay.current
    val today = remember { LocalDate.now() }
    val all = remember { DayTable.ALL.mapNotNull { d -> d.next(today)?.let { d to it } }.sortedBy { it.second } }
    var turn by remember { mutableIntStateOf(0) } // something was changed: read again
    val own = remember(turn) { Days.own(ctx).sortedBy { it.next(today) } }
    var adding by remember { mutableStateOf(false) }

    SheetBody(20.dp) {
        Group("Your own days", note = "A birthday, an anniversary. They stay on this phone.") {
            for (d in own) {
                RowScopeLine(d.name, "${EVERY.format(d.next(today))}: ${pair(d.front, d.feet)}") {
                    SmallButton("Remove") {
                        Days.remove(ctx, d)
                        turn++
                        say("“${d.name}” is gone", "Undo") { Days.add(ctx, d); turn++ }
                    }
                }
                Line()
            }
            if (!adding) GoRow("Add a day", icon = Icon.Plus, leads = false) { adding = true }
            else {
                var name by remember { mutableStateOf(TextFieldValue()) }
                var date by remember { mutableStateOf<LocalDate?>(null) }
                var light by remember { mutableIntStateOf(0) }
                val now = s.real
                Column(Modifier.padding(14.dp), Arrangement.spacedBy(12.dp)) {
                    Field(name, "Whose day it is", ImeAction.Done, {}, hint = "Mother’s birthday") { name = it.copy(text = it.text.take(40)) }
                    BigButton(date?.let(EVERY::format) ?: "Choose the date", Modifier.fillMaxWidth(), quiet = true) {
                        val at = date ?: today
                        DatePickerDialog(ctx, { _, y, m, d -> date = LocalDate.of(y, m + 1, d) }, at.year, at.monthValue - 1, at.dayOfMonth).show()
                    }
                    Choice(listOf("Birthday light", "The light of now"), light, Modifier.fillMaxWidth().height(48.dp)) { touch.click(); light = it }
                    BigButton("Add", Modifier.fillMaxWidth(), name.text.isNotBlank() && date != null) {
                        val (front, feet) = if (light == 0) DayTable.BIRTHDAY else now.front to now.feet
                        Days.add(ctx, OwnDay("own-${System.currentTimeMillis()}", name.text.trim(), date!!.monthValue, date!!.dayOfMonth, front, feet))
                        adding = false
                        turn++
                    }
                }
            }
        }
        Group("Days of the year", note = "Eid and Bakrid wait for the moon and may come a day later. On each of these days the cabin greets you in its light once, and the next day your own is back.") {
            all.forEachIndexed { i, (d, at) ->
                if (i > 0) Line()
                var on by remember { mutableStateOf(Days.keeps(ctx, d)) }
                SwitchRow(d.name, "${if (d.sighted) "About " else ""}${DATE.format(at)}: ${pair(d.front, d.feet)}", on) {
                    on = it
                    Days.keep(ctx, d, it)
                }
            }
        }
    }
}
