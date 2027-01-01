package com.ambiance.hycross;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the page saves (its settings, looks and choices): Capacitor Preferences' store, one JSON
 * string a key. The page runs twice, on the phone and on the car screen, and each copy must hear of
 * what the other saved, but not of its own. Android only says that a key changed, so the car's
 * writes are remembered here: a value the car did not write is the phone's (or native code's).
 */
public final class PageStore {
    private static final String NAME = "CapacitorStorage";
    private static final Map<String, String> carWrote = new ConcurrentHashMap<>();

    private PageStore() {}

    @NonNull
    public static SharedPreferences of(@NonNull Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** The page on the car screen saves something. */
    public static synchronized void saveFromCar(@NonNull Context ctx, @NonNull String key, @Nullable String value) {
        if (value == null) {
            carWrote.remove(key);
            of(ctx).edit().remove(key).apply();
            return;
        }
        carWrote.put(key, value);
        of(ctx).edit().putString(key, value).apply();
    }

    /**
     * Whether what {@code key} holds now came from the car screen. Told by the very string, not by what it says (the store keeps
     * the one it was given): the phone may choose the same again, a moment after something else, and the car has to hear of it.
     */
    @SuppressWarnings("StringEquality")
    public static synchronized boolean isFromCar(@NonNull Context ctx, @Nullable String key) {
        if (key == null) return false;
        String v = of(ctx).getString(key, null);
        return v != null && v == carWrote.get(key);
    }
}
