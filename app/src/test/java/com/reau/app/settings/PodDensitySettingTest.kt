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
        assertEquals(0, REauSettings().podResolution)
        assertEquals(0, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podResolution)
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
        SettingsStore(prefs).save(REauSettings(podDensity = 150, podResolution = 1080, density = 220))
        assertEquals(150, prefs.map["pod_density"])
        assertEquals(1080, prefs.map["pod_resolution"])
        assertEquals(220, prefs.map["density"])
        val back = SettingsStore(prefs).load()
        assertEquals(150, back.podDensity)
        assertEquals(1080, back.podResolution)
        assertEquals(220, back.density)
        SettingsStore(prefs).save(back.copy(marginW = 10))
        assertEquals(150, SettingsStore(prefs).load().podDensity)
    }

    @Test
    fun `the dash's line of the settings in use is as it was, the pod's line says the video asked`() {
        val line = SettingsInUse.line(REauSettings(podDensity = 150, podResolution = 1080))
        assertFalse(line, "podDensity" in line || "podResolution" in line)
        assertEquals(SettingsInUse.line(REauSettings()), line)
    }

    @Test
    fun `the dash's density is still one of 180, 200 and 220`() {
        assertEquals(listOf(180, 200, 220), REauSettings.DENSITIES)
        assertEquals(180, REauSettings.allowedDensity(150))
    }

    @Test
    fun `the resolution is automatic by default, 720 and 1080 are the rider's own, anything else is automatic again, and the old key is let go`() {
        for (ok in listOf(0, 720, 1080)) assertEquals(ok, REauSettings(podResolution = ok).sanitized(debugBuild = true).podResolution)
        for (not in listOf(-1, 1, 480, 721, 1440, 4000)) assertEquals("$not", 0, REauSettings(podResolution = not).sanitized(debugBuild = true).podResolution)
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putBoolean("pod_high_res", true).apply()
        assertEquals("the old yes-or-no key is not read: it said 'no' for everybody by default", 0, SettingsStore(prefs).load().podResolution)
    }
}
