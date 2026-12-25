package com.ambiance.hycross;

import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    // Android's questions for everything Ambiance may need, together, the first time it opens
    private final ActivityResultLauncher<String[]> ask =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), r -> {});

    @Override
    public void onCreate(Bundle savedInstanceState) {
        // This app's own plugin (Music Sync's hand-over to Phone Server) has to be
        // registered before the bridge starts.
        registerPlugin(MusicSyncPlugin.class);
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            String[] missing = AppPermissions.toAsk(this);
            if (missing.length > 0) ask.launch(missing);
        }
    }
}
