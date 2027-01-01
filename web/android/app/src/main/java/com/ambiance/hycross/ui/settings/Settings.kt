package com.ambiance.hycross.ui.settings

import android.app.Activity
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon as GraphicIcon
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.BuildConfig
import com.ambiance.hycross.CarInstall
import com.ambiance.hycross.LightsTile
import com.ambiance.hycross.ClassicActivity
import com.ambiance.hycross.R
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.LightsCheck
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.Days
import com.ambiance.hycross.smart.Habits
import com.ambiance.hycross.ui.home.Choice
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Line
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.parts.SureRow
import com.ambiance.hycross.ui.parts.SwitchRow
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.voice.Fetch
import com.ambiance.hycross.ui.voice.Speaking
import com.ambiance.hycross.voice.Languages
import com.ambiance.hycross.voice.VoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val LANGUAGES = listOf("both" to "Both", "en-IN" to "English", "hi-IN" to "हिन्दी")

/** Everything that is set once and then forgotten about. What matters first; what few need, behind "More". */
@Composable
fun ColumnScope.SettingsBody(s: CabinState, core: CabinCore, resumed: Int, ready: () -> Unit, days: () -> Unit, looks: () -> Unit, test: () -> Unit, voice: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val say = LocalSay.current
    val type = LocalType.current
    val set = s.settings
    var all by remember { mutableStateOf(false) }

    SheetBody(24.dp) {
        InTheCar(resumed)

        Group("Also in Ambiance") {
            GoRow("Dash cam", "Watch your clips and upload them.", Icon.Camera) { classic(ctx, "dashcam") }
            Line()
            if (Build.VERSION.SDK_INT >= 33) {
                GoRow("A switch in the quick panel", "The lights on and off from anywhere, with a swipe from the top.", Icon.Power) { quickSwitch(ctx) { say(it) } }
                Line()
            }
            GoRow("My moods on another phone", "Send them as a file, or add the ones you were sent.", Icon.Heart, go = looks)
            Line()
            GoRow("The old Ambiance", "The screens from before this version.", Icon.Clock) { classic(ctx, null) }
        }

        Group("When you get in") {
            SwitchRow("Light up by itself", "Your light fades in when the phone connects to the car, even with Ambiance closed.", set.startByItself) { core.settings(set.copy(startByItself = it)) }
            Line()
            SwitchRow("Softer after dark", "Light that comes by itself, and with music, stays easy on your eyes at night.", set.nightDim) { core.settings(set.copy(nightDim = it)) }
            Line()
            SwitchRow("Follow the time of day", "Cool light by day, warm light after dark, until you choose a colour.", set.timeOfDayTheme) { core.settings(set.copy(timeOfDayTheme = it)) }
            Line()
            SwitchRow("Festive light on special days", "On Diwali, Holi and the like, and on your own days, the cabin greets you in that day’s light. Your own is back the day after.", set.specialDays) {
                core.settings(set.copy(specialDays = it))
                if (!it && Days.lit(ctx) != null) Days.notToday(ctx)
            }
            Line()
            if (set.specialDays) {
                GoRow("Which days", remember(resumed) { nextDay(ctx)?.let { "Next: $it. " }.orEmpty() } + "Choose them, and add birthdays.", go = days)
                Line()
            }
            GoRow("Keep Ambiance awake", "Samsung puts apps to sleep that are rarely opened. Add Ambiance to “Never sleeping apps”.") { neverSleep(ctx) }
        }

        Group("While you drive") {
            SwitchRow("Glow at your feet", "A soft light there while Ambiance listens to you, and while your phone rings or you are on a call in the car. Then your light is back.", set.signs) { core.settings(set.copy(signs = it)) }
        }

        voice()

        Group("Learning") {
            SwitchRow("Learn what I like", "The moods you use most come first. Now and then Ambiance offers to start the drive with one. It stays on this phone.", set.learn) { core.settings(set.copy(learn = it)) }
            if (set.learn) {
                Line()
                SureRow(
                    "Forget my habits", "Tap again to forget all of it", "What you usually choose, the light you said yes to, and the songs you have played.", "Forgotten",
                ) { Habits.forget(ctx) }
            }
        }

        Group("Help") {
            GoRow("Is everything ready?", "Your lights, the car’s screen, music and voice, at a glance.", Icon.Check, go = ready)
            Line()
            GoRow("Test my lights", "Ambiance shows a few things and asks what you saw. It takes a minute.", Icon.Sun, go = test)
        }

        Column {
            Group {
                GoRow(if (all) "Less" else "More", if (all) null else "Connecting, feel and movement.") { all = !all }
                AnimatedVisibility(all, enter = expandVertically(Motion.smooth()) + fadeIn(), exit = shrinkVertically(Motion.smooth()) + fadeOut()) {
                    Column {
                        Line()
                        SwitchRow("Connect by itself", "As soon as Ambiance opens, and again if the lights were lost.", set.autoReconnect) { core.settings(set.copy(autoReconnect = it)) }
                        Line()
                        SwitchRow("Bring back my last light", "At each drive the cabin shows what you chose last.", set.restoreLastState) { core.settings(set.copy(restoreLastState = it)) }
                        Line()
                        SwitchRow("Fade up gently", "The cabin wakes from a warm glow.", set.welcomeAnimation) { core.settings(set.copy(welcomeAnimation = it)) }
                        Line()
                        SwitchRow("Keep the screen on", "While Ambiance is open.", set.keepAwake) { core.settings(set.copy(keepAwake = it)) }
                        Line()
                        SwitchRow("Vibrate at a touch", "A small tap from the phone when you change something.", set.haptics) { core.settings(set.copy(haptics = it)) }
                        Line()
                        SwitchRow("Less movement", "Things change without sliding and spreading.", set.reduceMotion) { core.settings(set.copy(reduceMotion = it)) }
                        Line()
                        SwitchRow("Less glass", "Plain dark panes: easier to read, and lighter work for the phone.", set.reduceGlass) { core.settings(set.copy(reduceGlass = it)) }
                    }
                }
            }
        }

        BasicText(
            "Ambiance ${BuildConfig.VERSION_NAME}\nFor the 19 lights of your Innova Hycross. What you say stays on this phone. Only a song’s name is looked up on the internet, for its words and its kind of music.",
            Modifier.fillMaxWidth().padding(horizontal = 12.dp), style = type.note.copy(color = Ink.Low, textAlign = TextAlign.Center),
        )
    }
}

