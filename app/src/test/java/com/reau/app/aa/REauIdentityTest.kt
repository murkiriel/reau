package com.reau.app.aa

import com.google.protobuf.CodedInputStream
import com.google.protobuf.WireFormat
import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * REau's own identity, the one every build announces to Android Auto unless the rider turns on "Apresentar-se como Desktop Head Unit do Google" (the owner's decision of 18/12/2026), BYTE FOR BYTE the one the 0.4.1 release
 * announced by default: the maker and the model "REau", a MOTORCYCLE (vehicle_type 3) under the vehicle id `reau-moto-1` (the "Anunciar como moto" of 0.4.1 was on by default). Three proofs:
 * 1. the head unit info and the top level, read byte by byte with a minimal reader of the wire format;
 * 2. the whole response of the 576 combinations of the dash's settings against the hashes of `golden/panel-mode-42d36718.txt`, made with the code of 42d36718 whose identity code is the one of `v0.4.1` (the file of the service
 *    discovery response differs from 0.4.1 only by the emulator identity's lines, checked when this was written), the lines with "Anunciar como moto" on and the emulator switch off;
 * 3. the same file's lines with the emulator switch on are the identity of the switch on ([GoogleMotorcycleAnnouncementTest]).
 */
class REauIdentityTest {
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

    private fun top(config: AaConfig): List<Field> = fields(ServiceDiscoveryResponse(config).data.let { it.copyOfRange(HEADER, it.size) })

    private fun info(config: AaConfig): List<Field> = fields(top(config).single { it.number == HEADUNIT_INFO }.bytes!!)

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02X".format(it) }

    private fun text(number: Int, value: String): String {
        val raw = value.toByteArray(Charsets.UTF_8)
        require(raw.size < 128)
        return "%02X%02X".format((number shl 3) or 2, raw.size) + hex(raw)
    }

    private val version = com.reau.app.BuildConfig.VERSION_NAME

    private val reau = AaConfig()

    @Test
    fun `the default configuration announces REau, in every configuration, and the REau identity is not the Google one`() {
        assertFalse(reau.googleHeadUnit)
        assertFalse("the default of the settings in a release is the switch off", REauSettings(googleHeadUnit = false).aaConfig.googleHeadUnit)
        assertTrue(REauSettings(googleHeadUnit = true).aaConfig.googleHeadUnit)
        for (config in listOf(reau, AaConfig(navigation = true, audio = true, media = true, phone = true, touch = true, density = 240), AaConfig(video = AaVideoSize.PORTRAIT_720X1280))) {
            assertEquals("REau", info(config)[0].text)
            assertEquals("reau-moto-1", info(config)[3].text)
        }
        assertNotEquals(hex(ServiceDiscoveryResponse(reau).data), hex(ServiceDiscoveryResponse(AaConfig(googleHeadUnit = true)).data))
    }

    @Test
    fun `the head unit info is the bytes of 0-4-1's motorcycle announcement - REau, REau, 2026, reau-moto-1, REau, REau, 1, the version, and vehicle_type 3`() {
        val read = info(reau)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9), read.map { it.number })
        assertEquals(listOf("REau", "REau", "2026", "reau-moto-1", "REau", "REau", "1", version), read.take(8).map { it.text })
        assertEquals(3L, read[8].varint)
        val expected = text(1, "REau") + text(2, "REau") + text(3, "2026") + text(4, "reau-moto-1") + text(5, "REau") + text(6, "REau") + text(7, "1") + text(8, version) + "4803"
        assertEquals(expected, hex(top(reau).single { it.number == HEADUNIT_INFO }.bytes!!))
    }

    @Test
    fun `the top level is 0-4-1's - make, model, year, vehicle id, the head unit's own pair, the version, the display name`() {
        val on = top(reau).associateBy { it.number }
        assertEquals("REau", on.getValue(2).text)
        assertEquals("REau", on.getValue(3).text)
        assertEquals("2026", on.getValue(4).text)
        assertEquals("reau-moto-1", on.getValue(5).text)
        assertEquals("REau", on.getValue(7).text)
        assertEquals("REau", on.getValue(8).text)
        assertEquals("1", on.getValue(9).text)
        assertEquals(version, on.getValue(10).text)
        assertEquals("REau", on.getValue(14).text)
        val text = String(ServiceDiscoveryResponse(reau).data, Charsets.ISO_8859_1)
        assertFalse(text, "Google" in text || "Desktop Head Unit" in text || "reau-dhu" in text)
        assertEquals("reau-moto-1", ServiceDiscoveryResponse.VEHICLE_ID_MOTORCYCLE)
        assertEquals("REau", ServiceDiscoveryResponse.MAKE)
        assertEquals("REau", ServiceDiscoveryResponse.MODEL)
    }

    private fun shaLines(lines: List<String>, drop: String = ""): Map<String, String> =
        lines.filter { " sha256=" in it }.associate { line -> line.substringBefore(" sha256=").replace(drop, "") to line.substringAfter(" sha256=") }

    private fun old(): List<String> = checkNotNull(javaClass.classLoader!!.getResourceAsStream("golden/panel-mode-42d36718.txt")) { "no old golden file" }.bufferedReader().readLines()

    @Test
    fun `the 576 combinations of the dash's settings are, with the switch off, the hashes of the 0-4-1 code's motorcycle announcement`() {
        val before = shaLines(old().filter { " mo1 dhu0 " in it }, " mo1 dhu0")
        val now = shaLines(PanelModeGolden.lines(googleHeadUnit = false))
        assertEquals(576, before.size)
        assertEquals(before.keys, now.keys)
        for ((key, value) in before) assertEquals(key, value, now.getValue(key))
    }

    @Test
    fun `and with the switch on they are the hashes of the old file with the emulator identity on, which the golden of 16-12 holds whole`() {
        val before = shaLines(old().filter { " mo1 dhu1 " in it }, " mo1 dhu1")
        val now = shaLines(PanelModeGolden.lines(googleHeadUnit = true))
        assertEquals(576, before.size)
        for ((key, value) in before) assertEquals(key, value, now.getValue(key))
        assertNotEquals("the two identities are not the same bytes", shaLines(PanelModeGolden.lines(googleHeadUnit = false)), now)
    }

    @Test
    fun `the log says REau's identity with its own vehicle id and the motorcycle`() {
        val moto = DiscoveryLog.announcedLine(reau)
        assertTrue(moto, "MOTORCYCLE" in moto && "vehicle_type 3" in moto && "vehicle_id reau-moto-1" in moto)
        val identity = DiscoveryLog.identityLine(reau)
        assertTrue(identity, "announced as REau REau" in identity && "vehicle_id reau-moto-1" in identity)
        assertTrue("announced as Google Desktop Head Unit" in DiscoveryLog.identityLine(AaConfig(googleHeadUnit = true)))
    }

    private companion object {
        const val HEADER = 6
        const val HEADUNIT_INFO = 17
    }
}
