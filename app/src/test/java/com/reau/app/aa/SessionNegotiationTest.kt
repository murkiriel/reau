package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A new session asked for while the one in use is still negotiating waits for the end of the negotiation (29/11/2026: three density changes in 2.6 s opened three sessions, the
 * second got its bye 40 ms after its TLS, and Android Auto answered nothing for 5 min 40 s). Outside the negotiation the end is at once, as the rider chose on 28/10/2026.
 */
class SessionNegotiationTest {
    /** A clock in the test's hand: actions due at a time run when it gets there. */
    private class Clock {
        var now = 0L
        private val due = mutableListOf<Pair<Long, () -> Unit>>()

        fun later(delayMs: Long, action: () -> Unit): () -> Unit {
            val entry = (now + delayMs) to action
            due += entry
            return { due.remove(entry) }
        }

        fun advanceTo(ms: Long) {
            now = ms
            while (true) {
                val next = due.filter { it.first <= now }.minByOrNull { it.first } ?: return
                due.remove(next)
                next.second()
            }
        }

        val timers get() = due.size
    }

    private val clock = Clock()
    private val said = mutableListOf<String>()

    /** What the receiver keeps: the latest values, and what each bye was for. */
    private var latest = 0
    private val byes = mutableListOf<Pair<Long, Int>>()

    private val negotiation = SessionNegotiation(
        ceilingMs = 5_000, now = { clock.now }, later = clock::later, say = { said += it }, end = { byes += clock.now to latest },
    )

    /** A change of setting at [at]: the receiver's own `reconfigure`. */
    private fun change(at: Long, value: Int) {
        clock.advanceTo(at)
        latest = value
        negotiation.request()
    }

    @Test
    fun `three changes in 2,6 s during the negotiation send no bye, then one session ends with the last values`() {
        clock.advanceTo(20_000)
        negotiation.begin()
        change(20_100, 200)
        change(21_500, 220)
        change(22_700, 180)
        assertEquals("no bye while it negotiates: $byes", emptyList<Pair<Long, Int>>(), byes)
        clock.advanceTo(23_000)
        negotiation.settled("the first picture")
        assertEquals("one bye, when the negotiation ends, with the latest values", listOf(23_000L to 180), byes)
        assertEquals(1, said.size)
        assertTrue(said.toString(), "session change waits for the handshake (2900 ms" in said.single())
        assertEquals("the timer of the ceiling is taken back", 0, clock.timers)
        clock.advanceTo(40_000)
        assertEquals("nothing more at the ceiling", 1, byes.size)
    }

    @Test
    fun `with the session settled a change ends it at once, as before`() {
        negotiation.begin()
        clock.advanceTo(800)
        negotiation.settled("the first picture")
        change(30_000, 240)
        assertEquals(listOf(30_000L to 240), byes)
        change(30_010, 250)
        assertEquals("each change is its own bye: the rider's choice of 28/10/2026", listOf(30_000L to 240, 30_010L to 250), byes)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `with no session at all a change goes at once to the end, which knows there is none`() {
        change(100, 7)
        assertEquals(listOf(100L to 7), byes)
    }

    @Test
    fun `the ceiling reached goes on anyway, once, with the last values`() {
        clock.advanceTo(10_000)
        negotiation.begin()
        change(10_500, 200)
        change(12_000, 220)
        clock.advanceTo(14_999)
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
        clock.advanceTo(15_000)
        assertEquals("5 s after the negotiation began", listOf(15_000L to 220), byes)
        assertTrue(said.toString(), "the ceiling of 5000 ms is reached" in said.single() && "(4500 ms" in said.single())
        // The picture that comes later changes nothing; and a change now is at once.
        negotiation.settled("the first picture")
        assertEquals(1, byes.size)
        change(16_000, 230)
        assertEquals(listOf(15_000L to 220, 16_000L to 230), byes)
    }

    @Test
    fun `the ceiling is counted from where the negotiation began, not from the request`() {
        clock.advanceTo(1_000)
        negotiation.begin()
        change(5_000, 9)
        clock.advanceTo(5_999)
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
        clock.advanceTo(6_000)
        assertEquals(listOf(6_000L to 9), byes)
    }

    @Test
    fun `a change after the ceiling of a session that never got its picture is at once`() {
        negotiation.begin()
        change(5_000, 3)
        assertEquals(listOf(5_000L to 3), byes)
    }

    @Test
    fun `a session that ends by itself while a change waits drops it, the next session reads the latest values`() {
        negotiation.begin()
        change(500, 200)
        change(900, 220)
        clock.advanceTo(1_000)
        negotiation.over()
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
        assertEquals("the timer is taken back", 0, clock.timers)
        clock.advanceTo(9_000)
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
        assertTrue(said.toString(), said.single().startsWith("session change waits for the handshake (500 ms)"))
        // The next session negotiates on its own.
        negotiation.begin()
        change(9_100, 230)
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
    }

    @Test
    fun `a new session's begin forgets what the one before left waiting`() {
        negotiation.begin()
        change(100, 1)
        negotiation.begin()
        assertEquals(0, clock.timers)
        clock.advanceTo(8_000)
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
    }

    @Test
    fun `the picture with nothing waiting says nothing and ends nothing`() {
        negotiation.begin()
        negotiation.settled("the first picture")
        negotiation.settled("the first picture")
        assertEquals(emptyList<Pair<Long, Int>>(), byes)
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `the ceiling is 5 s, in the negotiation and in what the receiver starts with`() {
        assertEquals(5_000L, SessionNegotiation.CEILING_MS)
        assertEquals(SessionNegotiation.CEILING_MS, AaReceiver.Timing().negotiationCeilingMs)
    }

    @Test
    fun `the ceiling of zero is no wait at all`() {
        val none = SessionNegotiation(ceilingMs = 0, now = { clock.now }, later = clock::later, say = { said += it }, end = { byes += clock.now to latest })
        none.begin()
        latest = 5
        none.request()
        assertEquals(listOf(0L to 5), byes)
    }

    // -- where it is wired (the receiver needs a Context and Android's clock, so these lines are read from the source) ----------

    private val receiver = File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `a new configuration is a request to the negotiation, not a bye`() {
        val reconfigure = receiver.between("fun reconfigure(config: AaConfig) {", "/** The session in use ends")
        assertTrue(reconfigure, "this.config = config" in reconfigure && "negotiation.request()" in reconfigure)
        assertTrue(reconfigure, "stop()" !in reconfigure)
        val end = receiver.between("private fun endSessionForNewConfig() {", "// Whether the session being made")
        assertTrue(end, "current.stop()" in end)
    }

    @Test
    fun `a session begins negotiating before it reads its configuration, and the first picture and the end close it`() {
        val run = receiver.between("private fun runSession(mine: Int, socket: Socket): Handshake {", "val link = SocketAccessoryConnection(socket)")
        assertTrue(run, run.indexOf("negotiation.begin()") in 0 until run.indexOf("val config = this.config"))
        assertTrue(receiver, "negotiation.settled(\"the first picture\")" in receiver)
        assertTrue(receiver, "AapMessageHandlerType(transport, config, endingNegotiation(transport, sink), " in receiver)
        val finish = receiver.between("} finally {\n            session = null", "microphone?.stop")
        assertTrue(finish, "negotiation.over()" in finish)
        assertTrue(receiver, "if (this.config != config) negotiation.request()" in receiver)
    }
}
