package com.ambiance.hycross.smart

import java.util.concurrent.CopyOnWriteArraySet

/** Whether it is dark outside, as far as the car or the clock can tell ([Sun]). Any thread. */
object Daylight {
    /** The car's day or night screen, while Ambiance is on it; null when it is not. */
    @Volatile private var car: Boolean? = null
    private val listeners = CopyOnWriteArraySet<Runnable>()

    @JvmStatic
    fun carSays(dark: Boolean?) {
        if (car == dark) return
        car = dark
        for (l in listeners) l.run()
    }

    fun onChange(r: Runnable) { listeners += r }

    @JvmStatic
    fun isDark(at: Long = System.currentTimeMillis()): Boolean = Sun.dark(Sun.minuteOf(at), Sun.day(at), car)

    @JvmStatic
    fun part(at: Long = System.currentTimeMillis()): String = Sun.part(Sun.minuteOf(at), Sun.day(at))
}
