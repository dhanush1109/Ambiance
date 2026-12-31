package com.ambiance.hycross.sound

import android.content.Context
import com.ambiance.hycross.sound.AutoEq.Now
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArraySet

/**
 * The car's sound as one switch and one line, for the page on the phone and on the car's screen (AutoEqPlugin,
 * car/CarWebHost; web/src/services/autoEq.js). It speaks as [AutoEq] did when that app had the sound alone, so the page
 * need not know which of the two has it: the AutoEQ app while that is switched on, else Ambiance itself. Listeners and
 * answers are called on the main thread.
 */
object SoundCard {
    private val scope = MainScope()
    private val listeners = CopyOnWriteArraySet<AutoEq.Listener>()
    private val otherApp = AutoEq.Listener { tell() }
    private var watching: Job? = null
    private var told = Now()

    @JvmStatic
    val now: Now get() = of(CarSound.state.value, AutoEq.now)

    internal fun of(own: SoundState, other: Now): Now =
        if (other.inCharge) other.copy(status = if (other.status.startsWith("AutoEQ")) other.status else "AutoEQ app: ${other.status}")
        else Now(here = own.ready, on = own.on, works = own.works, status = own.status, sound = if (own.works) own.sound else "")

    /** Hear of changes until [removeListener]. Both on the main thread; the rest on any. */
    @JvmStatic
    fun addListener(ctx: Context, l: AutoEq.Listener) {
        listeners += l
        CarSound.start(ctx)
        if (watching != null) return
        watching = scope.launch { CarSound.state.collect { tell() } }
        AutoEq.addListener(ctx, otherApp)
    }

    @JvmStatic
    fun removeListener(ctx: Context, l: AutoEq.Listener) {
        listeners -= l
        if (listeners.isNotEmpty()) return
        watching?.cancel()
        watching = null
        AutoEq.removeListener(ctx, otherApp)
    }

    private fun tell() {
        val next = now
        if (next == told) return
        told = next
        for (l in listeners) l.onAutoEq(next)
    }

    /** See again how things stand: the other app may have been installed, opened or removed. */
    @JvmStatic
    fun look(ctx: Context, answer: AutoEq.Answer?) {
        CarSound.start(ctx)
        AutoEq.look(ctx) { answer?.onAnswer(now) }
    }

    /** Off is off, whoever has the sound. The answer is null when the AutoEQ app was to switch off, and gave none. */
    @JvmStatic
    fun turn(ctx: Context, on: Boolean, answer: AutoEq.Answer?) {
        CarSound.start(ctx)
        CarSound.turn(on)
        scope.launch {
            CarSound.state.first { it.on == on }
            if (!on && AutoEq.now.inCharge) AutoEq.turn(ctx, false) { said -> answer?.onAnswer(said?.let { now }) }
            else answer?.onAnswer(now)
        }
    }
}
