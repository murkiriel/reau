package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether opening Android Auto's settings left a screen of it in front ([AaWake.leftAScreen]): what the wake tells its gate, so the pod asks REau back only then. */
class AndroidAutoLeftAScreenTest {
    private var calls = 0

    private fun left(installed: Boolean, found: AndroidAuto.Opened) = AaWake.leftAScreen(installed) { calls++; found }

    @Test
    fun `its own settings or the system's page of the app left a screen`() {
        assertTrue(left(installed = true, found = AndroidAuto.Opened.ANDROID_AUTO_SETTINGS))
        assertTrue(left(installed = true, found = AndroidAuto.Opened.APP_DETAILS))
    }

    @Test
    fun `nothing opened left no screen`() {
        assertFalse(left(installed = true, found = AndroidAuto.Opened.NOTHING))
    }

    @Test
    fun `without Android Auto nothing is tried and no screen is left`() {
        assertFalse(left(installed = false, found = AndroidAuto.Opened.ANDROID_AUTO_SETTINGS))
        assertEquals("the settings are not even asked for", 0, calls)
    }
}
