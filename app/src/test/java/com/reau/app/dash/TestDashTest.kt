package com.reau.app.dash

import android.net.Network
import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.SettingsStore
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The trial of a test phone in the dash's place: where the commands and the video go, and above all when they stay where they always went. */
class TestDashTest {
    @get:Rule val phonePorts = PhonePortsRule()

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var log: File
    private val sockets = mutableListOf<DashSocket>()
    private var sender: DatagramSocket? = null
    private var reads = 0

    @Before
    fun logToFile() {
        log = tmp.newFile("ride-test-dash.log")
        RideDiagnostics.testOnlySetFile(log)
    }

    @After
    fun off() {
        sockets.forEach { it.close() }
        sender?.close()
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
        RideDiagnostics.testOnlyReset()
    }

    private fun ip(text: String) = InetAddress.getByName(text)

    private fun routes(phone: String? = "10.1.2.7", gateway: String? = null, dhcp: String? = null) =
        TestDash.Routes(listOfNotNull(ip("fe80::1"), phone?.let(::ip)), gateway?.let(::ip), dhcp?.let(::ip))

    private fun turnOn(on: Boolean = true) =
        DashTrials.apply(if (on) setOf(DashTrial.TEST_DASH) else emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    // Through the local address: the one way a JVM can open these sockets. The loopback is not an address of any dash's network.
    private fun open(read: TestDash.Routes?) =
        DashSocket.onLocalAddress(InetAddress.getLoopbackAddress(), null) { reads++; read }.also { sockets += it }

    private fun usual(s: DashSocket) {
        assertEquals(InetSocketAddress(ip("192.168.1.255"), 2000), s.testOnlyCtrlDest())
        assertEquals(InetSocketAddress(ip("192.168.1.1"), 5000), s.testOnlyRtpDest())
        assertEquals(InetSocketAddress(ip("192.168.1.1"), 2000), s.testOnlyDirectDest())
        assertEquals(ip("192.168.1.1"), s.dashAddress)
    }

    private fun lines(): List<String> {
        RideDiagnostics.logAndWait("ui", "end")
        return log.readLines().filter { "test dash:" in it }
    }

    @Test
    fun `off, the destinations are the usual ones on any network and Android is not asked`() {
        for (read in listOf(routes(gateway = "10.1.2.1"), routes("192.168.1.7", "192.168.1.1"), null)) {
            usual(open(read))
            sockets.removeAt(sockets.lastIndex).close()
        }
        assertEquals(0, reads)
        assertEquals(emptyList<String>(), lines())
        assertEquals(TestDash.Choice.Usual(null), TestDash.choose(false, routes(gateway = "10.1.2.1")))
        assertNull(TestDash.line(TestDash.Choice.Usual(null)))
    }

    @Test
    fun `on the bike's network the destinations are the usual ones, whatever the gateway says`() {
        val kept = TestDash.Choice.Usual(TestDash.Kept.BIKE_NETWORK)
        for (gateway in listOf("192.168.1.1", "192.168.1.254", "10.1.2.1", null)) {
            assertEquals(gateway, kept, TestDash.choose(true, routes("192.168.1.7", gateway, "10.1.2.1")))
        }
        // The address the sockets are bound to counts too, whatever was read.
        assertEquals(kept, TestDash.choose(true, routes(gateway = "10.1.2.1"), ip("192.168.1.9")))
        // The next network is not the bike's.
        assertEquals(ip("192.168.2.1"), (TestDash.choose(true, routes("192.168.2.7", "192.168.2.1")) as TestDash.Choice.Phone).dash)
        turnOn()
        usual(open(routes("192.168.1.7", "192.168.1.1")))
        val said = lines()
        assertEquals(said.toString(), 1, said.size)
        assertTrue(said.single(), "the usual ones" in said.single() && "192.168.1.x" in said.single())
    }

    @Test
    fun `elsewhere the dash is the gateway, else the DHCP server, else where it always was`() {
        fun choose(read: TestDash.Routes?) = TestDash.choose(true, read)
        assertEquals(TestDash.Choice.Phone(ip("10.1.2.1"), "the network's gateway"), choose(routes(gateway = "10.1.2.1", dhcp = "10.1.2.2")))
        assertEquals(TestDash.Choice.Phone(ip("10.1.2.2"), "the DHCP server"), choose(routes(dhcp = "10.1.2.2")))
        assertEquals(TestDash.Choice.Phone(ip("10.1.2.2"), "the DHCP server"), choose(routes(gateway = "0.0.0.0", dhcp = "10.1.2.2")))
        assertEquals(TestDash.Choice.Usual(TestDash.Kept.NO_GATEWAY), choose(routes()))
        assertEquals(TestDash.Choice.Usual(TestDash.Kept.NO_GATEWAY), choose(routes(gateway = "fe80::2")))
        assertEquals(TestDash.Choice.Usual(TestDash.Kept.NO_ADDRESS), choose(routes(phone = null, gateway = "10.1.2.1")))
        assertEquals(TestDash.Choice.Usual(TestDash.Kept.NO_ADDRESS), choose(routes(phone = "169.254.3.4", gateway = "10.1.2.1")))
        assertEquals(TestDash.Choice.Usual(TestDash.Kept.NO_NETWORK), choose(null))
    }

    @Test
    fun `with nothing to go by the sockets are the usual ones and the log says why`() {
        turnOn()
        usual(open(null))
        sockets.removeAt(0).close()
        usual(open(routes()))
        val said = lines()
        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], TestDash.Kept.NO_NETWORK.why in said[0])
        assertTrue(said[1], TestDash.Kept.NO_GATEWAY.why in said[1])
    }

    @Test
    fun `the commands, the direct ones and the video go to the test phone, told once, chosen when the link opens`() {
        turnOn()
        val s = open(routes(gateway = "10.1.2.1"))
        assertEquals(InetSocketAddress(ip("10.1.2.1"), 2000), s.testOnlyCtrlDest())
        assertEquals(InetSocketAddress(ip("10.1.2.1"), 5000), s.testOnlyRtpDest())
        assertEquals(InetSocketAddress(ip("10.1.2.1"), 2000), s.testOnlyDirectDest())
        assertEquals(ip("10.1.2.1"), s.dashAddress)
        turnOn(false)
        assertEquals("the open link keeps its destination", InetSocketAddress(ip("10.1.2.1"), 2000), s.testOnlyCtrlDest())
        val said = lines()
        assertEquals(said.toString(), 1, said.size)
        assertTrue(said.single(), "go to 10.1.2.1 (the network's gateway)" in said.single())
        s.close()
        usual(open(routes(gateway = "10.1.2.1")))
    }

    @Test
    fun `the packets expected are the test phone's`() {
        turnOn()
        val s = open(routes(gateway = "10.1.2.1"))
        val from = DatagramSocket().also { sender = it }
        val bytes = ByteArray(8) { 4 }
        from.send(DatagramPacket(bytes, bytes.size, InetSocketAddress("127.0.0.1", DashSocket.RX_PORT)))
        var got: ByteArray? = null
        repeat(10) { if (got == null) got = s.receiveBlocking() }
        assertArrayEquals(bytes, got)
        RideDiagnostics.logAndWait("ui", "end")
        assertTrue(log.readText(), "not the dash's 10.1.2.1" in log.readText())
    }

    @Test
    fun `a release with the trial stored on keeps the usual destinations and asks nothing`() {
        val stored = KeystoreBackedPrefsTest.FakePrefs().also { it.edit().putBoolean(DashTrial.TEST_DASH.key, true).apply() }
        val settings = SettingsStore(stored, debugBuild = false).load()
        DashTrials.apply(settings.dashTrials.on, settings.noTimeTrial, debugBuild = false)
        usual(open(routes(gateway = "10.1.2.1")))
        // Nor when the choice comes in as it was stored.
        DashTrials.apply(setOf(DashTrial.TEST_DASH), NoTimeTrial.AS_NOW, debugBuild = false)
        sockets.removeAt(0).close()
        usual(open(routes(gateway = "10.1.2.1")))
        assertEquals(0, reads)
    }

    // android.net.Network has no constructor: one made without it, whose bindSocket does nothing in a JVM test. The socket keeps the network it was bound to ([DashSocket.openedOn]).
    private fun network(): Network {
        val type = Class.forName("sun.misc.Unsafe")
        val unsafe = type.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        return type.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Network::class.java) as Network
    }

    @Test
    fun `the network's socket stays on its network, at the usual destinations and at the test phone's`() {
        val dashNetwork = network()
        val cases = listOf(
            Triple(false, routes(gateway = "10.1.2.1"), "192.168.1.255"),
            Triple(true, routes("192.168.1.7", "192.168.1.1"), "192.168.1.255"),
            Triple(true, routes(gateway = "10.1.2.1"), "10.1.2.1"),
        )
        for ((on, read, commandsTo) in cases) {
            turnOn(on)
            DashSocket.onNetwork(dashNetwork) { read }.use {
                assertSame("$on $commandsTo", dashNetwork, it.openedOn)
                assertEquals(ip(commandsTo), it.testOnlyCtrlDest().address)
            }
        }
    }

    @Test
    fun `the sockets on the local address are bound to it and to no network, at either destination`() {
        turnOn()
        for (read in listOf(null, routes(gateway = "10.1.2.1"))) {
            DashSocket.onLocalAddress(InetAddress.getLoopbackAddress(), network()) { read }.use {
                assertNull(it.openedOn)
                assertEquals(InetAddress.getLoopbackAddress(), it.testOnlyBoundTo().first())
            }
        }
    }

    @Test
    fun `the gateway is the one of the IPv4 default route`() {
        val routes = listOf(
            false to ip("10.9.9.9"), true to null, true to ip("fe80::2"), true to ip("0.0.0.0"), true to ip("10.1.2.1"), true to ip("10.1.2.2"),
        )
        assertEquals(ip("10.1.2.1"), TestDash.defaultGateway(routes))
        assertNull(TestDash.defaultGateway(routes.take(4)))
        assertNull(TestDash.defaultGateway(emptyList()))
    }

    // LinkProperties and its routes cannot be made in a JVM test: what reads them is held by its text.
    @Test
    fun `the phone's routes are read from the network asked about and handed over`() {
        val read = File("src/main/java/com/reau/app/dash/PhoneLinkProbe.kt").readText().substringAfter("internal fun dashRoutes(").substringBefore("private companion object")
        assertTrue(read, "val link = network?.let { cm.getLinkProperties(it) } ?: return@runCatching null\n        TestDash.Routes(" in read)
        assertTrue(read, "phone = link.linkAddresses.map { it.address }," in read)
        assertTrue(read, "gateway = TestDash.defaultGateway(link.routes.map { it.isDefaultRoute to it.gateway })," in read)
        assertTrue(read, "android.os.Build.VERSION_CODES.R) link.dhcpServerAddress else null," in read)
    }

    @Test
    fun `the probe asks where the link takes the dash to be, on every path`() {
        val result = PanelProbe.Result(PanelProbe.Verdict.TIMEOUT, 1_001, null)
        assertTrue("TCP 10.1.2.1:2001 " in PanelProbe.line(result, 4, "10.1.2.1"))
        assertTrue("TCP 192.168.1.1:2001 " in PanelProbe.line(result, 4))
        val session = File("src/main/java/com/reau/app/dash/DashSession.kt").readText()
        assertTrue("linkDash = sock.dashAddress.hostAddress.orEmpty()" in session)
        assertTrue("PanelProbe.probe(network, dash)" in session && "PanelProbe.line(result, silentS, dash)" in session)
        assertTrue("localSocketFactory(checkNotNull(facts.ipv4), network)" in session)
        val probe = File("src/main/java/com/reau/app/dash/PanelProbe.kt").readText()
        assertTrue("it.connect(InetSocketAddress(dash, PORT), TIMEOUT_MS)" in probe)
    }
}
