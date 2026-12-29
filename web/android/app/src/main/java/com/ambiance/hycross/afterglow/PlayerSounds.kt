package com.ambiance.hycross.afterglow

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.audiofx.AudioEffect
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * Which stream of sound each music player plays on, so Music Sync can hear the beat in the car.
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
    @Volatile private var watching = false

    /** The stream [pkg] plays on, or 0 (the phone's whole output) when it never said. */
    fun of(pkg: String?): Int = if (pkg == null) 0 else sessions[pkg] ?: 0

    /** Hear the players' announcements for as long as this process lives. Any thread; safe to call often. */
    @JvmStatic
    fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        val prefs = app.getSharedPreferences("ambiance_player_sounds", Context.MODE_PRIVATE)
        val boot = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
        if (prefs.getInt("boot", -1) == boot) {
            for ((k, v) in prefs.all) if (k != "boot" && v is Int) sessions.putIfAbsent(k, v)
        } else prefs.edit().clear().putInt("boot", boot).apply()

        val filter = IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
        filter.addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val pkg = i.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: return
                val id = i.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
                if (id <= 0) return
                if (i.action == AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION) {
                    if (sessions.remove(pkg, id)) prefs.edit().remove(pkg).apply()
                    return
                }
                Log.i(TAG, "$pkg plays on $id")
                sessions[pkg] = id
                prefs.edit().putInt(pkg, id).apply()
            }
        }, filter, ContextCompat.RECEIVER_EXPORTED)
    }
}
