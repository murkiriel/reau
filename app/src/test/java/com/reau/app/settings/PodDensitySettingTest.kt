package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Tripper Pod mode's own density ("podDensity", the owner's decision D4 of 11/12/2026) and its internal option of the larger size: apart from the dash's density, stored under their own keys. */
class PodDensitySettingTest {
    @Test
    fun `automatic by default, in the class, in the store and after sanitizing`() {
        assertEquals(0, REauSettings().podDensity)
        assertEquals(0, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podDensity)
        assertEquals(0, REauSettings().sanitized(debugBuild = true).podDensity)
        assertFalse(REauSettings().podHighRes)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podHighRes)
    }

    @Test
    fun `a number from 100 to 320 is the rider's own and anything else is automatic again`() {
        for (ok in listOf(100, 126, 157, 190, 320)) assertEquals(ok, REauSettings.allowedPodDensity(ok))
        for (not in listOf(-1, 1, 99, 321, 1000)) assertEquals("$not", 0, REauSettings.allowedPodDensity(not))
        assertEquals(0, REauSettings.allowedPodDensity(0))
        assertEquals(140, REauSettings(podDensity = 140).sanitized(debugBuild = true).podDensity)
        assertEquals(0, REauSettings(podDensity = 50).sanitized(debugBuild = true).podDensity)
        assertEquals(100, REauSettings.POD_DENSITY_MIN)
        assertEquals(320, REauSettings.POD_DENSITY_MAX)
    }

    @Test
    fun `they are stored under their own keys, read back and kept by a later save, apart from the dash's density`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        SettingsStore(prefs).save(REauSettings(podDensity = 150, podHighRes = true, density = 220))
        assertEquals(150, prefs.map["pod_density"])
        assertEquals(true, prefs.map["pod_high_res"])
        assertEquals(220, prefs.map["density"])
        val back = SettingsStore(prefs).load()
        assertEquals(150, back.podDensity)
        assertTrue(back.podHighRes)
        assertEquals(220, back.density)
        SettingsStore(prefs).save(back.copy(marginW = 10))
        assertEquals(150, SettingsStore(prefs).load().podDensity)
    }

    @Test
    fun `the dash's line of the settings in use is as it was, the pod's line says the video asked`() {
        val line = SettingsInUse.line(REauSettings(podDensity = 150, podHighRes = true))
        assertFalse(line, "podDensity" in line || "podHighRes" in line)
        assertEquals(SettingsInUse.line(REauSettings()), line)
    }

    @Test
    fun `the dash's density is still one of 180, 200 and 220`() {
        assertEquals(listOf(180, 200, 220), REauSettings.DENSITIES)
        assertEquals(180, REauSettings.allowedDensity(150))
    }
}
