package com.ambiance.hycross.sound.engine

import android.os.Handler
import android.os.SystemClock
import android.util.Log

/** The effects, as far as whoever decides on the sound has to do with them. A test has a desk that makes no sound. */
interface Desk {
    val holds: Boolean
    fun seat(sessions: Set<Int>, simple: Boolean)
    fun aim(chain: Chain, quick: Boolean = false)
    fun works(session: Int): Boolean?
    fun check()
    fun mend()
}

/**
 * The effects on all players' streams, moved together. One effect waits on every stream a player has
 * announced, so a song is right from its first note, whichever player it comes from.
 *
 * Everything runs on [handler]'s thread. [changed] is called when an effect was started, or could not be.
 */
class SoundDesk(private val handler: Handler, start: Chain, private val changed: () -> Unit) : Desk {
    private class Seat(
        val engine: SoundEngine?,
        val failures: Int,
        /** When to try once more, if there is no engine. */
        val again: Long,
        /** How often it was taken away lately. */
        val lost: Int,
        val since: Long,
        /** Another equaliser insists: it keeps the stream. */
        val gaveUp: Boolean = false,
    )

    private val seats = HashMap<Int, Seat>()
    private val glide = Glide(start)
    private var simple = false
    private var moving = false
    private var dipping = false

    private val move = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            val chain = glide.at(now)
            val last = glide.done(now)
            each { if (it.glides || last) it.send(chain) }
            if (last) moving = false else handler.postDelayed(this, Glide.STEP_MS)
        }
    }
    private val undip = Runnable {
        dipping = false
        each { it.dip(false) }
    }

    /** Puts an effect on each of [sessions], and takes it off all others. An empty set leaves every sound alone. */
    override fun seat(sessions: Set<Int>, simple: Boolean) {
        if (simple != this.simple) {
            this.simple = simple
            seats.keys.toList().forEach { leave(it) }
        }
        (seats.keys - sessions).toList().forEach { leave(it) }
        val now = SystemClock.elapsedRealtime()
        for (s in sessions) {
            val seat = seats[s]
            if (seat == null || (seat.engine == null && now >= seat.again)) open(s, seat?.failures ?: 0, seat?.lost ?: 0)
        }
    }

    /** The sound to have, from now over a second. [quick]: a finger is on it, and wants to hear what it does. */
    override fun aim(chain: Chain, quick: Boolean) {
        val now = SystemClock.elapsedRealtime()
        // with nothing to hear, there is no need to go slowly
        glide.aim(chain, now, if (seats.values.none { it.engine != null }) 0L else if (quick) Glide.QUICK_MS else Glide.MS)
        if (!moving) {
            moving = true
            handler.post(move)
        }
    }

    /** Whether the effect on [session] works: false when another equaliser has it, null when it takes none. */
    override fun works(session: Int): Boolean? {
        val seat = seats[session] ?: return null
        val engine = seat.engine ?: return if (seat.lost > 0) false else null
        return try {
            engine.works()
        } catch (_: RuntimeException) {
            false
        }
    }

    /** Whether what is used now can hold loud bass back. */
    override val holds: Boolean get() = seats.values.firstNotNullOfOrNull { it.engine?.holds } ?: (!simple && SoundEngine.hasPrecise)

    /** Quieter for a moment: the proof that it works. */
    override fun check() {
        handler.removeCallbacks(undip)
        dipping = true
        each { it.dip(true) }
        handler.postDelayed(undip, DIP_MS)
    }

    /**
     * Starts again what has stopped: the sound service may have restarted, or another equaliser may have come.
     * With one that insists there is no fight: after a few times it keeps the stream, and the screen says so.
     */
    override fun mend() {
        val now = SystemClock.elapsedRealtime()
        for ((s, seat) in seats.toMap()) {
            val fine = works(s) == true
            when {
                // The other one has let go. What is left has its sound, not ours: begin anew
                fine && seat.gaveUp -> renew(s, 0)
                fine || seat.gaveUp -> {}
                seat.engine == null -> if (now >= seat.again) open(s, seat.failures, seat.lost)
                else -> {
                    val lost = if (now - seat.since > STEADY_MS) 1 else seat.lost + 1
                    Log.i(TAG, "the effect on $s was taken away, $lost")
                    if (lost <= GIVE_UP) renew(s, lost)
                    else seats[s] = Seat(seat.engine, 0, 0, lost, seat.since, gaveUp = true)
                }
            }
        }
    }

    private fun renew(session: Int, lost: Int) {
        leave(session)
        open(session, 0, lost)
    }

    private fun open(session: Int, failures: Int, before: Int = 0) {
        var lost = before
        val engine = try {
            SoundEngine.open(session, glide.at(SystemClock.elapsedRealtime()), simple)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "another equaliser has $session")
            lost = maxOf(1, lost)
            null
        } catch (e: RuntimeException) {
            Log.w(TAG, "no effect on $session: ${e.message ?: e.javaClass.simpleName}")
            null
        }
        val now = SystemClock.elapsedRealtime()
        seats[session] = Seat(engine, if (engine == null) failures + 1 else 0, now + WAITS[failures.coerceAtMost(WAITS.lastIndex)], lost, now)
        if (engine != null) {
            Log.i(TAG, "on $session: ${if (engine.holds) "precise" else "simple"}")
            if (dipping) try { engine.dip(true) } catch (_: RuntimeException) {}
        }
        changed()
    }

    private fun leave(session: Int) {
        val seat = seats.remove(session) ?: return
        try {
            seat.engine?.close()
        } catch (_: RuntimeException) {
            // the sound service has already let it go
        }
    }

    private fun each(act: (SoundEngine) -> Unit) {
        for ((s, seat) in seats) {
            try {
                seat.engine?.let(act)
            } catch (e: RuntimeException) {
                Log.w(TAG, "the effect on $s would not listen: ${e.message ?: e.javaClass.simpleName}")
                handler.post(::mend)
            }
        }
    }

    private companion object {
        const val TAG = "AmbianceSound"
        const val DIP_MS = 1_200L

        /** An effect that has worked this long is a new start; one lost more often than this in between is left. */
        const val STEADY_MS = 60_000L
        const val GIVE_UP = 3

        /** How long to leave a stream that refuses, ms, after each failure. */
        val WAITS = longArrayOf(1_000, 5_000, 30_000, 120_000)
    }
}
