package com.ambiance.hycross.cabin

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.car.CarCatalog
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.CarArrival
import com.ambiance.hycross.smart.Daylight
import com.ambiance.hycross.smart.Days
import com.ambiance.hycross.smart.Habits
import com.ambiance.hycross.smart.Look
import com.ambiance.hycross.smart.SmartSettings
import com.ambiance.hycross.smart.Sun
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet

/** [CabinCore] on this phone. There is one for as long as the process lives. Main thread only. */
object Cabin {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    @Volatile private var begun = false
    private val written = HashMap<String, String>()
    private val music = MutableStateFlow<MusicLight?>(null)

    /** The light the music makes just now; null while it makes none. */
    val musicLight: StateFlow<MusicLight?> = music.asStateFlow()

    val core: CabinCore by lazy { CabinCore(Here) }
    val state: StateFlow<CabinState> get() = core.state

    /** Told of every choice by hand, on whichever screen (voice/VoiceSession.chosenByHand). */
    var onHand: () -> Unit = {}

    // kept here: SharedPreferences holds its listeners weakly
    private val onSaved = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key != null && p.getString(key, null) != written[key]) core.savedElsewhere(key)
    }

    /** Safe to call often. */
    fun begin(ctx: Context) {
        if (begun) return
        begun = true
        app = ctx.applicationContext
        // The first run after an update from before the switch was kept natively: the page's own stands
        if (!MusicSyncBridge.known(app)) {
            MusicSyncBridge.remember(app, Settings.read(Here.read(CabinCore.SETTINGS)).musicSync, MusicSyncBridge.BY_PHONE)
        }
        Days.begin(app)
        core.begin()
        core.onHour = { hourListeners.forEach(Runnable::run) }
        core.onHand = {
            LightsLink.handsOn()
            onHand()
        }
        PageStore.of(app).registerOnSharedPreferenceChangeListener(onSaved)
        val lights = LightsLink.Listener { core.onLights(it.state, it.trouble, it.link) }
        LightsLink.addListener(lights)
        lights.onLights(LightsLink.state()) // the music, the car or the greeting may have had them for long
        LightsLink.watch({ who, frame ->
            if (who == LightsLink.Who.MUSIC) {
                val s = core.state.value.scene
                if (core.state.value.music) music.value = (music.value ?: MusicLight(s.front.hex, s.feet.hex, 4, 3)).after(frame)
            } else if (who != LightsLink.Who.PHONE) core.told(frame, greeting = who == LightsLink.Who.GREETING)
        }, true)
        MusicSyncBridge.addListener { _, _ ->
            val on = MusicSyncBridge.isOn(app) // as it is now: told of two quick changes, the first is already old
            if (!on) music.value = null
            core.musicIs(on)
        }
        CarArrival.watch(app)
    }

    /** How bright the cabin really is, for the car's screen and the steering wheel; null while nobody knows. Any thread. */
    @JvmStatic
    fun lit(): Levels? = if (begun) core.lit() else null

    /** The light of the hour, while the cabin has it: the look of the page's store, as JSON; null if it has what was chosen. Any thread. */
    @JvmStatic
    fun hour(): String? = if (!begun) null else core.hour()?.let { s ->
        "{\"1\":{\"hex\":\"${s.front.hex}\",\"brightness\":${s.front.level}},\"2\":{\"hex\":\"${s.feet.hex}\",\"brightness\":${s.feet.level}}}"
    }

    private val hourListeners = CopyOnWriteArraySet<Runnable>()

    /** Told when the hour's light has gone to the cabin. */
    @JvmStatic
    fun addHourListener(r: Runnable) { hourListeners += r }

    @JvmStatic
    fun removeHourListener(r: Runnable) { hourListeners -= r }

    fun inFront(on: Boolean) {
        if (on) MusicSyncBridge.wake(app) // the access may just have been given in Android's settings
        core.inFront(on)
    }

    private object Here : CabinCore.Phone {
        override fun send(frame: ByteArray) { LightsLink.send(app, LightsLink.Who.PHONE, frame) }
        override fun want(on: Boolean) = LightsLink.want(app, LightsLink.Who.PHONE, on)
        override fun retry() = LightsLink.near()
        override fun newDrive() = LightsLink.newDrive()
        override fun claimWelcome() = LightsLink.claimWelcome()
        override fun greets() = CarArrival.greets()
        override fun inCar() = CarArrival.connectedFor() > 0L
        override fun special() = Days.drive(app, new = true)
        override fun keepPromise() { if (SmartSettings.of(app).start) Habits.greeting(app)?.let { Look.nowShowing(app, it) } }
        override fun read(key: String): String? = PageStore.of(app).getString(key, null)
        override fun write(key: String, value: String) {
            written[key] = value
            PageStore.of(app).edit().putString(key, value).apply()
        }

        override fun clock() = System.currentTimeMillis()
        override fun later(ms: Long, what: () -> Unit): () -> Unit {
            val r = Runnable { what() }
            main.postDelayed(r, ms)
            return { main.removeCallbacks(r) }
        }

        override fun ceiling(): IntArray = SmartSettings.ceiling(app)
        override fun isDark() = Daylight.isDark()
        override fun dayTheme(): DayTheme {
            val now = System.currentTimeMillis()
            val sun = Sun.day(now)
            return DayTheme.at(Sun.minuteOf(now), sun.dawn, sun.dusk)
        }

        override fun musicIsOn() = MusicSyncBridge.isOn(app)
        override fun music(on: Boolean) {
            if (on) MusicSyncBridge.start(app, MusicSyncBridge.BY_PHONE)
            else {
                music.value = null
                MusicSyncBridge.stop(app, MusicSyncBridge.BY_PHONE)
            }
        }

        override fun effect(family: String, index: Int, speed: Int): List<ByteArray> = CarCatalog.animation(app, family, index, speed)
        override fun speed(speed: Int): List<ByteArray> = CarCatalog.speedFrames(app, speed)
    }
}
