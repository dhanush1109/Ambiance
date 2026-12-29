package com.ambiance.hycross;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.core.content.FileProvider;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Makes Ambiance show in the car, from the phone alone.
 *
 * In a real car Android Auto shows an app with its own car screen only if the phone's installer
 * installed it with Google Play named as its source. One opened from a file, or installed over USB,
 * is hidden without a word ("Unknown sources" does not cover this kind of app, and the Desktop Head
 * Unit skips the check). So this hands Ambiance's own APK back to the phone's installer, naming
 * Google Play: the same app over itself, with everything saved in it kept.
 *
 * Which phones honour the name depends on Android: 17 does when an app asks (seen on a Galaxy
 * SM-S948B, 2026-12-26, where the shell's request was the one ignored); 14 to 16 only when the shell
 * does, which takes the PC (tools/install-for-car.ps1). {@link #state} says which it turned out to be.
 */
@CapacitorPlugin(name = "CarInstall")
public class CarInstallPlugin extends Plugin {
    private static final String TAG = "AmbianceCarInstall";
    private static final String PLAY = "com.android.vending";
    private static final String PREFS = "ambiance_car_install";
    private static final String TRIED = "triedAt";

    /**
     * {ready, failed}: whether Android Auto will show Ambiance in a car, and whether this phone
     * installed it again on asking and still did not keep the record.
     */
    @PluginMethod
    public void state(PluginCall call) {
        Context ctx = getContext();
        boolean ready = ready(ctx);
        long tried = prefs(ctx).getLong(TRIED, 0L);
        long installed = 0L;
        try {
            installed = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException ignored) {
            // this app is certainly installed
        }
        // an install within ten minutes of asking was the one asked for; a later one is an update
        boolean ours = tried > 0L && installed > tried && installed - tried < 10 * 60_000L;
        JSObject out = new JSObject();
        out.put("ready", ready);
        out.put("failed", !ready && ours);
        call.resolve(out);
    }

    /**
     * Opens the phone's installer on Ambiance's own APK. {step}: "allow" when Android first has to
     * let Ambiance ask for installs (its settings screen opens), or "install".
     */
    @PluginMethod
    public void install(PluginCall call) {
        Context ctx = getContext();
        if (!ctx.getPackageManager().canRequestPackageInstalls()) {
            Intent allow = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.getPackageName()));
            try {
                getActivity().startActivity(allow);
                call.resolve(new JSObject().put("step", "allow"));
            } catch (ActivityNotFoundException e) {
                call.reject("Allow Ambiance to install apps in your phone's settings, then try again");
            }
            return;
        }
        new Thread(() -> {
            try {
                Uri apk = ownApk(ctx);
                Intent in = installer(ctx, apk);
                prefs(ctx).edit().putLong(TRIED, System.currentTimeMillis()).commit(); // the install ends this process
                getActivity().runOnUiThread(() -> {
                    try {
                        getActivity().startActivity(in);
                        call.resolve(new JSObject().put("step", "install"));
                    } catch (ActivityNotFoundException | SecurityException e) {
                        Log.w(TAG, "the installer did not open", e);
                        call.reject("This phone's installer did not open");
                    }
                });
            } catch (IOException e) {
                Log.w(TAG, "could not copy the app", e);
                call.reject("Not enough space to do this");
            }
        }, "car-install").start();
    }

    /** As Android Auto reads it: who asked for the install and, if that was the phone's installer, who it names. */
    static boolean ready(@NonNull Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return PLAY.equals(pm.getInstallerPackageName(ctx.getPackageName()));
        }
        try {
            InstallSourceInfo s = pm.getInstallSourceInfo(ctx.getPackageName());
            String by = s.getInitiatingPackageName();
            return PLAY.equals("com.google.android.packageinstaller".equals(by) ? s.getInstallingPackageName() : by);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** A copy of the APK this app runs from, where the installer may read it. */
    private static Uri ownApk(Context ctx) throws IOException {
        File dir = new File(ctx.getCacheDir(), "car-install");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
        File copy = new File(dir, "Ambiance.apk");
        try (InputStream in = new FileInputStream(ctx.getApplicationInfo().sourceDir);
             OutputStream out = new FileOutputStream(copy)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        }
        return FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", copy);
    }

    @SuppressWarnings("deprecation") // ACTION_INSTALL_PACKAGE is the one that takes the installer's name
    private static Intent installer(Context ctx, Uri apk) {
        Intent in = new Intent(Intent.ACTION_INSTALL_PACKAGE)
                .setDataAndType(apk, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, PLAY)
                .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                .putExtra(Intent.EXTRA_REFERRER_NAME, "android-app://" + PLAY);
        // the phone's own installer: another installer app would put its own name on it
        for (ResolveInfo r : ctx.getPackageManager().queryIntentActivities(in, 0)) {
            if ((r.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                in.setPackage(r.activityInfo.packageName);
                break;
            }
        }
        return in;
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
