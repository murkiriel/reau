package com.reau.app.aa

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The emulator identity ([AaConfig.dhuIdentity], "Aparecer como o emulador do Google", the owner's request of 10/12/2026), on the wire: maker "Google" and model "Desktop Head Unit" in place
 * of "REau", under a vehicle id of its own. As in [MotorcycleAnnouncementTest], the bytes are read with a minimal reader of the wire format and the head unit info is read in the numbering
 * of Android Auto's own copy of the message (1 make, 2 model, 3 year, 4 vehicle_id, 5 head_unit_make, 6 head_unit_model, 7 software build, 8 software version, 9 vehicle_type), because this app's
 * generated class numbers its strings in another order and the car announcement's info goes out in that order.
 * Off, the response is byte for byte the one of before the key: the golden bytes are held by ServiceDiscoveryNavigationTest, and here the whole message is compared, car and motorcycle.
 */
class DhuIdentityAnnouncementTest {
    private class Field(val number: Int, val varint: Long?, val bytes: ByteArray?) {
        val text: String get() = String(bytes!!, Charsets.UTF_8)
    }

    private fun fields(bytes: ByteArray): List<Field> {
        val input = CodedInputStream.newInstance(bytes)
        val out = mutableListOf<Field>()
        while (!input.isAtEnd) {
            val tag = input.readTag()
            val number = WireFormat.getTagFieldNumber(tag)
            when (WireFormat.getTagWireType(tag)) {
                WireFormat.WIRETYPE_VARINT -> out += Field(number, input.readInt64(), null)
                WireFormat.WIRETYPE_LENGTH_DELIMITED -> out += Field(number, null, input.readByteArray())
                else -> fail("field $number: a wire type this test does not expect")
            }
        }
        return out
    }

    private fun payload(config: AaConfig): ByteArray = ServiceDiscoveryResponse(config).data.let { it.copyOfRange(HEADER, it.size) }
    private fun top(config: AaConfig): List<Field> = fields(payload(config))
    private fun info(config: AaConfig): List<Field> = fields(top(config).single { it.number == HEADUNIT_INFO }.bytes!!)

    private val car = AaConfig(dhuIdentity = true)
    private val moto = AaConfig(dhuIdentity = true, motorcycle = true)
    private val version = com.reau.app.BuildConfig.VERSION_NAME

    @Test
    fun `the configuration is off by default`() {
        assertFalse(AaConfig().dhuIdentity)
        assertFalse(AaConfig(motorcycle = true, navigation = true, audio = true, media = true, phone = true).dhuIdentity)
    }

    @Test
    fun `the default settings of the test build announce the emulator in the car and in the motorcycle mode, and a release's default announces REau`() {
        val defaults = com.reau.app.settings.REauSettings()
        for (moto in listOf(false, true)) {
            val dev = defaults.copy(announceMotorcycle = moto).aaConfigOf(debugBuild = true)
            assertTrue(dev.dhuIdentity)
            assertEquals("Google", info(dev)[0].text)
            assertEquals("Desktop Head Unit", info(dev)[1].text)
            val published = defaults.copy(announceMotorcycle = moto).aaConfigOf(debugBuild = false)
            assertFalse(published.dhuIdentity)
            assertArrayEquals(ServiceDiscoveryResponse(published.copy(dhuIdentity = false)).data, ServiceDiscoveryResponse(published).data)
            assertNotEquals("Google", info(published)[0].text)
        }
    }

    @Test
    fun `off, the whole response is the same bytes as before the key, car and motorcycle, with every optional service too`() {
        for (base in listOf(AaConfig(), AaConfig(motorcycle = true), AaConfig(navigation = true, audio = true, media = true, phone = true, touch = true, density = 240))) {
            assertArrayEquals(ServiceDiscoveryResponse(base).data, ServiceDiscoveryResponse(base.copy(dhuIdentity = false)).data)
        }
        // and what those bytes say is still REau's: no word of the emulator anywhere in them
        for (config in listOf(AaConfig(), AaConfig(motorcycle = true))) {
            val text = String(ServiceDiscoveryResponse(config).data, Charsets.ISO_8859_1)
            assertFalse(text, "Google" in text || "Desktop" in text || "dhu" in text)
        }
        assertEquals("reau", ServiceDiscoveryResponse.vehicleIdOf(AaConfig()))
        assertEquals("reau-moto-1", ServiceDiscoveryResponse.vehicleIdOf(AaConfig(motorcycle = true)))
    }

    @Test
    fun `on, in the motorcycle mode the head unit info goes out in Android Auto's numbering with Google, Desktop Head Unit, the new id and vehicle type 3`() {
        val read = info(moto)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9), read.map { it.number })
        assertEquals("1 make", "Google", read[0].text)
        assertEquals("2 model", "Desktop Head Unit", read[1].text)
        assertEquals("3 year", "2026", read[2].text)
        assertEquals("4 vehicle_id", "reau-dhu-moto-1", read[3].text)
        assertEquals("5 head_unit_make", "Google", read[4].text)
        assertEquals("6 head_unit_model", "Desktop Head Unit", read[5].text)
        assertEquals("7 head_unit_software_build", "1", read[6].text)
        assertEquals("8 head_unit_software_version", version, read[7].text)
        assertEquals("9 vehicle_type: motorcycle", 3L, read[8].varint)
    }

    @Test
    fun `on, in the car mode the head unit info is in the same Android Auto numbering (not this app's), with the car's id and no vehicle type`() {
        val read = info(car)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), read.map { it.number })
        assertEquals("1 make", "Google", read[0].text)
        assertEquals("2 model", "Desktop Head Unit", read[1].text)
        assertEquals("3 year", "2026", read[2].text)
        assertEquals("4 vehicle_id", "reau-dhu-1", read[3].text)
        assertEquals("5 head_unit_make", "Google", read[4].text)
        assertEquals("6 head_unit_model", "Desktop Head Unit", read[5].text)
        assertEquals("7 head_unit_software_build", "1", read[6].text)
        assertEquals("8 head_unit_software_version", version, read[7].text)
        assertTrue("the car announcement writes no vehicle type", read.none { it.number == 9 })
    }

    @Test
    fun `on, the top level says the same identity, in both modes (make, model, the head unit's own pair, the display name and the vehicle id)`() {
        for ((config, id) in listOf(car to "reau-dhu-1", moto to "reau-dhu-moto-1")) {
            val on = top(config).associateBy { it.number }
            assertEquals("make", "Google", on.getValue(2).text)
            assertEquals("model", "Desktop Head Unit", on.getValue(3).text)
            assertEquals("year", "2026", on.getValue(4).text)
            assertEquals("vehicle_id", id, on.getValue(TOP_VEHICLE_ID).text)
            assertEquals("head_unit_make", "Google", on.getValue(7).text)
            assertEquals("head_unit_model", "Desktop Head Unit", on.getValue(8).text)
            assertEquals("the id of the top level is the head unit info's", info(config)[3].text, on.getValue(TOP_VEHICLE_ID).text)
            assertEquals("display_name", "Google", on.getValue(TOP_DISPLAY_NAME).text)
        }
        val proto = ServiceDiscoveryResponse(moto).parse(com.reau.app.aa.proto.Control.ServiceDiscoveryResponse.newBuilder()).build()
        assertEquals("Google", proto.make)
        assertEquals("Desktop Head Unit", proto.model)
        assertEquals("Google", proto.headUnitMake)
        assertEquals("Desktop Head Unit", proto.headUnitModel)
        assertEquals("Google", proto.displayName)
        assertEquals("reau-dhu-moto-1", proto.vehicleId)
    }

    @Test
    fun `on, nothing but the identity changes, the services, the driver position and the other top-level fields are the same bytes`() {
        val identityFields = setOf(2, 3, TOP_VEHICLE_ID, 7, 8, TOP_DISPLAY_NAME, HEADUNIT_INFO)
        fun rest(config: AaConfig) = top(config).filter { it.number !in identityFields }
            .map { "${it.number}:${it.varint}:${it.bytes?.joinToString("") { b -> "%02X".format(b) }}" }
        for (base in listOf(AaConfig(), AaConfig(motorcycle = true), AaConfig(navigation = true, audio = true, media = true, phone = true))) {
            assertEquals(rest(base), rest(base.copy(dhuIdentity = true)))
        }
    }

    @Test
    fun `the vehicle ids of the identity are new and fixed, apart from the ones of REau and from each other`() {
        assertEquals("reau-dhu-1", ServiceDiscoveryResponse.VEHICLE_ID_DHU)
        assertEquals("reau-dhu-moto-1", ServiceDiscoveryResponse.VEHICLE_ID_DHU_MOTORCYCLE)
        assertEquals("Google", ServiceDiscoveryResponse.DHU_MAKE)
        assertEquals("Desktop Head Unit", ServiceDiscoveryResponse.DHU_MODEL)
        val ids = listOf(AaConfig(), AaConfig(motorcycle = true), car, moto).map { ServiceDiscoveryResponse.vehicleIdOf(it) }
        assertEquals(4, ids.toSet().size)
        assertNotEquals("reau", ServiceDiscoveryResponse.vehicleIdOf(car))
        assertArrayEquals("two responses are the same bytes: the identity does not change from one session to the next", ServiceDiscoveryResponse(moto).data, ServiceDiscoveryResponse(moto).data)
    }

    @Test
    fun `the vehicle type of the identity is an unknown field of the generated message, as the motorcycle's is`() {
        val parsed = ServiceDiscoveryResponse(moto).parse(com.reau.app.aa.proto.Control.ServiceDiscoveryResponse.newBuilder()).build().headunitInfo
        assertEquals(setOf(9), parsed.unknownFields.asMap().keys)
        assertEquals(listOf(3L), parsed.unknownFields.getField(9).varintList)
        val carParsed = ServiceDiscoveryResponse(car).parse(com.reau.app.aa.proto.Control.ServiceDiscoveryResponse.newBuilder()).build().headunitInfo
        assertTrue(carParsed.unknownFields.asMap().isEmpty())
    }

    @Test
    fun `the log says the identity only when it is on, with the vehicle id`() {
        assertNull(DiscoveryLog.identityLine(AaConfig()))
        assertNull(DiscoveryLog.identityLine(AaConfig(motorcycle = true)))
        val line = DiscoveryLog.identityLine(moto)!!
        assertTrue(line, line.startsWith("Service Discovery Response") && "Google Desktop Head Unit" in line && "vehicle_id reau-dhu-moto-1" in line)
        assertTrue(DiscoveryLog.identityLine(car)!!, "vehicle_id reau-dhu-1" in DiscoveryLog.identityLine(car)!!)
    }

    @Test
    fun `the control writes that line before the response it sends`() {
        val control = java.io.File("src/main/java/com/reau/app/aa/AapControl.kt").readText()
        val request = control.substringAfter("private fun serviceDiscoveryRequest(").substringBefore("private fun pingRequest")
        val said = request.indexOf("DiscoveryLog.identityLine(config)?.let { AaLog.i(it) }")
        assertTrue(request, said >= 0 && said < request.indexOf("aapTransport.send(ServiceDiscoveryResponse(config))"))
    }

    @Test
    fun `the identity is told once for the session, a new session of the same connection keeps it`() {
        // LiveTuning.sessionConfig rebuilds only the density, the margins and the sound sinks: the identity stays what the connection began with.
        val settings = com.reau.app.settings.REauSettings()
        assertTrue(com.reau.app.service.LiveTuning.sessionConfig(moto, settings).dhuIdentity)
        assertFalse(com.reau.app.service.LiveTuning.sessionConfig(AaConfig(motorcycle = true), settings).dhuIdentity)
    }

    private companion object {
        const val HEADER = 6
        const val TOP_VEHICLE_ID = 5
        const val TOP_DISPLAY_NAME = 14
        const val HEADUNIT_INFO = 17
    }
}
