package com.ambiance.hycross.car;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;

import com.ambiance.hycross.MusicSyncBridge;
import com.ambiance.hycross.lights.LightsLink;

import java.util.List;

/**
 * What every light action on the car's own menus has in common (Ambiance's one link to the controller
 * is {@link LightsLink}, which the menus share with the page and Music Sync).
 *
 * Every action turns the lights on first (a driver picking a colour means "show me"), and turns Music
 * Sync off: choosing a look by hand is the same as turning it off, as on the phone.
 */
final class CarLights {

    private static CarContext car;
    /** Someone touched something since the last toast. */
    private static boolean owed;
    /** A link that cannot open is said as a toast on the car screen, once for each touch: it goes on trying for hours. */
    private static final LightsLink.Listener toasts = now -> {
        if (now.state == LightsLink.State.READY) owed = false;
        if (now.state != LightsLink.State.FAILED || car == null || !owed) return;
        owed = false;
        CarToast.makeText(car, now.detail == null ? "Could not reach the controller" : now.detail,
                CarToast.LENGTH_LONG).show();
    };

    private CarLights() {}

    /** The menus are on the car screen: open the link and keep it. */
    static void show(@NonNull CarContext ctx) {
        if (car == null) owed = true;
        car = ctx;
        LightsLink.addListener(toasts);
        LightsLink.want(ctx, LightsLink.Who.CAR, true);
    }

    static void leave(@NonNull CarContext ctx) {
        LightsLink.removeListener(toasts);
        LightsLink.want(ctx, LightsLink.Who.CAR, false);
        car = null;
    }

    /**
     * Turn the lights on and send {@code frames}, acknowledged at once with {@code said}
     * (the writes can outlast the two seconds a car app has to answer a touch).
     */
    static void apply(@NonNull CarContext ctx, @NonNull List<byte[]> frames, @NonNull String said) {
        String blocked = LightsLink.blocked(ctx);
        if (blocked != null) {
            CarToast.makeText(ctx, blocked, CarToast.LENGTH_LONG).show();
            return;
        }
        CarPrefs.setPower(ctx, true);
        boolean music = MusicSyncBridge.isOn(ctx);
        if (music) MusicSyncBridge.stop(ctx, MusicSyncBridge.BY_CAR);
        CarToast.makeText(ctx, music ? said + " · Music Sync off" : said, CarToast.LENGTH_SHORT).show();
        send(ctx, CardiFrames.power(true));
        for (byte[] f : frames) send(ctx, f);
    }

    private static void send(CarContext ctx, byte[] frame) {
        owed = !LightsLink.isReady();
        LightsLink.send(ctx, LightsLink.Who.CAR, frame);
    }

    /** Lights off (and Music Sync, which would light them again). */
    static void off(@NonNull CarContext ctx) {
        String blocked = LightsLink.blocked(ctx);
        if (blocked != null) {
            CarToast.makeText(ctx, blocked, CarToast.LENGTH_LONG).show();
            return;
        }
        CarPrefs.setPower(ctx, false);
        boolean music = MusicSyncBridge.isOn(ctx);
        if (music) MusicSyncBridge.stop(ctx, MusicSyncBridge.BY_CAR);
        CarToast.makeText(ctx, music ? "Lights off · Music Sync off" : "Lights off", CarToast.LENGTH_SHORT).show();
        send(ctx, CardiFrames.power(false));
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
