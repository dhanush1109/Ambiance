package com.ambiance.hycross.smart

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.car.app.connection.CarConnection
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.CabinMoods
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.afterglow.AfterglowConductor
import com.ambiance.hycross.afterglow.AfterglowLights
import com.ambiance.hycross.afterglow.MusicListener
import com.ambiance.hycross.car.CardiFrames
import com.ambiance.hycross.drive.DriveLog
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.sound.CarSound
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * The lights coming on by themselves when the car connects, with Ambiance closed.
 *
 * What counts is Android Auto connecting: it means this phone, in the car, with the car on. Being near
 * the controller does not: it may have power in the driveway. It is once a drive ([LightsLink.claimWelcome]),
 * and whoever touches a control in the meantime has the last word.
 *
 * Android tells only a running app that Android Auto connected. The music listener keeps Ambiance
 * running once it may see the song; and any Bluetooth connection, the car's among them, wakes it for a
 * moment besides ([Wake]).
 */
object CarArrival {
    private const val TAG = "AmbianceArrival"
    private const val STEPS = 8
    private const val STEP_MS = 300L
    /** The controller may start some time after the car's screen. */
    private const val PATIENCE_MS = 120_000L
    /** How often to see whether it has got dark on the way. */
    private const val LOOK_MS = 5 * 60_000L
    /** A screen that greets has finished its own fade by then (web/src/engine/welcome.js). */
    private const val SCREEN_MS = 5_000L

    private val main = Handler(Looper.getMainLooper())
    private var watching = false
    private var inCar = false
    private var greeting: Greeting? = null
    @Volatile private var connectedAt = 0L // elapsedRealtime; 0 while it is not
    private val connected = MutableStateFlow(false)

    /** Whether Android Auto is connected, once someone has called [watch]. Any thread. */
    val androidAuto: StateFlow<Boolean> = connected

    /** Main thread, or any: it goes there. Safe to call often. */
    @JvmStatic
    fun watch(ctx: Context) {
        if (Looper.myLooper() != main.looper) {
            main.post { watch(ctx) }
            return
        }
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        // everything that begins this process comes by here
        Cabin.begin(app)
        Habits.watch(app)
        CarSound.start(app)
        CabinMoods.begin(app)
        Signs.watch(app)
        DriveLog.begin(app)
        try {
            CarConnection(app).type.observeForever { type ->
                val now = type == CarConnection.CONNECTION_TYPE_PROJECTION
                if (now == inCar) return@observeForever
                inCar = now
                connectedAt = if (now) SystemClock.elapsedRealtime() else 0L
                connected.value = now
                LightsLink.inCar(app, now)
                Cabin.core.riding(now)
                if (now) arrived(app) else left()
            }
        } catch (e: RuntimeException) {
            Log.i(TAG, "cannot see the car connect: ${e.javaClass.simpleName}")
        }
    }

    /** How long Android Auto has been connected, ms; 0 when it is not, or nobody has seen it connect. */
    @JvmStatic
    fun connectedFor(): Long = connectedAt.let { if (it == 0L) 0L else SystemClock.elapsedRealtime() - it }

    private fun arrived(app: Context) {
        AfterglowLights.near()
        val festive = Days.drive(app) // whoever greets, and the screens, begin with it
        if (!SmartSettings.of(app).start) return
        // a song is already lighting the cabin
        if (MusicSyncBridge.isOn(app) && !AfterglowConductor.quiet()) return
        val look = (if (festive) null else Habits.greeting(app)) ?: Look.chosen(app) ?: return
        Log.i(TAG, "in the car: ${look.key}")
        greeting?.end()
        greeting = Greeting(app, look).also { it.begin() }
    }

    /** The greeting waits for the lights, and will fade them up. Not if it has given up, or if nobody wants one. Main thread. */
    fun greets(): Boolean = greeting?.waits == true

    private fun left() {
        greeting?.finish()
        greeting?.end()
        greeting = null
        Daylight.carSays(null)
    }

    /** One arrival: the fade, and then dimmer once it is dark, until someone chooses for themselves. */
    private class Greeting(private val app: Context, private var look: Look) : LightsLink.Listener {
        private var over = false
        private var shown = false
        private var fading = false
        val waits: Boolean get() = !over && !shown
        private var since = 0L // a screen that sends something after this has the last word
        private val before = chosenNow()
        private var seen: String? = null
        private var front = 0
        private var rear = 0
        private val giveUp = Runnable { if (!shown) end() }
        private val followNight = Runnable { followNight() }
        private val lookOut = object : Runnable {
            override fun run() {
                if (over || touched()) return
                val c = SmartSettings.ceiling(app)
                val f = look.frontLevel.coerceAtMost(c[0])
                val r = look.rearLevel.coerceAtMost(c[1])
                // The light of the hour has its own brightness, and comes and goes by CabinCore's clock
                if ((f != front || r != rear) && Cabin.core.hour() == null && !(MusicSyncBridge.isOn(app) && !AfterglowConductor.quiet())) {
                    Log.i(TAG, "it is ${if (Daylight.isDark()) "dark" else "light"} now: brightness $f and $r")
                    front = f
                    rear = r
                    for (b in look.levels(f, r)) send(b)
                }
                main.postDelayed(this, LOOK_MS)
            }
        }

