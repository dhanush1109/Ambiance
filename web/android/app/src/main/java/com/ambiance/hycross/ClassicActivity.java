package com.ambiance.hycross;

import android.content.Intent;
import android.os.Bundle;
import android.webkit.WebView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.WebViewListener;

/**
 * "Classic": version 1's page. The new screens (ui/AmbianceActivity) open it for the dash cam, and for who misses the
 * old look. The car's screen shows the same page, without this (car/CarWebHost).
 *
 * Until version 2 this was MainActivity. That name now belongs to the icon (AndroidManifest), and must not be used again.
 */
public class ClassicActivity extends BridgeActivity {
    /** Which of the page's tabs to open on. */
    public static final String TAB = "tab";

    // Android's questions for everything Ambiance may need, together, the first time it opens
    private final ActivityResultLauncher<String[]> ask =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {});

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // This app's own plugins have to be registered before the bridge starts.
        registerPlugin(MusicSyncPlugin.class);
        registerPlugin(CarInstallPlugin.class);
        registerPlugin(com.ambiance.hycross.lights.LightsPlugin.class);
        registerPlugin(com.ambiance.hycross.voice.VoicePlugin.class);
        registerPlugin(com.ambiance.hycross.smart.SmartPlugin.class);
        registerPlugin(com.ambiance.hycross.sound.AutoEqPlugin.class);
        super.onCreate(savedInstanceState);
        open(getIntent());
        if (savedInstanceState == null) {
            String[] missing = AppPermissions.toAsk(this);
            if (missing.length > 0) ask.launch(missing);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        open(intent);
    }

    /** The page puts the app away on Back from its first screen. Here that leads back to the new screens. */
    @Override
    public boolean moveTaskToBack(boolean nonRoot) {
        if (isTaskRoot()) return super.moveTaskToBack(nonRoot);
        finish();
        return true;
    }

    /** The page goes to that tab: once it is there, or at once when it runs already (web/src/services/openTab.js). */
    private void open(Intent intent) {
        String tab = intent.getStringExtra(TAB);
        if (tab == null || !tab.matches("[a-z]+") || bridge == null) return;
        intent.removeExtra(TAB);
        String go = "window.ambianceTab='" + tab + "';window.dispatchEvent(new CustomEvent('ambiance:open',{detail:'" + tab + "'}))";
        bridge.getWebView().evaluateJavascript(go, null);
        bridge.addWebViewListener(new WebViewListener() {
            @Override
            public void onPageLoaded(WebView view) {
                view.evaluateJavascript(go, null);
                view.post(() -> bridge.removeWebViewListener(this));
            }
        });
    }
}
