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
    fun `the manager asks what a loss means, tells the sockets first, then loses the link, as the reaction says`() {
        assertEquals("react(lost, NetworkLoss.ofRequest(lost, network))", wifi.between("private fun bikeLost(lost: Network) {", "\n    }").trim())
        val react = wifi.between("private fun react(lost: Network, reaction: NetworkLoss.Reaction) {", "\n    }")
        assertTrue(react.contains("if (reaction.tellSockets) socketsLost(lost)"))
        assertTrue(react.contains("if (reaction.linkLost) linkLost(lost)"))
        assertTrue("the sockets are told first", react.indexOf("socketsLost(lost)") < react.indexOf("linkLost(lost)"))
        assertTrue(wifi.between("private fun socketsLost(lost: Network) {", "\n    }").contains("runCatching { onNetworkLost?.invoke(lost) }"))
        val link = wifi.between("private fun linkLost(lost: Network) {", "network = null")
        assertTrue("whoever wants the dash, the sockets were told already", link.startsWith("\n        if (!wantConnected) return"))
        assertTrue("the manager's own state is the current network's only", !link.contains("isCurrent("))
    }

    @Test
    fun `every callback that ends a link says which network it is about`() {
        assertTrue(wifi.contains("override fun onLost(network: Network) = bikeLost(network)"))
        assertTrue(wifi.contains("{\n            react(network, NetworkLoss.ofWatcher(network, joined, this@DashWifiManager.network, inForce = networkCallback === this))\n"))
        assertTrue(wifi.contains("{\n                react(lost, NetworkLoss.ofWatcher(lost, joined, network, inForce = true))\n"))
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
        assertTrue(session.between("private suspend fun openSockets(", "launchStatsLine(mine)").contains("socketOpened(sock, network)"))
        assertTrue(session.between("internal fun socketOpened(", "\n    }").contains("!lostNetworks.contains(network)"))
    }

    @Test
    fun `sockets born silenced lose the session on the spot`() {
        val session = File(dir + "dash/DashSession.kt").readText()
        val open = session.between("private suspend fun openSockets(", "private fun openThroughLocalAddress(")
        assertTrue(open.contains("val bornSilenced = socketOpened(sock, network)"))
        val tail = open.substringAfter("launchStatusHeartbeat(sock, mine)")
        assertTrue(tail.contains("if (bornSilenced) {"))
        assertTrue(tail.contains("fail(NetworkSwitch.SILENCED_FAILURE, mine)"))
    }

    @Test
    fun `the link to the manager hands the lost network on to whoever listens`() {
        val link = File(dir + "service/DashLinkUp.kt").readText()
        assertTrue(link.contains("override fun onBikeNetworkLost(listener: (Network) -> Unit) {\n        bikeNetworkLostListener = listener\n    }"))
        assertTrue(link.between("fun bikeNetworkLost(network: Network) {", "}").contains("bikeNetworkLostListener?.invoke(network)"))
    }

    @Test
    fun `the sockets of the phone's own setup are opened on the dash's network or not at all`() {
        assertTrue(live.contains("dashSocket = { DashSocket.onNetwork(it, phoneLink::dashRoutes) },"))
        assertEquals("only the test setup's default opens one with no network", 1, Regex("""DashSocket\(it\)""").findAll(live).count())
    }
}
