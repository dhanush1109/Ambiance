package com.ambiance.hycross.sound

import android.content.Context
import com.ambiance.hycross.sound.engine.Bars
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Curve

/** What the owner has chosen for the car's sound. */
internal data class SoundSettings(
    val on: Boolean = false,
    /** Also outside the car, to try it at home. */
    val everywhere: Boolean = false,
    /** The Bluetooth device that is the car, or "" for none, as the owner said. Null: the owner never said ([carOf]). */
    val car: String? = null,
    /** 1 more bass … 5 less buzz. */
    val guard: Int = BuzzGuard.START,
    /** The phone's plain equaliser, should the precise effect sound rough on it. */
    val simple: Boolean = false,
    /** The owner's bars for every song, instead of a sound for each. */
    val own: Boolean = false,
    /** Null until there are any. */
    val ownBars: Curve? = null,
) {
    /** As it is written down; null is taken out. */
    fun write(): Map<String, Any?> = mapOf(
        ON to on, EVERYWHERE to everywhere, CAR to car, GUARD to guard, SIMPLE to simple, OWN to own, OWN_BARS to ownBars?.written(),
    )

    fun save(ctx: Context) {
        val e = prefs(ctx).edit()
        for ((key, value) in write()) when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Int -> e.putInt(key, value)
            is String -> e.putString(key, value)
            else -> e.remove(key)
        }
        e.apply()
    }

    companion object {
        private const val ON = "on"
        private const val EVERYWHERE = "everywhere"
        private const val CAR = "car"
        private const val GUARD = "guard"
        private const val SIMPLE = "simple"
        private const val OWN = "own"
        private const val OWN_BARS = "own_bars"

        private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ambiance_sound", Context.MODE_PRIVATE)

        fun load(ctx: Context): SoundSettings = read(prefs(ctx).all)

        /** What is missing, or cannot be understood, is as it was at the beginning. */
        fun read(saved: Map<String, *>): SoundSettings {
            val d = SoundSettings()
            return SoundSettings(
                on = saved[ON] as? Boolean ?: d.on,
                everywhere = saved[EVERYWHERE] as? Boolean ?: d.everywhere,
                car = saved[CAR] as? String,
                guard = (saved[GUARD] as? Int ?: d.guard).coerceIn(BuzzGuard.FIRST, BuzzGuard.LAST),
                simple = saved[SIMPLE] as? Boolean ?: d.simple,
                own = saved[OWN] as? Boolean ?: d.own,
                ownBars = curveFrom(saved[OWN_BARS] as? String),
            )
        }
    }
}

/** Ten numbers with commas between. */
internal fun Curve.written(): String = toList().joinToString(",")

internal fun curveFrom(text: String?): Curve? =
    text?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == Bars.HZ.size }?.let { Curve.of(it) }
