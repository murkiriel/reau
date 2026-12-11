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
    private val model = PodLabModel(fake, store, stamp = { "t" }, wallClock = { LocalTime.of(13, 5) })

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
    fun `the clock is set in the format the store keeps`() {
        link()
        model.setClockFormat(PodClockFormat.H12)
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
        assertTrue(heard[1], "[NOTIFY]" in heard[1] && "03 01 02" in heard[1] && "Version(major=1, minor=2)" in heard[1])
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
            PodGatt.PROPERTY_WRITE_NO_RESPONSE or PodGatt.PROPERTY_NOTIFY, PodWriteKind.NO_RESPONSE, listOf(PodGatt.CLIENT_CONFIG_UUID, PodGatt.USER_DESCRIPTION_UUID),
        )
        assertEquals("WRITE_NO_RESPONSE|NOTIFY, write NO_RESPONSE", model.state.value.properties)
        assertEquals("00002902, 00002901", model.state.value.descriptors)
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
    fun `the lab's code never writes the address anywhere`() {
        for (file in listOf("PodLabModel.kt", "PodLabScreen.kt", "PodLabActivity.kt")) {
            val text = File("src/debug/java/com/reau/app/debug/$file").readText()
            assertFalse("$file reads the address", Regex("""\.address\b""").containsMatchIn(text))
            assertFalse("$file logs", Regex("""\bLog\.""").containsMatchIn(text) || "RideDiagnostics" in text)
        }
    }
}
