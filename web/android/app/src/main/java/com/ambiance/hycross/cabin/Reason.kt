package com.ambiance.hycross.cabin

/**
 * Why the cabin is not lit just as it was chosen, when Ambiance did that by itself. Home says it under the light's name, with
 * the way back beside it (ui/home/Why.kt). The music and an effect need no explaining: the name says it.
 */
enum class Reason {
    /** A special day's light (smart/Days). */
    DAY,
    /** "Follow the time of day". */
    HOUR,
    /** What the owner once said yes to for this time of the day (smart/Habits). */
    USUAL,
    /** Nobody has just asked for it bright. */
    DARK,
    ;

    companion object {
        /**
         * @param hour the cabin has the light of the hour ([CabinCore.hour])
         * @param usual it was greeted with the look that was promised for now
         * @param day it has the light of a special day
         */
        fun of(s: CabinState, hour: Boolean, usual: Boolean, dark: Boolean, day: Boolean = false): Reason? = when {
            // out of reach there is something more important to say, and what fades or wanders is not there yet
            s.link != Link.ON || s.music || !s.scene.power || s.auto != Auto.NONE -> null
            day -> DAY
            hour -> HOUR
            usual -> USUAL
            dark && s.settings.nightDim && (s.lit.front < s.scene.front.level || s.lit.feet < s.scene.feet.level) -> DARK
            else -> null
        }
    }
}
