package com.reau.app.aa

import com.reau.app.aa.JoystickBindings.Action
import com.reau.app.aa.JoystickBindings.Control
import com.reau.app.aa.JoystickBindings.Gesture
import com.reau.app.aa.JoystickBindings.Mode
import com.reau.app.aa.JoystickBindings.Slot
import com.reau.app.dash.protocol.DashButtonEvent
import com.reau.app.phone.CallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R32 (08/12/2026): the map mode's side that has a song's key waits 250 ms, as the music mode's side does, and is dropped if the map's centre comes meanwhile (the dash's
 * ghost: a side just before the centre; a song skipped cannot be taken back). The clock is the test's: every press and release gives its time.
 */
class JoystickMapHoldTest {
    private val left = DashButtonEvent.PrevTrack(0x0A)
    private val right = DashButtonEvent.NextTrack(0x09)
    private val mapLeft = DashButtonEvent.ZoomIn(0x14)
    private val mapRight = DashButtonEvent.ZoomOut(0x13)
    private val mapDown = DashButtonEvent.Unknown(0x15)
    private val mapCenter = DashButtonEvent.JoystickIn(0x18)
    private val mediaCenter = DashButtonEvent.PlayPause(0x05)

    private val next = AaCommand.Key(87)
    private val previous = AaCommand.Key(88)
    private val playPause = AaCommand.Key(85)

    private fun third() = JoystickMap(JoystickBindings.decode(JoystickProfile.MAP_ONLY_MEDIA.preset))

    @Test
    fun `a map side with a song's key sends nothing at the tap and goes 250 ms later, not before`() {
        val m = third()
        val press = m.press(mapRight, 10_000)
        assertTrue("the tap sends nothing", press.sent.isEmpty())
        assertEquals("the dash is told the action at once, as in the music mode", com.reau.app.dash.EchoLabel.NEXT_SONG, press.echo)
        assertEquals(10_250L, m.heldDueMs())
        assertNull("at 249 ms it is not due", m.release(10_249))
        assertEquals(listOf(next), m.release(10_250)?.sent)
        assertNull("sent once", m.release(10_300))
        assertNull(m.heldDueMs())
    }

    @Test
    fun `the left is the previous song, held the same`() {
        val m = third()
        assertTrue(m.press(mapLeft, 5_000).sent.isEmpty())
        assertEquals(listOf(previous), m.release(5_250)?.sent)
    }

    @Test
    fun `the map's centre is the dash's own, so a side up to 249 ms before it is the ghost and is dropped, even under 150 ms where a rider's centre would otherwise be ignored`() {
        for (gap in listOf(1L, 111L, 150L, 202L, 249L)) {
            val m = third()
            m.press(mapRight, 100_000)
            val press = m.press(mapCenter, 100_000 + gap)
            assertTrue("gap $gap: nothing is sent", press.sent.isEmpty())
            assertTrue("gap $gap: ${press.lines}", press.lines.any { it.contains("right dropped as the dash's ghost") && it.contains("$gap ms") })
            assertNull("gap $gap: nothing is left to send", m.heldDueMs())
            assertNull(m.release(101_000))
        }
    }

    @Test
    fun `the left ghost is dropped too`() {
        val m = third()
        m.press(mapLeft, 1_000)
        val press = m.press(mapCenter, 1_100)
        assertTrue(press.sent.isEmpty())
        assertTrue(press.lines.toString(), press.lines.any { it.contains("left dropped as the dash's ghost") })
        assertNull(m.release(2_000))
    }

    @Test
    fun `a rider's own tap is taken - the side goes after the wait, and a centre pressed later is the centre's own`() {
        val m = third()
        m.press(mapRight, 10_000)
        assertEquals(listOf(next), m.release(10_250)?.sent)
        val centre = m.press(mapCenter, 10_600)
        assertTrue("the map's centre sends nothing: it puts the dash in its media mode", centre.sent.isEmpty())
        assertFalse(centre.lines.toString(), centre.lines.any { it.contains("ghost") })
    }

