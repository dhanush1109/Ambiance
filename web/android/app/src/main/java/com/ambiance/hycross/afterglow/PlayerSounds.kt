package com.ambiance.hycross.afterglow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

/**
 * Which stream of sound each music player plays on, so Music Sync can hear the beat in the car, and
 * the car sound can shape it (sound/CarSound).
 *
 * Android's Visualizer hears either everything the phone's own output plays, or one player's stream
 * (its audio session). With Android Auto connected the music goes to the car by an output of its own,
 * and the phone's is silent: for as long as only that was listened to, no beat was ever heard in the
 * car (measured on the Galaxy A73 with Spotify, 2026-12-28). The player's own stream is heard wherever
 * it goes. Players announce it for equalizer apps; Spotify does as it starts to play.
 *
 * An announcement is made once, so it is written down: Ambiance may be restarted while the player goes
 * on. It is good until the player opens another or the phone restarts.
 */
object PlayerSounds {
    private const val TAG = "PlayerSounds"
    private val sessions = ConcurrentHashMap<String, Int>()
    private val known = MutableStateFlow<Map<String, Stream>>(emptyMap())
    @Volatile private var watching = false

    /** [sure]: announced or found since Ambiance started. Otherwise it was written down before, and may be old. */
    data class Stream(val session: Int, val sure: Boolean)

    /** Every player's stream, the newest last, for whoever wants to hear of changes (sound/CarSound). Any thread. */
    val streams: StateFlow<Map<String, Stream>> = known

    /** The stream [pkg] plays on, or 0 (the phone's whole output) when it never said. */
    fun of(pkg: String?): Int = if (pkg == null) 0 else sessions[pkg] ?: 0

    /** [pkg] never said, and was found out ([streams]). Music Sync goes on by what the players say themselves ([of]). */
    fun found(pkg: String, session: Int) = known.update { it - pkg + (pkg to Stream(session, sure = true)) }

    /** Hear the players' announcements for as long as this process lives. Any thread; safe to call often. */
    @JvmStatic
    fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences("ambiance_player_sounds", Context.MODE_PRIVATE)
        val boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        if (prefs.getInt("boot", -1) == boot) {
            for ((k, v) in prefs.all) if (k != "boot" && v is Int && sessions.putIfAbsent(k, v) == null) {
                known.update { it + (k to Stream(v, sure = false)) }
            }
        } else prefs.edit().clear().putInt("boot", boot).apply()

        val filter = IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
        filter.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                // Any app may send this: one with something in it that cannot be unpacked must not end the lights
                val pkg: String?
                val id: Int
                try {
                    pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
                    id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
                } catch (e: RuntimeException) {
                    return
                }
                if (pkg == null) return
                if (id <= 0) return
                if (i.action == AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION) {
                    if (sessions.remove(pkg, id)) prefs.edit().remove(pkg).apply()
                    known.update { if (it[pkg]?.session == id) it - pkg else it }
                    return
                }
                Log.i(TAG, "$pkg plays on $id")
                sessions[pkg] = id
                prefs.edit().putInt(pkg, id).apply()
                known.update { it - pkg + (pkg to Stream(id, sure = true)) }
            }
        }, filter, ContextCompat.RECEIVER_EXPORTED)
    }
}
