package com.ambiance.hycross.ui.parts

import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.ui.glass.glass
import com.ambiance.hycross.ui.glass.takesTouches
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import kotlinx.coroutines.delay

/** A few words at the bottom of the screen that go by themselves, sometimes with one thing to do about it. */
@Stable
class Say {
    internal class Word(val text: String, val action: String?, val act: () -> Unit)

    internal var word by mutableStateOf<Word?>(null)
    internal var last by mutableStateOf<Word?>(null)
    internal var count by mutableIntStateOf(0)

    operator fun invoke(text: String, action: String? = null, act: () -> Unit = {}) {
        word = Word(text, action, act)
        last = word
        count++
    }
}

/** How long something stays that goes by itself: longer for whoever has asked the phone for more time (Accessibility, "Time to take action"). */
fun unhurried(ctx: Context, usual: Long, toPress: Boolean): Long {
    if (Build.VERSION.SDK_INT < 29) return usual
    val what = AccessibilityManager.FLAG_CONTENT_TEXT or if (toPress) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
    return ctx.getSystemService(AccessibilityManager::class.java)?.getRecommendedTimeoutMillis(usual.toInt(), what)?.toLong() ?: usual
}

val LocalSay = staticCompositionLocalOf<Say> { error("nobody to say it") }

@Composable
fun Said(say: Say, modifier: Modifier = Modifier) {
    val type = LocalType.current
    val ctx = LocalContext.current
    LaunchedEffect(say.count) {
        val w = say.word ?: return@LaunchedEffect
        delay(unhurried(ctx, if (w.action == null) 2_600 else 6_500, w.action != null))
        say.word = null
    }
    AnimatedVisibility(
        say.word != null, modifier, enter = fadeIn(Motion.smooth()) + scaleIn(Motion.lively(), 0.86f), exit = fadeOut(Motion.quick()) + scaleOut(Motion.smooth(), 0.94f),
    ) {
        val w = say.last ?: return@AnimatedVisibility
        Row(
            Modifier.widthIn(max = 380.dp).heightIn(min = 48.dp).takesTouches().glass(24.dp, tint = 0.6f).padding(start = 20.dp, end = if (w.action == null) 20.dp else 8.dp, top = 6.dp, bottom = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
        ) {
            BasicText(w.text, Modifier.weight(1f, fill = false), style = type.label, maxLines = 3)
            if (w.action != null) SmallButton(w.action) {
                w.act()
                say.word = null
            }
        }
    }
}
