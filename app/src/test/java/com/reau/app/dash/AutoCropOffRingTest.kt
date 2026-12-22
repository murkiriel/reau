package com.reau.app.dash

import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreenWatch
import com.reau.app.settings.FixedCrop
import com.reau.app.settings.REauSettings
import com.reau.app.video.PictureLook
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * With the automatic crop off the maneuver ring behaves as on the map, whatever the tab: with the ring's switch off (the default) a ring
 * hidden with "Others" chosen never came back, and the dash stops passing the map mode's buttons on while it is hidden.
 */
class AutoCropOffRingTest {
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope).apply { maneuverCircleEnabled = false }
    private val watch = AaScreenWatch {}

    @After
    fun tearDown() = scope.cancel()

    private fun shownAfter(code: Int): Boolean {
        session.ringAfterPress(code)
        // A second press of the same mode changes nothing; the glyph says where the ring is.
        return glyph() != com.reau.app.dash.protocol.DashCommands.NAV_MANEUVER_NONE
    }

    private fun glyph(): Int {
        val pkt = session.routeCardNow()
        var i = 17
        while (i + 4 <= pkt.size) {
            val len = ((pkt[i + 2].toInt() and 0xFF) shl 8) or (pkt[i + 3].toInt() and 0xFF)
            if ((pkt[i].toInt() and 0xFF) == 5 && (pkt[i + 1].toInt() and 0xFF) == 0x02) return pkt[i + 4].toInt() and 0xFF
            i += 4 + len
        }
        error("no glyph in the route card")
    }

    @Test
    fun `off with Others chosen, the ring comes back and the map mode's buttons stay alive`() {
        (0..12).forEach { watch.look(PictureLook.Kind.APPS, 1_000 + it * 500L) }
        assertEquals(AaScreen.APPS, watch.screen.value)
        session.ringFollowsScreen(watch.screen.value)
        assertEquals(false, shownAfter(0x05))
        watch.pin(REauSettings(autoCrop = false, fixedCrop = FixedCrop.APPS).pinnedScreen)
        session.ringFollowsScreen(watch.screen.value)
        assertTrue("shown, as on the map", glyph() != com.reau.app.dash.protocol.DashCommands.NAV_MANEUVER_NONE)
        assertEquals("a media mode press hides it", false, shownAfter(0x05))
        assertEquals("and the middle of the map mode brings it back", true, shownAfter(0x18))
        assertEquals(false, shownAfter(0x18))
        assertEquals(true, shownAfter(0x13))
    }
}