@Composable
fun VoiceSettings(s: CabinState, core: CabinCore, can: Languages?, session: VoiceSession, resumed: Int, microphone: () -> Unit) {
    val touch = LocalTouch.current
    val set = s.settings
    val type = LocalType.current
    val taught = remember(resumed) { Speaking.phrases.taught().size }
    val missing = can?.possible.orEmpty().filter { it !in can?.ready.orEmpty() }
    Group(
        "Speaking to the lights",
        note = if (set.carListens) "Ambiance listens when you tap the microphone, and once as it opens in the car. What you say stays on this phone."
        else "Ambiance listens only after you tap the microphone. What you say stays on this phone.",
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            BasicText("I speak", Modifier.padding(start = 4.dp, bottom = 8.dp), style = type.body)
            Choice(LANGUAGES.map { it.second }, LANGUAGES.indexOfFirst { it.first == set.voiceLanguage }.coerceAtLeast(0), Modifier.fillMaxWidth().height(48.dp)) {
                touch.click()
                core.settings(set.copy(voiceLanguage = LANGUAGES[it].first))
            }
        }
        Line()
        SwitchRow("Listen as it opens in the car", "Open Ambiance on the car’s screen and speak at once. Your song waits a few seconds.", set.carListens) {
            core.settings(set.copy(carListens = it))
            if (it) microphone() // in the car, where it is wanted, Android cannot ask
        }
        if (taught > 0) {
            Line()
            SureRow("Forget my own words", "Tap again to forget them", if (taught == 1) "One phrase you taught." else "$taught phrases you taught.", "Forgotten") { Speaking.phrases.forget() }
        }
        if (missing.isNotEmpty()) {
            Line()
            Column(Modifier.padding(14.dp), Arrangement.spacedBy(8.dp)) { Fetch(can, session) }
        }
    }
}

/** Whether the car shows Ambiance at all, and the one button that makes it so. Nothing to see when all is well. */
@Composable
private fun InTheCar(resumed: Int) {
    val ctx = LocalContext.current
    val say = LocalSay.current
    val type = LocalType.current
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(resumed) { withContext(Dispatchers.IO) { CarInstall.ready(ctx) to CarInstall.failed(ctx) }.let { ready = it.first; failed = it.second } }
    if (ready) return
    Group {
        Column(Modifier.padding(18.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Glyph(Icon.Car, size = 26.dp)
                BasicText("Your car does not show Ambiance yet", Modifier.weight(1f), style = type.head)
            }
            BasicText(
                if (failed) "This phone did not keep the change. It needs your PC once: connect the phone, and run install-for-car there."
                else "Android Auto wants Ambiance installed once more, its own way. One tap does it, and your moods stay. If Android asks for permission, give it and tap again.",
                style = type.note.copy(color = Ink.Mid),
            )
            Spacer(Modifier.height(2.dp))
            BigButton(if (failed) "Try again" else "Show Ambiance in the car", Modifier.fillMaxWidth(), !busy) {
                busy = true
                scope.launch {
                    showInTheCar(ctx) { say(it) }
                    busy = false
                }
            }
        }
    }
}

/** Install Ambiance over itself the way Android Auto wants it; or, before that, Android's page where that is allowed. */
internal suspend fun showInTheCar(ctx: Context, say: (String) -> Unit) {
    val allow = CarInstall.allowance(ctx)
    if (allow != null) return open(ctx, allow) { say("Allow Ambiance to install apps in your phone’s settings") }
    try {
        val go = withContext(Dispatchers.IO) { CarInstall.prepare(ctx) }
        open(ctx, go) { say("This phone’s installer did not open") }
    } catch (_: IOException) {
        say("There is not enough space on the phone for this")
    }
}

