package com.reau.app.dash

import com.reau.app.data.RideDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The analog screen of a session that failed is kept for the one that begins over on the same link, with the same run of the dash ([AnalogCarry]): the dash does not say it again,
 * and REau sent video to an analog dash for 22 minutes (ride log). The sequence of that ride: analog, the session fails, begins over and fails again without a word about the
 * screen, begins over and streams. Every doubt forgets the screen and the video goes, as before.
 */
class DashSessionAnalogCarryTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val socket = DashSocket()
    private val session = DashSession(scope)
    private val told = mutableListOf<PanelScreen?>()
    private val link = Any()

    @After
    fun tearDown() {
        session.disconnect()
        socket.close()
        scope.cancel()
        RideDiagnostics.testOnlyReset()
    }

    private fun tlv(type: Int, sub: Int, value: ByteArray) =
        byteArrayOf(type.toByte(), sub.toByte(), ((value.size shr 8) and 0xFF).toByte(), (value.size and 0xFF).toByte()) + value

    private fun dash(type: Int, sub: Int, value: ByteArray) =
        session.dispatchIncoming(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + tlv(type, sub, value), socket)

    private fun beat(counter: Int) = dash(0x01, 0x01, "K1G".toByteArray() + byteArrayOf(0, counter.toByte()))

    private fun screen(value: Int) = dash(0x09, 0x07, byteArrayOf(value.toByte()))

    private fun begin(onLink: Any?) = session.beginAuthState(onLink)

    private fun stream() {
        session.stateForTest(DashState.READY)
        session.startStreaming()
    }

    /** A first session, analog, on [link]; then what was told until now is forgotten. */
    private fun analogSession(counter: Int = 200) {
        session.onPanelScreen = { told += it }
        begin(link)
        screen(PanelScreen.ANALOG_VALUE)
        beat(counter)
        told.clear()
    }

    private val kept: List<PanelScreen?> = emptyList()
    private val forgotten: List<PanelScreen?> = listOf(null)

    @Test
    fun `the sessions that begin over after an analog one stay analog until the dash says otherwise`() {
        analogSession()
        // The second session: the dash beats and offers no word of its screen, and the session fails.
        begin(link)
        beat(201)
        // The third one streams: nothing was told, so the owner of the video goes on holding it, and no first ack is waited for.
        begin(link)
        beat(202)
        beat(203)
        stream()
        assertEquals(kept, told)
        assertTrue(session.firstFrameConfirmed)
        screen(PanelScreen.DIGITAL_VALUE)
        assertEquals(listOf<PanelScreen?>(PanelScreen.DIGITAL), told)
    }

    @Test
    fun `the dash saying analog again keeps it, with nothing to tell`() {
        analogSession()
        begin(link)
        screen(PanelScreen.ANALOG_VALUE)
        stream()
        assertEquals(kept, told)
    }

    @Test
    fun `a dash that restarted says a low heartbeat and its screen is forgotten`() {
        analogSession()
        begin(link)
        beat(12)
        assertEquals(forgotten, told)
        stream()
        assertFalse(session.firstFrameConfirmed)
    }

    @Test
    fun `another link forgets the screen at once`() {
        analogSession()
        begin(Any())
        assertEquals(forgotten, told)
    }

    @Test
    fun `no link to compare forgets the screen at once`() {
        analogSession()
        begin(null)
        assertEquals(forgotten, told)
    }

    @Test
    fun `a session that streams with no heartbeat forgets the screen first`() {
        analogSession()
        begin(link)
        stream()
        assertEquals(forgotten, told)
        assertFalse(session.firstFrameConfirmed)
    }

    @Test
    fun `a button of the dash's map mode forgets the kept screen`() {
        for (code in listOf(DashSession.DASH_OPENS_NAVIGATION, 0x13, 0x14, 0x15)) {
            analogSession()
            begin(link)
            beat(201)
            dash(0x09, 0x00, byteArrayOf(code.toByte()))
            assertEquals("button $code", forgotten, told)
        }
    }

    @Test
    fun `a button leaves alone the screen the dash has just said`() {
        analogSession()
        dash(0x09, 0x00, byteArrayOf(0x13))
        assertEquals(kept, told)
    }

    @Test
    fun `the switch-off forgets the screen`() {
        analogSession()
        session.disconnect()
        told.clear()
        begin(link)
        beat(201)
        stream()
        assertEquals(forgotten, told)
    }

    @Test
    fun `the screen is kept only for a heartbeat heard a moment ago on this link`() {
        val carry = AnalogCarry()
        assertFalse("none heard", carry.mayCarry(link, 0))
        carry.beat(link, 100, 1_000)
        assertTrue(carry.mayCarry(link, 1_000 + AnalogCarry.MAX_GAP_MS))
        assertFalse(carry.mayCarry(link, 1_001 + AnalogCarry.MAX_GAP_MS))
        assertFalse(carry.mayCarry(Any(), 2_000))
        assertFalse(carry.mayCarry(null, 2_000))
    }

    @Test
    fun `the counter must go on by the time passed and say more than a restarted dash could`() {
        val carry = AnalogCarry()
        carry.beat(link, 3, 0)
        assertFalse("restarted: it could have been on for 14 s", carry.sameRun(14, 14_000))
        assertTrue("on for longer than the time that passed", carry.sameRun(17, 14_000))
        carry.beat(link, 250, 0)
        assertFalse("wrapped: nothing tells it from a restart", carry.sameRun(8, 14_000))
        carry.beat(link, 100, 0)
        assertTrue(carry.sameRun(110, 10_000))
        assertTrue("late by a few seconds", carry.sameRun(105, 10_000))
        assertTrue(carry.sameRun(115, 10_000))
        assertFalse("too far behind", carry.sameRun(104, 10_000))
        assertFalse("too far ahead", carry.sameRun(116, 10_000))
    }
}