    @Test
    fun `a centre at exactly 250 ms finds the side already due - the song goes, as the rider meant`() {
        val m = third()
        m.press(mapRight, 10_000)
        val press = m.press(mapCenter, 10_250)
        assertEquals(listOf(next), press.sent)
        assertNull(m.heldDueMs())
    }

    @Test
    fun `a centre with no side before it sends nothing and drops nothing`() {
        val m = third()
        val press = m.press(mapCenter, 10_000)
        assertTrue(press.sent.isEmpty())
        assertFalse(press.lines.toString(), press.lines.any { it.contains("ghost") })
        assertNull(m.heldDueMs())
    }

    @Test
    fun `a second side while one is held sends the first at once and holds the second`() {
        val m = third()
        m.press(mapRight, 10_000)
        val press = m.press(mapLeft, 10_100)
        assertEquals(listOf(next), press.sent)
        assertEquals(10_350L, m.heldDueMs())
        assertEquals(listOf(previous), m.release(10_350)?.sent)
    }

    @Test
    fun `the map's down is no side - play-pause goes at once, and a down right after a side is still the one gesture`() {
        val m = third()
        assertEquals(listOf(playPause), m.press(mapDown, 10_000).sent)
        assertNull(m.heldDueMs())
        val side = third()
        side.press(mapRight, 20_000)
        val down = side.press(mapDown, 20_100)
        assertTrue("a down within the side's gesture is not a tap", down.sent.isEmpty())
        assertEquals("and the side still goes", listOf(next), side.release(20_250)?.sent)
    }

    @Test
    fun `a map side with an action that is no song's goes at once, as always`() {
        val full = JoystickMap(JoystickBindings.decode(JoystickProfile.FULL.preset))
        assertEquals(listOf(AaCommand.PanelZoom(-1)), full.press(mapLeft, 10_000).sent)
        assertNull(full.heldDueMs())
        assertEquals(listOf(AaCommand.PanelZoom(1)), full.press(mapRight, 20_000).sent)
        assertNull(full.heldDueMs())
        val confirm = JoystickMap(JoystickBindings.DEFAULT.with(Slot(Mode.MAP, Control.RIGHT, Gesture.ONCE), Action.CONFIRM))
        assertEquals(listOf(AaCommand.Key(23)), confirm.press(mapRight, 10_000).sent)
        assertNull(confirm.heldDueMs())
        val volume = JoystickMap(JoystickBindings.DEFAULT.with(Slot(Mode.MAP, Control.RIGHT, Gesture.ONCE), Action.VOLUME_UP))
        assertEquals(listOf(AaCommand.Volume(1)), volume.press(mapRight, 10_000).sent)
        assertNull(volume.heldDueMs())
    }

    @Test
    fun `play-pause on a map side is held too, and so is any of the three song keys on either side`() {
        for (action in listOf(Action.PLAY_PAUSE, Action.NEXT_SONG, Action.PREVIOUS_SONG)) {
            for ((control, event) in listOf(Control.LEFT to mapLeft, Control.RIGHT to mapRight)) {
                val m = JoystickMap(JoystickBindings.DEFAULT.with(Slot(Mode.MAP, control, Gesture.ONCE), action))
                assertTrue("$action $control", m.press(event, 10_000).sent.isEmpty())
                assertEquals(10_250L, m.heldDueMs())
                assertEquals(listOf(action.command(false)), m.release(10_250)?.sent)
            }
        }
    }

    @Test
    fun `the held side does not depend on the music mode - it is held with it off and with it on`() {
        for (musicOn in listOf(false, true)) {
            val m = third().also { it.musicActive = { musicOn } }
            assertTrue(m.press(mapRight, 10_000).sent.isEmpty())
            assertEquals(listOf(next), m.release(10_250)?.sent)
        }
    }

    @Test
    fun `a ringing or going call comes first - the map side answers or ends at once, nothing is held`() {
        val ringing = JoystickMap(JoystickBindings.decode(JoystickProfile.MAP_ONLY_MEDIA.preset), callState = { CallState.RINGING })
        assertEquals(listOf(AaCommand.AnswerCall), ringing.press(mapLeft, 10_000).sent)
        assertNull(ringing.heldDueMs())
        val inCall = JoystickMap(JoystickBindings.decode(JoystickProfile.MAP_ONLY_MEDIA.preset), callState = { CallState.IN_CALL })
        assertEquals(listOf(AaCommand.EndCall), inCall.press(mapRight, 10_000).sent)
        assertNull(inCall.heldDueMs())
    }

