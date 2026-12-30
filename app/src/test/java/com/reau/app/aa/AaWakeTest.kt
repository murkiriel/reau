package com.reau.app.aa

import com.reau.app.data.KeystoreBackedPrefsTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

/**
 * Waking Android Auto before dialling it (always on since 20/11/2026, no switch): the window of the last end of a session (more than 8 s and less
 * than 45 min), the order wake, wait, dial, once for each reason in a projection, the instant of the end kept across processes, and the one case
 * where it is not made (an Android Auto that dials in). The dial is a real connection to a fake head unit server on the loopback.
 */
class AaWakeTest {
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private var enabled = true
    private var server: ServerSocket? = null
    private val accepted = Collections.synchronizedList(mutableListOf<Socket>())
    private var accepting: Thread? = null

    @Before
    fun fakeHeadUnitServer() {
        val listening = ServerSocket(0, 10, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        server = listening
        accepting = Thread {
            runCatching { while (true) accepted += listening.accept() }
        }.apply { isDaemon = true }.also { it.start() }
    }

    @After
    fun closeServer() {
        // The server first, and its thread let finish: a connection it is still taking must not land in the list while the list is walked.
        server?.close()
        accepting?.join(2_000)
        synchronized(accepted) { accepted.toList() }.forEach { runCatching { it.close() } }
        synchronized(dialled) { dialled.toList() }.forEach { runCatching { it.close() } }
        AaRestartGap.testOnlyNewProcess()
    }

    private fun gate(wake: () -> Unit = { events += "wake" }) =
        AaWake(enabled = { enabled }, wake = { wake(); true }, pause = { events += "pause $it" }, say = { events += "say: $it" })

    private val dialled = Collections.synchronizedList(mutableListOf<Socket>())

    /** One dial of the projection, as the receiver makes it: [AaWake.dialing] around a real connection to the fake server. */
    private fun dial(gate: AaWake, nowMs: Long, endedAtMs: Long?): Socket = gate.dialing({ nowMs }, { endedAtMs }) {
        events += "dial"
        Socket(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), server!!.localPort).also { dialled += it }
    }

    private fun steps() = events.map { it.substringBefore(':') }.filterNot { it == "say" }

    private fun awaitAccepted(n: Int) {
        val limit = System.currentTimeMillis() + 3_000
        while (accepted.size < n && System.currentTimeMillis() < limit) Thread.sleep(10)
        assertEquals("connections the fake server took", n, accepted.size)
    }

