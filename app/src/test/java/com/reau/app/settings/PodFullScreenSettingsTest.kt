package com.reau.app.settings

import com.reau.app.aa.PodTouchOffset
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The Pod's full-screen orientation (a fixed choice of four positions) and the debug build's test key of the finger's offset: their defaults, their own keys, and what a release does with them. */
class PodFullScreenSettingsTest {
    @Test
    fun `upright and no offset by default, in the class and in the store`() {
        assertEquals(PodOrientation.DEG_0, REauSettings().podOrientation)
        assertEquals(PodTouchOffset.NO_OFFSET, REauSettings().podTouchOffset)
        assertEquals(PodOrientation.DEG_0, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podOrientation)
        assertEquals(PodTouchOffset.NO_OFFSET, SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().podTouchOffset)
    }

    @Test
    fun `each position is stored as its degrees under its own key and read back, and so is the offset`() {
        for (o in PodOrientation.entries) {
            val prefs = KeystoreBackedPrefsTest.FakePrefs()
            SettingsStore(prefs).save(REauSettings(podOrientation = o, podTouchOffset = PodTouchOffset.CENTER_OFFSET, density = 220))
            assertEquals(o.degrees, prefs.map["pod_orientation"])
            assertEquals("CENTER_OFFSET", prefs.map["pod_touch_offset"])
            val back = SettingsStore(prefs).load()
            assertEquals(o, back.podOrientation)
            assertEquals(PodTouchOffset.CENTER_OFFSET, back.podTouchOffset)
            assertEquals("the dash's own density is not touched", 220, back.density)
        }
    }

    @Test
    fun `a stored value that is none of the choices is the default`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putInt("pod_orientation", 100).putString("pod_touch_offset", "SOMEWHERE").apply()
        val back = SettingsStore(prefs).load()
        assertEquals(PodOrientation.DEG_0, back.podOrientation)
        assertEquals(PodTouchOffset.NO_OFFSET, back.podTouchOffset)
    }

    @Test
    fun `the offset key is a debug build's - a release always has the default, a debug build has the rider's`() {
        val centre = REauSettings(podTouchOffset = PodTouchOffset.CENTER_OFFSET)
        assertEquals(PodTouchOffset.CENTER_OFFSET, centre.podTouchOffsetInUse(debugBuild = true))
        assertEquals(PodTouchOffset.NO_OFFSET, centre.podTouchOffsetInUse(debugBuild = false))
        assertEquals(PodTouchOffset.CENTER_OFFSET, centre.sanitized(debugBuild = true).podTouchOffset)
        assertEquals(PodTouchOffset.NO_OFFSET, centre.sanitized(debugBuild = false).podTouchOffset)
    }

    @Test
    fun `neither is said in the settings line, the pod's own video line says the position`() {
        val line = SettingsInUse.line(REauSettings(podOrientation = PodOrientation.DEG_90, podTouchOffset = PodTouchOffset.CENTER_OFFSET))
        assertFalse(line, "podOrientation" in line || "podTouchOffset" in line)
    }

    @Test
    fun `the offset as it is saved now is read alone, with no load of the rest, in the debug build's reading`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        val store = SettingsStore(prefs)
        assertEquals(PodTouchOffset.NO_OFFSET, store.podTouchOffsetNow(debugBuild = true))
        store.save(REauSettings(podTouchOffset = PodTouchOffset.CENTER_OFFSET))
        assertEquals("what was saved a moment ago counts now", PodTouchOffset.CENTER_OFFSET, store.podTouchOffsetNow(debugBuild = true))
        assertEquals("a release has the default", PodTouchOffset.NO_OFFSET, store.podTouchOffsetNow(debugBuild = false))
        store.save(REauSettings(podTouchOffset = PodTouchOffset.NO_OFFSET))
        assertEquals(PodTouchOffset.NO_OFFSET, store.podTouchOffsetNow(debugBuild = true))
        prefs.edit().putString("pod_touch_offset", "SOMEWHERE").apply()
        assertEquals(PodTouchOffset.DEFAULT, store.podTouchOffsetNow(debugBuild = true))
    }
}
