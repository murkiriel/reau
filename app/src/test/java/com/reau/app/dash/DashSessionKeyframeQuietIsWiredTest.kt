package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The session's loops need a socket and a scope, so, as [com.reau.app.service.DashRecoveryIsWiredTest] does, the lines that wire [KeyframeQuiet] are
 * read from the source: the routine sends wait for the keyframe's burst to pass, what the rider or the dash asked for does not.
 */
class DashSessionKeyframeQuietIsWiredTest {
    private val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
    private val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the five routine loops wait for the keyframe before they build and send, and take the wait from their delay`() {
        val loops = listOf(
            session.between("private fun launchStatusHeartbeat(", "private fun rtpStallFails("),
            session.between("private fun launchProjectionHeartbeat(mine: Int)", "private fun launchRouteCardKeepAlive(mine: Int)"),
            session.between("private fun launchRouteCardKeepAlive(mine: Int)", "private fun launchNavInfo(mine: Int)"),
            session.between("private fun launchNavInfo(mine: Int)", "internal fun navPacketNow()"),
            // The 1 Hz resend of the music and call cards (the 05 0D / 05 17 / 05 58 / 05 19 every second in the log of 21/11/2026).
            session.between("private fun launchCards(mine: Int)", "Internal (not private)"),
        )
        loops.forEach { loop ->
            assertEquals(loop, 1, Regex("""quietBeforeRoutine\(\)""").findAll(loop).count())
            assertTrue(loop, loop.contains("- slid)"))
        }
        // The heartbeat and the clock (06 06) are built after the wait, which is the first line of the tick.
        val tick = loops[0].substringAfter("while (isActive) {")
        assertTrue(tick.indexOf("quietBeforeRoutine()") < tick.indexOf("phoneStatusProvider()"))
        assertTrue(tick.indexOf("quietBeforeRoutine()") < tick.indexOf("sendClock(sock)"))
        assertTrue("the clock is built in the call the tick makes after the wait", session.between("private fun sendClock(", "private fun launchStatusHeartbeat(").contains("DashCommands.timeSync("))
    }

    @Test
    fun `the card that waited for its distance is routine too, and is made after the keyframe has passed`() {
        val card = session.between("private fun sendCardIn(ms: Long) {", "/** The wait for the first step of a route")
        assertTrue(card, "delay(ms)\n            quietBeforeRoutine()\n            sendLiveNow()" in card)
    }

    @Test
    fun `what is not routine goes out at once`() {
        assertFalse(session.between("fun sendStatusNow()", "The route card sent now").contains("quietBeforeRoutine"))
        // A card sent for the rider's own action goes at once: only the loop above waits, not sendCards itself.
        assertFalse(session.between("private fun sendCardsNow()", "}").contains("quietBeforeRoutine"))
        // quietBeforeRoutine is called in exactly the five loops and for the card that waited (and defined once).
        assertEquals(7, Regex("""quietBeforeRoutine\(""").findAll(session).count())
        assertFalse(session.contains("QuietBeforeRoutine"))
    }

    @Test
    fun `the video tells the session when a keyframe starts and ends`() {
        assertTrue(live.contains("override fun keyframeStarting() = session.keyframeStarting()"))
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue(loop.contains("onKeyframeStart = { keyframeStarting(g) }") && loop.between("fun keyframeStarting(g: StreamGovernor)", "fun askByTheClock(").contains("dash.keyframeStarting()"))
        assertTrue(session.between("fun keyframeSent(", "fun keyframeStarting()").contains("keyframeQuiet.keyframeEnded("))
    }
}
