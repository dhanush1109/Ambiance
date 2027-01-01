package com.ambiance.hycross.sound

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.ambiance.hycross.sound.brain.Style
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Chain
import com.ambiance.hycross.sound.engine.Curve
import com.ambiance.hycross.sound.engine.SoundDesk
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * The car's sound: one that suits each song, and heavy bass held back so that the doors do not buzz. It works on the
 * music player's own stream, so Maps' voice and calls stay as they are, and only in the car, so earbuds do too.
 *
 * It is off until the owner turns it on. Off, it costs nothing: not even its thread is there before it is first needed.
 * It needs no notice of its own while it works. The notification access that lets it see the song has Android itself hold
 * on to Ambiance (MusicListener), and start it again; the effect then comes back within seconds.
 *
 * A screen shows [state], calls [start] whenever it comes to the front, and the rest as buttons are pressed. All of it
 * from any thread; the work is done on the sound's own.
 */
object CarSound {
    private const val TAG = "AmbianceSound"

    private val shown = MutableStateFlow(SoundState())

    /** All a screen shows. */
    val state: StateFlow<SoundState> = shown.asStateFlow()

    private var app: Context? = null
    private var running: Pair<CoroutineScope, SoundCore>? = null

    /**
     * Reads how it was left, and goes on from there. Called again, it looks whether anything has changed that nobody tells
     * of, such as access just given in Android's settings. Cheap: whatever begins this process may call it.
     */
    @Synchronized
    fun start(ctx: Context) {
        if (app == null) {
            app = ctx.applicationContext
            shown.value = SoundState.resting(SoundSettings.load(ctx))
        }
        if (shown.value.on) ask { look() }
    }

    fun turn(on: Boolean) = ask { turn(on) }

    /** From 1, more bass, to 5, less buzz. */
    fun guard(step: Int) = ask { guard(step) }

    /** The owner's own bars for every song, or a sound for each. */
    fun own(on: Boolean) = ask { own(on) }

    /** A bar is being dragged: `draw(state.bars.with(bar, gain))`. This makes the bars the owner's own ([own]). */
    fun draw(bars: Curve) = ask { draw(bars) }

    /** One of the measured styles whatever the song, while the mood of the whole cabin called [name] lasts; null when it is over. Kept nowhere. */
    fun forNow(style: Style?, name: String = "") {
        if (running == null && (style == null || !shown.value.on)) return // off, it costs nothing
        ask { forNow(style, name) }
    }

    /** Keeps the bars as they are now for the song that plays, and gives every other song its own sound again. */
    fun keep() = ask { keep() }

    /** The song that plays loses the sound the owner made for it, and gets one that suits it. */
    fun forget() = ask { forget() }

    /** True while a finger is held: the song without its sound. The guard against buzzing stays on, for the doors' sake. */
    fun compare(on: Boolean) = ask { compare(on) }

    /** The music gets quieter for a second: whoever hears that knows that it works. */
    fun check() = ask { check() }

    /** Also outside the car, to try it at home. It then changes earbuds and speakers too. */
    fun everywhere(on: Boolean) = ask { everywhere(on) }

    /**
     * The Bluetooth device that is the car, one of [SoundState.bluetooth]; null when none of them is. Until the owner says,
     * Ambiance goes by what a device says of itself.
     */
    fun car(name: String?) = ask { car(name) }

    /** The phone's plain equaliser, should bass sound rough. It cannot hold loud bass back. */
    fun simple(on: Boolean) = ask { simple(on) }

    /** The AutoEQ app is switched off, and Ambiance has the sound. */
    fun takeOver() {
        val a = app ?: return
        AutoEq.turn(a, false, null)
        turn(true)
    }

    /** Forgets which songs were played, all but those the owner made a sound for. */
    fun forgetSongs() = ask { forgetSongs() }

    @Synchronized
    private fun ask(what: SoundCore.() -> Unit) {
        val a = app
        if (a == null) {
            Log.w(TAG, "asked before it was started")
            return
        }
        val (scope, core) = running ?: make(a).also { running = it }
        scope.launch { core.what() }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun make(app: Context): Pair<CoroutineScope, SoundCore> {
        val handler = Handler(HandlerThread("ambiance-sound").apply { start() }.looper)
        // Should it ever stumble, the lights and the car's screen go on
        val trouble = CoroutineExceptionHandler { _, e -> Log.e(TAG, "the sound stumbled", e) }
        val scope = CoroutineScope(SupervisorJob() + handler.asCoroutineDispatcher("sound") + trouble)
        val settings = SoundSettings.load(app)
        lateinit var core: SoundCore
        val desk = SoundDesk(handler, Chain.of(Curve.FLAT, BuzzGuard.step(settings.guard))) { core.soon() }
        core = SoundCore(
            scope, Phone(app, handler), desk, SongStore(File(app.filesDir, "song_sounds.json")), Dispatchers.IO.limitedParallelism(1),
            settings, { it.save(app) }, shown,
        )
        return scope to core
    }
}
