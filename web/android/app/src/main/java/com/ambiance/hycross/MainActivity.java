package com.ambiance.hycross;

import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        // This app's own plugin (Music Sync's hand-over to Phone Server) has to be
        // registered before the bridge starts.
        registerPlugin(MusicSyncPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
