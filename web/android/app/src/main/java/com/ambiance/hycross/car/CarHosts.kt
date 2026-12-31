package com.ambiance.hycross.car

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.car.app.validation.HostValidator
import java.security.MessageDigest

/** Who may show Ambiance on a car's screen ([AmbianceCarAppService]). */
object CarHosts {
    const val ANDROID_AUTO = "com.google.android.projection.gearhead"

    /**
     * Google's, by the car library's list; and this phone's own Android Auto under whatever key it has today. The list only
     * knows the keys of its own time: with the next one Ambiance would be gone from the car, without a word. Nobody can
     * take that place: it belongs to the phone's system, and Android gives its name to no other app.
     */
    @JvmStatic
    fun validator(ctx: Context): HostValidator {
        val hosts = HostValidator.Builder(ctx).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
        for (key in keysOfSystemApp(ctx, ANDROID_AUTO)) hosts.addAllowedHost(ANDROID_AUTO, key)
        return hosts.build()
    }

    /** The certificates of an app that came with the phone, as the list has them; none for any other app. */
    fun keysOfSystemApp(ctx: Context, name: String): List<String> {
        if (Build.VERSION.SDK_INT < 28) return emptyList()
        val app = try { ctx.packageManager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES) } catch (_: PackageManager.NameNotFoundException) { return emptyList() }
        if ((app.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM == 0) return emptyList()
        return app.signingInfo?.signingCertificateHistory.orEmpty().map { digest(it.toByteArray()) }
    }

    /** SHA-256, 64 small letters and digits. */
    fun digest(certificate: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
}
