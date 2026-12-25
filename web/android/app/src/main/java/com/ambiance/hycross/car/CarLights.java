package com.ambiance.hycross.car;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;

import com.ambiance.hycross.MusicSyncBridge;

import java.util.ArrayList;
import java.util.List;

/**
 * The car screens' one link to the controller, and what every light action has
 * in common.
 *
 * One {@link LightsController} for the whole car session: the controller takes
 * a single connection, so two screens each opening their own would fight over
 * it. Every action turns the lights on first (a driver picking a colour means
 * "show me"), and takes the lights back from Music Sync if Afterglow has them:
 * choosing a look by hand is the same as turning Music Sync off, as on the
 * phone ("Turn it off to set the lights yourself").
 */
final class CarLights {

    private static LightsController controller;
    private static CarContext car;
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** The car page, when it is showing: it hears the link's state and says it in its own way. */
    private static LightsController.Listener watcher;

    private CarLights() {}

    /** The session's link; failures show as a toast on the car screen. */
    static synchronized LightsController get(@NonNull CarContext ctx) {
        car = ctx;
        if (controller == null) {
            controller = new LightsController(ctx);
            controller.setListener((state, detail) -> {
                LightsController.Listener w = watcher;
                if (w != null) {
                    w.onStateChanged(state, detail);
                    return;
                }
                if (state != LightsController.State.FAILED || car == null) return;
                CarToast.makeText(car, detail == null ? "Could not reach the controller" : detail,
                        CarToast.LENGTH_LONG).show();
            });
        }
        return controller;
    }

    /** The car page hears the link instead of the car showing toasts; null to stop. */
    static synchronized void watch(LightsController.Listener l) {
        watcher = l;
    }

    /** Let go of the controller now (Music Sync is taking it, or the car app is closing). */
    static synchronized void letGo() {
        if (controller != null) controller.disconnect();
    }

    /**
     * Turn the lights on and send {@code frames}, acknowledged at once with {@code said}
     * (the writes can outlast the two seconds a car app has to answer a touch).
     */
    static void apply(@NonNull CarContext ctx, @NonNull List<byte[]> frames, @NonNull String said) {
        LightsController lights = get(ctx);
        if (!lights.hasPermission()) {
            CarToast.makeText(ctx, "Open Ambiance on your phone to allow Bluetooth — when it is safe to do so",
                    CarToast.LENGTH_LONG).show();
            return;
        }
        if (!lights.isBluetoothOn()) {
            CarToast.makeText(ctx, "Bluetooth is off", CarToast.LENGTH_LONG).show();
            return;
        }
        CarPrefs.setPower(ctx, true);
        List<byte[]> all = new ArrayList<>(frames.size() + 1);
        all.add(CardiFrames.power(true));
        all.addAll(frames);
        if (MusicSyncBridge.isOn(ctx)) {
            // Afterglow has the controller: ask for it back, and give it a moment to let go
            MusicSyncBridge.release(ctx, MusicSyncBridge.BY_CAR);
            CarToast.makeText(ctx, said + " · Music Sync off", CarToast.LENGTH_SHORT).show();
            main.postDelayed(() -> lights.send(all), MusicSyncBridge.HANDOVER_MS);
            return;
        }
        CarToast.makeText(ctx, said, CarToast.LENGTH_SHORT).show();
        lights.send(all);
    }

    /** Lights off (Music Sync, if on, lets go first). */
    static void off(@NonNull CarContext ctx) {
        LightsController lights = get(ctx);
        if (!lights.hasPermission() || !lights.isBluetoothOn()) {
            CarToast.makeText(ctx, lights.hasPermission() ? "Bluetooth is off"
                    : "Open Ambiance on your phone to allow Bluetooth — when it is safe to do so", CarToast.LENGTH_LONG).show();
            return;
        }
        CarPrefs.setPower(ctx, false);
        if (MusicSyncBridge.isOn(ctx)) {
            MusicSyncBridge.release(ctx, MusicSyncBridge.BY_CAR);
            CarToast.makeText(ctx, "Lights off · Music Sync off", CarToast.LENGTH_SHORT).show();
            main.postDelayed(() -> lights.setPower(false), MusicSyncBridge.HANDOVER_MS);
            return;
        }
        CarToast.makeText(ctx, "Lights off", CarToast.LENGTH_SHORT).show();
        lights.setPower(false);
    }

    /** A zone's colour and brightness, colour first so the strip never shows the old colour at the new level. */
    static void addZone(List<byte[]> frames, String hex, int brightness, int zone) {
        int[] rgb = CardiFrames.hexToRgb(hex);
        frames.add(CardiFrames.rgb(rgb[0], rgb[1], rgb[2], zone));
        if (brightness >= 0) frames.add(CardiFrames.brightness(brightness, zone));
    }

    /** An animation followed by the speed frames, as the phone sends them (controller.js setRgbMode/pushSpeed). */
    static void addAnimation(List<byte[]> frames, CarCatalog catalog, byte[] modeFrame, int speed) {
        frames.add(modeFrame);
        for (byte[] f : catalog.speed(speed)) frames.add(f);
    }
}
