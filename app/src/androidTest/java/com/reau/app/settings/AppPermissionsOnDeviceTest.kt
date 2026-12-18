package com.reau.app.settings

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.pod.PodPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The permissions page lists what Android says the INSTALLED app asks for (the merged manifest, libraries included):
 * every one of them has REau's own explanation but the internal receiver permission AndroidX adds, which gets the
 * library text. A permission added later without an explanation fails here.
 */
@RunWith(AndroidJUnit4::class)
class AppPermissionsOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun everyPermissionTheInstalledAppAsksForIsExplained() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val requested = info.requestedPermissions.orEmpty().toList()
        assertTrue("Android lists them: $requested", requested.size >= 15)
        val library = requested.filter { AppPermissions.explain(it).kind == AppPermissions.Kind.LIBRARY }
        assertEquals("only AndroidX's receiver permission is a library's", listOf("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"), library)
        val location = listOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION")
        val merged = if (requested.containsAll(location)) 1 else 0
        // The Tripper Pod test's Bluetooth permissions (a debug build declares them) are listed only with the Pod's switch on: with it off the page has none of them, with it on the two of Android 12 are one row.
        val bluetooth = listOf(PodPermissions.SCAN, PodPermissions.CONNECT, PodPermissions.LEGACY, PodPermissions.LEGACY_ADMIN)
        val declared = requested.distinct().count { it in bluetooth }
        val nearbyMerged = if (requested.containsAll(listOf(PodPermissions.SCAN, PodPermissions.CONNECT))) 1 else 0
        val off = AppPermissions.rows(requested, { true }, batteryExempt = true)
        assertEquals("each once, the two location ones as one, none of the Pod's Bluetooth ones, plus the battery exemption", requested.distinct().size - merged - declared + 1, off.size)
        val on = AppPermissions.rows(requested, { true }, batteryExempt = true, podOn = true)
        assertEquals("with the Pod on: the two nearby ones as one", requested.distinct().size - merged - nearbyMerged + 1, on.size)
    }
}
