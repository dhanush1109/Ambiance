package com.ambiance.voicekey;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

/** Hands what was asked for to Ambiance, which does it (hycross/voice/WishReceiver). */
final class Wish {
    static final String TAG = "CarLights";
    private static final String ACTION = "com.ambiance.hycross.WISH";
    private static final String[] AMBIANCE = {"com.ambiance.hycross", "com.ambiance.hycross.desk"};

    private Wish() {}

    static void send(Context ctx, String text, String how) {
        String said = text == null ? "" : text.trim();
        Log.i(TAG, how + ": \"" + said + "\"");
        for (String app : AMBIANCE) {
            try {
                ctx.getPackageManager().getPackageInfo(app, 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            // Ambiance checks who sends it (its manifest asks for the WISH permission, which this app holds)
            ctx.sendBroadcast(new Intent(ACTION).setPackage(app).putExtra("text", said)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
            return;
        }
        Log.w(TAG, "Ambiance is not on this phone");
    }
}
