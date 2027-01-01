package com.ambiance.hycross.car

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.util.Log
import com.ambiance.hycross.drive.DriveLog

/**
 * The speed by the phone's own GPS, once a second while someone wants it. Only the speed is kept: where the phone is goes
 * nowhere and is not written down. Android lets an app on the car screen use it as if it were in front on the phone.
 * Main thread.
 */
class PhoneSpeed(private val ctx: Context, private val told: Told) {
    fun interface Told {
        fun onSpeed(metresPerSecond: Float)
    }

    private val manager = ctx.getSystemService(LocationManager::class.java)
    private var last: Location? = null
    private var running = false

    private val onPlace = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            DriveLog.speed()
            val was = last
            last = l
            val v = when {
                l.hasSpeed() -> l.speed
                was == null || (l.hasAccuracy() && l.accuracy > ROUGH_M) -> return
                else -> {
                    val s = (l.elapsedRealtimeNanos - was.elapsedRealtimeNanos) / 1e9
                    if (s < 0.5 || s > 10) return
                    (SpeedSource.metres(was.latitude, was.longitude, l.latitude, l.longitude) / s).toFloat()
                }
            }
            if (v.isFinite() && v < FASTEST_MS) told.onSpeed(v)
        }

        override fun onProviderDisabled(p: String) = Unit
        override fun onProviderEnabled(p: String) = Unit
        @Deprecated("Android 9 and older call it")
        override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) = Unit
    }

    /** Location is switched on in the phone. */
    val on: Boolean get() = try { manager?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true } catch (_: RuntimeException) { false }

    /** True when it listens. */
    @SuppressLint("MissingPermission") // allowed()
    fun start(): Boolean {
        if (running) return true
        val m = manager ?: return false
        if (!allowed(ctx)) return false
        return try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, EVERY_MS, 0f, onPlace, Looper.getMainLooper())
            running = true
            Log.i(TAG, "speed by the phone's GPS")
            true
        } catch (e: RuntimeException) {
            Log.w(TAG, "no GPS: ${e.javaClass.simpleName}")
            false
        }
    }

    fun stop() {
        if (!running) return
        running = false
        last = null
        try { manager?.removeUpdates(onPlace) } catch (_: RuntimeException) {}
    }

    companion object {
        private const val TAG = "AmbianceTrip"
        private const val EVERY_MS = 1_000L
        private const val ROUGH_M = 25f
        /** Some 290 km/h: a jump of the GPS, not a car. */
        private const val FASTEST_MS = 80f

        @JvmStatic
        fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }
}
