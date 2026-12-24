package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The wake of Android Auto in the Tripper Pod's mode (14/12/2026): its settings screen would be left in front of the full screen, so the pod looks where REau is before the wake and, after the
 * wake's wait, if the settings really opened, asks REau back ([WakeAround]); the dial follows. The dash mode's wake is the same as ever, with no look and no ask. The pod's other way, kept as a
 * switch (`byScreen` false), opens nothing. A fake wake, a fake pause and a fake [WakeAround] say what is done and in what order.
 */
class AaWakePodTest {
    private val events = mutableListOf<String>()
    private val now = 1_000_000L

    private val around = object : WakeAround {
        override fun before() { events += "look" }
        override fun after() { events += "ask back" }
    }

    private fun gate(
        byScreen: Boolean = true,
        around: WakeAround = WakeAround.None,
        opened: Boolean = true,
        wake: () -> Boolean = { events += "wake"; opened },
    ) = AaWake(
        enabled = { true }, wake = wake, pause = { events += "pause $it" }, say = { events += "say: $it" }, byScreen = byScreen, around = around,
    )

    private fun dial(gate: AaWake, endedAtMs: Long?) = gate.dialing({ now }, { endedAtMs }) { events += "dial" }

    private fun said() = events.filter { it.startsWith("say: ") }.map { it.removePrefix("say: ") }

    private fun steps() = events.filterNot { it.startsWith("say: ") }

    // ── the other way: no settings in the pod ───────────────────────────────────────────────────────────────

    @Test
    fun `with the wake by screen off the first dial inside the window opens nothing, waits nothing and says so`() {
        dial(gate(byScreen = false), now - 60_000)
        assertEquals(1, said().size)
        assertTrue(said().single(), said().single().startsWith(AaWake.NOT_WAKING_FOR_POD))
        assertTrue("the reason is in the line", "before the first dial" in said().single() && "60 s ago" in said().single())
        assertFalse("the settings are not opened: $events", "wake" in events)
        assertFalse("no wait for a wake that was not made: $events", events.any { it.startsWith("pause") })
        assertEquals("the dial goes on, at once", "dial", events.last())
    }

    @Test
    fun `with the wake by screen off a mute negotiation does not open the settings either, and the line is once for each reason`() {
        val pod = gate(byScreen = false)
        dial(pod, null)
        events.clear()
        pod.muteNegotiation()
        dial(pod, now - 60_000)
        assertFalse("the settings are not opened: $events", "wake" in events)
        assertFalse(events.any { it.startsWith("pause") })
        assertTrue(said().single(), said().single().startsWith(AaWake.NOT_WAKING_FOR_POD) && "no answer" in said().single())
        assertEquals("dial", events.last())
        events.clear()
        dial(pod, now - 60_000)
        assertEquals(listOf("dial"), events)
    }

    @Test
    fun `with the wake by screen off, outside the window, nothing is said and nothing is held back`() {
        dial(gate(byScreen = false, around = around), now - 3_000)
        assertEquals(listOf("dial"), events)
    }

    @Test
    fun `with the wake by screen off nothing is looked at and nothing asked back, since nothing is opened`() {
        dial(gate(byScreen = false, around = around), now - 60_000)
        assertFalse("look" in events || "ask back" in events || "wake" in events)
    }

    @Test
    fun `what the USB explains is said as before with the wake by screen off, not as a wake held back for the screen`() {
        val pod = AaWake(
            enabled = { true }, wake = { events += "wake"; true }, pause = { events += "pause $it" }, say = { events += "say: $it" },
            usbExplains = { true }, byScreen = false,
        )
        dial(pod, now - 60_000)
        assertEquals(listOf("say: ${AaWake.NOT_WAKING_FOR_USB}", "dial"), events)
    }

    // ── the dash mode: the wake as always ───────────────────────────────────────────────────────────────────

