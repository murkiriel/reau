package com.reau.app.debug

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.pod.FakePodTransport
import com.reau.app.pod.PodClockFormat
import com.reau.app.pod.PodDropCause
import com.reau.app.pod.PodGatt
import com.reau.app.pod.PodProtocol
import com.reau.app.pod.PodRxPath
import com.reau.app.pod.PodStore
import com.reau.app.pod.PodWriteKind
import com.reau.app.pod.VirtualClock
import java.io.File
import java.time.LocalTime
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lab screen's model, over the fake pod: the buttons send what they say, what comes back is told with the path it came by, and no line has the pod's address. */
class PodLabModelTest {
    private val mac = com.reau.app.pod.testAddress()
    private val clock = VirtualClock()
    private val fake = FakePodTransport(clock)
    private val store = PodStore(KeystoreBackedPrefsTest.FakePrefs())
    private var phoneIs24 = true
    private val model = PodLabModel(
        fake, store, stamp = { "t" }, wallClock = { LocalTime.of(13, 5) }, clockFormat = { PodClockFormat.ofPhone(phoneIs24) },
    )

    private fun run(ms: Long) {
        clock.nowMs += ms
        fake.step()
    }

    private fun link() {
        model.scan()
        run(300)
        model.connect()
        run(400)
    }

