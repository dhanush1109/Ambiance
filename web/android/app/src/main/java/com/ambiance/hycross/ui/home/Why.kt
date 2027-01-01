package com.ambiance.hycross.ui.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Reason
import com.ambiance.hycross.smart.Daylight
import com.ambiance.hycross.smart.Days
import com.ambiance.hycross.smart.Habits
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType

/** Why the light is as it is, and the way back from it. */
class Why(val text: String, val back: String, val go: () -> Unit) {
    companion object {
        /** Null when it is just what was chosen. [say] tells what the way back has done, where that is not to be seen. */
        fun of(ctx: Context, s: CabinState, core: CabinCore, say: (String) -> Unit): Why? {
            val day = Days.lit(ctx)
            val usual = if (day == null) Habits.greeted(ctx) else null
            return when (Reason.of(s, core.hour() != null, usual != null, Daylight.isDark(), day != null)) {
                Reason.DAY -> Why("$day light today", "Not today") { Days.notToday(ctx) }
                Reason.HOUR -> Why("It follows the time of day", "My light") { core.mine() }
                Reason.USUAL -> Why("Your usual light ${WHENEVER[usual] ?: "for now"}", "Stop this") {
                    Habits.stop(ctx, usual!!)
                    say("From the next drive on, it starts in what you chose last")
                }
                Reason.DARK -> Why("Softer because it is dark", "Brighter") { core.levels(s.scene.front.level, s.scene.feet.level) }
                null -> null
            }
        }

        private val WHENEVER = mapOf("morning" to "for the morning", "day" to "for the day", "evening" to "for the evening", "night" to "for the night")
    }
}

@Composable
fun WhyLine(why: Why) {
    val type = LocalType.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        BasicText(
            why.text, Modifier.weight(1f, fill = false), maxLines = 2,
            style = type.note.copy(color = Ink.Mid, shadow = Shadow(Color.Black.copy(alpha = 0.8f), Offset.Zero, 14f)),
        )
        SmallButton(why.back, press = why.go)
    }
}