    // ── the window ─────────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `the window is more than 8 seconds and less than 45 minutes since the end`() {
        val now = 10_000_000L
        assertFalse("no end known", AaWake.due(now, null))
        assertFalse("just ended", AaWake.due(now, now))
        assertFalse("7.9 s", AaWake.due(now, now - 7_900))
        assertFalse("exactly 8 s is not more than 8 s", AaWake.due(now, now - 8_000))
        assertTrue("8.001 s", AaWake.due(now, now - 8_001))
        assertTrue("20 minutes", AaWake.due(now, now - 20 * 60_000L))
        assertTrue("one millisecond short of 45 minutes", AaWake.due(now, now - (45 * 60_000L - 1)))
        assertFalse("exactly 45 minutes is not less than 45 minutes", AaWake.due(now, now - 45 * 60_000L))
        assertFalse("an hour", AaWake.due(now, now - 60 * 60_000L))
    }

    @Test
    fun `a clock that went backwards, the end after now, is no window`() {
        val now = 10_000_000L
        assertFalse(AaWake.due(now, now + 1))
        assertFalse(AaWake.due(now, now + 20 * 60_000L))
        assertFalse("elapsed realtime restarted at a boot", AaWake.due(5_000L, 3_000_000L))
    }

    // ── the order, and once ────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `inside the window the wake comes first, then the wait of 700 ms, then the dial`() {
        val now = 10_000_000L
        dial(gate(), now, endedAtMs = now - 93_000)
        assertEquals(listOf("wake", "pause 700", "dial"), steps())
        awaitAccepted(1)
    }

    @Test
    fun `the wake is made once in a projection, whatever the dials after it`() {
        val now = 10_000_000L
        val waking = gate()
        repeat(3) { dial(waking, now, endedAtMs = now - 93_000) }
        assertEquals(listOf("wake", "pause 700", "dial", "dial", "dial"), steps())
        awaitAccepted(3)
    }

    @Test
    fun `outside the window there is no wake and the dial is as always`() {
        val now = 10_000_000L
        for ((name, ended) in listOf("just ended" to now - 5_000, "an hour ago" to now - 60 * 60_000L, "unknown" to null, "in the future" to now + 1_000L)) {
            events.clear()
            dial(gate(), now, ended)
            assertEquals(name, listOf("dial"), steps())
        }
        awaitAccepted(4)
    }

    @Test
    fun `where it is not enabled (an Android Auto that dials in) there is no wake, inside the window or after a mute negotiation`() {
        enabled = false
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = now - 93_000)
        waking.muteNegotiation()
        dial(waking, now, endedAtMs = now - 93_000)
        assertEquals(listOf("dial", "dial"), steps())
    }

    @Test
    fun `whether it is enabled is read at each dial, not once`() {
        val now = 10_000_000L
        enabled = false
        val waking = gate()
        waking.muteNegotiation()
        dial(waking, now, endedAtMs = null)
        enabled = true
        dial(waking, now, endedAtMs = null)
        assertEquals("enabled after the first dial: the wake after the mute one is still due", listOf("dial", "wake", "pause 700", "dial"), steps())
    }

    // ── a negotiation that got no answer ───────────────────────────────────────────────────────────────────

    @Test
    fun `a mute negotiation makes one wake and one dial, and a second one nothing more`() {
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = null)
        assertEquals(listOf("dial"), steps())
        events.clear()
        waking.muteNegotiation()
        dial(waking, now + 1_000, endedAtMs = null)
        assertEquals(listOf("wake", "pause 700", "dial"), steps())
        events.clear()
        waking.muteNegotiation()
        dial(waking, now + 8_000, endedAtMs = null)
        dial(waking, now + 16_000, endedAtMs = null)
        assertEquals("the cadence as it is: dials, no more wakes", listOf("dial", "dial"), steps())
        awaitAccepted(4)
    }

    @Test
    fun `a negotiation that got an answer, or none yet, wakes nothing`() {
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = null)
        dial(waking, now + 1_000, endedAtMs = null)
        assertEquals(listOf("dial", "dial"), steps())
    }

    @Test
    fun `the wake before the first dial and the one after a mute negotiation are two, each once`() {
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = now - 93_000)
        waking.muteNegotiation()
        dial(waking, now + 6_000, endedAtMs = now - 93_000)
        waking.muteNegotiation()
        dial(waking, now + 12_000, endedAtMs = now - 93_000)
        assertEquals(listOf("wake", "pause 700", "dial", "wake", "pause 700", "dial", "dial"), steps())
    }

    // ── the first negotiation still silent, past the window ──────────────────────────────────────────────────

    private val hour = 60 * 60_000L

    /** What [AaWake.negotiating] asked to be run later, and whether it was dropped. */
    private class Later {
        var delayMs: Long? = null
        var step: (() -> Unit)? = null
        var dropped = false

        val schedule: (Long, () -> Unit) -> () -> Unit = { after, run ->
            delayMs = after
            step = run
            val drop: () -> Unit = { dropped = true }
            drop
        }
    }

    /** One negotiation that lasts past the look (when one was asked for): the look comes while it is open. */
    private fun negotiate(waking: AaWake, now: Long, endedAtMs: Long?, silent: Boolean = true, later: Later = Later()): Later {
        waking.negotiating(now, endedAtMs, { silent }, later.schedule) {
            later.step?.invoke()
            events += "negotiated"
        }
        return later
    }

    @Test
    fun `past the window a first negotiation still silent at 2 s is woken while it is open, and the mute that follows wakes no more`() {
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = now - hour)
        val later = negotiate(waking, now, endedAtMs = now - hour)
        assertEquals(2_000L, later.delayMs)
        assertTrue("dropped once the negotiation is over", later.dropped)
        waking.muteNegotiation()
        dial(waking, now + 11_000, endedAtMs = now - hour)
        assertEquals(listOf("dial", "wake", "pause 700", "negotiated", "dial"), steps())
        val said = events.first { it.startsWith("say: ") }
        assertTrue(said, "still unanswered after 2000 ms" in said && "connection stays open" in said)
    }

    @Test
    fun `an answer by then wakes nothing, and a later mute still has its wake`() {
        val now = 10_000_000L
        val waking = gate()
        negotiate(waking, now, endedAtMs = now - hour, silent = false)
        assertEquals(listOf("negotiated"), steps())
        events.clear()
        waking.muteNegotiation()
        dial(waking, now + 9_000, endedAtMs = now - hour)
        assertEquals(listOf("wake", "pause 700", "dial"), steps())
    }

    @Test
    fun `it is looked at from 45 minutes on and with no end known, never inside the window nor just after an end`() {
        val now = 10_000_000L
        for ((name, ended) in listOf("unknown" to null, "45 min" to now - 45 * 60_000L, "an hour" to now - hour)) {
            assertEquals(name, 2_000L, negotiate(gate(), now, ended).delayMs)
        }
        for ((name, ended) in listOf("1 ms short" to now - (45 * 60_000L - 1), "93 s" to now - 93_000, "just ended" to now - 5_000, "in the future" to now + 1_000)) {
            assertNull(name, negotiate(gate(), now, ended).delayMs)
        }
        assertEquals(2_000L, AaWake.EARLY_WAKE_MS)
    }

    @Test
    fun `only the first negotiation of a projection is looked at`() {
        val now = 10_000_000L
        val waking = gate()
        negotiate(waking, now, endedAtMs = null, silent = false)
        assertNull(negotiate(waking, now + 3_000, endedAtMs = null).delayMs)
    }

    @Test
    fun `not enabled, not by screen, or with the USB explaining it, the silence wakes nothing`() {
        val now = 10_000_000L
        enabled = false
        assertNull(negotiate(gate(), now, endedAtMs = null).delayMs)
        enabled = true
        fun wakeOf(byScreen: Boolean, usb: Boolean) = AaWake(
            enabled = { true }, wake = { events += "wake"; true }, pause = {}, say = {}, byScreen = byScreen, usbExplains = { usb },
        )
        assertNull(negotiate(wakeOf(byScreen = false, usb = false), now, endedAtMs = null).delayMs)
        events.clear()
        negotiate(wakeOf(byScreen = true, usb = true), now, endedAtMs = null)
        assertEquals(listOf("negotiated"), steps())
    }

    @Test
    fun `on Android 10 to 12, where the dash's Wi-Fi may be being asked for, it is not looked at early and the mute still has its wake`() {
        assertEquals(listOf(false, false, false, true, true), listOf(29, 31, 32, 33, 37).map { AaWake.earlyOn(it) })
        val now = 10_000_000L
        for ((sdk, delay) in listOf(32 to null, 33 to 2_000L)) {
            val waking = AaWake.forReceiver(
                AaReceiver.Options(), openSettings = { events += "wake"; true }, enabled = { true }, pause = {}, say = {}, usbExplains = { false }, sdk = sdk,
            )
            assertEquals("$sdk", delay, negotiate(waking, now, endedAtMs = null, silent = false).delayMs)
            events.clear()
            waking.muteNegotiation()
            dial(waking, now + 11_000, endedAtMs = null)
            assertEquals("$sdk", listOf("wake", "dial"), steps())
            events.clear()
        }
    }

    @Test
    fun `a negotiation that fails at once drops the look, and one that throws does too`() {
        val later = Later()
        val result = runCatching { gate().negotiating<Unit>(10_000_000L, null, { true }, later.schedule) { error("socket closed") } }
        assertTrue(result.isFailure)
        assertTrue(later.dropped)
        assertTrue("nothing was woken", steps().isEmpty())
    }

    // ── the line in the ride log ───────────────────────────────────────────────────────────────────────────

    @Test
    fun `the log says why and how long ago the last session ended`() {
        val now = 10_000_000L
        val waking = gate()
        dial(waking, now, endedAtMs = now - 93_000)
        val first = events.first { it.startsWith("say: ") }
        assertTrue(first, "waking Android Auto before the first dial of this projection" in first)
        assertTrue(first, "ended 93 s ago" in first)
        assertTrue(first, "restricted battery" in first)
        events.clear()
        waking.muteNegotiation()
        dial(waking, now + 6_000, endedAtMs = now - 93_000)
        val second = events.first { it.startsWith("say: ") }
        assertTrue(second, "after a negotiation that got no answer" in second)
        assertTrue(second, "99 s ago" in second)
    }

    @Test
    fun `a mute negotiation with no end known says so`() {
        val waking = gate()
        waking.muteNegotiation()
        dial(waking, 10_000_000L, endedAtMs = null)
        val said = events.first { it.startsWith("say: ") }
        assertTrue(said, "not known" in said)
    }

    @Test
    fun `a wake that throws does not stop the dial, and says it failed`() {
        val now = 10_000_000L
        dial(gate(wake = { error("no activity") }), now, endedAtMs = now - 93_000)
        assertEquals(listOf("dial"), steps().filterNot { it == "pause 700" })
        assertTrue(events.toString(), events.any { it.startsWith("say: the wake failed (IllegalStateException)") })
        awaitAccepted(1)
    }

    // ── the instant of the end, kept ───────────────────────────────────────────────────────────────────────

    @Test
    fun `the end of a session with no stop is kept, and the stop is left alone`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.sessionEnded(prefs, nowElapsedMs = 50_000, nowWallMs = 1_700_000_050_000)
        assertEquals(50_000L, AaRestartGap.lastEndedAtMs)
        assertNull("the second before a dial and the closing window count from REau's stop only", AaRestartGap.lastStoppedAtMs)
        assertFalse(prefs.contains("stopped_elapsed_ms"))
    }

    @Test
    fun `a stop is an end too`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.stopped(prefs, nowElapsedMs = 60_000, nowWallMs = 1_700_000_060_000)
        assertEquals(60_000L, AaRestartGap.lastEndedAtMs)
        assertEquals(60_000L, AaRestartGap.lastStoppedAtMs)
    }

    @Test
    fun `a process that comes back takes the end the one before kept, when the two clocks agree`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.sessionEnded(prefs, nowElapsedMs = 50_000, nowWallMs = 1_700_000_050_000)
        AaRestartGap.testOnlyNewProcess()
        assertNull(AaRestartGap.lastEndedAtMs)
        AaRestartGap.restore(prefs, nowElapsedMs = 650_000, nowWallMs = 1_700_000_650_000)
        assertEquals("ten minutes later by both clocks", 50_000L, AaRestartGap.lastEndedAtMs)
        assertTrue(AaWake.due(650_000, AaRestartGap.lastEndedAtMs))
    }

    @Test
    fun `a restored end the clocks disagree about is not believed`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.sessionEnded(prefs, nowElapsedMs = 50_000, nowWallMs = 1_700_000_050_000)
        // The phone restarted: the elapsed clock starts again, the wall clock goes on.
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.restore(prefs, nowElapsedMs = 20_000, nowWallMs = 1_700_000_650_000)
        assertNull(AaRestartGap.lastEndedAtMs)
        // The wall clock set back.
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.restore(prefs, nowElapsedMs = 650_000, nowWallMs = 1_600_000_000_000)
        assertNull(AaRestartGap.lastEndedAtMs)
    }

    @Test
    fun `the end in memory is not replaced by the file, and an answered handshake in a new process leaves nothing to restore`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.sessionEnded(prefs, nowElapsedMs = 50_000, nowWallMs = 1_700_000_050_000)
        AaRestartGap.testOnlyNewProcess()
        AaRestartGap.lastEndedAtMs = 99_000
        AaRestartGap.restore(prefs, nowElapsedMs = 650_000, nowWallMs = 1_700_000_650_000)
        assertEquals(99_000L, AaRestartGap.lastEndedAtMs)
    }

    @Test
    fun `reset forgets the end in memory and in the file`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        AaRestartGap.sessionEnded(prefs, nowElapsedMs = 50_000, nowWallMs = 1_700_000_050_000)
        AaRestartGap.reset(prefs)
        assertNull(AaRestartGap.lastEndedAtMs)
        assertTrue(prefs.map.isEmpty())
    }

    // ── what the receiver and the settings are wired to ────────────────────────────────────────────────────

    @Test
    fun `there is no switch for it - not in the Android Auto configuration, not in the settings, not stored, not on the screen`() {
        assertTrue(AaConfig::class.java.declaredFields.none { "wake" in it.name.lowercase() })
        assertTrue(com.reau.app.settings.REauSettings::class.java.declaredFields.none { "wake" in it.name.lowercase() })
        val store = File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText()
        assertFalse(store.contains("wake_aa") || store.contains("WAKE_AA"))
        assertFalse(File("src/main/java/com/reau/app/ui").walkTopDown().any { it.isFile && it.readText().contains("exp_wake_aa") })
        for (folder in listOf("values", "values-pt", "values-es")) {
            assertFalse(folder, File("src/main/res/$folder/strings.xml").readText().contains("exp_wake_aa"))
        }
    }

    @Test
    fun `the receiver wakes through the gate right before each dial, whatever the settings, and keeps the end of an answered session`() {
        val receiver = File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()
        val dialing = receiver.indexOf("waking.dialing({ SystemClock.elapsedRealtime() }, { AaRestartGap.lastEndedAtMs }) { nextSocket(mine, tries = refused.count) }")
        assertTrue("the dial is made inside the gate", dialing > 0)
        assertTrue("the first wait after a stop comes before the gate", receiver.indexOf("waitAfterTheLastStop()\n") in 1 until dialing)
        assertTrue("only the Android Auto that dials in is left alone", receiver.contains("enabled = { callIn == null }"))
        assertFalse(receiver.contains("wakeBeforeDial"))
        assertTrue("a negotiation that got no answer is told to the gate", receiver.contains("if (result == Handshake.MUTE) waking.muteNegotiation()"))
        assertTrue("an answered session leaves its end", receiver.contains("if (answered) AaRestartGap.sessionEnded(context, SystemClock.elapsedRealtime(), System.currentTimeMillis())"))
        assertTrue(receiver.contains("return Handshake.failed(transport.versionAnswered)"))
        assertTrue(
            "the handshake is made inside the look at a silent first negotiation",
            receiver.contains(
                "SystemClock.elapsedRealtime(), AaRestartGap.lastEndedAtMs, silent = { isCurrent(mine) && !transport.versionAnswered }, later = ::runLater,\n" +
                    "            ) { transport.startHandshake(link) }",
            ),
        )
        assertTrue("an answered session leaves its end, whichever way it ends", receiver.contains("            keepEnd(answered)\n"))
        assertTrue("the gate is built from the options and the default wake", receiver.contains("AaWake.forReceiver(\n            wakeOptions, openSettings = ::openAndroidAutoSettings,"))
    }

    @Test
    fun `the wake is the way into Android Auto's settings the app already has for a server that is off`() {
        val receiver = File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()
        assertTrue(receiver.contains("AndroidAuto.openSettings(context, say = ::logReceiver)"))
        val main = File("src/main/java/com/reau/app/MainActivity.kt").readText()
        assertTrue(main.contains("AndroidAutoStore.open(this, say = { RideDiagnostics.log(\"aa-server\", it) })"))
    }
}
