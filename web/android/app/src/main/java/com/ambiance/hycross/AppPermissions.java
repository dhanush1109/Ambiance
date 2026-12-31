package com.ambiance.hycross;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Everything Ambiance may need, asked for together the first time it opens (and once more for any
 * an update adds), so nothing stops to ask later in the car. Android lets no app grant itself these
 * at install: one round of its questions on the phone is as close as it comes. Read from the
 * manifest, so a permission added there is asked for with no change here.
 */
public final class AppPermissions {
    private static final String PREFS = "ambiance_permissions";
    private static final String ASKED = "asked";

    private AppPermissions() {}

    /** The runtime permissions not yet given and never asked for, marked as asked now. */
    @NonNull
    public static String[] toAsk(@NonNull Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        String[] requested;
        try {
            PackageInfo info = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_PERMISSIONS);
            requested = info.requestedPermissions;
        } catch (PackageManager.NameNotFoundException e) {
            return new String[0];
        }
        if (requested == null) return new String[0];

        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> asked = new HashSet<>(prefs.getStringSet(ASKED, new HashSet<>()));
        List<String> out = new ArrayList<>();
        for (String p : requested) {
            // background location has its own screen in Settings, never a question
            if (Manifest.permission.ACCESS_BACKGROUND_LOCATION.equals(p)) continue;
            if (asked.contains(p) || !runtime(pm, p)) continue;
            if (ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) continue;
            out.add(p);
        }
        if (!out.isEmpty()) {
            asked.addAll(out);
            prefs.edit().putStringSet(ASKED, asked).apply();
        }
        return out.toArray(new String[0]);
    }

    /** A permission the phone asks about (its protection is "dangerous"), and that it knows. */
    private static boolean runtime(PackageManager pm, String p) {
        try {
            PermissionInfo pi = pm.getPermissionInfo(p, 0);
            return (pi.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE) == PermissionInfo.PROTECTION_DANGEROUS;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
