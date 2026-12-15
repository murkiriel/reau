package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.video.PodLandscapeSize
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The Tripper Pod's "Android Auto size" for the phone on its side (the owner's decision of 14/12/2026): normal by default, its own key, and apart from the dash's density and the pod's own number. */
class PodLandscapeSizeSettingTest {
    @Test
    fun `normal by default, in the class and in an empty store, and a release keeps the choice`() {
        assertEquals(PodLandscapeSize.NORMAL, REauSettings().podLandscapeSize)
        assertEquals(PodLandscapeSize.NORMAL, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podLandscapeSize)
        assertEquals(PodLandscapeSize.LARGE, REauSettings(podLandscapeSize = PodLandscapeSize.LARGE).sanitized(debugBuild = false).podLandscapeSize)
        assertEquals(PodLandscapeSize.LARGER, REauSettings(podLandscapeSize = PodLandscapeSize.LARGER).sanitized(debugBuild = true).podLandscapeSize)
    }

    @Test
    fun `each size is stored by name under its own key and read back, the other keys untouched`() {
        for (size in PodLandscapeSize.entries) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs).save(REauSettings(podLandscapeSize = size, podDensity = 150, podOrientation = PodOrientation.DEG_270, density = 220))
            assertEquals(size.name, prefs.map["pod_landscape_size"])
            val back = SettingsStore(prefs).load()
            assertEquals(size, back.podLandscapeSize)
            assertEquals(150, back.podDensity)
            assertEquals(PodOrientation.DEG_270, back.podOrientation)
            assertEquals(220, back.density)
        }
    }

    @Test
    fun `a store from before the option, or with a value that is none of the sizes, reads normal and keeps the rest`() {
        val old = KeystoreBackedPrefsTest.FakePrefs()
        old.edit().putInt("pod_density", 126).putInt("pod_orientation", 90).apply()
        val back = SettingsStore(old).load()
        assertEquals(PodLandscapeSize.NORMAL, back.podLandscapeSize)
        assertEquals(126, back.podDensity)
        assertEquals(PodOrientation.DEG_90, back.podOrientation)
        val odd = KeystoreBackedPrefsTest.FakePrefs()
        odd.edit().putString("pod_landscape_size", "HUGE").apply()
        assertEquals(PodLandscapeSize.NORMAL, SettingsStore(odd).load().podLandscapeSize)
    }

    @Test
    fun `it is not said in the settings line, the pod's video line says where the density came from`() {
        val line = SettingsInUse.line(REauSettings(podLandscapeSize = PodLandscapeSize.LARGER))
        assertFalse(line, "podLandscapeSize" in line)
    }
}
