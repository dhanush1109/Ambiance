package com.ambiance.hycross;

import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Music Sync's state, shared by the phone screen (MusicSyncPlugin, driven from
 * web/src/services/musicSync.js) and the car screen (car/CarWebHost, the same
 * page in the car; car/HomeScreen where the car cannot show it).
 *
 * Either screen can turn it on or off, so the truth lives here, natively,
 * rather than in the WebView's settings: the car app runs with no WebView at
 * all. The phone app reads it when it starts and whenever it comes back to the
 * front, and hears of the car's changes while it is running.
 *
 * Turning it on from the phone opens Afterglow on the phone (the plugin does
 * that). From the car, nothing opens on the phone: a broadcast hands Phone
 * Server the controller, and Phone Server offers Afterglow on the car screen.
 */
public final class MusicSyncBridge {

    private MusicSyncBridge() {}

    public static final String PHONE_SERVER = "com.phoneserver.ctl";
    static final String SCREEN = "com.phoneserver.ctl.MainActivity";
    static final String TAKE = "com.phoneserver.ctl.LIGHTS_TAKE";
    static final String RELEASE = "com.phoneserver.ctl.LIGHTS_RELEASE";

    /** The pinned controller: web/src/config/device.js. */
    public static final String PINNED_MAC = "7B:F7:38:62:BA:8A";
    public static final String PINNED_HW = "A";

    /** Long enough for Phone Server to close its link before Ambiance opens one (musicSync.js HANDOVER_MS). */
    public static final long HANDOVER_MS = 900L;

    public static final String BY_PHONE = "phone";
    public static final String BY_CAR = "car";

    private static final String PREFS = "ambiance_music_sync";

    /** Told on the main thread whenever Music Sync turns on or off, and by which screen. */
    public interface Listener {
        void onMusicSync(boolean on, String by);
    }

    private static final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public static void addListener(Listener l) {
        listeners.addIfAbsent(l);
    }

    public static void removeListener(Listener l) {
        listeners.remove(l);
    }

    /** Whether Phone Server (which has Afterglow) is on this phone. */
    public static boolean installed(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(PHONE_SERVER, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static boolean isOn(Context ctx) {
        return prefs(ctx).getBoolean("on", false);
    }

    /** Whether either screen has said yet (not right after an update to this version). */
    public static boolean known(Context ctx) {
        return prefs(ctx).contains("on");
    }

    /** Record the change and tell the other screen. */
    public static void setOn(Context ctx, boolean on, String by) {
        prefs(ctx).edit().putBoolean("on", on).putString("by", by).apply();
        main.post(() -> {
            for (Listener l : listeners) l.onMusicSync(on, by);
        });
    }

    /**
     * From the car: hand Phone Server the controller (the caller has let go of
     * it first). Phone Server offers Afterglow on the car screen.
     */
    public static void takeFromCar(Context ctx) {
        sendTake(ctx, false);
    }

    /**
     * The car page's Show Afterglow: the same hand-over, and Phone Server brings Afterglow up on
     * the car screen if it is running there, or raises its notice again (a tap on it opens Afterglow).
     */
    public static void showFromCar(Context ctx) {
        sendTake(ctx, true);
    }

    private static void sendTake(Context ctx, boolean show) {
        setOn(ctx, true, BY_CAR);
        Intent take = new Intent(TAKE)
                .setPackage(PHONE_SERVER)
                .putExtra("mac", PINNED_MAC)
                .putExtra("hw", PINNED_HW)
                .putExtra("car", true)
                .putExtra("show", show);
        // Phone Server takes this only from Ambiance: Android 14+ tells it who sent it, if the sender agrees
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ctx.sendBroadcast(take, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
        } else {
            ctx.sendBroadcast(take);
        }
    }

    /** Ask Phone Server to let go of the controller. Works when it is not running. */
    public static void release(Context ctx, String by) {
        setOn(ctx, false, by);
        ctx.sendBroadcast(new Intent(RELEASE).setPackage(PHONE_SERVER));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
