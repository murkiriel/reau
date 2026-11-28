package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Logs of 19 and 20/10/2026: four of ten entries ended in `Auth timed out` with the dash having sent no key; the counter of its first
 * heartbeat was 17, 19, 12 and 22 in those, and 28 to 39 in eight of the nine good ones (the ninth, 13, was the exception).
 */
class DashReadinessTest {
    private val failed = listOf(17, 19, 12, 22)
    private val good = listOf(32, 30, 34, 33, 36, 28, 39)

    private fun bytes(counter: Int) = byteArrayOf(0x4B, 0x31, 0x47, (counter shr 8).toByte(), counter.toByte())

    @Test
    fun `the counter is read from the heartbeat the dash sends, and only from that`() {
        assertEquals(34, DashReadiness.counterOf(byteArrayOf(0x4B, 0x31, 0x47, 0x00, 0x22)))
        assertEquals(12, DashReadiness.counterOf(bytes(12)))
        assertEquals("two bytes", 300, DashReadiness.counterOf(bytes(300)))
        assertNull("not K1G", DashReadiness.counterOf(byteArrayOf(0x00, 0x31, 0x47, 0x00, 0x22)))
        assertNull("too short", DashReadiness.counterOf(byteArrayOf(0x4B, 0x31, 0x47, 0x22)))
        assertNull(DashReadiness.counterOf(ByteArray(0)))
    }

    @Test
    fun `the counter goes up one a second from the first one seen`() {
        assertEquals(12, DashReadiness.counterAt(12, 1_000, 1_000))
        assertEquals(12, DashReadiness.counterAt(12, 1_000, 1_999))
        assertEquals(13, DashReadiness.counterAt(12, 1_000, 2_000))
        assertEquals(26, DashReadiness.counterAt(12, 1_000, 15_000))
        assertEquals("a clock that went back", 12, DashReadiness.counterAt(12, 1_000, 500))
    }

    @Test
    fun `the four failed entries are not ready at the entry and become ready, the good ones are ready at once`() {
        for (counter in failed) assertFalse("$counter", DashReadiness.ready(counter, 0, 0))
        assertTrue(DashReadiness.ready(12, 0, 14_000))
        assertFalse(DashReadiness.ready(12, 0, 13_999))
        for (counter in good) assertTrue("$counter", DashReadiness.ready(counter, 0, 0))
        assertTrue("a dash whose counter was not seen keeps the old rules", DashReadiness.ready(null, 0, 0))
    }

    @Test
    fun `the time to authenticate runs from the dash being ready, 15 s from the entry for a dash that already is`() {
        // entered at 100 000 ms; the first heartbeat at the same moment
        val at = 100_000L
        for (counter in good) assertEquals("$counter", at + 15_000, DashReadiness.deadlineMs(at, counter, at))
        assertEquals("17: ready 9 s in, so 24 s", at + 24_000, DashReadiness.deadlineMs(at, 17, at))
        assertEquals("19: ready 7 s in, so 22 s", at + 22_000, DashReadiness.deadlineMs(at, 19, at))
        assertEquals("22: ready 4 s in, so 19 s", at + 19_000, DashReadiness.deadlineMs(at, 22, at))
        assertEquals("12: ready 14 s in, so 29 s", at + 29_000, DashReadiness.deadlineMs(at, 12, at))
        assertEquals("no counter seen: the old 15 s", at + 15_000, DashReadiness.deadlineMs(at, null, 0))
    }

    @Test
    fun `a very young dash does not stretch the time past the ceiling`() {
        val at = 0L
        assertEquals(30_000L, DashReadiness.deadlineMs(at, 0, at)) // ready 26 s in, 41 s, capped at 30 s
        assertEquals(30_000L, DashReadiness.CAP_MS)
    }

