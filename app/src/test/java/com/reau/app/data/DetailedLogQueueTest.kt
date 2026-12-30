package com.reau.app.data

import com.reau.app.dash.DashSocket
import com.reau.app.dash.FakeDashPeer
import com.reau.app.dash.PhonePortsRule
import com.reau.app.dash.RouteHold
import com.reau.app.dash.protocol.DashCommands
import com.reau.app.util.DiagnosticsExport
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/**
 * A detail line is built by the log's writer, not by whoever logs it (29/12/2026): a send to the dash, made under [RouteHold]'s lock, no longer
 * writes its packet out in hex there, under the detailed log's own lock. The lines keep their order and their time, and the queue keeps its ceiling.
 */
class DetailedLogQueueTest {
    @get:Rule val phonePorts = PhonePortsRule()

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private val original = DetailedLog.logger
    private var release: (() -> Unit)? = null

    @Before
    fun setUp() {
        dir = tmp.newFolder("diag")
        RideDiagnostics.testOnlyUseDir(dir)
        RideDiagnostics.startProcess("app")
        RideDiagnostics.flush(LIMIT_MS)
        DetailedLog.logger = DetailedLogger(1_000_000, { 0L }) { tag, line -> RideDiagnostics.logLater(tag, line) }
        DetailedLog.enabled = true
    }

    @After
    fun tearDown() {
        release?.invoke()
        DetailedLog.enabled = false
        DetailedLog.logger = original
        RideDiagnostics.testOnlyReset()
    }

    private fun holdWriter() {
        release = RideDiagnostics.testOnlyHoldWriter()
    }

    private fun letWriterGo() {
        release?.invoke()
        release = null
        RideDiagnostics.flush(LIMIT_MS)
    }

    private fun lines(): List<String> = dir.listFiles { f -> f.name.startsWith("ride-") }!!.sortedBy { it.lastModified() }.flatMap { it.readLines() }

    /** What follows the tag, of the lines of [tag]. */
    private fun said(tag: String) = lines().filter { "[$tag] " in it }.map { it.substringAfter("[$tag] ") }

    @Test
    fun `a detail line is built on the writer's thread, after the call returned`() {
        holdWriter()
        var builtOn: String? = null
        DetailedLog.offer("dash") { builtOn = Thread.currentThread().name; "tx 0556:55" }
        assertEquals("not built by the caller", null, builtOn)
        letWriterGo()
        assertEquals("diag-writer", builtOn)
        assertEquals(listOf("dash tx 0556:55"), said("detail"))
    }

    @Test
    fun `the app's own detailed log builds its lines on the writer's thread too`() {
        DetailedLog.logger = original
        DetailedLog.enabled = true
        holdWriter()
        var builtOn: String? = null
        DetailedLog.offer("dash") { builtOn = Thread.currentThread().name; "the app's own" }
        assertEquals("not built by the caller", null, builtOn)
        letWriterGo()
        assertEquals("diag-writer", builtOn)
    }

    @Test
    fun `a line that is slow to build holds neither the send it came from nor the next one`() {
        val gate = CountDownLatch(1)
        val hold = RouteHold()
        val done = CountDownLatch(1)
        val sender = thread(isDaemon = true) {
            hold.sendUnlessHeld { DetailedLog.offer("dash") { gate.await(); "slow" } }
            hold.sendUnlessHeld { DetailedLog.offer("dash") { "next" } }
            done.countDown()
        }
        val went = done.await(LIMIT_MS, TimeUnit.MILLISECONDS)
        gate.countDown()
        sender.join(LIMIT_MS)
        assertTrue("the sends waited for the line to be built", went)
        RideDiagnostics.flush(LIMIT_MS)
        assertEquals(listOf("dash slow", "dash next"), said("detail"))
    }

    @Test
    fun `detail lines keep their place among the others and the time they were logged`() {
        val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        holdWriter()
        val before = clock.format(Date())
        RideDiagnostics.log("ui", "a")
        DetailedLog.offer("dash") { "b" }
        RideDiagnostics.log("ui", "c")
        val after = clock.format(Date())
        Thread.sleep(60) // longer than what the three calls took: a time taken when the line is written would be past `after`
        letWriterGo()
        val mine = lines().filter { it.endsWith("[ui] a") || it.endsWith("[detail] dash b") || it.endsWith("[ui] c") }
        assertEquals(listOf("a", "dash b", "c"), mine.map { it.substringAfter("] ") })
        if (before <= after) mine.forEach { assertTrue("$before..$after: $it", it.substring(0, 12) in before..after) }
    }

