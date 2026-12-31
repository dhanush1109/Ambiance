package com.ambiance.hycross.ui.music

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.afterglow.AfterglowActivity
import com.ambiance.hycross.afterglow.NowPlaying
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Link
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.Glyph
import com.ambiance.hycross.ui.parts.GoRow
import com.ambiance.hycross.ui.parts.Group
import com.ambiance.hycross.ui.parts.Icon
import com.ambiance.hycross.ui.parts.Level
import com.ambiance.hycross.ui.parts.Line
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.SwitchRow
import com.ambiance.hycross.ui.parts.press
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Smooth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The song, as far as the screen shows it. */
private data class Song(val title: String, val artist: String, val playing: Boolean, val cover: Int)

/**
 * What the music does to the car: its light, and its sound.
 *
 * @param resumed changes each time the app comes back to the front: the access may have been given in Android's settings meanwhile
 */
@Composable
fun Music(
    s: CabinState, core: CabinCore, lights: List<Color>, scroll: ScrollState, resumed: Int, top: Dp, bottom: Dp, glow: Glow, looks: () -> Unit, follow: (Boolean) -> Unit,
    sound: @Composable () -> Unit,
) {
    val ctx = LocalContext.current
    val access = remember(resumed) { MusicSyncBridge.hasAccess(ctx) }
    val song = song(ctx, access)

    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = top, bottom = bottom).wrapContentWidth().widthIn(max = 640.dp), Arrangement.spacedBy(16.dp),
    ) {
        if (!access) Ask(resumed) else NowCard(song)
        Group {
            SwitchRow("Lights follow the music", follows(s, song, access), s.music, enabled = access || s.music, icon = Icon.Moods, change = follow)
            AnimatedVisibility(s.music, enter = expandVertically(Motion.smooth()) + fadeIn(), exit = shrinkVertically(Motion.smooth()) + fadeOut()) {
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    Level(
                        s.settings.musicLevel, 2..9, "How bright the music may make the lights", { "$it of 9" }, Icon.Sun, { lights }, Modifier.fillMaxWidth().height(48.dp),
                    ) { v, _ -> core.settings(core.state.value.settings.copy(musicLevel = v)) }
                }
            }
            Line()
            GoRow("Afterglow", "The words of the song, large, in its own colours.", Icon.Expand) { ctx.startActivity(Intent(ctx, AfterglowActivity::class.java)) }
            Line()
            GoRow("How Afterglow looks", glow.words, Icon.Sparkle, go = looks)
        }
        sound()
    }
}

/** What the lights are doing with the music, or what they wait for. */
private fun follows(s: CabinState, song: Song?, access: Boolean): String = when {
    !access -> "First let Ambiance see the song."
    !s.music -> "The cabin takes the colours of the song’s picture, and moves with the beat."
    song?.playing != true -> "Play a song, and the lights join in."
    s.link == Link.ON -> "The song’s colours are in your car."
    s.link == Link.BLUETOOTH_OFF -> "Bluetooth is off. Turn it on, and the lights join in."
    s.link == Link.NOT_ALLOWED -> "Ambiance needs your permission to reach the lights."
    else -> "Looking for your car’s lights. They join in by themselves."
}

/** What plays, for as long as this page is on a screen someone sees. */
@Composable
private fun song(ctx: Context, access: Boolean): Song? {
    val life = LocalLifecycleOwner.current.lifecycle
    val song by produceState<Song?>(null, access, life) {
        val who = Any()
        if (access) life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            NowPlaying.hold(ctx, who, true)
            try { NowPlaying.song.collect { t -> value = t?.let { Song(it.title, it.artist, it.playing, it.artId) } } } finally { NowPlaying.hold(ctx, who, false) }
        }
    }
    return song
}

@Composable
private fun Ask(resumed: Int) {
    val ctx = LocalContext.current
    val type = LocalType.current
    val asked = remember { intArrayOf(-1) }
    Column(Modifier.fillMaxWidth().clip(Smooth(24.dp)).background(Color.White.copy(alpha = 0.075f)).padding(20.dp), Arrangement.spacedBy(10.dp)) {
        BasicText("Let Ambiance see the song", style = type.large)
        BasicText(
            if (asked[0] in 0 until resumed) "If Android would not let you turn it on: open Ambiance’s App info, tap ⋮ at the top, then “Allow restricted settings”, and try again."
            else "Android calls this notification access. Ambiance reads which song plays, never your notifications.",
            style = type.label.copy(color = Ink.Mid),
        )
        BigButton("Allow", Modifier.fillMaxWidth().padding(top = 4.dp)) {
            asked[0] = resumed
            try { ctx.startActivity(MusicSyncBridge.accessSettings(ctx)) } catch (_: ActivityNotFoundException) {
                try { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: ActivityNotFoundException) { }
            }
        }
    }
}

@Composable
private fun NowCard(song: Song?) {
    val type = LocalType.current
    val cover by produceState<ImageBitmap?>(null, song?.cover) {
        val id = song?.cover ?: 0
        value = if (id == 0) null else withContext(Dispatchers.IO) { NowPlaying.cover(id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    }
    Row(
        Modifier.fillMaxWidth().clip(Smooth(26.dp)).background(Color.White.copy(alpha = 0.075f)).padding(14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(104.dp).clip(Smooth(18.dp)).background(Color.White.copy(alpha = 0.08f)), Alignment.Center) {
            Crossfade(cover, animationSpec = Motion.smooth(), label = "cover") { c ->
                if (c != null) Image(c, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize(), Alignment.Center) { Glyph(Icon.Music, size = 34.dp, colour = Ink.Low) }
            }
        }
        Column(Modifier.weight(1f)) {
            AnimatedContent(song?.title to song?.artist, label = "song", transitionSpec = { fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick()) }) { (title, artist) ->
                Column {
                    BasicText(title ?: "Nothing is playing", style = type.head, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(2.dp))
                    BasicText(
                        if (title == null) "Start a song in any player." else artist.orEmpty(),
                        style = type.note.copy(color = Ink.Mid), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (song != null) Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                Player(Icon.Rewind, "Previous song", 20.dp) { NowPlaying.previous() }
                Player(if (song.playing) Icon.Pause else Icon.Play, if (song.playing) "Pause" else "Play", 26.dp) { NowPlaying.playPause() }
                Player(Icon.Forward, "Next song", 20.dp) { NowPlaying.next() }
            }
        }
    }
}

@Composable
private fun Player(icon: Icon, name: String, size: Dp, press: () -> Unit) {
    val touch = LocalTouch.current
    Box(
        Modifier.press(give = 0.82f) { touch.click(); press() }.semantics { contentDescription = name }.size(48.dp).drawBehind { drawCircle(Color.White.copy(alpha = 0.08f), this.size.minDimension / 2 - 2.dp.toPx()) },
        Alignment.Center,
    ) { Glyph(icon, size = size, solid = true) }
}