    @Test
    fun `in the dash mode the wake is made as always, before the first dial and after the first mute, with the same wait and no look`() {
        // The panel's way: no argument at all, as the receiver of the dash mode builds it.
        val panel = AaWake(enabled = { true }, wake = { events += "wake"; true }, pause = { events += "pause $it" }, say = { events += "say: $it" })
        dial(panel, now - 60_000)
        assertEquals(listOf("wake", "pause ${AaWake.WAIT_MS}", "dial"), steps())
        assertTrue(said().single(), said().single().startsWith("waking Android Auto before the first dial"))
        assertFalse(said().any { AaWake.NOT_WAKING_FOR_POD in it })
        events.clear()
        panel.muteNegotiation()
        dial(panel, now - 60_000)
        assertEquals(listOf("wake", "pause ${AaWake.WAIT_MS}", "dial"), steps())
        assertTrue(said().single(), said().single().startsWith("waking Android Auto after a negotiation"))
    }

    @Test
    fun `in the dash mode a wake that opened nothing is waited for and the dial follows, as before`() {
        dial(gate(opened = false), now - 60_000)
        assertEquals(listOf("wake", "pause ${AaWake.WAIT_MS}", "dial"), steps())
    }

    // ── the pod: look, wake, wait, ask back, dial ───────────────────────────────────────────────────────────

    @Test
    fun `in the pod's mode REau is looked at before the wake, asked back after its wait and the dial follows`() {
        dial(gate(around = around), now - 60_000)
        assertEquals(listOf("look", "wake", "pause ${AaWake.WAIT_MS}", "ask back", "dial"), steps())
    }

    @Test
    fun `the ask back comes after a mute negotiation's wake too, once for each wake`() {
        val pod = gate(around = around)
        dial(pod, null)
        events.clear()
        pod.muteNegotiation()
        dial(pod, now - 60_000)
        assertEquals(listOf("look", "wake", "pause ${AaWake.WAIT_MS}", "ask back", "dial"), steps())
        events.clear()
        dial(pod, now - 60_000)
        assertEquals("no wake, no look, no ask: $events", listOf("dial"), events)
    }

    @Test
    fun `no wake due means no look and no ask back`() {
        dial(gate(around = around), now - 3_000)
        assertEquals(listOf("dial"), events)
    }

    @Test
    fun `a wake that opened nothing asks nothing back, and the dial goes on after the wait`() {
        dial(gate(around = around, opened = false), now - 60_000)
        assertEquals(listOf("look", "wake", "pause ${AaWake.WAIT_MS}", "dial"), steps())
    }

    @Test
    fun `a wake that threw asks nothing back, says it failed and the dial goes on`() {
        dial(gate(around = around, wake = { error("no activity") }), now - 60_000)
        assertFalse("ask back" in events)
        assertEquals("dial", events.last())
        assertTrue(said().toString(), said().any { it.startsWith("the wake failed") })
    }

    @Test
    fun `an ask back that throws does not stop the dial and is said`() {
        val broken = object : WakeAround {
            override fun after() {
                error("refused")
            }
        }
        dial(gate(around = broken), now - 60_000)
        assertEquals("dial", events.last())
        assertTrue(said().toString(), said().any { it.startsWith("what follows the wake failed") })
    }

    @Test
    fun `a look that throws does not stop the wake, and the ask back still comes`() {
        val broken = object : WakeAround {
            override fun before() {
                error("no look")
            }
            override fun after() { events += "ask back" }
        }
        dial(gate(around = broken), now - 60_000)
        assertEquals(listOf("wake", "pause ${AaWake.WAIT_MS}", "ask back", "dial"), steps())
        assertTrue(said().toString(), said().any { it.startsWith("what comes before the wake failed") })
    }

    // ── the gate the receiver builds from its options ───────────────────────────────────────────────────────

    private fun forReceiver(options: AaReceiver.Options, openSettings: () -> Boolean = { events += "settings"; true }) = AaWake.forReceiver(
        options, openSettings = openSettings, enabled = { true }, pause = { events += "pause $it" }, say = { events += "say: $it" }, usbExplains = { false },
    )

