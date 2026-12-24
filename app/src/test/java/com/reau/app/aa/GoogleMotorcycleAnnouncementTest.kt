package com.reau.app.aa

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The announcement to Android Auto with the rider's switch "Apresentar-se como Desktop Head Unit do Google" ON ([AaConfig.googleHeadUnit], the owner's decision of 18/12/2026; it was the identity of every build from 16/12/2026
 * until then): a MOTORCYCLE whose maker is "Google" and whose model is "Desktop Head Unit" (the head unit emulator that Google ships), under the vehicle id `reau-dhu-moto-1`. Off, the identity is REau's own, byte for byte the one of
 * 0.4.1 ([REauIdentityTest]). The bytes of the service discovery response are read here with a minimal reader of the protobuf wire format, NOT with the generated classes: the head unit info of this app numbers its eight strings in another order than Android Auto's own copy of the
 * message (which is the only reader), and has no vehicle type, so only the numbers on the wire say what Android Auto reads.
 *
 * Android Auto's numbering of the head unit info: 1 make, 2 model, 3 year, 4 vehicle_id, 5 head_unit_make, 6 head_unit_model, 7 head_unit_software_build,
 * 8 head_unit_software_version, 9 vehicle_type (0 not said, 1 car, 2 truck, 3 motorcycle).
 */
class GoogleMotorcycleAnnouncementTest {
    private class Field(val number: Int, val varint: Long?, val bytes: ByteArray?) {
        val text: String get() = String(bytes!!, Charsets.UTF_8)
    }

    /** The fields of one message in the order they are on the wire; only varints and length-delimited fields are expected here. */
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

    private val google = AaConfig(googleHeadUnit = true)

    private fun payload(config: AaConfig): ByteArray = ServiceDiscoveryResponse(config).data.let { it.copyOfRange(HEADER, it.size) }

    private fun top(config: AaConfig = google): List<Field> = fields(payload(config))

    private fun info(config: AaConfig = google): List<Field> = fields(top(config).single { it.number == HEADUNIT_INFO }.bytes!!)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02X".format(it) }

    /** One string field as it goes on the wire (short strings only: one byte of length). */
    private fun text(number: Int, value: String): String {
        val raw = value.toByteArray(Charsets.UTF_8)
        require(raw.size < 128)
        return "%02X%02X".format((number shl 3) or 2, raw.size) + hex(raw)
    }

    private val version = com.reau.app.BuildConfig.VERSION_NAME

    private val everything = AaConfig(googleHeadUnit = true, navigation = true, audio = true, media = true, phone = true, touch = true, density = 240)

    @Test
    fun `the head unit info goes out in Android Auto's numbering, 1 to 8 and then 9 = 3, with Google, Desktop Head Unit and the new id`() {
        val read = info()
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
        val expected = text(1, "Google") + text(2, "Desktop Head Unit") + text(3, "2026") + text(4, "reau-dhu-moto-1") + text(5, "Google") + text(6, "Desktop Head Unit") +
            text(7, "1") + text(8, version) + "4803"
        assertEquals(expected, hex(top().single { it.number == HEADUNIT_INFO }.bytes!!))
    }

    @Test
    fun `it is the same for every configuration with the switch on, with every optional service too - only googleHeadUnit chooses the identity`() {
        for (config in listOf(google, everything, AaConfig(googleHeadUnit = true, video = AaVideoSize.PORTRAIT_720X1280, navigation = true))) {
            assertEquals("Google", info(config)[0].text)
            assertEquals("reau-dhu-moto-1", info(config)[3].text)
            assertEquals(3L, info(config)[8].varint)
        }
        assertEquals("one field of the configuration chooses it", listOf("googleHeadUnit"), AaConfig::class.java.declaredFields.map { it.name }.filter { "otorcycle" in it || "dhu" in it.lowercase() || "oogle" in it })
    }

    @Test
    fun `the top level says the same identity (make, model, the head unit's own pair, the display name and the vehicle id)`() {
        val on = top().associateBy { it.number }
        assertEquals("make", "Google", on.getValue(2).text)
        assertEquals("model", "Desktop Head Unit", on.getValue(3).text)
        assertEquals("year", "2026", on.getValue(4).text)
        assertEquals("vehicle_id", "reau-dhu-moto-1", on.getValue(TOP_VEHICLE_ID).text)
        assertEquals("head_unit_make", "Google", on.getValue(7).text)
        assertEquals("head_unit_model", "Desktop Head Unit", on.getValue(8).text)
        assertEquals("the id of the top level is the head unit info's", info()[3].text, on.getValue(TOP_VEHICLE_ID).text)
        assertEquals("display_name", "Google", on.getValue(TOP_DISPLAY_NAME).text)
        val proto = ServiceDiscoveryResponse(google).parse(com.reau.app.aa.proto.Control.ServiceDiscoveryResponse.newBuilder()).build()
        assertEquals("Google", proto.make)
        assertEquals("Desktop Head Unit", proto.model)
        assertEquals("Google", proto.headUnitMake)
        assertEquals("Desktop Head Unit", proto.headUnitModel)
        assertEquals("Google", proto.displayName)
        assertEquals("reau-dhu-moto-1", proto.vehicleId)
    }