    @Test
    fun `the greeting goes again every 2 s, until the key shows, at most 14 times`() {
        assertFalse(DashReadiness.resendDue(1_999, keySeen = false, resends = 0))
        assertTrue(DashReadiness.resendDue(2_000, keySeen = false, resends = 0))
        assertFalse("the key is there", DashReadiness.resendDue(10_000, keySeen = true, resends = 0))
        assertTrue(DashReadiness.resendDue(2_000, keySeen = false, resends = DashReadiness.MAX_RESENDS - 1))
        assertFalse(DashReadiness.resendDue(2_000, keySeen = false, resends = DashReadiness.MAX_RESENDS))
        assertEquals(2_000L, DashReadiness.RESEND_MS)
        assertEquals("as many as fit in the longest wait, less the first", 14, DashReadiness.MAX_RESENDS)
    }

    /** The intervals between the greetings of [went], the first counted from the entry (0). */
    private fun intervals(went: List<Long>) = (listOf(0L) + went).zipWithNext { a, b -> b - a }

    @Test
    fun `0_4_1, the interval between two bursts is 2 s for every dash, young, ready, past the wrap or of unknown age`() {
        // 0.4.0 greeted a young dash every 1 s (C4-2), once more at the moment it became ready, then every 3 s. Since 28/11/2026 the age plays no part in the pace.
        for (first in listOf(0, 5, 12, 17, 22, 25, 26, 32, 40, 255, null)) {
            val went = greetings(first)
            assertTrue("age $first: some greeting went", went.isNotEmpty())
            assertEquals("age $first: $went", setOf(2_000L), intervals(went).toSet())
        }
    }

    @Test
    fun `a dash read as young because its counter wrapped at 256 is greeted as one that is ready, every 2 s`() {
        // A dash on for 270 s says 14 (270 - 256): before 0.4.1 it got the 1 s burst of a dash just switched on.
        val wrapped = 270 % 256
        assertFalse("it still reads young", DashReadiness.ready(wrapped, 0, 0))
        val asReady = greetings(32, untilMs = 15_000)
        assertEquals("the same greetings as a ready dash over the same 15 s", asReady, greetings(wrapped, untilMs = 15_000))
        assertEquals((1..7).map { it * 2_000L }, asReady)
    }

    @Test
    fun `once the key was seen nothing is greeted again, at any age of the dash`() {
        val greeting = DashReadiness.Greeting()
        for (t in 100L..40_000L step 100) assertFalse("at $t ms", greeting.due(sinceLastBurstMs = t, keySeen = true))
        assertEquals(0, greeting.total)
    }

    @Test
    fun `the greetings stop at the first moment the key shows, in the middle of the wait`() {
        val greeting = DashReadiness.Greeting()
        var last = 0L
        val went = mutableListOf<Long>()
        for (t in 100L..30_000L step 100) {
            val keySeen = t >= 6_500 // the dash answers after the third resent greeting
            if (greeting.due(t - last, keySeen)) { went += t; last = t }
        }
        assertEquals(listOf(2_000L, 4_000L, 6_000L), went)
    }

    @Test
    fun `a greeting asked by the dash's 10 s mark waits for the 2 s since the last one and counts as one of the fourteen`() {
        val greeting = DashReadiness.Greeting()
        assertFalse("1.9 s after the last burst: not yet", greeting.spaced(1_999))
        assertTrue(greeting.spaced(2_000))
        repeat(DashReadiness.MAX_RESENDS) { greeting.sentAsked() }
        assertFalse("the fourteen are spent", greeting.due(5_000, keySeen = false))
    }

