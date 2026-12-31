package com.ambiance.hycross.lights;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;

import com.ambiance.hycross.PageStore;
import com.ambiance.hycross.car.CarCatalog;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

/**
 * The lights, for version 1's page on the phone, "Classic" now (web/src/services/linkTransport.js). The page on the car
 * screen reaches the same {@link LightsLink} through car/CarWebHost.
 *
 * While the page is out of sight it does not hold the link: the lights stay as they are, and after a
 * moment another phone can have them. It is asked for again when the page comes back.
 */
@CapacitorPlugin(
        name = "Lights",
        permissions = @Permission(alias = "nearby",
                strings = {Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN}))
public class LightsPlugin extends Plugin {

    /** The page asked for the lights and has not let them go. */
    private boolean pageWants;
    private boolean inFront = true;
    /** The app opened again may be ready before the one that was closed is gone, which must not let go for it. */
    private static LightsPlugin newest;

    private final LightsLink.Listener onLights = now -> notifyListeners("lights", json(now));

    private static JSObject json(LightsLink.Now now) {
        JSObject o = new JSObject();
        o.put("state", now.state.name());
        if (now.detail != null) o.put("detail", now.detail);
        if (now.trouble != null) o.put("trouble", now.trouble);
        return o;
    }

    /** The car screen saved something: the page here reads it again (web/src/services/savedElsewhere.js). */
    private final SharedPreferences.OnSharedPreferenceChangeListener onSaved = (prefs, key) -> {
        if (!PageStore.isFromCar(getContext(), key)) return;
        JSObject o = new JSObject();
        o.put("key", key);
        notifyListeners("saved", o);
    };

    @Override
    public void load() {
        newest = this;
        LightsLink.addListener(onLights);
        PageStore.of(getContext()).registerOnSharedPreferenceChangeListener(onSaved);
    }

    @Override
    protected void handleOnStart() {
        inFront = true;
        apply();
    }

    @Override
    protected void handleOnStop() {
        inFront = false;
        apply();
    }

    @Override
    protected void handleOnDestroy() {
        LightsLink.removeListener(onLights);
        PageStore.of(getContext()).unregisterOnSharedPreferenceChangeListener(onSaved);
        if (newest != this) return;
        newest = null;
        LightsLink.want(getContext(), LightsLink.Who.CLASSIC, false);
    }

    private void apply() {
        if (newest != this) return;
        LightsLink.want(getContext(), LightsLink.Who.CLASSIC, pageWants && inFront);
    }

    @PluginMethod
    public void state(PluginCall call) {
        call.resolve(json(LightsLink.state()));
    }

    /** Hold the lights for this page. Asks for Nearby devices first where Android needs it. */
    @PluginMethod
    public void connect(PluginCall call) {
        if (android.os.Build.VERSION.SDK_INT >= 31 && getPermissionState("nearby") != PermissionState.GRANTED) {
            requestPermissionForAlias("nearby", call, "asked");
            return;
        }
        pageWants = true;
        apply();
        call.resolve();
    }

    @PermissionCallback
    private void asked(PluginCall call) {
        pageWants = true; // refused or not: the link says which
        apply();
        call.resolve();
    }

    @PluginMethod
    public void disconnect(PluginCall call) {
        pageWants = false;
        apply();
        call.resolve();
    }

    /** {hex}: one command. Not one of the lights' own: refused. */
    @PluginMethod
    public void write(PluginCall call) {
        byte[] frame;
        try {
            frame = CarCatalog.bytes(call.getString("hex", ""));
        } catch (RuntimeException e) {
            call.reject("Not a command");
            return;
        }
        if (LightsLink.send(getContext(), LightsLink.Who.CLASSIC, frame)) call.resolve();
        else call.reject("Not a command for the lights");
    }

    /** {first}: whether this page should fade the cabin up (true once a drive). */
    @PluginMethod
    public void welcome(PluginCall call) {
        JSObject o = new JSObject();
        o.put("first", LightsLink.claimWelcome());
        call.resolve(o);
    }

    // Test my lights: someone looked at the cabin

    @PluginMethod
    public void anotherWay(PluginCall call) {
        LightsLink.anotherWay();
        call.resolve();
    }

    @PluginMethod
    public void rememberWay(PluginCall call) {
        LightsLink.rememberWay();
        call.resolve();
    }

    @PluginMethod
    public void report(PluginCall call) {
        JSObject o = new JSObject();
        o.put("text", LightsLink.report());
        call.resolve(o);
    }

    /** {text}: Android's share sheet, for the report of Test my lights. */
    @PluginMethod
    public void share(PluginCall call) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, call.getString("text", ""));
        getActivity().startActivity(Intent.createChooser(send, "Share the report"));
        call.resolve();
    }
}
