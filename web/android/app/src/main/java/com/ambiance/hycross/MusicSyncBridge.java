package com.ambiance.hycross;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationManagerCompat;

import com.ambiance.hycross.afterglow.AfterglowConductor;
import com.ambiance.hycross.afterglow.AfterglowLights;
import com.ambiance.hycross.afterglow.MusicListener;
import com.ambiance.hycross.afterglow.NowPlaying;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Music Sync's switch, shared by the phone screen (MusicSyncPlugin, driven from
 * web/src/services/musicSync.js) and the car screen (car/CarWebHost, the same
 * page in the car; car/HomeScreen where the car cannot show it).
 *
 * Either screen can turn it on or off, so the truth lives here, natively,
 * rather than in the WebView's settings: the car app runs with no WebView at
 * all. The phone app reads it when it starts and whenever it comes back to the
 * front, and hears of the car's changes while it is running.
 *
 * On, the lights belong to the afterglow package: it reads the song the phone
 * plays and lights the cabin with it, on screen or not. Everything runs inside
 * Ambiance; no other app is needed.
 */
public final class MusicSyncBridge {

    private MusicSyncBridge() {}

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

    /** Whether Android lets Ambiance see what the phone is playing (it calls this notification access). */
    public static boolean hasAccess(@NonNull Context ctx) {
        return NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.getPackageName());
    }

    /** Android's screen for that access: Ambiance's own page of it where there is one (Android 11+). */
    @NonNull
    public static Intent accessSettings(@NonNull Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            new ComponentName(ctx, MusicListener.class).flattenToString());
        }
        return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
    }

    public static boolean isOn(@NonNull Context ctx) {
        return prefs(ctx).getBoolean("on", false);
    }

    /** Whether either screen has said yet (not right after an update to this version). */
    public static boolean known(@NonNull Context ctx) {
        return prefs(ctx).contains("on");
    }

    /** Light the cabin with the music. The screens stop sending meanwhile; the link is the same one (LightsLink). */
    public static void start(@NonNull Context ctx, @NonNull String by) {
        setOn(ctx, true, by);
        AfterglowLights.enable(ctx);
        wake(ctx);
    }

    /** Stop following the music: the lights keep its last colours until someone sends others. */
    public static void stop(@NonNull Context ctx, @NonNull String by) {
        setOn(ctx, false, by);
        AfterglowLights.release(ctx);
        NowPlaying.INSTANCE.sync(ctx);
        AfterglowConductor.update(ctx);
    }

    /** A screen's own setting, written down here once after an update, when nothing was yet. */
    public static void remember(@NonNull Context ctx, boolean on, @NonNull String by) {
        if (on) start(ctx, by);
        else setOn(ctx, false, by);
    }

    /** See the song playing now, if it is wanted and Android allows it. Safe to call often. */
    public static void wake(@NonNull Context ctx) {
        if (hasAccess(ctx)) MusicListener.bindAgain(ctx);
        if (isOn(ctx)) releasePhoneServer(ctx); // it may be on since before Ambiance did this itself
        NowPlaying.INSTANCE.sync(ctx);
        AfterglowConductor.update(ctx);
        AfterglowLights.near();
    }

    /** Record the change and tell the other screen. */
    private static void setOn(Context ctx, boolean on, String by) {
        prefs(ctx).edit().putBoolean("on", on).putString("by", by).apply();
        main.post(() -> {
            for (Listener l : listeners) l.onMusicSync(on, by);
        });
    }

    /**
     * Music Sync used to live in the Phone Server app. Where that is still installed it may believe
     * it has the lights, and would take the controller whenever it shows its own Afterglow.
     */
    private static void releasePhoneServer(Context ctx) {
        ctx.sendBroadcast(new Intent("com.phoneserver.ctl.LIGHTS_RELEASE").setPackage("com.phoneserver.ctl"));
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
