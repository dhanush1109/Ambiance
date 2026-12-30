package com.ambiance.voicekey;

import android.app.Activity;
import android.app.SearchManager;
import android.os.Bundle;

/** "Play blue on Car Lights" asked on the phone: no screen of its own. */
public class AskActivity extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Wish.send(this, getIntent().getStringExtra(SearchManager.QUERY), "asked on the phone");
        finish();
    }
}
