package com.reau.app.service

import com.reau.app.dash.WifiConnStatus
import com.reau.app.dash.WifiState
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit of 20/10/2026 (bug 11): the observer of the Wi-Fi's outcome was launched on a dispatcher and read the state with
 * `drop(1)`. A Wi-Fi manager that reached its final state before the observer first ran (the connection was already up, or
 * failed at once) had that state dropped, and the link stayed "connecting" for ever. The dispatcher here holds every task
 * until the test runs it, which is the order that went wrong.
 */
class WifiDashLinkUpFastWifiTest {
    /** Runs nothing until [runAll]: a coroutine that is dispatched starts only then. */
    private class Held : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
        fun runAll() {
            while (true) (queue.poll() ?: return).run()
        }
    }

    private val held = Held()
    private val scope = CoroutineScope(SupervisorJob() + held)
    private val wifi = MutableStateFlow(WifiState())
    private val ready = mutableListOf<String>()
    private val failed = mutableListOf<String>()
    private var requests = 0

    private class Known(override var ssid: String = "RE_AB12_345678") : WifiDashLinkUp.Pairing {
        override val ssidPrefix = "RE_"
        override val password = "secret"
        override fun remember(ssid: String) { this.ssid = ssid }
        override fun discover(prefix: String): String? = null
    }

    @After
    fun tearDown() = scope.cancel()

    private fun linkUp(connect: () -> Unit) =
        WifiDashLinkUp(scope, wifi, { null }, { _, _, _ -> connect() }, { }, Known())

    /** The manager asks for the network: from here on its state is about this request. */
    private fun asks() {
        requests++
        wifi.value = WifiState(WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678")
    }

    /** The request out is refused, in the same words every time. */
    private fun isRefused() {
        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "refused", request = requests)
    }

    @Test
    fun `a Wi-Fi that is connected by the time the observer first runs still reports it`() {
        val link = linkUp { wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678") }
        link.start({ ssid, _ -> ready += ssid }, { failed += it })
        held.runAll()
        assertEquals(listOf("RE_AB12_345678"), ready)
        assertTrue("got $failed", failed.isEmpty())
    }

    @Test
    fun `a Wi-Fi that fails at once still reports the failure`() {
        val link = linkUp { wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "no luck") }
        link.start({ ssid, _ -> ready += ssid }, { failed += it })
        held.runAll()
        assertEquals(listOf("no luck"), failed)
        assertTrue("got $ready", ready.isEmpty())
    }

    @Test
    fun `a state that was already final before the start is not taken for this attempt's outcome`() {
        // The previous attempt's ERROR is still the state when the next one begins; only what comes after counts.
        wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", error = "the old failure")
        val link = linkUp { wifi.value = WifiState(WifiConnStatus.REQUESTING, ssid = "RE_AB12_345678") }
        link.start({ ssid, _ -> ready += ssid }, { failed += it })
        held.runAll()
        assertTrue("the old failure was reported: $failed", failed.isEmpty())
        wifi.value = WifiState(WifiConnStatus.CONNECTED, ssid = "RE_AB12_345678")
        held.runAll()
        assertEquals(listOf("RE_AB12_345678"), ready)
    }

    /**
     * A refusal that comes with the request itself (a password Android does not take) finds the state the last one left, and the observer runs only after both: with nothing to tell the
     * two apart it saw one state, never changed, and waited for ever (23/12/2026).
     */
    @Test
    fun `a request refused at once in the words of the one before is heard as well, once each`() {
        val link = linkUp { asks(); isRefused() }
        for (tries in 1..3) {
            link.start({ ssid, _ -> ready += ssid }, { failed += it })
            held.runAll()
            assertEquals("told of each refusal, and of each only once", List(tries) { "refused" }, failed)
        }
        assertEquals("one request for each start", 3, requests)
        assertTrue("got $ready", ready.isEmpty())
    }

    @Test
    fun `the refusal of the request before is not told to the next one, which hears its own and nothing after it`() {
        asks()
        isRefused()
        val link = linkUp { asks() }
        link.start({ ssid, _ -> ready += ssid }, { failed += it })
        held.runAll()
        assertTrue("the refusal before was told: $failed", failed.isEmpty())

        isRefused()
        held.runAll()
        assertEquals(listOf("refused"), failed)

        asks() // whatever comes later is about no start of this link
        isRefused()
        held.runAll()
        assertEquals(listOf("refused"), failed)
    }

    @Test
    fun `the projection tries again after each refusal at once, one try at a time`() {
        val link = linkUp { asks(); isRefused() }
        var projection = Projection()
        val waits = mutableListOf<ProjectionEffect.RetryDashIn>()
        fun on(event: ProjectionEvent) {
            val step = ProjectionMachine.step(projection, event)
            projection = step.state
            waits += step.effects.filterIsInstance<ProjectionEffect.RetryDashIn>()
            if (ProjectionEffect.StartDash in step.effects) {
                link.start({ ssid, _ -> ready += ssid }, { on(ProjectionEvent.DashChanged(WifiDashLinkUp.linkAfterFailure(it))) })
            }
        }
        on(ProjectionEvent.Start)
        on(ProjectionEvent.Prepared)
        for (tries in 1..3) {
            held.runAll()
            assertEquals("the projection waits for a request that was already refused", DashLink.DROPPED, projection.dash)
            assertEquals("one wait for each refusal", tries, waits.size)
            assertEquals("one request for each try", tries, requests)
            on(ProjectionEvent.DashRetryDue)
        }
    }

    /** The radio goes off after the link up looked at it: the manager ends the attempt unasked, in the same words each time, counted as a request of its own. */
    @Test
    fun `an attempt the manager could not ask for is reported, also the second time in the same words`() {
        val link = linkUp {
            requests++
            wifi.value = WifiState(WifiConnStatus.ERROR, ssid = "RE_AB12_345678", cause = "radio off", request = requests)
        }
        repeat(2) {
            link.start({ ssid, _ -> ready += ssid }, { failed += it })
            held.runAll()
        }
        assertEquals(listOf("radio off", "radio off"), failed)
    }

    @Test
    fun `the manager ends an attempt it cannot ask for only while nothing was got, or with the rider waiting for the window`() {
        val manager = java.io.File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()
        val off = manager.substringAfter("private fun radioOffNoRequest()").substringBefore("private fun useAlreadyConnectedNetwork()")
        assertTrue("told apart from the mid-session skip before it is forgotten", "if (!everConnected || riderJustUnlocked()) endUnasked()\n        everConnected = false\n" in off)
        val end = manager.substringAfter("private fun endUnasked()").substringBefore("private fun useAlreadyConnectedNetwork()")
        assertTrue(end, "requests++\n" in end)
        assertTrue(end, "status = WifiConnStatus.ERROR" in end)
    }
}
