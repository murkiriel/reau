package com.reau.app.dash

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A new connection begins the numbers and the last notice of the dash's `09 04` again ([PanelNoticeWatch.reset]): the place that opens the sockets needs a Context and a network,
 * so this is of the text of the source, as in the other "...IsWired" tests. What the lines say is held by PanelNoticeWatchTest and DashSessionPanelNoticesTest.
 */
class DashSessionPanelNoticesIsWiredTest {
    private val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()

    @Test
    fun `the session that opens begins the notices of the dash again before the receive loop runs`() {
        val start = session.indexOf("                notices0906 = 0\n")
        assertTrue("the anchor is gone", start >= 0)
        val end = session.indexOf("launchReceiveLoop(sock, mine)", start)
        assertTrue("the end anchor is gone", end > start)
        assertTrue(session.substring(start, end), "panelNotices.reset()" in session.substring(start, end))
    }
}