    @Test
    fun `a PIN the pod took is kept as paired in the store, and the screen says it`() {
        store.remember(mac)
        assertFalse(store.paired)
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 1)))
        assertTrue("the store keeps the pairing", store.paired)
        assertEquals("a pod (paired)", model.state.value.known)
        assertTrue(model.state.value.notes.any { "paired: the pod took the PIN" in it })
    }

    @Test
    fun `a pod not kept yet is kept by the transport first, then as paired`() {
        fake.onConfirm = { store.remember(mac) }
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 1)))
        assertEquals("a pod (paired)", store.describe())
    }

    @Test
    fun `a PIN the pod refused, or any other answer, does not pair`() {
        store.remember(mac)
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 0)))
        model.onRx(PodRxPath.NOTIFY, PodProtocol.seal(byteArrayOf(0x03, 7, 5, 1)))
        model.onRx(PodRxPath.NOTIFY, byteArrayOf(0x20))
        assertFalse(store.paired)
        assertEquals("a pod (not paired)", store.describe())
        assertFalse(model.state.value.notes.any { "paired" in it })
    }

    @Test
    fun `a PIN taken with no pod kept pairs nothing and breaks nothing`() {
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 1)))
        assertFalse(store.paired)
        assertEquals("no pod known", model.state.value.known)
    }

    @Test
    fun `a scan finds the pod, a connection brings the link up, and the stage follows`() {
        assertEquals(PodLabStage.IDLE, model.state.value.stage)
        model.scan()
        assertEquals(PodLabStage.SCANNING, model.state.value.stage)
        run(300)
        assertEquals(PodLabStage.FOUND, model.state.value.stage)
        model.connect()
        assertEquals(PodLabStage.CONNECTING, model.state.value.stage)
        run(400)
        assertEquals(PodLabStage.READY, model.state.value.stage)
        assertTrue(model.state.value.notes.any { "a pod was found" in it })
    }

    @Test
    fun `the buttons send the frames of the protocol, byte for byte, and say what was sent`() {
        link()
        assertTrue(model.showPin())
        run(20)
        assertTrue(model.resume())
        run(20)
        assertTrue(model.ping())
        run(20)
        assertTrue(model.setClock())
        run(20)
        assertTrue(model.sendTestFrame())
        run(20)
        val sent = fake.received.map { it.bytes.toList() }
        assertEquals(PodProtocol.showPin().toList(), sent[0])
        assertEquals(PodProtocol.resume().toList(), sent[1])
        assertEquals(PodProtocol.pingVersion().toList(), sent[2])
        assertEquals(PodProtocol.setTime(13, 5, PodClockFormat.H24).toList(), sent[3])
        val test = fake.received.last().bytes
        assertEquals(0x10, test[0].toInt())
        assertEquals(0x11, test[1].toInt())
        assertEquals("a left turn", 0x14, test[2].toInt())
        assertEquals("in 200 m", 200, ((test[3].toInt() and 0xFF) shl 8) or (test[4].toInt() and 0xFF))
        assertTrue(PodProtocol.isValid(test))
        assertTrue(model.state.value.notes.any { "sent 10 11 (a left turn in 200 m)" in it })
    }

    @Test
    fun `the clock is set in the phone's own format, the only source of it`() {
        link()
        phoneIs24 = false
        model.setClock()
        run(20)
        assertArrayEquals(PodProtocol.setTime(13, 5, PodClockFormat.H12), fake.received.last().bytes)
    }

    @Test
    fun `a PIN of one to six digits is sent and another is not`() {
        link()
        assertFalse(model.sendPin(""))
        assertFalse(model.sendPin("1234567"))
        assertFalse(model.sendPin("12a4"))
        assertTrue(fake.received.isEmpty())
        assertTrue(model.state.value.notes.first().startsWith("t the PIN is 1 to 6 digits"))
        assertTrue(model.sendPin("123456"))
        run(20)
        assertArrayEquals(PodProtocol.pin("123456"), fake.received.single().bytes)
    }

    @Test
    fun `with no link nothing is sent and the lab says so`() {
        assertFalse(model.sendTestFrame())
        assertFalse(model.ping())
        assertTrue(fake.received.isEmpty())
        assertTrue(model.state.value.notes.first().startsWith("t not sent"))
    }

    @Test
    fun `what the pod says is shown newest first with the path it came by and what it means`() {
        model.onRx(PodRxPath.NOTIFY, PodProtocol.seal(byteArrayOf(0x03, 1, 2)))
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 1)))
        val heard = model.state.value.heard
        assertEquals(2, heard.size)
        assertTrue(heard[0], "[SERVER]" in heard[0] && "20 01" in heard[0] && "Auth(accepted=true)" in heard[0])
        assertTrue(heard[1], "[NOTIFY]" in heard[1] && "03 01 02" in heard[1] && "Version(major=1, minor=2" in heard[1])
    }

    @Test
    fun `the lists keep the last 200 lines`() {
        repeat(250) { model.onRx(PodRxPath.NOTIFY, byteArrayOf(0x10)) }
        assertEquals(200, model.state.value.heard.size)
        repeat(250) { model.onNote("n$it") }
        assertEquals(200, model.state.value.notes.size)
        assertEquals("t n249", model.state.value.notes.first())
    }

    @Test
    fun `the characteristic's properties and descriptors are shown once the services are found`() {
        model.onCharacteristic(
            PodGatt.PROPERTY_WRITE_NO_RESPONSE or PodGatt.PROPERTY_NOTIFY, PodWriteKind.NO_RESPONSE, listOf(PodGatt.CLIENT_CONFIG_UUID),
        )
        assertEquals("WRITE_NO_RESPONSE|NOTIFY, write NO_RESPONSE", model.state.value.properties)
        assertEquals("00002902", model.state.value.descriptors)
        model.onCharacteristic(PodGatt.PROPERTY_WRITE, PodWriteKind.WITH_RESPONSE, emptyList())
        assertEquals("WRITE, write WITH_RESPONSE", model.state.value.properties)
        assertEquals("none", model.state.value.descriptors)
        assertNull(PodLabState().properties)
    }

    @Test
    fun `the link the pod ends and the one the phone ends are told`() {
        link()
        fake.dropByPod()
        run(10)
        assertEquals(PodLabStage.ENDED, model.state.value.stage)
        assertTrue(model.state.value.notes.first(), "link ended: POD" in model.state.value.notes.first())
        model.onDisconnected(PodDropCause.OTHER)
        assertTrue("link ended: OTHER" in model.state.value.notes.first())
        model.disconnect()
        assertEquals(PodLabStage.IDLE, model.state.value.stage)
    }

    @Test
    fun `forgetting the pod empties the store, and a stopped scan goes back to idle`() {
        store.remember(mac)
        model.forget()
        assertNull(store.address)
        assertEquals("no pod known", model.state.value.known)
        model.scan()
        model.stopScan()
        assertEquals(PodLabStage.IDLE, model.state.value.stage)
        assertFalse(fake.scanning)
    }

    @Test
    fun `no text the lab shows has the pod's address, through a whole session`() {
        store.remember(mac)
        store.markPaired()
        link()
        model.onCharacteristic(PodGatt.PROPERTY_WRITE, PodWriteKind.WITH_RESPONSE, emptyList())
        model.sendTestFrame()
        model.forget()
        val s = model.state.value
        val all = (s.heard + s.notes + listOfNotNull(s.known, s.properties, s.descriptors)).joinToString("\n").lowercase()
        assertFalse(all, mac.lowercase() in all || "aa:bb" in all || "aabbcc" in all)
        assertEquals("no pod known", s.known)
    }

    @Test
    fun `nothing the lab can send is a frame that updates the pod, whatever button is pressed`() {
        link()
        model.showPin()
        run(100)
        model.resume()
        run(100)
        model.ping()
        run(100)
        model.setClock()
        run(100)
        model.sendPin("123456")
        run(100)
        model.sendTestFrame()
        run(100)
        assertEquals(6, fake.received.size)
        for (rx in fake.received) {
            assertTrue(rx.hex, PodProtocol.isSendable(rx.bytes))
            assertFalse(rx.hex, rx.opcode == 0x02 || rx.opcode in 0x04..0x0A)
        }
        val source = File("src/debug/java/com/reau/app/debug/PodLabModel.kt").readText()
        assertEquals("the lab's frames are all made by PodProtocol: it has no way to send bytes of its own", 0, Regex("""transport\.write\((?!frame\))""").findAll(source).count())
        assertEquals(1, Regex("""transport\.write\(""").findAll(source).count())
    }

    @Test
    fun `the PIN and the serial are masked on the screen, the rest of the bytes are not`() {
        link()
        model.sendPin("123456")
        run(50)
        val sent = model.state.value.notes.first { "the PIN" in it }
        assertTrue(sent, "20 ** ** ** ** ** ** 00 00 00 00 00 00 00 00 00 00 00 ** **" in sent)
        assertFalse(sent, "31" in sent.substringAfter("20 ") || "36" in sent)
        model.onRx(PodRxPath.NOTIFY, PodProtocol.seal(byteArrayOf(0x30, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49)))
        val serial = model.state.value.heard.first()
        assertTrue(serial, "[NOTIFY] 30 ** ** ** ** ** ** ** ** ** 00" in serial)
        assertFalse(serial, "41" in serial || "ABCDEFGHI" in serial || "text=" in serial)
        assertTrue(serial, "(Serial)" in serial)
        model.onRx(PodRxPath.SERVER, PodProtocol.seal(byteArrayOf(0x20, 1)))
        assertTrue("an answer of the PIN is not masked", "20 01" in model.state.value.heard.first())
        assertEquals("21 00", PodLabModel.shown(PodProtocol.resume(), outgoing = true).take(5))
        assertEquals("a reply 20 is not a PIN", PodLabModel.hex(PodProtocol.seal(byteArrayOf(0x20, 1))), PodLabModel.shown(PodProtocol.seal(byteArrayOf(0x20, 1)), outgoing = false))
        assertEquals("", PodLabModel.shown(ByteArray(0), outgoing = true))
    }

    @Test
    fun `the lab counts the other devices and shows whether a pod is kept, never a name`() {
        assertFalse(model.state.value.kept)
        model.onOthersSeen(3)
        assertEquals(3, model.state.value.others)
        store.remember(mac)
        model.scan()
        assertTrue(model.state.value.kept)
        model.forget()
        assertFalse(model.state.value.kept)
        val screen = File("src/debug/java/com/reau/app/debug/PodLabScreen.kt").readText()
        assertTrue(screen, "stringResource(R.string.pod_lab_others, state.others)" in screen)
        assertTrue(screen, "if (state.kept) lines + stringResource(R.string.pod_lab_kept) else lines" in screen)
    }

    @Test
    fun `the lab's code never writes the address anywhere`() {
        for (file in listOf("PodLabModel.kt", "PodLabScreen.kt", "PodLabActivity.kt")) {
            val text = File("src/debug/java/com/reau/app/debug/$file").readText()
            assertFalse("$file reads the address", Regex("""\.address\b""").containsMatchIn(text))
            assertFalse("$file logs", Regex("""\bLog\.""").containsMatchIn(text) || "RideDiagnostics" in text)
        }
    }
}
