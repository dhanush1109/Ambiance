package com.ambiance.hycross;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.IOException;

/** {@link CarInstall}, for version 1's page (web/src/services/carInstall.js). */
@CapacitorPlugin(name = "CarInstall")
public class CarInstallPlugin extends Plugin {
    private static final String TAG = "AmbianceCarInstall";

    /**
     * {ready, failed}: whether Android Auto will show Ambiance in a car, and whether this phone
     * installed it again on asking and still did not keep the record.
     */
    @PluginMethod
    public void state(PluginCall call) {
        JSObject out = new JSObject();
        out.put("ready", CarInstall.ready(getContext()));
        out.put("failed", CarInstall.failed(getContext()));
        call.resolve(out);
    }

    /**
     * Opens the phone's installer on Ambiance's own APK. {step}: "allow" when Android first has to
     * let Ambiance ask for installs (its settings screen opens), or "install".
     */
    @PluginMethod
    public void install(PluginCall call) {
        Context ctx = getContext();
        Intent allow = CarInstall.allowance(ctx);
        if (allow != null) {
            try {
                getActivity().startActivity(allow);
                call.resolve(new JSObject().put("step", "allow"));
            } catch (ActivityNotFoundException e) {
                call.reject("Allow Ambiance to install apps in your phone's settings, then try again");
            }
            return;
        }
        new Thread(() -> {
            try {
                Intent in = CarInstall.prepare(ctx);
                getActivity().runOnUiThread(() -> {
                    try {
                        getActivity().startActivity(in);
                        call.resolve(new JSObject().put("step", "install"));
                    } catch (ActivityNotFoundException | SecurityException e) {
                        Log.w(TAG, "the installer did not open", e);
                        call.reject("This phone's installer did not open");
                    }
                });
            } catch (IOException e) {
                Log.w(TAG, "could not copy the app", e);
                call.reject("Not enough space to do this");
            }
        }, "car-install").start();
    }
}
