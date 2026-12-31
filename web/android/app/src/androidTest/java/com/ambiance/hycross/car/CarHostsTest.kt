package com.ambiance.hycross.car

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.car.app.HostInfo
import androidx.car.app.validation.HostValidator
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The strict check of a release build, on a real Android: the phone's own Android Auto gets in, nobody else does. */
@RunWith(AndroidJUnit4::class)
class CarHostsTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm = ctx.packageManager
    private fun uid(name: String) = pm.getPackageUid(name, 0)

    @Test fun thePhonesOwnAndroidAutoIsLetInUnderItsKeyOfToday() {
        val keys = CarHosts.keysOfSystemApp(ctx, CarHosts.ANDROID_AUTO)
        Log.i("CarHostsTest", "Android Auto here: ${pm.getPackageInfo(CarHosts.ANDROID_AUTO, 0).versionName}, keys $keys")
        assertTrue("Android Auto is part of this phone and can be seen", keys.isNotEmpty())
        val v = CarHosts.validator(ctx)
        assertTrue(v.allowedHosts[CarHosts.ANDROID_AUTO]!!.containsAll(keys))
        val androidAuto = HostInfo(CarHosts.ANDROID_AUTO, uid(CarHosts.ANDROID_AUTO))
        assertTrue(v.isValidHost(androidAuto))
        // by its own key alone: the library's list may know another of its keys, and would hide that this does not work
        val alone = HostValidator.Builder(ctx).apply { addAllowedHost(CarHosts.ANDROID_AUTO, keys.last()) }.build()
        assertTrue(alone.isValidHost(androidAuto))
    }

    @Test fun anotherAppIsNot() {
        val other = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).first {
            it.packageName != ctx.packageName && it.packageName != CarHosts.ANDROID_AUTO && it.applicationInfo!!.uid >= 10_000 &&
                it.requestedPermissions?.contains("android.car.permission.TEMPLATE_RENDERER") != true
        }
        assertFalse(other.packageName, CarHosts.validator(ctx).isValidHost(HostInfo(other.packageName, other.applicationInfo!!.uid)))
    }

    @Test fun anAppThatDidNotComeWithThePhoneHasNoKeysHere() = assertEquals(emptyList<String>(), CarHosts.keysOfSystemApp(ctx, ctx.packageName))
}
