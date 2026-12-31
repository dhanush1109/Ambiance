package com.ambiance.hycross.car;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Asks on the phone for the car's speed (Android's "Car information") and for Location, whose GPS gives the
 * speed where the car does not. The car library's own
 * request opens its question on the car's screen, and Android 15 refuses that ("Permission
 * Denial ... with launchDisplayId", seen on a Galaxy A73, 2026-12-26); Android Auto's own guidance
 * puts permission questions on the phone anyway. Nothing of its own is shown: only Android's
 * question, over whatever the phone shows.
 */
public class SpeedPermissionActivity extends Activity {
    private static final String TAG = "AmbianceTrip";
    private static final int ASK = 7;
    /** A refusal sooner than this was Android's own, with no question shown (refused twice before). */
    private static final long NO_QUESTION_MS = 350;

    @Nullable private static Runnable onAllowed;
    private long askedAt;

    /** Open the question on the phone; {@code allowed} runs on the main thread once it is given. */
    public static void ask(@NonNull Context ctx, @NonNull Runnable allowed) {
        onAllowed = allowed;
        ctx.startActivity(new Intent(ctx, SpeedPermissionActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override
    protected void onCreate(@Nullable Bundle saved) {
        super.onCreate(saved);
        if (saved != null) return; // the question is already up
        List<String> want = new ArrayList<>();
        if (!has(TripMeter.CAR_SPEED) && defined(TripMeter.CAR_SPEED)) want.add(TripMeter.CAR_SPEED);
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION);
            want.add(Manifest.permission.ACCESS_COARSE_LOCATION); // Android 12 wants both asked for together
        }
        if (want.isEmpty()) {
            done(true);
            return;
        }
        askedAt = SystemClock.uptimeMillis();
        requestPermissions(want.toArray(new String[0]), ASK);
    }

    private boolean has(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean defined(String p) {
        try {
            getPackageManager().getPermissionInfo(p, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] perms, @NonNull int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code != ASK) return;
        boolean allowed = has(TripMeter.CAR_SPEED) || has(Manifest.permission.ACCESS_FINE_LOCATION);
        Log.i(TAG, "car speed " + has(TripMeter.CAR_SPEED) + ", location " + has(Manifest.permission.ACCESS_FINE_LOCATION));
        if (!allowed && SystemClock.uptimeMillis() - askedAt < NO_QUESTION_MS) {
            // Android will not ask again: only the app's settings can give it now
            Toast.makeText(this, "Under Permissions, allow Location for Ambiance", Toast.LENGTH_LONG).show();
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            } catch (RuntimeException ignored) {
                // no settings screen to open
            }
        }
        done(allowed);
    }

    private void done(boolean allowed) {
        Runnable r = onAllowed;
        onAllowed = null;
        if (allowed && r != null) r.run();
        finish();
        overridePendingTransition(0, 0);
    }
}
