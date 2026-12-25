package com.ambiance.hycross;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Music Sync's hand-over to Afterglow, in the Phone Server app.
 *
 * WHY IT IS NATIVE
 * ----------------
 * Two things JavaScript cannot do from a WebView: open another app's screen by
 * name, and send it a broadcast. Phone Server's main screen takes
 * {@code open=afterglow} (with {@code idle} for full screen) and, for Music Sync,
 * {@code lights=on} plus the controller's address and dialect; its
 * {@code LIGHTS_RELEASE} receiver lets go of the controller again. Ambiance
 * disconnects before calling {@link #start} — the controller takes one
 * connection at a time (see web/src/services/musicSync.js).
 *
 * The car screen can turn Music Sync on and off too ({@link MusicSyncBridge}).
 * {@link #state} says where it stands, and a {@code changed} event tells the
 * page when the car changed it.
 */
@CapacitorPlugin(name = "MusicSync")
public class MusicSyncPlugin extends Plugin {

    private final MusicSyncBridge.Listener fromCar = (on, by) -> {
        if (MusicSyncBridge.BY_PHONE.equals(by)) return; // the page did it, and knows
        JSObject ev = new JSObject();
        ev.put("on", on);
        ev.put("by", by);
        notifyListeners("changed", ev);
    };

    @Override
    public void load() {
        MusicSyncBridge.addListener(fromCar);
    }

    @Override
    protected void handleOnDestroy() {
        MusicSyncBridge.removeListener(fromCar);
    }

    /** {installed, version}: whether Phone Server is on this phone. */
    @PluginMethod
    public void available(PluginCall call) {
        JSObject out = new JSObject();
        try {
            PackageInfo info = getContext().getPackageManager().getPackageInfo(MusicSyncBridge.PHONE_SERVER, 0);
            out.put("installed", true);
            out.put("version", info.versionName);
        } catch (PackageManager.NameNotFoundException e) {
            out.put("installed", false);
        }
        call.resolve(out);
    }

    /**
     * {on, known}: whether Music Sync is on (the car screen may have changed it). {@code known} is
     * false until either screen has set it, as right after an update: then the page's own setting stands.
     */
    @PluginMethod
    public void state(PluginCall call) {
        JSObject out = new JSObject();
        out.put("on", MusicSyncBridge.isOn(getContext()));
        out.put("known", MusicSyncBridge.known(getContext()));
        call.resolve(out);
    }

    /** {on}: the page's setting, written down where the car screen reads it (once, after an update). */
    @PluginMethod
    public void remember(PluginCall call) {
        MusicSyncBridge.setOn(getContext(), Boolean.TRUE.equals(call.getBoolean("on", false)), MusicSyncBridge.BY_PHONE);
        call.resolve();
    }

    /** Opens Afterglow full screen and hands it the controller at {@code mac}. */
    @PluginMethod
    public void start(PluginCall call) {
        String mac = call.getString("mac");
        if (mac == null || mac.isEmpty()) {
            call.reject("No controller address");
            return;
        }
        Intent intent = afterglow()
                .putExtra("lights", "on")
                .putExtra("lightsMac", mac)
                .putExtra("lightsHw", call.getString("hw", "A"));
        if (launch(call, intent)) MusicSyncBridge.setOn(getContext(), true, MusicSyncBridge.BY_PHONE);
    }

    /** Opens Afterglow, leaving the lights where they are. */
    @PluginMethod
    public void open(PluginCall call) {
        launch(call, afterglow());
    }

    /** Asks Phone Server to let go of the controller. Works when it is not running. */
    @PluginMethod
    public void stop(PluginCall call) {
        MusicSyncBridge.release(getContext(), MusicSyncBridge.BY_PHONE);
        call.resolve();
    }

    private Intent afterglow() {
        return new Intent()
                .setClassName(MusicSyncBridge.PHONE_SERVER, MusicSyncBridge.SCREEN)
                .putExtra("open", "afterglow")
                .putExtra("idle", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private boolean launch(PluginCall call, Intent intent) {
        try {
            getActivity().startActivity(intent);
            call.resolve();
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            call.reject("Phone Server is not installed");
            return false;
        }
    }
}
