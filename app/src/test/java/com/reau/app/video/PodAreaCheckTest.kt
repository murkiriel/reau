package com.reau.app.video

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.PodAreaStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The surface the full screen really got against the area the margin was made for, and the area kept for the next Ligar. */
class PodAreaCheckTest {
    private val upright = PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)) // area 1080x2320
    private val side = PodVideoPlan.plan(PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0), orientation = PodOrientation.DEG_90) // area 2320x1080

    @Test
    fun `the area asked for, give or take four pixels, is the same`() {
        assertEquals(PodAreaCheck.Verdict.Same, PodAreaCheck.check(upright, 1080, 2320))
        assertEquals(PodAreaCheck.Verdict.Same, PodAreaCheck.check(upright, 1084, 2316))
        assertEquals(PodAreaCheck.Verdict.Different(1085, 2320), PodAreaCheck.check(upright, 1085, 2320))
        assertEquals(PodAreaCheck.Verdict.Different(1080, 2315), PodAreaCheck.check(upright, 1080, 2315))
        assertEquals(PodAreaCheck.Verdict.Different(1080, 2400), PodAreaCheck.check(upright, 1080, 2400))
    }

    @Test
    fun `a surface of the other way round is the phone still turning, and says nothing`() {
        assertEquals(PodAreaCheck.Verdict.Same, PodAreaCheck.check(upright, 2400, 1080))
        assertEquals(PodAreaCheck.Verdict.Same, PodAreaCheck.check(side, 1080, 2400))
        assertEquals(PodAreaCheck.Verdict.Different(2200, 1080), PodAreaCheck.check(side, 2200, 1080))
        assertEquals(PodAreaCheck.Verdict.Same, PodAreaCheck.check(upright, 0, 0))
    }

    @Test
    fun `the area is kept for the phone upright and on its side apart, and nothing nonsensical is kept`() {
        val store = PodAreaStore(KeystoreBackedPrefsTest.FakePrefs())
        assertNull(store.get(false))
        assertNull(store.get(true))
        store.put(false, 1080, 2200)
        store.put(true, 2200, 1080)
        assertEquals(1080 to 2200, store.get(false))
        assertEquals(2200 to 1080, store.get(true))
        store.put(false, 0, 100)
        store.put(false, 100, -1)
        assertEquals(1080 to 2200, store.get(false))
    }

    @Test
    fun `an area with a side missing in the file is no area`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        prefs.edit().putInt("area_upright_w", 1080).putInt("area_upright_h", 0).putInt("area_landscape_w", 0).putInt("area_landscape_h", 1080).apply()
        val store = PodAreaStore(prefs)
        assertNull(store.get(false))
        assertNull(store.get(true))
    }
}
