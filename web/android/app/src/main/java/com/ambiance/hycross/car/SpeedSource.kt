package com.ambiance.hycross.car

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Whose speed to believe, the car's or the phone's. The car's own is what its speedometer shows, so it wins, once it has
 * shown that it is one: many added car screens give none, and some give a zero that never moves. Until the car has moved
 * by its own account the phone's GPS is listened to as well, and a car that stands still while the phone travels is not
 * believed again. Speeds in m/s, times in ms on any one clock. Pure.
 */
class SpeedSource {
    private var car = Float.NaN
    private var carMoved = false
    private var carLies = false
    private var phone = Float.NaN
    private var phoneAt = 0L
    private var fast = 0 // the phone's readings in a row at a speed no parked car has

    /** The phone's GPS is still needed. */
    val needsPhone: Boolean get() = !carMoved

    /** The car says it goes at [ms]. */
    fun car(ms: Float) {
        car = ms.coerceAtLeast(0f)
        if (car >= SURE_MS) {
            carMoved = true
            carLies = false
        }
    }

    /** The phone's GPS says so, at [now]. */
    fun phone(ms: Float, now: Long) {
        phone = if (ms < STILL_MS) 0f else ms // a parked phone's GPS wanders a little
        phoneAt = now
        fast = if (phone >= SURE_MS * 2) fast + 1 else 0
        if (fast >= 3 && !carMoved && !car.isNaN()) carLies = true
    }

    /** The speed at [now], or NaN while nobody knows it. */
    fun at(now: Long): Float {
        if (carMoved) return car
        if (!phone.isNaN() && now - phoneAt <= FRESH_MS) return phone
        return if (carLies) Float.NaN else car
    }

    companion object {
        /** Faster than this is a real drive, some 5 km/h. */
        const val SURE_MS = 1.5f
        const val STILL_MS = 0.8f
        /** The phone reads once a second; without a reading for this long (a tunnel) its last one is no speed. */
        const val FRESH_MS = 5_000L

        /** Metres between two places, for a GPS that gives places without a speed. */
        fun metres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = Math.toRadians(1.0)
            val a = sin((lat2 - lat1) * r / 2).let { it * it } + cos(lat1 * r) * cos(lat2 * r) * sin((lon2 - lon1) * r / 2).let { it * it }
            return 2 * 6_371_000.0 * asin(sqrt(a))
        }
    }
}
