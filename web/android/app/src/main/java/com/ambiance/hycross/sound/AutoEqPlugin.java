package com.ambiance.hycross.sound;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;

/**
 * The car sound's switch, for the page on the phone (web/src/services/autoEq.js), under the name it had when only
 * the AutoEQ app had the sound. The car's page has it from car/CarWebHost.
 */
@CapacitorPlugin(name = "AutoEq")
public class AutoEqPlugin extends Plugin {

    private final AutoEq.Listener news = now -> notifyListeners("changed", js(now));

    @Override
    public void load() {
        SoundCard.addListener(getContext(), news);
    }

    @Override
    protected void handleOnDestroy() {
        SoundCard.removeListener(getContext(), news);
    }

    /** {here, on, works, status, sound}: see {@link AutoEq.Now}. */
    @PluginMethod
    public void state(PluginCall call) {
        SoundCard.look(getContext(), now -> call.resolve(js(now)));
    }

    /** {on}: the same, once it is so. */
    @PluginMethod
    public void turn(PluginCall call) {
        SoundCard.turn(getContext(), Boolean.TRUE.equals(call.getBoolean("on", false)), now -> {
            if (now == null) call.reject("AutoEQ did not answer");
            else call.resolve(js(now));
        });
    }

    private static JSObject js(AutoEq.Now now) {
        try {
            return JSObject.fromJSONObject(now.json());
        } catch (JSONException e) {
            return new JSObject(); // cannot happen for strings and booleans
        }
    }
}
