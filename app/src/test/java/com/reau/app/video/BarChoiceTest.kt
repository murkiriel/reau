package com.reau.app.video

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the side bar and its net read: Android Auto 18.3 or newer, as last read. */
class BarChoiceTest {
    private var installed: String? = "18.3.1"
    private var asked = 0
    private val choice = BarChoice {
        asked++
        installed
    }

    @Test
    fun `nothing before the version is read, and the phone is asked only when it is`() {
        assertFalse(choice.on())
        assertEquals(0, asked)
        choice.read()
        repeat(100) { assertTrue(choice.on()) }
        choice.line()
        assertEquals(1, asked)
    }

    @Test
    fun `an Android Auto under 18_3 or of no version leaves the judge off and gives the screen back, and only a known one has both nets read`() {
        for ((version, both) in listOf("18.2" to true, "17.9" to true, null to false, "dev" to false)) {
            installed = version
            choice.read()
            assertEquals("$version", both, choice.older())
            assertEquals("$version", listOf("judge false", "both $both", "bar off"), follow())
        }
    }

    @Test
    fun `nothing read yet is no older Android Auto, and one with the bar never is`() {
        assertFalse(choice.older())
        for (version in listOf("18.3", "18.10", "19.0")) {
            installed = version
            choice.read()
            assertFalse(version, choice.older())
        }
    }

    @Test
    fun `the answer holds until the next session, which sees an update of Android Auto`() {
        installed = "18.2"
        choice.read()
        installed = "18.3"
        assertFalse(choice.on())
        choice.read()
        assertTrue(choice.on())
        installed = null
        choice.read()
        assertFalse(choice.on())
    }

    @Test
    fun `an error asking is an unknown version, and forgets the one before`() {
        var fail = false
        val failing = BarChoice { if (fail) throw SecurityException("no") else "18.3" }
        failing.read()
        assertTrue(failing.on())
        fail = true
        failing.read()
        assertFalse(failing.on())
        assertTrue("Android Auto unknown," in failing.line())
    }

    /** [BarChoice.follow], and what it did, in order. */
    private fun follow(say: Boolean = false): List<String> {
        val did = mutableListOf<String>()
        choice.follow({ did += "judge $it" }, { did += "both $it" }, { did += "bar off" }, if (say) { line -> did += line } else null)
        return did
    }

    @Test
    fun `the judge takes the version's word, and a bar with no say gives the screen back`() {
        choice.read()
        assertEquals(listOf("judge true", "both false"), follow())
    }

    @Test
    fun `the session's line goes to the ride log only when asked for`() {
        choice.read()
        assertEquals(listOf("judge true", "both false", choice.line()), follow(say = true))
        assertEquals(listOf("judge true", "both false"), follow())
    }

    @Test
    fun `a second caller waits for the first, and takes the version read meanwhile`() {
        choice.read()
        val judged = CopyOnWriteArrayList<Boolean>()
        val second = thread(start = false) { choice.follow({ judged += it }, {}, {}, null) }
        choice.follow({ first ->
            // Android Auto is read anew while the first caller is applying the old answer, and the second caller comes.
            installed = "18.2"
            choice.read()
            second.start()
            // Until it waits for its turn, or, with no turn to wait for, ends.
            val deadline = System.nanoTime() + WAIT_NS
            while (second.state != Thread.State.BLOCKED && second.state != Thread.State.TERMINATED && System.nanoTime() < deadline) Thread.yield()
            assertEquals("the second caller waits", Thread.State.BLOCKED, second.state)
            judged += first
        }, {}, {}, null)
        second.join()
        assertEquals("the last word is the version in force", listOf(true, false), judged.toList())
    }

    @Test
    fun `the session's line says the version, the net and whether the bar has a say`() {
        choice.read()
        assertEquals(
            "aa-screen: Android Auto 18.3.1, the side bar has a say (where it says not a map, its net ${ScreenNetBar.MODEL} reads; where it is not recognised, the net of before)",
            choice.line(),
        )
        installed = "17.9"
        choice.read()
        assertEquals(
            "aa-screen: Android Auto 17.9, the net ${ScreenNetBar.MODEL} reads the picture and, where it is not sure, a map of the net of before's; " +
                "no side bar (under 18.3)",
            choice.line(),
        )
        installed = null
        choice.read()
        assertEquals("aa-screen: Android Auto unknown, the net of before reads the picture, the side bar has no say (unknown version)", choice.line())
        installed = "x".repeat(200)
        choice.read()
        assertTrue(choice.line().length < 200)
    }

    private companion object {
        const val WAIT_NS = 10_000_000_000L
    }
}
