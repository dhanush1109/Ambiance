package com.ambiance.hycross.sound.bench

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import com.ambiance.hycross.sound.CarSound
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Chain
import com.ambiance.hycross.sound.engine.Curve
import com.ambiance.hycross.sound.engine.Glide
import com.ambiance.hycross.sound.engine.Grid
import com.ambiance.hycross.sound.engine.PreciseEngine
import com.ambiance.hycross.sound.engine.SimpleEngine
import com.ambiance.hycross.sound.engine.SoundEngine

/**
 * Puts one engine on one stream, for tools/sound/measure.py. For example:
 *
 *     adb shell am broadcast -n com.ambiance.hycross.desk/com.ambiance.hycross.sound.bench.Bench --es do open --ei session 1234 --es engine precise --ei guard 2 --es curve 0,0,0,0,0,0,0,0,0,0
 *
 * do: open, glide (to another guard and curve), dip, undip, close, settings (of the whole app).
 * engine: precise, short (the same with Android's own 10 ms), simple. guard 0 is no guard at all.
 */
@RequiresApi(Build.VERSION_CODES.P)
class Bench : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val chain = chain(i)
        when (val what = i.getStringExtra("do")) {
            "open" -> on {
                engine?.close()
                val session = i.getIntExtra("session", 0)
                engine = when (i.getStringExtra("engine")) {
                    "simple" -> SimpleEngine(session, chain)
                    "short" -> PreciseEngine(session, chain, 10f)
                    else -> PreciseEngine(session, chain)
                }
                glide = Glide(chain)
            }
            "glide" -> on {
                glide?.aim(chain, SystemClock.elapsedRealtime())
                step()
            }
            "dip" -> on { engine?.dip(true) }
            "undip" -> on { engine?.dip(false) }
            "close" -> on {
                engine?.close()
                engine = null
            }
            "settings" -> settings(ctx, i)
            else -> Log.w(TAG, "what is $what?")
        }
    }

    /** What is not named stays as it is. The answer says how it stands two seconds later. */
    private fun settings(ctx: Context, i: Intent) {
        fun flag(name: String, set: (Boolean) -> Unit) = if (i.hasExtra(name)) set(i.getBooleanExtra(name, false)) else Unit
        CarSound.start(ctx)
        flag("everywhere", CarSound::everywhere)
        flag("simple", CarSound::simple)
        if (i.hasExtra("guard")) CarSound.guard(i.getIntExtra("guard", BuzzGuard.START))
        curve(i)?.let { CarSound.draw(it) }
        flag("own", CarSound::own)
        flag("on", CarSound::turn)
        hands.postDelayed({ Log.i(TAG, "settings: ${CarSound.state.value.run { "$reach; $status; $sound; guard $guard" }}") }, 2_000)
    }

    private fun curve(i: Intent): Curve? = i.getStringExtra("curve")?.split(',')?.map { it.toFloat() }?.let { Curve.of(it) }

    private fun chain(i: Intent): Chain {
        val guard = i.getIntExtra("guard", 0)
        val curve = curve(i) ?: Curve.FLAT
        if (guard > 0) return Chain.of(curve, BuzzGuard.step(guard), i.getBooleanExtra("own", false))
        val c = Chain.of(curve, BuzzGuard.step(1), own = true)
        return Chain(i.getFloatExtra("headroom", c.headroom), c.pre, 40f, FloatArray(Grid.POST.size), 0f)
    }

    companion object {
        private const val TAG = "AmbianceBench"
        private val hands by lazy { Handler(HandlerThread("bench").apply { start() }.looper) }
        private var engine: SoundEngine? = null
        private var glide: Glide? = null

        private fun on(act: () -> Unit) = hands.post {
            try {
                act()
                Log.i(TAG, "done; works=${engine?.works()}")
            } catch (e: RuntimeException) {
                Log.e(TAG, "failed: $e")
            }
        }

        private fun step() {
            val g = glide ?: return
            val now = SystemClock.elapsedRealtime()
            engine?.let { if (it.glides || g.done(now)) it.send(g.at(now)) } // as SoundDesk does
            if (!g.done(now)) hands.postDelayed(::step, Glide.STEP_MS)
        }
    }
}