    @Test
    fun `the loop of the session sends no greeting once the auth is confirmed or the key was seen, and none closer than 2 s to the last`() {
        val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
        val loop = session.substringAfter("val greeting = DashReadiness.Greeting(").substringBefore("if (!authConfirmed) {")
        assertTrue("the wait ends with the auth", "while (!authConfirmed &&" in loop)
        assertTrue("a greeting is not sent after the auth was confirmed", "if (!authConfirmed && (onNotice || due))" in loop)
        assertTrue("the key seen is told to the rule", "val keySeen = auth?.keySeen == true" in loop && "greeting.due(sinceLast, keySeen)" in loop)
        assertTrue("the 10 s mark has its own rule", "val onNotice = noticeGreeting(greeting, keySeen, sinceLast)" in loop)
        val notice = session.substringAfter("private fun noticeGreeting(").substringBefore("return onNotice")
        assertTrue("the 10 s mark is dropped with the key seen", "if (keySeen) resendOnNotice = false" in notice)
        assertTrue("the 10 s mark waits for the 2 s", "val onNotice = resendOnNotice && greeting.spaced(sinceLast)" in notice)
        assertTrue("and counts as one of the fourteen", "resendOnNotice = false\n            greeting.sentAsked()" in notice)
        assertFalse("the dash's age is not given to the pace any more", "greeting.due(first" in loop)
    }

    /** The greetings of one entry, 100 ms at a time, as the loop of DashSession drives them, until the deadline the dash's age gives; the moments (ms) they went. */
    private fun greetings(first: Int?, untilMs: Long = DashReadiness.deadlineMs(0, first, 0)): List<Long> {
        val greeting = DashReadiness.Greeting()
        val went = mutableListOf<Long>()
        var last = 0L
        var t = 0L
        while (t < untilMs) {
            t += 100
            if (greeting.due(t - last, keySeen = false)) {
                went += t
                last = t
            }
        }
        return went
    }

    @Test
    fun `a dash with a counter of 12 is greeted every 2 s up to its stretched deadline of 29 s, with no extra greeting when it becomes ready`() {
        val went = greetings(12)
        assertEquals((1..14).map { it * 2_000L }, went)
        assertFalse("no greeting at the moment it is ready (14 s is one of the 2 s anyway, 15 s is not)", 15_000L in went)
    }

    @Test
    fun `a dash already ready is greeted every 2 s from the entry until the 15 s are over`() {
        assertEquals((1..7).map { it * 2_000L }, greetings(32))
        assertEquals("a dash whose counter was not seen: the same", (1..7).map { it * 2_000L }, greetings(null))
    }

    @Test
    fun `the counter wraps at 256 in the real heartbeat, and the age line says a low counter may be an old dash`() {
        val prefix = byteArrayOf(0x4B, 0x31, 0x47)
        // From the log of 20/10/2026 (the high byte stays 0): 0xE9, then 0x07 thirty seconds later.
        assertEquals(0xE9, DashReadiness.counterOf(prefix + byteArrayOf(0x00, 0xE9.toByte())))
        assertEquals(0x07, DashReadiness.counterOf(prefix + byteArrayOf(0x00, 0x07)))
        assertFalse("a dash on for 256 s or more reads young: known, and since 0.4.1 it costs only a longer wait, never a faster greeting", DashReadiness.ready(0x07, 0, 0))
        assertTrue(DashReadiness.ageLine(7).contains("wraps at 256"))
        assertFalse("a counter from 26 up is not doubted", DashReadiness.ageLine(30).contains("wraps"))
        assertEquals("dash heartbeat age 17 s at the first packet (the counter wraps at 256: it may also be a dash on for 256 s or more)", DashReadiness.ageLine(17))
    }

    @Test
    fun `the two lines of the entry say the dash's age and what the key cost, with no payload`() {
        assertTrue(DashReadiness.ageLine(17).startsWith("dash heartbeat age 17 s at the first packet"))
        assertEquals("key arrived 3.2 s after the first greeting, after 1 resend", DashReadiness.keyLine(3_200, 1))
        assertEquals("key arrived 0.1 s after the first greeting, after 0 resends", DashReadiness.keyLine(120, 0))
        assertEquals("key arrived 14.3 s after the first greeting, after 6 resends", DashReadiness.keyLine(14_300, 6))
    }
}