    @Test
    fun `no word of REau is in the identity, and no id of the earlier announcements`() {
        for (config in listOf(google, everything)) {
            val text = String(ServiceDiscoveryResponse(config).data, Charsets.ISO_8859_1)
            assertFalse(text, "REau" in text || "reau-moto-1" in text || "reau-dhu-1" in text)
            assertTrue(text, "Google" in text && "Desktop Head Unit" in text && "reau-dhu-moto-1" in text)
        }
        assertEquals("reau-dhu-moto-1", ServiceDiscoveryResponse.VEHICLE_ID_DHU_MOTORCYCLE)
        assertEquals(3L, ServiceDiscoveryResponse.VEHICLE_TYPE_MOTORCYCLE)
        assertEquals("Google", ServiceDiscoveryResponse.DHU_MAKE)
        assertEquals("Desktop Head Unit", ServiceDiscoveryResponse.DHU_MODEL)
    }

    @Test
    fun `the services, the driver position and every other top-level field are the ones of the other configurations (only the identity is fixed)`() {
        val identityFields = setOf(2, 3, TOP_VEHICLE_ID, 7, 8, TOP_DISPLAY_NAME, HEADUNIT_INFO)
        fun rest(config: AaConfig) = top(config).filter { it.number !in identityFields }.map { "${it.number}:${it.varint}:${it.bytes?.let { b -> hex(b) }}" }
        assertEquals(rest(google), rest(AaConfig(googleHeadUnit = true, navigation = false)))
        // the service ids (microphone included) are the five of always
        val services = top().filter { it.number == 1 }.map { fields(it.bytes!!).first { f -> f.number == 1 }.varint!!.toInt() }
        assertEquals(listOf(Channel.ID_SEN, Channel.ID_VID, Channel.ID_INP, Channel.ID_AU2, Channel.ID_MIC), services)
        // two responses are the same bytes: the identity does not change from one session to the next
        assertArrayEquals(ServiceDiscoveryResponse(everything).data, ServiceDiscoveryResponse(everything).data)
    }

    @Test
    fun `the vehicle type is an unknown field of the generated message, which was not edited for it`() {
        val parsed = ServiceDiscoveryResponse(google).parse(com.reau.app.aa.proto.Control.ServiceDiscoveryResponse.newBuilder()).build().headunitInfo
        assertEquals(setOf(9), parsed.unknownFields.asMap().keys)
        assertEquals(listOf(3L), parsed.unknownFields.getField(9).varintList)
    }

    @Test
    fun `the log says both, with the vehicle id and no word of experiment or test`() {
        val moto = DiscoveryLog.announcedLine(google)
        assertTrue(moto, moto.startsWith("Service Discovery Response") && "MOTORCYCLE" in moto && "vehicle_type 3" in moto && "vehicle_id reau-dhu-moto-1" in moto)
        val identity = DiscoveryLog.identityLine(google)
        assertTrue(identity, identity.startsWith("Service Discovery Response") && "Google Desktop Head Unit" in identity && "vehicle_id reau-dhu-moto-1" in identity)
        for (line in listOf(moto, identity)) assertFalse(line, "xperiment" in line || "test" in line)
    }

    @Test
    fun `the control writes both lines before the response it sends, with no condition`() {
        val control = java.io.File("src/main/java/com/reau/app/aa/AapControl.kt").readText()
        val request = control.substringAfter("private fun serviceDiscoveryRequest(").substringBefore("private fun pingRequest")
        val moto = request.indexOf("AaLog.i(DiscoveryLog.announcedLine(config))")
        val identity = request.indexOf("AaLog.i(DiscoveryLog.identityLine(config))")
        val sent = request.indexOf("aapTransport.send(ServiceDiscoveryResponse(config))")
        assertTrue(request, moto >= 0 && identity > moto && sent > identity)
    }

    @Test
    fun `the session keeps the identity the connection began with, whatever the live tuning rebuilds`() {
        // LiveTuning.sessionConfig rebuilds only the density, the margins and the sound sinks: the identity of the running session is kept, whatever the switch says now.
        val settings = com.reau.app.settings.REauSettings(googleHeadUnit = false)
        assertTrue(everything.googleHeadUnit)
        assertEquals(everything.copy(density = settings.density, margins = com.reau.app.video.AaMargins(settings.marginW, settings.marginH), audio = settings.audioSinks), com.reau.app.service.LiveTuning.sessionConfig(everything, settings))
    }

    private companion object {
        /** The message's channel, flags, length and type (AapMessage.HEADER_SIZE + MsgType.SIZE). */
        const val HEADER = 6
        const val TOP_VEHICLE_ID = 5
        const val TOP_DISPLAY_NAME = 14
        const val HEADUNIT_INFO = 17
    }
}
