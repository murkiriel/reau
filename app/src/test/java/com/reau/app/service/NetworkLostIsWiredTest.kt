package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Wi-Fi manager and the service need Android to run, so the wiring of the rule of DashSocketNetworkLostTest and DashSessionNetworkLostTest is read from the source, as
 * [DashRecoveryIsWiredTest] does: the dash's network lost reaches the session's sockets before anything else is done about it, and every socket of the app is opened on the
 * dash's network, never on none (a socket opened with no network goes by the phone's default one).
 */
class NetworkLostIsWiredTest {
    private val dir = "src/main/java/com/reau/app/"
    private val wifi = File(dir + "dash/DashWifiManager.kt").readText()
    private val live = File(dir + "service/LiveSides.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the manager says whose loss it is first, then tells the sockets, with the network that went, before it forgets it`() {
        val lost = wifi.between("private fun bikeLost(lost: Network) {", "network = null")
        assertTrue(lost.contains("if (!NetworkLoss.isCurrent(lost, network)) return"))
        assertTrue(lost.contains("runCatching { onNetworkLost?.invoke(lost) }"))
        assertTrue("whose loss is asked before the sockets are told", lost.indexOf("NetworkLoss.isCurrent(") < lost.indexOf("onNetworkLost?.invoke(lost)"))
        assertTrue("before the rider is asked anything and before the wish is read", lost.indexOf("onNetworkLost?.invoke(lost)") < lost.indexOf("if (!wantConnected) return"))
    }

    @Test
    fun `every callback that ends a link says which network it is about`() {
        assertTrue(wifi.contains("override fun onLost(network: Network) = bikeLost(network)"))
        assertTrue(wifi.contains("networkCallback === this) bikeLost(joined)"))
        assertTrue(wifi.contains("if (lost == joined && network == joined) bikeLost(lost)"))
        assertTrue(wifi.contains("bikeLost(joined)\n"))
        assertEquals("no loss without its network", 0, Regex("""bikeLost\(\)""").findAll(wifi.replace("[bikeLost]", "")).count())
    }

    @Test
    fun `the service hands the loss on to the session, which tells the sockets`() {
        assertTrue(live.contains("wifi.onNetworkLost = { lost -> bikeNetworkLost(lost) }"))
        assertTrue(live.contains("up.onBikeNetworkLost { lost -> session.networkLost(lost) }"))
    }

    @Test
    fun `the session puts its sockets in place through the step that tells them a loss that came meanwhile`() {
        val session = File(dir + "dash/DashSession.kt").readText()
        assertTrue(session.between("private suspend fun openSockets(", "launchStatsLine()").contains("socketOpened(sock, network)"))
        assertTrue(session.between("internal fun socketOpened(", "\n    }").contains("if (network != null && network == lostNetwork)"))
    }

    @Test
    fun `the link to the manager hands the lost network on to whoever listens`() {
        val link = File(dir + "service/DashLinkUp.kt").readText()
        assertTrue(link.contains("override fun onBikeNetworkLost(listener: (Network) -> Unit) {\n        bikeNetworkLostListener = listener\n    }"))
        assertTrue(link.between("fun bikeNetworkLost(network: Network) {", "}").contains("bikeNetworkLostListener?.invoke(network)"))
    }

    @Test
    fun `the sockets of the phone's own setup are opened on the dash's network or not at all`() {
        assertTrue(live.contains("dashSocket = DashSocket::onNetwork,"))
        assertEquals("only the test setup's default opens one with no network", 1, Regex("""DashSocket\(it\)""").findAll(live).count())
    }
}