        fun begin() {
            since = SystemClock.elapsedRealtime()
            LightsLink.addListener(this)
            LightsLink.want(app, LightsLink.Who.GREETING, true)
            main.postDelayed(giveUp, PATIENCE_MS)
        }

        fun end() {
            if (over) return
            over = true
            main.removeCallbacks(giveUp)
            main.removeCallbacks(lookOut)
            main.removeCallbacks(followNight)
            LightsLink.removeListener(this)
            LightsLink.want(app, LightsLink.Who.GREETING, false)
        }

        /** Android Auto comes and goes in its first seconds, without a cable above all: a fade cut by that is not left half way. */
        fun finish() {
            if (over || !fading || touched()) return
            for (b in look.levels(front, rear) + look.effect(app)) send(b)
        }

        private fun touched() = LightsLink.lastHandAt() > since

        /** The look in the page's store, as it stands there. */
        private fun chosenNow(): String? = Look.chosen(app)?.json?.toString()

        override fun onLights(now: LightsLink.Now) {
            if (over || shown || now.state != LightsLink.State.READY) return
            shown = true
            // First of all: whoever gets the welcome sends at once, and that is no hand on the lights
            val mine = LightsLink.claimWelcome()
            if (mine && touched()) return end() // picked in the car's menus while the lights were not there yet: it is out already
            // Picked on a page meanwhile, which only saves it until the lights answer: that is the look to greet with
            seen = chosenNow()
            if (seen != before) {
                look = Look.chosen(app) ?: look
                if (!look.power) {
                    send(CardiFrames.power(false))
                    return end()
                }
            }
            if (!mine) { // the same drive still, or a screen has greeted already
                // a look chosen by hand meanwhile; the one promised for this time of the day is none
                val chosen = Look.chosen(app)?.json
                if (seen != before && chosen?.optString("by") != "greeting" || chosen?.optBoolean("power", true) == false) return end()
                LightsLink.want(app, LightsLink.Who.GREETING, false)
                main.postDelayed(followNight, SCREEN_MS)
                return
            }
            val c = SmartSettings.ceiling(app)
            front = look.frontLevel.coerceAtMost(c[0])
            rear = look.rearLevel.coerceAtMost(c[1])
            Look.nowShowing(app, look)
            send(CardiFrames.power(true))
            for (b in look.levels(1, 1) + look.colours()) send(b)
            fading = true
            step(1)
        }

        /** Not greeted here, but still dimmer once it gets dark. What a screen sent for its own welcome was no choice. */
        private fun followNight() {
            if (over || chosenNow() != seen) return end()
            look = Look.chosen(app) ?: look
            since = SystemClock.elapsedRealtime()
            val c = SmartSettings.ceiling(app)
            front = look.frontLevel.coerceAtMost(c[0])
            rear = look.rearLevel.coerceAtMost(c[1])
            main.postDelayed(lookOut, LOOK_MS)
        }

        private fun step(i: Int) {
            if (over) return
            if (touched()) return end()
            if (i > STEPS) {
                fading = false
                for (b in look.effect(app)) send(b)
                LightsLink.want(app, LightsLink.Who.GREETING, false) // it closes after a moment; the lights stay
                main.postDelayed(lookOut, LOOK_MS)
                return
            }
            main.postDelayed({
                val t = i / STEPS.toFloat()
                if (!over && !touched()) for (b in look.levels(part(front, t), part(rear, t))) send(b)
                step(i + 1)
            }, STEP_MS)
        }

        private fun part(to: Int, t: Float) = if (to == 0) 0 else (1 + (to - 1) * t).roundToInt()

        private fun send(frame: ByteArray) = LightsLink.send(app, LightsLink.Who.GREETING, frame, since)
    }

    /** Something connected by Bluetooth, perhaps the car: be awake for Android Auto, which comes a little later. */
    class Wake : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            if (MusicSyncBridge.hasAccess(ctx)) MusicListener.bindAgain(ctx)
            watch(ctx)
        }
    }
}