    @Test
    fun `the media centre does not drop a map side that is held, nor the map centre a media side, only the centre of the same mode`() {
        val m = third()
        m.press(mapRight, 10_000)
        val press = m.press(mediaCenter, 10_150)
        assertTrue(press.lines.toString(), press.lines.none { it.contains("ghost") })
        assertEquals("the map side is still held, and goes", listOf(next), m.release(10_250)?.sent)
        val media = third()
        media.press(right, 20_000)
        val map = media.press(mapCenter, 20_150)
        assertTrue(map.lines.toString(), map.lines.none { it.contains("ghost") })
        assertEquals("the media side is still held, and goes", listOf(next), media.release(20_250)?.sent)
    }

    @Test
    fun `a media side with a song's key is held too with the music mode off, and the media centre drops it as the ghost`() {
        for (gap in listOf(100L, 150L, 249L)) {
            val m = third()
            assertTrue(m.press(right, 10_000).sent.isEmpty())
            assertEquals(10_250L, m.heldDueMs())
            val press = m.press(mediaCenter, 10_000 + gap)
            assertEquals("gap $gap: the centre's own action, and not the side", listOf(playPause), press.sent)
            assertTrue("gap $gap: ${press.lines}", press.lines.any { it.contains("held side: right dropped as the dash's ghost") })
            assertNull(m.release(11_000))
        }
    }

    @Test
    fun `a media side with a song's key goes after the 250 ms when no centre comes, left and right, with the music mode off`() {
        val m = third()
        m.press(left, 10_000)
        assertNull(m.release(10_249))
        assertEquals(listOf(previous), m.release(10_250)?.sent)
        m.press(right, 20_000)
        assertEquals(listOf(next), m.release(20_250)?.sent)
    }

    @Test
    fun `a media centre under 100 ms after a held side is the side's own gesture, ignored, and the side still goes`() {
        val m = third()
        m.press(right, 10_000)
        val press = m.press(mediaCenter, 10_050)
        assertTrue(press.sent.isEmpty())
        assertEquals(listOf(next), m.release(10_250)?.sent)
    }

    @Test
    fun `a held media side moved no focus, so the media centre after it has no step to take back`() {
        val m = JoystickMap(JoystickBindings.DEFAULT.with(Slot(Mode.MEDIA, Control.RIGHT, Gesture.ONCE), Action.NEXT_SONG))
        m.press(right, 10_000)
        val press = m.press(mediaCenter, 10_150)
        assertEquals("the page's centre, confirm, and no wheel step before it", listOf(AaCommand.Key(23)), press.sent)
    }

    @Test
    fun `an action of a media side that is no song's goes at once, as always`() {
        val m = JoystickMap(JoystickBindings.DEFAULT)
        assertEquals(listOf(AaCommand.Scroll(1)), m.press(right, 10_000).sent)
        assertNull(m.heldDueMs())
    }

    @Test
    fun `the held side log line says held side, or music mode when it is the music mode own side`() {
        val m = third()
        m.press(mapRight, 10_000)
        assertEquals(listOf("held side: right sent 250 ms after the tap"), m.release(10_250)?.lines)
        val media = third()
        media.press(right, 20_000)
        assertEquals(listOf("held side: right sent 250 ms after the tap"), media.release(20_250)?.lines)
        val music = third().also { it.musicActive = { true } }
        music.press(right, 30_000)
        assertEquals(listOf("music mode: right sent 250 ms after the tap"), music.release(30_250)?.lines)
    }

    @Test
    fun `the held side's wait is the same 250 ms as the music mode's, written once`() {
        assertEquals(250L, JoystickMap.HELD_SIDE_MS)
        assertEquals(CenterUndo.UNDO_MS, JoystickMap.HELD_SIDE_MS)
    }
}
