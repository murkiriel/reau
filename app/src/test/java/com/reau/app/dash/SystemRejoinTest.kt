package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ride log of 28/11/2026, 18:55:57 to 18:56:31 (the "fall 3", collected from the phone with the system's log): REau's request #3 was answered by the
 * network the phone joined by itself at 18:56:01 (its Wi-Fi settings entry, 230, older than the entries 236 to 238 that the system's request handler
 * had made for the requests before), the handler never connected it and kept scanning for the request, and at 18:56:25.9 its scan found the dash and
 * "bypassed the user dialog": it removed the config, added its own (239) and joined again. Network 475 went at 26.254 and 476 came at 26.894.
 *
 * Times in milliseconds from 18:56:00.
 */
class SystemRejoinTest {
    private fun loss(atMs: Long, request: Int, network: Any?) = SystemRejoin.Loss(atMs, request, network)

    // ── The proof: the settings entry the join used ─────────────────────────────────────────────────────────

    @Test
    fun `the entries of the day's joins, the phone's own 230 among the handler's 236 to 238, are told apart`() {
        val ids = JoinedConfigIds()
        // 18:50:55, 18:55:22 and 18:55:26: the handler's own connections, each in an entry it made for it.
        assertEquals("the first join seen proves nothing", ConfigAge.NOT_PROVEN, ids.note(236))
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(237))
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(238))
        // 18:56:00: the phone's own join, with the entry of the suggestion that was there before them.
        assertEquals(ConfigAge.PRE_EXISTING, ids.note(230))
        // 18:56:26 and after: the handler again, with a new entry every time.
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(239))
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(240))
        // And the phone's own again, the same old entry.
        assertEquals(ConfigAge.PRE_EXISTING, ids.note(230))
    }

    @Test
    fun `a join of an old entry does not lower what the newer ones are compared with`() {
        val ids = JoinedConfigIds()
        ids.note(238)
        assertEquals(ConfigAge.PRE_EXISTING, ids.note(230))
        assertEquals("still older than 238, which is the highest", ConfigAge.PRE_EXISTING, ids.note(235))
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(239))
    }

    @Test
    fun `when the first join of the process is the phone's own, the second of the same entry is proven`() {
        val ids = JoinedConfigIds()
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(230))
        assertEquals("the same entry again: the handler never reuses one", ConfigAge.PRE_EXISTING, ids.note(230))
        assertEquals(ConfigAge.NOT_PROVEN, ids.note(236))
    }

    @Test
    fun `an id Android did not say is nothing and changes nothing`() {
        val ids = JoinedConfigIds()
        assertEquals(ConfigAge.UNKNOWN, ids.note(null))
        assertEquals(ConfigAge.UNKNOWN, ids.note(-1))
        assertEquals("the unknown ones did not become the highest", ConfigAge.NOT_PROVEN, ids.note(5))
        assertEquals(ConfigAge.UNKNOWN, ids.note(-1))
        assertEquals(ConfigAge.PRE_EXISTING, ids.note(3))
    }

    @Test
    fun `an entry the number of which is new is never handed to a watcher, and neither is an unknown one`() {
        assertTrue(SystemRejoin.keepByWatcher(ConfigAge.PRE_EXISTING))
        assertFalse(SystemRejoin.keepByWatcher(ConfigAge.NOT_PROVEN))
        assertFalse(SystemRejoin.keepByWatcher(ConfigAge.UNKNOWN))
    }

    // ── The re-join of the log ──────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the log re-join is told, network 475 went at 26254 and 476 came at 26894 under request 3`() {
        assertTrue(SystemRejoin.detected(loss(26_254L, 3, "475"), 26_894L, requestNow = 3, now = "476"))
        val line = SystemRejoin.detectedLine(SystemRejoin.Loss(26_254L, 3, "475"), 26_894L, "476")
        assertTrue(line, line.contains("network 476 640 ms after network 475 went, under request #3"))
    }

    @Test
    fun `a network that came after a request of REau's own is not the system's re-join`() {
        // The ignition cycle: the network went at 0, REau asked again after its 4 s pause (request 4), the dash's Wi-Fi came 14.7 s later.
        assertFalse(SystemRejoin.detected(loss(1L, 3, "1"), 14_700L, requestNow = 4, now = "2"))
        // Even if it came quickly after: a new request is REau's.
        assertFalse(SystemRejoin.detected(loss(1_000L, 3, "1"), 2_000L, requestNow = 4, now = "2"))
    }

    @Test
    fun `a network lost for real and got back by REau's request is not told as a re-join, however soon`() {
        // The dash switched off at 53.2 and its Wi-Fi back at 60.8: request 3 went out at 57.2 (after the pause of 4 s) and answered at 61.8.
        assertFalse(SystemRejoin.detected(loss(53_171L, 2, "474"), 61_804L, requestNow = 3, now = "475"))
    }

    @Test
    fun `the window is three seconds, shorter than the four of REau's own pause, and the limit still counts`() {
        assertTrue("shorter than the pause", SystemRejoin.WINDOW_MS < RECONNECT_DELAY)
        assertTrue(SystemRejoin.detected(loss(10_000L, 3, "a"), 10_000L + SystemRejoin.WINDOW_MS, 3, "b"))
        assertFalse(SystemRejoin.detected(loss(10_000L, 3, "a"), 10_000L + SystemRejoin.WINDOW_MS + 1, 3, "b"))
    }

    @Test
    fun `the same network, an unknown one, no loss, or a clock that went back is not a re-join`() {
        assertFalse(SystemRejoin.detected(loss(1_000L, 3, "475"), 1_500L, 3, "475"))
        assertFalse(SystemRejoin.detected(loss(1_000L, 3, null), 1_500L, 3, "476"))
        assertFalse(SystemRejoin.detected(loss(1_000L, 3, "475"), 1_500L, 3, null))
        assertFalse("no loss was noted", SystemRejoin.detected(loss(0L, 3, "475"), 1_500L, 3, "476"))
        assertFalse("no loss at all", SystemRejoin.detected(null, 1_500L, 3, "476"))
        assertFalse("the time before the loss", SystemRejoin.detected(loss(2_000L, 3, "475"), 1_500L, 3, "476"))
    }

    // ── What the log may hold ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the lines hold no name and no address of the dash's Wi-Fi`() {
        val lines = listOf(
            SystemRejoin.detectedLine(SystemRejoin.Loss(26_254L, 3, "475"), 26_894L, "476"),
            SystemRejoin.keptLine(3, 230),
            SystemRejoin.leftLine(3, "the watcher was not answered in ${SystemRejoin.KEEPER_WAIT_MS} ms"),
        )
        for (line in lines) {
            assertFalse(line, Regex("""[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}""").containsMatchIn(line))
            assertFalse(line, line.contains("RE_"))
            assertFalse(line, line.contains("SSID", ignoreCase = true))
        }
        assertTrue(SystemRejoin.keptLine(3, 230).contains("230"))
    }
}
