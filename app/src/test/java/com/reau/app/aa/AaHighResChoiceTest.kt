package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaHighResChoiceTest {
    private var wanted = true
    private var nowMs = 0L
    private val said = mutableListOf<String>()
    private val choice = AaHighResChoice({ wanted }, { nowMs }) { said += it }
    private val dash = AaConfig(density = 180)

    private fun session(lastsMs: Long = 8_000) {
        choice.begin(dash)
        choice.opened()
        nowMs += lastsMs
        choice.ended()
    }

    @Test
    fun `the switch is looked at when each session begins, and only the dash's size asks`() {
        wanted = false
        assertFalse(choice.begin(dash))
        assertTrue(said.isEmpty())
        wanted = true
        assertTrue(choice.begin(dash))
        assertEquals("aa high res: asking 1280x720, margins 80x0, density 270 (settings: margins 0x0, density 180)", said.single())
        assertFalse(choice.begin(dash.copy(video = AaVideoSize.PORTRAIT_720X1280)))
        assertFalse(choice.begin(dash.copy(video = AaVideoSize.LANDSCAPE_1280X720)))
    }

    @Test
    fun `the picture asked for is taken, and nothing later refuses it`() {
        choice.begin(dash)
        choice.opened()
        assertFalse(choice.picture(1280, 720))
        assertTrue("said what arrived", "Android Auto's picture is 1280x720" in said.last())
        assertFalse("Android Auto pausing is no refusal", choice.silent())
        repeat(5) { session(lastsMs = 100) }
        assertTrue(choice.begin(dash))
        assertFalse(choice.refused)
    }

    @Test
    fun `a picture of another size ends the session, and the projection goes on in 800x480`() {
        choice.begin(dash)
        choice.opened()
        assertTrue(choice.picture(800, 480))
        assertTrue(choice.refused)
        choice.ended()
        assertFalse(choice.begin(dash))
        assertFalse("and a picture of the next session ends nothing", choice.picture(800, 480))
    }

    @Test
    fun `a session open with no picture is refused at once, only one that asked`() {
        wanted = false
        choice.begin(dash)
        choice.opened()
        assertFalse(choice.silent())
        choice.ended()
        wanted = true
        choice.begin(dash)
        choice.opened()
        assertTrue(choice.silent())
        assertFalse("once", choice.silent())
        assertFalse(choice.begin(dash))
    }

    @Test
    fun `three sessions that end with no picture are a refusal, two are not`() {
        repeat(2) { session() }
        assertFalse(choice.refused)
        session()
        assertTrue(choice.refused)
        assertFalse(choice.begin(dash))
    }

    @Test
    fun `sessions REau ends itself do not count`() {
        repeat(4) {
            choice.begin(dash)
            choice.opened()
            choice.stopAsked()
            nowMs += 8_000
            choice.ended()
        }
        assertFalse(choice.refused)
    }
}
