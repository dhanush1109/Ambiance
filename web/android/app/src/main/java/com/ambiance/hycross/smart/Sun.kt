package com.ambiance.hycross.smart

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * When it gets light and dark, worked out from the date: no location is asked for. The place is the
 * middle of the time zone's country (India), which is within some 40 minutes of anywhere in it; the
 * car's own day and night signal settles the rest ([Daylight]). Pure.
 */
object Sun {
    /** Minutes after midnight, local time: first light and last light (the sun 6° under the horizon). */
    class Day(@JvmField val dawn: Int, @JvmField val dusk: Int)

    private val PLACES = mapOf(
        "Asia/Kolkata" to (22.0 to 79.0), "Asia/Calcutta" to (22.0 to 79.0),
        "Asia/Kathmandu" to (28.0 to 84.0), "Asia/Dhaka" to (23.8 to 90.4), "Asia/Colombo" to (7.5 to 80.6),
        "Asia/Dubai" to (24.5 to 54.7),
    )

    /** Where [zone] is, near enough: known, or by its clock and a middling latitude. */
    fun placeOf(zone: TimeZone, at: Long): Pair<Double, Double> =
        PLACES[zone.id] ?: ((if (zone.id.startsWith("Australia") || zone.id.startsWith("Africa/Johannesburg")) -30.0 else 35.0) to
            (zone.getOffset(at) - (if (zone.inDaylightTime(java.util.Date(at))) zone.dstSavings else 0)) / 3_600_000.0 * 15.0)

    fun day(at: Long, zone: TimeZone = TimeZone.getDefault()): Day {
        val (lat, lon) = placeOf(zone, at)
        val c = Calendar.getInstance(zone).apply { timeInMillis = at }
        val n = c.get(Calendar.DAY_OF_YEAR)
        val offset = zone.getOffset(at) / 60_000.0
        return Day(event(n, lat, lon, offset, true), event(n, lat, lon, offset, false))
    }

    /** The Nautical Almanac's short method, good to a minute or two. */
    private fun event(n: Int, lat: Double, lon: Double, offsetMin: Double, morning: Boolean): Int {
        val rad = PI / 180
        val lngHour = lon / 15
        val t = n + ((if (morning) 6 else 18) - lngHour) / 24
        val m = 0.9856 * t - 3.289
        val l = norm(m + 1.916 * sin(m * rad) + 0.020 * sin(2 * m * rad) + 282.634, 360.0)
        var ra = norm(kotlin.math.atan(0.91764 * tan(l * rad)) / rad, 360.0)
        ra += floor(l / 90) * 90 - floor(ra / 90) * 90
        val sinDec = 0.39782 * sin(l * rad)
        val cosDec = cos(asin(sinDec))
        val cosH = (cos(96 * rad) - sinDec * sin(lat * rad)) / (cosDec * cos(lat * rad))
        if (abs(cosH) > 1) return if (morning) 6 * 60 else 18 * 60 // far north or south: no such moment today
        val h = (if (morning) 360 - acos(cosH) / rad else acos(cosH) / rad) / 15
        val local = h + ra / 15 - 0.06571 * t - 6.622
        val minutes = norm(local - lngHour, 24.0) * 60 + offsetMin
        return norm(minutes, 1440.0).toInt()
    }

    private fun norm(v: Double, by: Double) = ((v % by) + by) % by

    fun minuteOf(at: Long, zone: TimeZone = TimeZone.getDefault()): Int =
        Calendar.getInstance(zone).run { timeInMillis = at; get(Calendar.HOUR_OF_DAY) * 60 + get(Calendar.MINUTE) }

    /**
     * Whether it is dark at [minute]. [car] is what the car says (null: nothing). It is believed around
     * dusk and dawn, where it knows better than a sum; at noon or midnight it is only somebody's setting
     * ("always dark"), or a tunnel.
     */
    fun dark(minute: Int, day: Day, car: Boolean?): Boolean {
        val byClock = minute < day.dawn || minute >= day.dusk
        if (car == null) return byClock
        val near = minOf(abs(minute - day.dawn), abs(minute - day.dusk)) <= NEAR_MIN
        return if (near) car else byClock
    }

    private const val NEAR_MIN = 60

    /** The part of the day, for habits: what people do in the morning they may not at night. */
    fun part(minute: Int, day: Day): String = when {
        minute < day.dawn || minute >= 22 * 60 -> "night"
        minute < 11 * 60 -> "morning"
        minute < day.dusk - 60 -> "day"
        else -> "evening"
    }
}
