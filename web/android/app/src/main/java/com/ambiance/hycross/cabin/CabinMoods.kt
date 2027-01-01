package com.ambiance.hycross.cabin

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.afterglow.AfterglowDesigns
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.CarArrival
import com.ambiance.hycross.smart.SmartSettings
import com.ambiance.hycross.sound.CarSound
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet

/** [MoodCore] on this phone: one tap for the light, Afterglow and the sound together. */
object CabinMoods {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private val shown = MutableStateFlow<CabinMood?>(null)
    private val core by lazy { MoodCore(Here) }
    private val lookRun = Runnable { core.look() }

    /** The mood that is on, or null. */
    val now: StateFlow<CabinMood?> = shown.asStateFlow()

    /** Once, as the process begins, after the lights and the sound (smart/CarArrival.watch). Main thread. */
    fun begin(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx
        core.begin()
        val scope = MainScope()
        scope.launch { Cabin.state.collect { if (it.ready) core.cabinIs(it) } }
        scope.launch {
            var was = false
            CarArrival.androidAuto.collect { on ->
                if (on == was) return@collect
                was = on
                core.riding(on)
                main.removeCallbacks(lookRun)
                if (!on) main.postDelayed(lookRun, MoodCore.SAME_MS + 1_000)
            }
        }
    }

    /** From any screen, and by voice. Any thread. */
    @JvmStatic
    fun choose(id: String) {
        val mood = CabinMood.of(id) ?: return
        if (Looper.myLooper() == main.looper) core.choose(mood) else main.post { core.choose(mood) }
    }

    /** Away with it, and the light from before it is back. Any thread. */
    @JvmStatic
    fun undo() {
        if (Looper.myLooper() == main.looper) core.undo() else main.post { core.undo() }
    }

    private val listeners = CopyOnWriteArraySet<Runnable>()

    /** Told on the main thread when [now] has changed: for the car's page. */
    @JvmStatic
    fun addListener(r: Runnable) { listeners += r }

    @JvmStatic
    fun removeListener(r: Runnable) { listeners -= r }

    /** The id of the mood that is on, or null. Any thread. */
    @JvmStatic
    fun id(): String? = shown.value?.id

    private object Here : MoodCore.Parts {
        private val prefs by lazy { app.getSharedPreferences("ambiance_cabin_mood", Context.MODE_PRIVATE) }
        override val cabin get() = Cabin.state.value
        override val chosen get() = SceneJson.read(PageStore.of(app).getString(CabinCore.CHOSEN, null))?.scene
        override val lastThere get() = LightsLink.lastReached(app)
        override val inCar get() = CarArrival.connectedFor() > 0L
        override fun light(scene: Scene) = Cabin.core.take(scene, scene.levels.atMost(SmartSettings.ceiling(app)))
        override fun goBack() { Cabin.core.goBack() }
        override val seesMusic get() = MusicSyncBridge.hasAccess(app)
        override fun music(on: Boolean) = Cabin.core.music(on)
        override var design: String
            get() = AfterglowDesigns.chosen(app)
            set(v) = AfterglowDesigns.choose(app, v)
        override fun sound(mood: CabinMood?) = CarSound.forNow(mood?.style, mood?.title.orEmpty())
        override var saved: String?
            get() = prefs.getString("mood", null)
            set(v) = prefs.edit().putString("mood", v).apply()
        override fun clock() = System.currentTimeMillis()
        override fun changed() {
            if (shown.value == core.now) return
            shown.value = core.now
            listeners.forEach(Runnable::run)
        }
    }
}