fun open(ctx: Context, go: Intent, otherwise: () -> Unit) {
    try { ctx.startActivity(go) } catch (_: ActivityNotFoundException) { otherwise() } catch (_: SecurityException) { otherwise() }
}

/** Samsung's list of apps that never sleep; elsewhere, or where that list has moved, Ambiance's own page in the phone's settings. */
private fun neverSleep(ctx: Context) {
    val samsung = Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2)
    open(ctx, samsung) { open(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) {} }
}

/** Android asks the owner whether to put Ambiance's switch into the panel (LightsTile). */
@RequiresApi(33)
private fun quickSwitch(ctx: Context, say: (String) -> Unit) {
    ctx.getSystemService(StatusBarManager::class.java)?.requestAddTileService(
        ComponentName(ctx, LightsTile::class.java), ctx.getString(R.string.tile_lights), GraphicIcon.createWithResource(ctx, R.drawable.ic_tile_cabin), ctx.mainExecutor,
    ) { how ->
        if (how == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) say("It is there already: swipe down from the top")
        else if (how == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) say("Swipe down from the top, and there it is")
    }
}

/** Version 1's page, opened on [tab]. */
fun classic(ctx: Context, tab: String?) {
    ctx.startActivity(Intent(ctx, ClassicActivity::class.java).putExtra(ClassicActivity.TAB, tab))
}

// ------------------------------------------------------------ test my lights --

@Composable
fun ColumnScope.LightsCheckBody(core: CabinCore, close: () -> Unit) {
    val ctx = LocalContext.current
    val type = LocalType.current
    val check = remember { LightsCheck(core, HereWays) }
    val now by check.now.collectAsState()
    var runs by remember { mutableIntStateOf(0) }
    LaunchedEffect(runs) { if (runs > 0) check.run() }
    // put away half way: the test ends with its screen, and the owner's light has to come back
    DisposableEffect(Unit) { onDispose { if (check.now.value.ask != null) core.endDemonstration() } }

    SheetBody {
        val end = now.end
        when {
            end != null && end != LightsCheck.End.STOPPED -> {
                val (icon, title, text) = when (end) {
                    LightsCheck.End.OK -> Triple(Icon.Check, "Your lights do everything", "What worked is remembered, for the phone, the car’s screen and the music.")
                    LightsCheck.End.PARTLY -> Triple(Icon.Info, "They obey, but not in everything", "Share the report, so it can be put right.")
                    LightsCheck.End.DARK -> Triple(Icon.Info, "The lights do not obey", "Every way of telling them was tried. Close Cardi Magic on all phones, switch the car off and on, and test again. If it stays like this, share the report.")
                    else -> Triple(Icon.Info, "The lights did not answer", "Switch the car on, sit in it with this phone, and close Ambiance and Cardi Magic on other phones. Then test again.")
                }
                Glyph(icon, Modifier.padding(top = 4.dp), 34.dp, weight = 2f)
                BasicText(title, style = type.large)
                BasicText(text, style = type.body.copy(color = Ink.Mid))
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), Arrangement.spacedBy(10.dp)) {
                    BigButton("Share the report", Modifier.weight(1f), quiet = true) {
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, now.report), "Share the report"))
                    }
                    BigButton(if (end == LightsCheck.End.OK) "Done" else "Test again", Modifier.weight(1f)) { if (end == LightsCheck.End.OK) close() else runs++ }
                }
            }
            now.ask != null -> {
                BasicText(if (now.step > 0) "Step ${now.step} of ${check.count}" else "One moment", style = type.note.copy(color = Ink.Mid))
                BasicText(now.ask.orEmpty(), Modifier.fillMaxWidth(), style = type.large, minLines = 2)
                if (now.step > 0) Row(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(10.dp)) {
                    BigButton("No", Modifier.weight(1f), quiet = true) { check.answer(false) }
                    BigButton("Yes", Modifier.weight(1f)) { check.answer(true) }
                }
            }
            else -> {
                BasicText(
                    "Sit in the parked car with it switched on. The lights do a few plain things, and after each one you say whether you saw it. If they do not obey, Ambiance tries another way and remembers what works.\n\nIt takes about a minute, and your light comes back at the end.",
                    style = type.body.copy(color = Ink.Mid),
                )
                BigButton("Start", Modifier.fillMaxWidth().padding(top = 6.dp)) { runs++ }
            }
        }
    }
}

private object HereWays : LightsCheck.Ways {
    override fun another() = LightsLink.anotherWay()
    override fun remember() = LightsLink.rememberWay()
    override fun report() = LightsLink.report()
    override fun about() = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.ENGLISH).format(Date()) + "\nAmbiance " + BuildConfig.VERSION_NAME + "\n" + Build.MODEL + ", Android " + Build.VERSION.RELEASE
}

/** The activity behind a context, for what only an activity may ask. */
tailrec fun Context.activity(): Activity? = this as? Activity ?: (this as? android.content.ContextWrapper)?.baseContext?.activity()
