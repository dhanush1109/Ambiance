package com.ambiance.hycross.smart;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;

/** What Ambiance has noticed, for the page on the phone (web/src/services/smart.js). */
@CapacitorPlugin(name = "Smart")
public class SmartPlugin extends Plugin {

    /** {dark, dawn, dusk, favourites, offer}: see {@link Habits#state}. */
    @PluginMethod
    public void state(PluginCall call) {
        try {
            call.resolve(JSObject.fromJSONObject(Habits.state(getContext())));
        } catch (JSONException e) {
            call.reject("Nothing noticed yet");
        }
    }

    /** {part, key, yes}: the owner's answer to an offer. */
    @PluginMethod
    public void answer(PluginCall call) {
        Habits.answer(getContext(), call.getString("part", ""), call.getString("key", ""),
                Boolean.TRUE.equals(call.getBoolean("yes", false)));
        call.resolve();
    }

    @PluginMethod
    public void forget(PluginCall call) {
        Habits.forget(getContext());
        call.resolve();
    }

    /**
     * Samsung puts an app that is not opened for a while to sleep, and Ambiance is meant to work without
     * being opened. Its list of apps that never sleep; elsewhere, or where that list has moved,
     * Ambiance's own page in the phone's settings.
     */
    @PluginMethod
    public void neverSleep(PluginCall call) {
        Intent samsung = new Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY")
                .setPackage("com.samsung.android.lool").putExtra("activity_type", 2);
        try {
            getActivity().startActivity(samsung);
        } catch (ActivityNotFoundException | SecurityException e) {
            getActivity().startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getContext().getPackageName(), null)));
        }
        call.resolve();
    }
}
