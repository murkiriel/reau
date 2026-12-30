package com.reau.app.dash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Bench of 28/12/2026: the dash answered from another address, Android showed its window again for a network the app remembered as approved,
 * and the request was put out again 8 s later, under the window. The rule is pure; the lines that wire it into the manager (which needs Android
 * to run) are read from the source.
 */
class DashJoinWindowTest {
    private fun window(heard: Boolean = true, begun: Long = 0L, screenOn: Boolean = true, locked: Boolean = false) =
        DashStuck.windowMayBeUp(heard, begun, screenOn, locked)

    @Test
    fun `no join begun on a phone that hears them, with the screen on and unlocked, may be the window`() {
        assertTrue(window())
    }

    @Test
    fun `a join begun under the request, or a phone whose joins are not heard, is not the window`() {
        assertFalse(window(begun = 1L))
        assertFalse(window(heard = false))
    }

    @Test
    fun `with the screen off or locked nobody can tap, and the request is put out again as before`() {
        assertFalse(window(screenOn = false))
        assertFalse(window(locked = true))
    }

    private val wifi = File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the watch over a request leaves it alone for good under a possible window`() {
        val watch = wifi.between("private fun watchForTheDash(", "private fun stillRequesting(")
        val left = watch.indexOf("if (leftForTheWindow()) return@launch leaveForTheRider(waited, request)")
        assertTrue(watch.indexOf("if (hold.holds(request)) continue") in 0 until left)
        assertTrue("before the refiling is counted or made", left in 0 until watch.indexOf("if (slow) sightedRefiles++"))
        assertTrue(left < watch.indexOf("requestNetwork()"))
        val rule = wifi.between("private fun leftForTheWindow(): Boolean {", "// ──")
        assertTrue("not on Android 13, which asks once for a name", rule.indexOf("if (!windowRules) return false") in 0 until rule.indexOf("windowMayBeUp()"))
    }

    @Test
    fun `the manager reads the joins of this request, the phone's memory and the screen, and in doubt says no window`() {
        val read = wifi.between("private fun windowMayBeUp(): Boolean {", "private suspend fun leaveForTheRider(")
        assertTrue(read.contains("joinsHeard = runCatching { joinMemory?.joinsHeard == true }.getOrDefault(false)"))
        assertTrue(read.contains("joinsBegun = JoinTries.shared.totalStarted() - joinsAtRequest"))
        assertTrue(read.contains("screenOn = power?.isInteractive == true"))
        assertTrue(read.contains("locked = keyguard?.isKeyguardLocked != false"))
    }
}
