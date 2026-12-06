package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One detail per event (0.4.1, the junction of the 0.3.100's flight recorder with the 0.4.0's fine tail of 15 s): the Wi-Fi's loss, the RX watchdog and the failure that
 * follow one silence write the detail once, whichever comes first, and a new link starts over ([DashHeard.claimDetail]).
 */
class DetailOnceTest {
    @After
    fun tearDown() = DashHeard.releaseDetail()

    @Test
    fun `the first to ask writes the detail, the others of the same event within 30 s do not`() {
        DashHeard.releaseDetail()
        assertTrue("the Wi-Fi's loss writes the box", DashHeard.claimDetail(100_000))
        assertFalse("the watchdog 4 s later does not write it again", DashHeard.claimDetail(104_000))
        assertFalse("nor the failure that follows", DashHeard.claimDetail(104_010))
        assertFalse("the last moment of the event", DashHeard.claimDetail(100_000 + DashHeard.DETAIL_ONCE_MS - 1))
        assertTrue("another event, 30 s later, writes its own", DashHeard.claimDetail(100_000 + DashHeard.DETAIL_ONCE_MS))
        assertEquals("the same 30 s as the fine tail's own once", FineTail.ONCE_S * 1_000L, DashHeard.DETAIL_ONCE_MS)
    }

    @Test
    fun `a new link writes the detail of its own first event at once`() {
        DashHeard.releaseDetail()
        assertTrue(DashHeard.claimDetail(5_000))
        DashHeard.releaseDetail()
        assertTrue("the sockets opened again: the next event is a new one", DashHeard.claimDetail(6_000))
    }

    @Test
    fun `the first event of the process is written, whatever the clock says`() {
        DashHeard.releaseDetail()
        assertTrue(DashHeard.claimDetail(0))
    }
}