    @Test
    fun `the pod's options give a gate that looks, wakes, waits the options' time, asks back and dials, in that order`() {
        val options = AaReceiver.Options(timing = AaReceiver.Timing(wakeWaitMs = 55), wakeAround = around)
        dial(forReceiver(options), now - 60_000)
        assertEquals(listOf("look", "settings", "pause 55", "ask back", "dial"), steps())
    }

    @Test
    fun `the default options give the dash mode's gate, with the settings opened, the default wait, and no look or ask`() {
        val options = AaReceiver.Options()
        assertTrue("the wake by screen is on by default", options.wakeByScreen)
        dial(forReceiver(options), now - 60_000)
        assertEquals(listOf("settings", "pause ${AaWake.WAIT_MS}", "dial"), steps())
    }

    @Test
    fun `a wake given in the options (a test's) replaces the settings and counts as opened`() {
        val options = AaReceiver.Options(wake = { events += "custom" }, wakeAround = around)
        dial(forReceiver(options), now - 60_000)
        assertEquals(listOf("look", "custom", "pause ${AaWake.WAIT_MS}", "ask back", "dial"), steps())
    }

    @Test
    fun `settings that did not open, as the receiver's default wake says, ask nothing back`() {
        val options = AaReceiver.Options(wakeAround = around)
        dial(forReceiver(options, openSettings = { events += "settings"; false }), now - 60_000)
        assertEquals(listOf("look", "settings", "pause ${AaWake.WAIT_MS}", "dial"), steps())
    }

    @Test
    fun `the options with the wake by screen off give a gate that opens nothing`() {
        val options = AaReceiver.Options(wakeByScreen = false, wakeAround = around)
        dial(forReceiver(options), now - 60_000)
        assertEquals(listOf("dial"), steps())
        assertTrue(said().single().startsWith(AaWake.NOT_WAKING_FOR_POD))
    }

    @Test
    fun `the line for the ride log carries nothing private`() {
        val line = AaWake.NOT_WAKING_FOR_POD
        assertFalse(line, Regex("""[0-9a-fA-F]{2}(:[0-9a-fA-F]{2}){5}""").containsMatchIn(line))
        assertTrue(line.startsWith("not waking Android Auto"))
    }

    // The places that need a Context, a Handler or an Application are of the text of the sources, as the other "...IsWired" tests (PodSides is built by the service, REauApp by Android);
    // what each piece decides is held by the tests above and by PodComeBackTest.
    @Test
    fun `the pod's sides, the application and the receiver are wired as the behaviour above assumes`() {
        val pod = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
        assertTrue("the receiver's options are the pod's", "        ).let { PodComeBack.optionsOf(it, comeBack) },\n    )" in pod)
        assertTrue("the activity asked back is REau's own, with the flags that bring its task forward", "Intent(appContext, MainActivity::class.java).addFlags(PodComeBack.FLAGS)" in pod)
        assertTrue("where REau is comes from the watch of the activities", "inFront = { FrontNow.resumed }" in pod)
        assertTrue("the line still waiting is dropped when the link ends", pod.substringAfter("private fun endPodLink() {").substringBefore("if (!linkOpen) return").contains("comeBack.cancel()"))
        assertTrue("the line that waits is a callback of the handler that can be removed", "handler.postDelayed(run, ms); { handler.removeCallbacks(run) }" in pod)
        assertTrue("the application starts the watch with the process", "com.reau.app.service.FrontNow.start(this)" in File("src/main/java/com/reau/app/REauApp.kt").readText())
        val receiver = File("src/main/java/com/reau/app/aa/AaReceiver.kt").readText()
        assertTrue("AaWake.forReceiver(\n            wakeOptions, openSettings = ::openAndroidAutoSettings," in receiver)
        assertTrue("what the default wake tells the gate is whether a screen was left", "return AaWake.leftAScreen(installed) {" in receiver)
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertFalse("the dash's sides never turn it off nor ask anything back", "wakeByScreen" in live || "wakeAround" in live || "PodComeBack" in live)
    }
}
