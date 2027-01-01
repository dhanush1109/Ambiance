package com.ambiance.hycross.ui.settings

import android.Manifest
import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.CarInstall
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Link
import com.ambiance.hycross.car.PhoneSpeed
import com.ambiance.hycross.car.SpeedPermissionActivity
import com.ambiance.hycross.drive.DriveLog
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.sound.Reach
import com.ambiance.hycross.sound.SoundState
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Line
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.RowScopeLine
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.stage.appPage
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.voice.Languages
import com.ambiance.hycross.voice.VoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Date

/** One thing Ambiance needs for all it can do: how it stands, and the tap that puts it right. [fine] may have a tap too: a thing one can do without. */
private class Need(val title: String, val text: String, val fine: Boolean, val fix: String? = null, val act: () -> Unit = {})

/** All that has to be right, at a glance, and a button for what is not. */
@Composable
fun ColumnScope.ReadyBody(s: CabinState, sound: SoundState, can: Languages?, session: VoiceSession, resumed: Int, allow: () -> Unit, microphone: () -> Unit, test: () -> Unit) {
    val ctx = LocalContext.current
    val say = LocalSay.current
    val type = LocalType.current
    val scope = rememberCoroutineScope()
    var car by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(resumed) { car = withContext(Dispatchers.IO) { CarInstall.ready(ctx) } }
    val needs = remember(s.link, s.settings, sound.reach, can, resumed, car) {
        listOfNotNull(
            lights(ctx, s, allow, test),
            car?.let { ready ->
                if (ready) Need("The car’s screen", "Android Auto can show Ambiance.", true)
                else Need("The car’s screen", "Android Auto does not show Ambiance yet. Your moods stay when it does.", false, "Show it") { scope.launch { showInTheCar(ctx) { say(it) } } }
            },
            if (MusicSyncBridge.hasAccess(ctx)) Need("Music", "Ambiance sees which song plays.", true)
            else Need("Music", "Ambiance cannot see which song plays. Android calls it notification access; Ambiance reads no notifications.", false, "Allow") {
                open(ctx, MusicSyncBridge.accessSettings(ctx)) { open(ctx, Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) {} }
            },
            byItself(ctx, s),
            speaking(ctx, s, can, microphone) { scope.launch { if (session.fetchLanguage(it)) say("It is on its way, and ready in a few minutes") else say("The phone could not fetch it just now") } },
            speed(ctx),
            if (sound.on) Need("The car’s sound", listOfNotNull(sound.status, sound.help).joinToString(". "), sound.reach !in UNWELL) else null,
        )
    }
    val open = needs.count { !it.fine }

    SheetBody(18.dp) {
        BasicText(
            when (open) { 0 -> "Yes, all of it."; 1 -> "One thing needs you."; else -> "$open things need you." },
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).semantics { heading() }, style = type.large,
        )
        Group {
            needs.forEachIndexed { i, n ->
                if (i > 0) Line()
                RowScopeLine(n.title, n.text, if (n.fine) Icon.Check else Icon.Info) { if (n.fix != null) SmallButton(n.fix, press = n.act) }
            }
        }
        if (remember(resumed) { DriveLog.exists(ctx) }) Group(note = "It says when the car connected, how the lights held and how the car’s screen ran. No places, no songs, nothing that was said.") {
            GoRow("Share the drive report", "What happened on your last drives.", leads = false) {
                scope.launch {
                    try {
                        val go = withContext(Dispatchers.IO) { DriveLog.share(ctx) }
                        open(ctx, Intent.createChooser(go, "Share the drive report")) { say("No app on this phone takes it") }
                    } catch (_: IOException) {
                        say("There is not enough space on the phone for this")
                    }
                }
            }
        }
    }
}

private val UNWELL = setOf(Reach.OTHER_APP, Reach.NO_ACCESS, Reach.TAKEN, Reach.LOST)

