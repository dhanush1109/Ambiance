package com.ambiance.hycross

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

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
 * does, which takes the PC (tools/install-for-car.ps1). [ready] and [failed] say which it turned out to be.
 */
object CarInstall {
    private const val PLAY = "com.android.vending"
    private const val TRIED = "triedAt"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("ambiance_car_install", Context.MODE_PRIVATE)

    /** As Android Auto reads it: who asked for the install and, if that was the phone's installer, who it names. */
    @JvmStatic
    fun ready(ctx: Context): Boolean {
        val pm = ctx.packageManager
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return PLAY == pm.getInstallerPackageName(ctx.packageName)
        return try {
            val s = pm.getInstallSourceInfo(ctx.packageName)
            val by = s.initiatingPackageName
            PLAY == if (by == "com.google.android.packageinstaller") s.installingPackageName else by
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** This phone installed it again on asking, and still did not keep the record. */
    @JvmStatic
    fun failed(ctx: Context): Boolean {
        val tried = prefs(ctx).getLong(TRIED, 0L)
        val installed = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime } catch (_: PackageManager.NameNotFoundException) { 0L }
        // an install within ten minutes of asking was the one asked for; a later one is an update
        return !ready(ctx) && tried > 0L && installed > tried && installed - tried < 10 * 60_000L
    }

    /** Android's own screen where Ambiance may be allowed to ask for installs; null when it is already. */
    @JvmStatic
    fun allowance(ctx: Context): Intent? =
        if (ctx.packageManager.canRequestPackageInstalls()) null
        else Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))

    /** The phone's installer, on Ambiance's own APK. Copies some 20 MB first: not on the main thread. */
    @JvmStatic
    @Throws(IOException::class)
    fun prepare(ctx: Context): Intent {
        val dir = File(ctx.cacheDir, "car-install")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder")
        val copy = File(dir, "Ambiance.apk")
        File(ctx.applicationInfo.sourceDir).copyTo(copy, overwrite = true, bufferSize = 1 shl 16)
        val apk = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", copy)
        prefs(ctx).edit().putLong(TRIED, System.currentTimeMillis()).commit() // the install ends this process
        @Suppress("DEPRECATION") // ACTION_INSTALL_PACKAGE is the one that takes the installer's name
        val open = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(apk, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, PLAY)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            .putExtra(Intent.EXTRA_REFERRER_NAME, "android-app://$PLAY")
        // the phone's own installer: another installer app would put its own name on it
        ctx.packageManager.queryIntentActivities(open, 0)
            .firstOrNull { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            ?.let { open.setPackage(it.activityInfo.packageName) }
        return open
    }
}
