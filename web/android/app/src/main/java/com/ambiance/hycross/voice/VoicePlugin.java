package com.ambiance.hycross.voice;

import android.Manifest;

import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import org.json.JSONException;
import org.json.JSONObject;

/** A spoken wish, for the page on the phone (web/src/services/voice.js). What is heard comes as 'voice' events. */
@CapacitorPlugin(
        name = "Voice",
        permissions = @Permission(alias = "microphone", strings = {Manifest.permission.RECORD_AUDIO}))
public class VoicePlugin extends Plugin {

    private void tell(JSONObject event) {
        try {
            notifyListeners("voice", JSObject.fromJSONObject(event));
        } catch (JSONException ignored) {
            // it is one
        }
    }

    @Override
    protected void handleOnStop() {
        Ears.stop(Ears.PHONE);
    }

    /** Which languages the phone can hear offline: a 'voice' event {type: can}. */
    @PluginMethod
    public void state(PluginCall call) {
        getActivity().runOnUiThread(() -> Voice.tellLanguages(getContext(), this::tell));
        call.resolve();
    }

    /** Ask for the microphone now: in the car, where it is wanted later, Android cannot ask. */
    @PluginMethod
    public void allow(PluginCall call) {
        if (getPermissionState("microphone") != PermissionState.GRANTED) requestPermissionForAlias("microphone", call, "allowed");
        else allowed(call);
    }

    @PermissionCallback
    private void allowed(PluginCall call) {
        call.resolve(new JSObject().put("ok", getPermissionState("microphone") == PermissionState.GRANTED));
    }

    /** {lang}: listen for one wish. Asks for the microphone the first time. */
    @PluginMethod
    public void listen(PluginCall call) {
        if (getPermissionState("microphone") != PermissionState.GRANTED) {
            requestPermissionForAlias("microphone", call, "asked");
            return;
        }
        asked(call);
    }

    @PermissionCallback
    private void asked(PluginCall call) {
        String lang = call.getString("lang", "en-IN");
        getActivity().runOnUiThread(() -> Voice.listen(getContext(), Ears.PHONE, new PhoneMic(), lang, this::tell));
        call.resolve();
    }

    /** {lang}: the same recording in another language. */
    @PluginMethod
    public void again(PluginCall call) {
        String lang = call.getString("lang", "hi-IN");
        getActivity().runOnUiThread(() -> Voice.again(getContext(), Ears.PHONE, lang, this::tell));
        call.resolve();
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getActivity().runOnUiThread(() -> Ears.stop(Ears.PHONE));
        call.resolve();
    }

    /** {lang}: have Android download it for offline use; it asks the owner first. */
    @PluginMethod
    public void fetch(PluginCall call) {
        String lang = call.getString("lang", "hi-IN");
        getActivity().runOnUiThread(() -> Ears.fetch(getContext(), lang, ok -> {
            if (ok) call.resolve();
            else call.reject("The phone could not fetch it just now");
            Voice.tellLanguages(getContext(), this::tell);
            return kotlin.Unit.INSTANCE;
        }));
    }
}
