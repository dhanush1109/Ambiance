package com.ambiance.hycross.car;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * The car screen's own two choices: which part of the cabin a colour or
 * brightness goes to, and the animation speed (starting from the phone's).
 */
final class CarPrefs {

    private static final String PREFS = "ambiance_car";

    private CarPrefs() {}

    static final int[] ZONES = {CardiFrames.ZONE_ALL, CardiFrames.ZONE_FRONT, CardiFrames.ZONE_REAR};

    static String zoneName(int zone) {
        switch (zone) {
            case CardiFrames.ZONE_FRONT: return "Front cabin";
            case CardiFrames.ZONE_REAR: return "Handles & feet";
            default: return "All cabin";
        }
    }

    static int zone(Context ctx) {
        return prefs(ctx).getInt("zone", CardiFrames.ZONE_ALL);
    }

    /** All → front → handles & feet → all. */
    static int nextZone(Context ctx) {
        int now = zone(ctx);
        int next = CardiFrames.ZONE_ALL;
        for (int i = 0; i < ZONES.length; i++) {
            if (ZONES[i] == now) next = ZONES[(i + 1) % ZONES.length];
        }
        prefs(ctx).edit().putInt("zone", next).apply();
        return next;
    }

    /**
     * Whether the lights are on, as far as anyone can tell: the controller never says, so this is the
     * car's last word on it, or else the phone's.
     */
    static boolean power(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains("power") ? p.getBoolean("power", true) : SavedLooks.power(ctx);
    }

    static void setPower(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("power", on).apply();
    }

    static int speed(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p.contains("speed") ? p.getInt("speed", 3) : SavedLooks.speed(ctx);
    }

    static int setSpeed(Context ctx, int speed) {
        int s = Math.max(1, Math.min(6, speed));
        prefs(ctx).edit().putInt("speed", s).apply();
        return s;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
