package com.ambiance.hycross.car;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.hardware.CarHardwareManager;
import androidx.car.app.hardware.common.CarUnit;
import androidx.car.app.hardware.common.CarValue;
import androidx.car.app.hardware.common.OnCarDataAvailableListener;
import androidx.car.app.hardware.info.Speed;
import androidx.core.content.ContextCompat;

/**
 * The drive so far, from the car itself: the speed its speedometer shows, and from it the
 * distance, the time on the move, the average and the top speed (Afterglow's Speed, Trip and
 * Lyrics and speed themes show them).
 *
 * The trip begins when Ambiance first opens on the car screen and carries on across a short
 * stop: back within {@link #SAME_TRIP_MS} it is the same trip (fuel, a dropped cable), later it
 * is a new one. Android Auto gives the speed only to an app the phone has let read it (the car
 * speed permission); without it, or from a car that keeps its speed to itself, the trip waits
 * and says why.
 *
 * Distance is the car's raw speed over time (the speedometer reads a little high, as they do);
 * the average is that distance over the time on the move.
 */
final class TripMeter {

    interface Listener {
        void onTrip(@NonNull TripMeter trip);
    }

    private static final String TAG = "AmbianceTrip";
    static final String CAR_SPEED = "com.google.android.gms.permission.CAR_SPEED";

    private static final String PREFS = "ambiance_trip";
    /** Back on the road within this, it is the same trip. */
    private static final long SAME_TRIP_MS = 20 * 60_000L;
    private static final long SAVE_EVERY_MS = 15_000L;
    /** Longer than this between ticks, the phone was asleep or Ambiance stopped: not a drive. */
    private static final long MAX_GAP_MS = 30_000L;
    /**
     * Android Auto reports the speed when it changes, so a steady 60 holds no readings at all (the
     * DHU's 60 km/h counted 0.0 km for a minute, 2026-12-26): between readings the car is still at
     * the last one, and this often the trip counts it.
     */
    private static final long TICK_MS = 1_000L;
    /** Faster than this is on the move (m/s): a crawl in traffic counts, standing still does not. */
    private static final float MOVING_MS = 0.6f;
    /** At most this often to whoever shows it. */
    private static final long TELL_EVERY_MS = 500L;

    private final CarContext car;
    private final SharedPreferences prefs;
    @Nullable private Listener listener;

    // the trip
    private long startedAt;
    private float distM;
    private long driveMs;
    private float topMs;
    // now
    private float speedMs = Float.NaN;
    private boolean imperial;
    private String note = "";

    private long lastAt;
    private float lastRaw = Float.NaN;
    private long savedAt;
    private long toldAt;
    private boolean listening;

