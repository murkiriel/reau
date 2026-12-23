package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the side bar and its net read: both switches on and Android Auto 18.3 or newer, as last read. */
class BarChoiceTest {
    private var installed: String? = "18.3.1"
    private var asked = 0
    private val choice = BarChoice {
        asked++
        installed
    }

    @Test
    fun `nothing before the version is read, and the phone is asked only when it is`() {
        assertFalse(choice.on(autoCrop = true, chosen = true))
        assertEquals(0, asked)
        choice.read()
        repeat(100) { assertTrue(choice.on(autoCrop = true, chosen = true)) }
        choice.line(autoCrop = true, chosen = true)
        assertEquals(1, asked)
    }

    @Test
    fun `each switch off turns it off at once`() {
        choice.read()
        assertFalse(choice.on(autoCrop = false, chosen = true))
        assertFalse(choice.on(autoCrop = true, chosen = false))
        assertFalse(choice.on(autoCrop = false, chosen = false))
    }

    @Test
    fun `the answer holds until the next session, which sees an update of Android Auto`() {
        installed = "18.2"
        choice.read()
        installed = "18.3"
        assertFalse(choice.on(autoCrop = true, chosen = true))
        choice.read()
        assertTrue(choice.on(autoCrop = true, chosen = true))
        installed = null
        choice.read()
        assertFalse(choice.on(autoCrop = true, chosen = true))
    }

    @Test
    fun `an error asking is an unknown version, and forgets the one before`() {
        var fail = false
        val failing = BarChoice { if (fail) throw SecurityException("no") else "18.3" }
        failing.read()
        assertTrue(failing.on(autoCrop = true, chosen = true))
        fail = true
        failing.read()
        assertFalse(failing.on(autoCrop = true, chosen = true))
        assertTrue("Android Auto unknown," in failing.line(autoCrop = true, chosen = true))
    }

    @Test
    fun `the session's line says the version, the net and whether the bar has a say`() {
        choice.read()
        assertEquals(
            "aa-screen: Android Auto 18.3.1, the side bar has a say (where it says not a map, its net ${ScreenNetBar.MODEL} reads; where it is not recognised, the net of before)",
            choice.line(autoCrop = true, chosen = true),
        )
        assertEquals(
            "aa-screen: Android Auto 18.3.1, the net of before reads the picture, the side bar has no say (switched off)",
            choice.line(autoCrop = true, chosen = false),
        )
        assertEquals(
            "aa-screen: Android Auto 18.3.1, the picture is not read (automatic crop off), the side bar has no say",
            choice.line(autoCrop = false, chosen = true),
        )
        installed = "17.9"
        choice.read()
        assertEquals(
            "aa-screen: Android Auto 17.9, the net of before reads the picture, the side bar has no say (Android Auto under 18.3 or unknown)",
            choice.line(autoCrop = true, chosen = true),
        )
        installed = "x".repeat(200)
        choice.read()
        assertTrue(choice.line(autoCrop = true, chosen = true).length < 200)
    }
}
