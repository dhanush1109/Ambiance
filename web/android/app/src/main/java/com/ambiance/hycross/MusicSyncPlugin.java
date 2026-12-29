package com.ambiance.hycross;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.Settings;

import com.ambiance.hycross.afterglow.AfterglowActivity;
import com.ambiance.hycross.afterglow.AfterglowConductor;
import com.ambiance.hycross.afterglow.AfterglowLights;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/**
 * Music Sync, for the page on the phone (web/src/services/musicSync.js).
 *
 * It is native because the page cannot see what other apps play, and stops when
 * the phone locks: the afterglow package reads the song and lights the cabin
 * whether or not Ambiance is in front. The controller takes one link at a time,
 * so the page disconnects its own before calling {@link #start}.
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
    protected void handleOnResume() {
        // the access may just have been given in Android's settings
        MusicSyncBridge.wake(getContext());
    }

    @Override
    protected void handleOnDestroy() {
        MusicSyncBridge.removeListener(fromCar);
    }

    /**
     * {on, known, access, linked, trouble}: whether Music Sync is on (the car screen may have changed
     * it), whether Android lets Ambiance see the song, and whether the lights are linked or why not
     * ("quiet": no music, so nothing to light). {@code known} is false until either screen has set it, as
     * right after an update: then the page's own setting stands.
     */
    @PluginMethod
    public void state(PluginCall call) {
        JSObject out = new JSObject();
        out.put("on", MusicSyncBridge.isOn(getContext()));
        out.put("known", MusicSyncBridge.known(getContext()));
        out.put("access", MusicSyncBridge.hasAccess(getContext()));
        out.put("linked", AfterglowLights.linked());
        out.put("trouble", AfterglowConductor.quiet() ? "quiet" : AfterglowLights.trouble());
        call.resolve(out);
    }

    /** {on}: the page's setting, written down where the car screen reads it (once, after an update). */
    @PluginMethod
    public void remember(PluginCall call) {
        MusicSyncBridge.remember(getContext(), Boolean.TRUE.equals(call.getBoolean("on", false)), MusicSyncBridge.BY_PHONE);
        call.resolve();
    }

    /** Opens Android's screen where Ambiance is allowed to see the song. */
    @PluginMethod
    public void askAccess(PluginCall call) {
        try {
            getActivity().startActivity(MusicSyncBridge.accessSettings(getContext()));
        } catch (ActivityNotFoundException | SecurityException e) {
            try { // a phone without Ambiance's own page of it: the whole list
                getActivity().startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (ActivityNotFoundException none) {
                call.reject("Allow Ambiance under Notification access in your phone's settings");
                return;
            }
        }
        call.resolve();
    }

    /** Takes the lights, and opens Afterglow full screen. */
    @PluginMethod
    public void start(PluginCall call) {
        if (!MusicSyncBridge.hasAccess(getContext())) {
            call.reject("Allow Ambiance to see what is playing first");
            return;
        }
        MusicSyncBridge.start(getContext(), MusicSyncBridge.BY_PHONE);
        show();
        call.resolve();
    }

    /** Opens Afterglow, leaving the lights where they are. */
    @PluginMethod
    public void open(PluginCall call) {
        show();
        call.resolve();
    }

    /** Lets go of the controller. */
    @PluginMethod
    public void stop(PluginCall call) {
        MusicSyncBridge.stop(getContext(), MusicSyncBridge.BY_PHONE);
        call.resolve();
    }

    private void show() {
        getActivity().startActivity(new Intent(getContext(), AfterglowActivity.class));
    }
}
