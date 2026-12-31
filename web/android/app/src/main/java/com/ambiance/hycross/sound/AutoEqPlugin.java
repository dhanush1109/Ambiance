package com.ambiance.hycross.sound;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;

/** AutoEQ's switch, for the page on the phone (web/src/services/autoEq.js). The car's page has it from car/CarWebHost. */
@CapacitorPlugin(name = "AutoEq")
public class AutoEqPlugin extends Plugin {

    private final AutoEq.Listener news = now -> notifyListeners("changed", js(now));

    @Override
    public void load() {
        AutoEq.addListener(getContext(), news);
    }

    @Override
    protected void handleOnDestroy() {
        AutoEq.removeListener(getContext(), news);
    }

    /** {here, on, works, status, sound}: see {@link AutoEq.Now}. */
    @PluginMethod
    public void state(PluginCall call) {
        AutoEq.look(getContext(), now -> call.resolve(js(now == null ? AutoEq.getNow() : now)));
    }

    /** {on}: the same, once it is so. */
    @PluginMethod
    public void turn(PluginCall call) {
        AutoEq.turn(getContext(), Boolean.TRUE.equals(call.getBoolean("on", false)), now -> {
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