    private final OnCarDataAvailableListener<Speed> onSpeed = this::onSpeed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            boolean moving = !Float.isNaN(lastRaw) && lastRaw >= MOVING_MS;
            advance(now);
            if (now - savedAt >= SAVE_EVERY_MS) save();
            if (moving) tell(false);
            main.postDelayed(this, TICK_MS);
        }
    };

    TripMeter(@NonNull CarContext car) {
        this.car = car;
        this.prefs = car.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    void setListener(@Nullable Listener l) {
        listener = l;
    }

    /**
     * May Ambiance read the car's speed? Google Play services defines the permission ("Car
     * information", a runtime one: the Galaxy A73 has it), so the phone must have given it. A phone
     * without it has nothing to give: Android Auto checks that the app declares it.
     */
    boolean allowed() {
        if (ContextCompat.checkSelfPermission(car, CAR_SPEED) == PackageManager.PERMISSION_GRANTED) return true;
        try {
            car.getPackageManager().getPermissionInfo(CAR_SPEED, 0);
            return false;
        } catch (PackageManager.NameNotFoundException e) {
            return true;
        }
    }

    /** Pick the trip up (or begin one) and listen to the car's speed, if Ambiance may. */
    void start() {
        load();
        listen();
    }

    /** Listen to the car, now that it may (the permission was just given). Safe to call again. */
    void listen() {
        if (listening) return;
        if (!allowed()) {
            note = "Allow Ambiance to read the car’s speed";
            tell(true);
            return;
        }
        try {
            CarHardwareManager hw = car.getCarService(CarHardwareManager.class);
            hw.getCarInfo().addSpeedListener(ContextCompat.getMainExecutor(car), onSpeed);
            listening = true;
            main.removeCallbacks(tick);
            main.postDelayed(tick, TICK_MS);
            note = "Waiting for the car’s speed";
        } catch (RuntimeException e) {
            Log.w(TAG, "no speed from this car", e);
            note = "This car does not share its speed";
        }
        tell(true);
    }

    void stop() {
        main.removeCallbacks(tick);
        if (listening) {
            try {
                car.getCarService(CarHardwareManager.class).getCarInfo().removeSpeedListener(onSpeed);
            } catch (RuntimeException ignored) {
                // the car has gone
            }
            listening = false;
        }
        save();
        listener = null;
    }

    private static boolean ok(@Nullable CarValue<?> v) {
        return v != null && v.getStatus() == CarValue.STATUS_SUCCESS && v.getValue() != null;
    }

    private void onSpeed(@NonNull Speed s) {
        CarValue<Float> shownV = s.getDisplaySpeedMetersPerSecond();
        CarValue<Float> rawV = s.getRawSpeedMetersPerSecond();
        Float shown = ok(shownV) ? shownV.getValue() : ok(rawV) ? rawV.getValue() : null;
        if (shown == null) {
            if (Float.isNaN(speedMs)) {
                note = "This car does not share its speed";
                tell(true);
            }
            return;
        }
        float raw = Math.max(0f, ok(rawV) ? rawV.getValue() : shown);
        CarValue<Integer> unit = s.getSpeedDisplayUnit();
        if (ok(unit)) imperial = unit.getValue() == CarUnit.MILES_PER_HOUR;

        long now = SystemClock.elapsedRealtime();
        advance(now); // at the speed held until now
        lastRaw = raw;
        boolean first = Float.isNaN(speedMs);
        speedMs = Math.max(0f, shown);
        topMs = Math.max(topMs, speedMs);
        note = "";
        if (now - savedAt >= SAVE_EVERY_MS) save();
        tell(first);
    }

    /** The road since the last count, at the speed the car last gave. */
    private void advance(long now) {
        if (lastAt > 0L && !Float.isNaN(lastRaw)) {
            long dt = now - lastAt;
            if (dt > 0L && dt <= MAX_GAP_MS) {
                distM += lastRaw * dt / 1000f;
                if (lastRaw >= MOVING_MS) driveMs += dt;
            }
        }
        lastAt = now;
    }

    private void tell(boolean now) {
        Listener l = listener;
        if (l == null) return;
        long t = SystemClock.elapsedRealtime();
        if (!now && t - toldAt < TELL_EVERY_MS) return;
        toldAt = t;
        l.onTrip(this);
    }

    /** The trip so far, for Afterglow (AfterglowEmbedService reads these keys). */
    @NonNull
    Bundle toBundle() {
        Bundle b = new Bundle();
        b.putFloat("trip.speed", speedMs);
        b.putFloat("trip.avg", driveMs > 0L ? distM / (driveMs / 1000f) : Float.NaN);
        b.putFloat("trip.top", topMs > 0f ? topMs : Float.NaN);
        b.putFloat("trip.dist", distM);
        b.putLong("trip.drive", driveMs);
        b.putLong("trip.start", startedAt);
        b.putBoolean("trip.imperial", imperial);
        b.putString("trip.note", note);
        return b;
    }

    // ---- kept across a short stop -------------------------------------------------------

    private void load() {
        long now = System.currentTimeMillis();
        long last = prefs.getLong("at", 0L);
        if (last > 0L && now - last < SAME_TRIP_MS && now >= last) {
            startedAt = prefs.getLong("started", now);
            distM = prefs.getFloat("dist", 0f);
            driveMs = prefs.getLong("drive", 0L);
            topMs = prefs.getFloat("top", 0f);
            imperial = prefs.getBoolean("imperial", false);
            Log.i(TAG, "the same trip: " + Math.round(distM) + " m so far");
        } else {
            startedAt = now;
            distM = 0f;
            driveMs = 0L;
            topMs = 0f;
            Log.i(TAG, "a new trip");
        }
        save();
    }

    private void save() {
        savedAt = SystemClock.elapsedRealtime();
        prefs.edit()
                .putLong("at", System.currentTimeMillis())
                .putLong("started", startedAt)
                .putFloat("dist", distM)
                .putLong("drive", driveMs)
                .putFloat("top", topMs)
                .putBoolean("imperial", imperial)
                .apply();
    }
}