    @Test
    fun `senders on several threads and the rider's exit, the wire and the log in one order and nothing after the exit`() {
        val hold = RouteHold()
        FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).use { fake ->
            DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).use { sock ->
                val wired = CopyOnWriteArrayList<Int>()
                val enough = CountDownLatch(40)
                val senders = List(4) { t ->
                    thread(isDaemon = true) {
                        repeat(30) { i ->
                            val card = DashCommands.routeCard("card", true, maneuver = 1 + (t * 30 + i) % 50)
                            hold.sendUnlessHeld { if (sock.send(card)) wired += 0x55 }
                            enough.countDown()
                        }
                    }
                }
                assertTrue(enough.await(LIMIT_MS, TimeUnit.MILLISECONDS))
                hold.hold { sock.send(DashCommands.exitProjectionIdle()).also { wired += 0xAA } }
                senders.forEach { it.join(LIMIT_MS) }
                val end = System.nanoTime() + LIMIT_MS * 1_000_000L
                while (fake.packetsReceived.get() < wired.size && System.nanoTime() < end) Thread.sleep(5)

                val onTheWire = fake.received.filter { it.type == 0x06 && it.sub == 0x05 }.map { it.value[0].toInt() and 0xFF }
                assertEquals("what the dash got, in order", wired.toList(), onTheWire)
                assertEquals("the navigation off is the last: no card after it", onTheWire.lastIndex, onTheWire.indexOf(0xAA))

                RideDiagnostics.flush(LIMIT_MS)
                val logged = said("detail").mapNotNull { Regex("0605:(55|AA)").find(it)?.groupValues?.get(1)?.toInt(16) }
                assertEquals("the log, in the order of the wire", wired.toList(), logged)
            }
        }
    }

    @Test
    fun `the queue has its ceiling, a dropped line is never built and the next one says how many went`() {
        holdWriter()
        var built = 0
        repeat(RideDiagnostics.MAX_QUEUED + 10) { RideDiagnostics.logLater("detail") { built++; "line" } }
        letWriterGo()
        assertTrue("at most the ceiling is built: $built", built <= RideDiagnostics.MAX_QUEUED)
        assertTrue("the queue was full", built >= RideDiagnostics.MAX_QUEUED - 2)
        RideDiagnostics.logAndWait("ui", "after", LIMIT_MS)
        assertTrue(lines().any { "log: ${RideDiagnostics.MAX_QUEUED + 10 - built} lines dropped" in it })
    }

    @Test
    fun `a line that fails to build says so and the writer goes on`() {
        RideDiagnostics.logLater("detail") { error("boom") }
        RideDiagnostics.logAndWait("ui", "after", LIMIT_MS)
        assertEquals(listOf("W: line not built: IllegalStateException"), said("detail"))
        assertEquals(listOf("after"), said("ui"))
    }

    @Test
    fun `each received packet is written with its own bytes, though the socket has one buffer for all`() {
        FakeDashPeer(clock = { System.nanoTime() / 1_000_000L }).use { fake ->
            DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest).use { sock ->
                holdWriter()
                for (code in listOf(0x11, 0x22)) {
                    fake.pressButton(code)
                    var got: ByteArray? = null
                    val end = System.nanoTime() + LIMIT_MS * 1_000_000L
                    while (got == null && System.nanoTime() < end) got = sock.receiveBlocking()
                    assertTrue("packet $code arrived", got != null)
                }
                letWriterGo()
                assertEquals(listOf("dash rx 0900:0011", "dash rx 0900:0022"), said("detail"))
            }
        }
    }

    @Test
    fun `lines held while the file is swapped keep their own time and are still built by the writer`() {
        val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        var builtOn: String? = null
        var before = ""
        var after = ""
        RideDiagnostics.clearAndReopen {
            before = clock.format(Date())
            RideDiagnostics.logLater("detail") { builtOn = Thread.currentThread().name; "held" }
            after = clock.format(Date())
            Thread.sleep(60) // a time taken at the end of the swap would be past `after`
            "nothing"
        }
        RideDiagnostics.flush(LIMIT_MS)
        assertEquals("diag-writer", builtOn)
        val line = lines().single { it.endsWith("[detail] held") }
        if (before <= after) assertTrue("$before..$after: $line", line.substring(0, 12) in before..after)
    }

    @Test
    fun `a built line of several lines is still one line`() {
        RideDiagnostics.logLater("detail") { "first\nsecond" }
        RideDiagnostics.flush(LIMIT_MS)
        assertEquals(listOf("first ⏎ second"), said("detail"))
    }

    @Test
    fun `detail lines count towards the file's size`() {
        RideDiagnostics.maxFileBytes = 600
        repeat(30) {
            RideDiagnostics.logLater("detail") { "a line long enough to fill the file up soon $it" }
            RideDiagnostics.flush(LIMIT_MS)
        }
        assertTrue("rolled over", dir.listFiles { f -> f.name.startsWith("ride-") }!!.size > 1)
    }

    @Test
    fun `detail lines logged while the logs are being deleted wait their turn in the new file`() {
        RideDiagnostics.clearAndReopen {
            RideDiagnostics.log("ui", "a")
            RideDiagnostics.logLater("detail") { "b" }
            RideDiagnostics.log("ui", "c")
            "nothing"
        }
        RideDiagnostics.flush(LIMIT_MS)
        val mine = lines().filter { it.endsWith("[ui] a") || it.endsWith("[detail] b") || it.endsWith("[ui] c") }
        assertEquals(listOf("a", "b", "c"), mine.map { it.substringAfter("] ") })
    }

    @Test
    fun `the logs' zip waits for the lines still in the queue`() {
        holdWriter()
        RideDiagnostics.logLater("detail") { "the last line" }
        var zip: File? = null
        val sharing = thread(isDaemon = true) {
            zip = DiagnosticsExport.export(listOf("" to dir), tmp.newFolder("shared"), freeBytes = { Long.MAX_VALUE })
        }
        sharing.join(200) // a zip that does not wait is done by now
        val early = !sharing.isAlive
        letWriterGo()
        sharing.join(LIMIT_MS)
        assertFalse("the zip was made before the queued line was written", early)
        ZipFile(zip!!).use { z ->
            val text = z.entries().asSequence().joinToString("") { z.getInputStream(it).bufferedReader().readText() }
            assertTrue(text, "[detail] the last line" in text)
        }
    }

    private companion object {
        const val LIMIT_MS = 20_000L
    }
}
