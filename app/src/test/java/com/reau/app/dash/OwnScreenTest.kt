package com.reau.app.dash

import android.view.Display
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The `screen=` of the Wi-Fi lines is the phone's own display: with Android Auto's virtual display up, `isInteractive` said on for a screen that was off. */
class OwnScreenTest {
    @Test
    fun `only a lit display is on, dozing and off are off`() {
        assertEquals(true, OwnScreen.of { Display.STATE_ON })
        assertEquals(false, OwnScreen.of { Display.STATE_OFF })
        assertEquals(false, OwnScreen.of { Display.STATE_DOZE })
    }

    @Test
    fun `what Android does not say stays unknown`() {
        assertNull(OwnScreen.of { Display.STATE_UNKNOWN })
        assertNull(OwnScreen.of { error("no display") })
    }

    @Test
    fun `the heartbeat's reading and the line of a lost link ask the default display`() {
        val dir = "src/main/java/com/reau/app/dash/"
        val probe = File(dir + "PhoneLinkProbe.kt").readText()
        assertTrue("screenOn = OwnScreen.on(app)," in probe)
        assertTrue("getDisplay(Display.DEFAULT_DISPLAY).state" in probe)
        val lost = File(dir + "DashWifiManager.kt").readText().substringAfter("private fun linkLost(").substringBefore("PhoneSide.now(context)")
        assertTrue(lost, "val screenOn = OwnScreen.on(context)\n" in lost && "isInteractive" !in lost)
    }
}