private fun lights(ctx: Context, s: CabinState, allow: () -> Unit, test: () -> Unit): Need {
    val last = LightsLink.lastReached(ctx)
    return when {
        s.link == Link.NOT_ALLOWED -> Need("Your lights", "Ambiance may not talk to them yet.", false, "Allow", allow)
        s.link == Link.BLUETOOTH_OFF -> Need("Your lights", "Bluetooth is off.", false, "Turn on") {
            open(ctx, Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) { open(ctx, Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) {} }
        }
        s.refused -> Need("Your lights", "They are there, but refused a command.", false, "Test", test)
        LightsLink.isReady() -> Need("Your lights", "Connected now.", true)
        last > 0 -> Need("Your lights", "This phone reached them last ${since(ctx, last)}.", true)
        else -> Need("Your lights", "This phone has not reached them yet. Sit in the car with it once, the car switched on.", false)
    }
}

private fun since(ctx: Context, at: Long): String {
    val time = DateFormat.getTimeFormat(ctx).format(Date(at))
    return when {
        DateUtils.isToday(at) -> "today at $time"
        DateUtils.isToday(at + DateUtils.DAY_IN_MILLIS) -> "yesterday at $time"
        else -> "on " + DateUtils.formatDateTime(ctx, at, DateUtils.FORMAT_SHOW_DATE)
    }
}

/** What the phone does to an app nobody has open. Whether it is among Samsung's "never sleeping apps" no app can see. */
private fun byItself(ctx: Context, s: CabinState): Need {
    val stopped = Build.VERSION.SDK_INT >= 28 && ctx.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
    val asleep = Build.VERSION.SDK_INT >= 30 && (ctx.getSystemService(UsageStatsManager::class.java)?.appStandbyBucket ?: 0) >= UsageStatsManager.STANDBY_BUCKET_RESTRICTED
    return when {
        !s.settings.startByItself -> Need("Lighting up by itself", "Switched off in Settings, under “When you get in”.", true)
        stopped || asleep -> Need("Lighting up by itself", "This phone stops Ambiance when it is closed. Under Battery, choose “Unrestricted”.", false, "Open") { open(ctx, appPage(ctx)) {} }
        else -> Need("Lighting up by itself", "Your light comes on when the phone connects to the car.", true)
    }
}

private fun speaking(ctx: Context, s: CabinState, can: Languages?, microphone: () -> Unit, fetch: (String) -> Unit): Need {
    val title = "Speaking to the lights"
    val want = if (s.settings.voiceLanguage in VoiceSession.LANGUAGES) listOf(s.settings.voiceLanguage) else VoiceSession.LANGUAGES
    val missing = want.filter { it !in can?.ready.orEmpty() }
    fun name(lang: String) = if (lang == "hi-IN") "Hindi" else "English"
    return when {
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> Need(title, "Ambiance may not hear you yet.", false, "Allow", microphone)
        can == null -> Need(title, "One moment", true)
        !can.here -> Need(title, "This phone cannot listen without internet. You can type instead.", true)
        missing.isEmpty() -> Need(title, if (want.size == 2) "English and Hindi are ready, without internet." else "${name(want[0])} is ready, without internet.", true)
        else -> {
            val get = missing.firstOrNull { it in can.possible }
            val has = want - missing.toSet()
            Need(
                title, if (has.isEmpty()) "${missing.joinToString(" and ", transform = ::name)} ${if (missing.size > 1) "are" else "is"} not on this phone yet." else "${name(has[0])} is ready. ${name(missing[0])} is not on this phone yet.",
                has.isNotEmpty(), get?.let { "Get ${name(it)}" }, { get?.let(fetch) },
            )
        }
    }
}

/** The car's screen shares no speed; the phone's own does, if it may. */
private fun speed(ctx: Context): Need {
    val places = ctx.getSystemService(LocationManager::class.java)
    return when {
        !PhoneSpeed.allowed(ctx) -> Need("Your speed in the car", "Afterglow can show it once Ambiance may use the location. Where you are is kept nowhere.", true, "Allow") { SpeedPermissionActivity.ask(ctx) {} }
        Build.VERSION.SDK_INT >= 28 && places?.isLocationEnabled == false -> Need("Your speed in the car", "The phone’s location is switched off, so there is no speed.", false, "Turn on") {
            open(ctx, Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)) {}
        }
        else -> Need("Your speed in the car", "It comes from the phone. Where you are is kept nowhere.", true)
    }
}
