package com.ambiance.hycross.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.car.app.testing.TestCarContext;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * A car that keeps its speed to itself: the trip goes by the phone's GPS. On the emulator, with its GPS moving at
 * 60 km/h meanwhile (adb emu geo fix; tools/car-sim/gps.sh runs both).
 */
@RunWith(AndroidJUnit4.class)
public class TripMeterTest {
    private TripMeter trip;

    private void onMain(Runnable r) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(r);
    }

    private Bundle now() {
        Bundle[] b = new Bundle[1];
        onMain(() -> b[0] = trip.toBundle());
        return b[0];
    }

    @Test
    public void goesByThePhoneWhereTheCarSaysNothing() {
        Context ctx = ApplicationProvider.getApplicationContext();
        ctx.getSharedPreferences("ambiance_trip", Context.MODE_PRIVATE).edit().clear().commit();
        onMain(() -> {
            trip = new TripMeter(TestCarContext.createCarContext(ctx));
            trip.start();
        });
        long until = SystemClock.elapsedRealtime() + 25_000;
        Bundle b = now();
        while (Float.isNaN(b.getFloat("trip.speed")) && SystemClock.elapsedRealtime() < until) {
            SystemClock.sleep(300);
            b = now();
        }
        Log.i("TripMeterTest", "first: " + b);
        SystemClock.sleep(8_000);
        b = now();
        Log.i("TripMeterTest", "later: " + b);
        assertEquals("", b.getString("trip.note"));
        assertEquals(60f, b.getFloat("trip.speed") * 3.6f, 4f);
        assertTrue("it counts the road: " + b.getFloat("trip.dist"), b.getFloat("trip.dist") > 80f && b.getFloat("trip.dist") < 260f);
        onMain(() -> trip.stop());
    }
}
