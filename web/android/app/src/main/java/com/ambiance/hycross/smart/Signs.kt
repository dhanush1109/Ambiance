package com.ambiance.hycross.smart

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.lights.Cue
import com.ambiance.hycross.lights.LightsLink
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * The cabin answers: a soft light at the feet ([Cue]) while Ambiance listens, and in the car while the phone rings or someone
 * is on it. So nobody has to look at a screen to know. Lent and given back by the light link ([LightsLink.lend]); one switch
 * for both (SmartSettings, signs).
 */
object Signs {
    private const val TAG = "AmbianceSigns"
    /** How often to look whether a call still lasts, and to ask for its light again: Android may not say so. */
    private const val AGAIN_MS = 20_000L
    /** Android older than 12 does not tell of a change at all. */
    private const val LOOK_MS = 2_000L

    private val main = Handler(Looper.getMainLooper())
    private val listening = HashSet<String>()
    private var watching = false

    /**
     * Someone is speaking to the lights on [screen] (Ears.PHONE or CAR), until what they said is done or nothing has come of
     * it. Any thread.
     */
    @JvmStatic
    fun listening(ctx: Context, screen: String, on: Boolean) {
        val app = ctx.applicationContext
        main.post {
            if (on) {
                listening += screen
                if (SmartSettings.of(app).signs) LightsLink.lend(app, Cue.LISTENING)
            } else if (listening.remove(screen) && listening.isEmpty()) LightsLink.takeBack(Cue.LISTENING)
        }
    }

    /** Once, as the process begins (CarArrival.watch). Main thread. */
    fun watch(app: Context) {
        if (watching) return
        watching = true
        val calls = Calls(app)
        MainScope().launch { CarArrival.androidAuto.collect { calls.watch(it) } }
    }

    /** Every app may know that there is a call, by the sound's mode. With whom, or in which app, nobody is told and Ambiance does not ask. */
    internal class Calls(private val app: Context) {
        private val sound = app.getSystemService(AudioManager::class.java)
        private val rules = CallRules()
        private val lookRun = Runnable { look() }
        private var on = false
        private var changes: AudioManager.OnModeChangedListener? = null
        private var inCar = false

        fun watch(inCar: Boolean) {
            if (inCar == this.inCar || sound == null) return
            this.inCar = inCar
            if (Build.VERSION.SDK_INT >= 31) {
                if (inCar) changes = AudioManager.OnModeChangedListener { look() }.also { sound.addOnModeChangedListener(ContextCompat.getMainExecutor(app), it) }
                else changes?.let(sound::removeOnModeChangedListener)
            }
            look()
        }

        /**
         * Nobody has the lights just now: may a call reach for them? A link that opens lights the cabin for whoever wants no light by
         * itself, and brings the owner's look over the colours of the song that waits for the end of the call.
         */
        private fun mayReach() = SmartSettings.of(app).start && !MusicSyncBridge.isOn(app)

        private fun look() {
            main.removeCallbacks(lookRun)
            val mode = sound.mode
            val now = SystemClock.elapsedRealtime()
            val due = inCar && rules.due(mode, now) && SmartSettings.of(app).signs
            if (due != on) Log.i(TAG, if (due) "a call (mode $mode)" else "no call any more (mode $mode)")
            if (due) LightsLink.lend(app, Cue.CALL, reach = mayReach()) else if (on) LightsLink.takeBack(Cue.CALL)
            on = due
            if (!inCar) return
            val next = rules.again(mode, now) ?: if (Build.VERSION.SDK_INT >= 31) return else LOOK_MS
            main.postDelayed(lookRun, next.coerceAtMost(AGAIN_MS))
        }
    }
}

/** Whether what the phone's sound is at is a call that is worth a sign. Pure. */
class CallRules {
    private var mode = AudioManager.MODE_NORMAL
    private var since = 0L

    /** [mode] as AudioManager has it. */
    fun due(mode: Int, now: Long): Boolean {
        if (mode != this.mode) {
            this.mode = mode
            since = now
        }
        return when (mode) {
            // nobody takes it, and nobody says that it is over
            AudioManager.MODE_RINGTONE -> now - since < RINGS_MS
            AudioManager.MODE_IN_CALL -> true
            // WhatsApp and the like, but for a moment an assistant too
            AudioManager.MODE_IN_COMMUNICATION -> now - since >= SURE_MS
            else -> false
        }
    }

    /** When to look again though nothing was heard of a change; null: no need. */
    fun again(mode: Int, now: Long): Long? = when (mode) {
        AudioManager.MODE_RINGTONE -> (since + RINGS_MS - now).takeIf { it > 0 }
        AudioManager.MODE_IN_COMMUNICATION -> (since + SURE_MS - now).takeIf { it > 0 } ?: Long.MAX_VALUE
        AudioManager.MODE_IN_CALL -> Long.MAX_VALUE
        else -> null
    }

    companion object {
        const val RINGS_MS = 60_000L
        const val SURE_MS = 1_200L
    }
}
