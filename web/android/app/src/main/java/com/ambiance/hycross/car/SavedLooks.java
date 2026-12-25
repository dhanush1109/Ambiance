package com.ambiance.hycross.car;

import android.content.Context;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * The looks saved on the phone (the Saved tab), and the phone's speed step.
 *
 * The phone app keeps its state through zustand's persist middleware on
 * Capacitor Preferences, which is plain SharedPreferences named
 * "CapacitorStorage": each store is one JSON string, {"state": {...}, "version": n}.
 * The car only reads it. A look is saved on the phone, never in the car.
 */
final class SavedLooks {

    private static final String TAG = "AmbianceCarSaved";
    private static final String STORE = "CapacitorStorage";

    static final class Look {
        final String name;
        final String z1Hex;
        final int z1Brightness;
        final String z2Hex;
        final int z2Brightness;
        /** The animation saved with it ("rgb", "dazzle", "music" or "shadow"), or null for still colours. */
        final String family;
        final int index;
        final String modeName;

        Look(String name, String z1Hex, int z1Brightness, String z2Hex, int z2Brightness,
             String family, int index, String modeName) {
            this.name = name;
            this.z1Hex = z1Hex;
            this.z1Brightness = z1Brightness;
            this.z2Hex = z2Hex;
            this.z2Brightness = z2Brightness;
            this.family = family;
            this.index = index;
            this.modeName = modeName;
        }
    }

    private SavedLooks() {}

    static List<Look> read(Context ctx) {
        List<Look> out = new ArrayList<>();
        JSONObject state = state(ctx, "ambiance.favorites");
        JSONArray items = state == null ? null : state.optJSONArray("items");
        if (items == null) return out;
        for (int i = 0; i < items.length(); i++) {
            try {
                JSONObject it = items.getJSONObject(i);
                JSONObject z1 = it.getJSONObject("z1");
                JSONObject z2 = it.getJSONObject("z2");
                JSONObject mode = it.optJSONObject("mode");
                out.add(new Look(it.optString("name", "Look " + (i + 1)),
                        z1.getString("hex"), z1.optInt("brightness", 7),
                        z2.getString("hex"), z2.optInt("brightness", 7),
                        mode == null ? null : mode.optString("family", null),
                        mode == null ? 0 : mode.optInt("index", 0),
                        mode == null ? null : mode.optString("name", null)));
            } catch (Exception e) {
                Log.w(TAG, "a saved look could not be read", e);
            }
        }
        return out;
    }

    /** The phone's animation speed, 1 (slowest) to 6; 3 when it has none. */
    static int speed(Context ctx) {
        JSONObject state = state(ctx, "ambiance.light");
        int s = state == null ? 3 : state.optInt("speed", 3);
        return Math.max(1, Math.min(6, s));
    }

    /** Whether the phone last had the lights on; on when it never said. */
    static boolean power(Context ctx) {
        JSONObject state = state(ctx, "ambiance.light");
        return state == null || state.optBoolean("power", true);
    }

    private static JSONObject state(Context ctx, String key) {
        String raw = ctx.getApplicationContext().getSharedPreferences(STORE, Context.MODE_PRIVATE).getString(key, null);
        if (raw == null) return null;
        try {
            return new JSONObject(raw).optJSONObject("state");
        } catch (Exception e) {
            Log.w(TAG, key + " could not be read", e);
            return null;
        }
    }
}
