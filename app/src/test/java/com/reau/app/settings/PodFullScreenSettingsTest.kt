package com.reau.app.settings

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The Pod's full-screen orientation (a fixed choice of four positions): its default, its own key, and what a release does with it. The finger's offset key was taken out (17/12/2026): the touch is fixed. */
class PodFullScreenSettingsTest {
    @Test
    fun `upright by default, in the class and in the store`() {
        assertEquals(PodOrientation.DEG_0, REauSettings().podOrientation)
        assertEquals(PodOrientation.DEG_0, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podOrientation)
    }

    @Test
    fun `each position is stored as its degrees under its own key and read back`() {
        for (o in PodOrientation.entries) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs).save(REauSettings(podOrientation = o, density = 220))
            assertEquals(o.degrees, prefs.map["pod_orientation"])
            assertFalse("no key of the finger's offset is written any more", prefs.map.containsKey("pod_touch_offset"))
            val back = SettingsStore(prefs).load()
            assertEquals(o, back.podOrientation)
            assertEquals("the dash's own density is not touched", 220, back.density)
        }
    }

    @Test
    fun `a stored value that is none of the choices is the default, and the finger's offset an old install saved is let go`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putInt("pod_orientation", 100).putString("pod_touch_offset", "CENTER_OFFSET").apply()
        val back = SettingsStore(prefs).load()
        assertEquals(PodOrientation.DEG_0, back.podOrientation)
        SettingsStore(prefs).save(back)
        assertFalse(prefs.map.containsKey("pod_touch_offset"))
    }

    @Test
    fun `the position is not said in the settings line, the pod's own video line says it`() {
        val line = SettingsInUse.line(REauSettings(podOrientation = PodOrientation.DEG_90))
        assertFalse(line, "podOrientation" in line || "podTouchOffset" in line)
    }
}
