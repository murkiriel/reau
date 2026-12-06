package com.reau.app.dash.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The status packet always carries the header the sequence number is written in.
 *
 * Measured in the dash's behaviour: the dash drops its Wi-Fi about 10 s after the last control packet it accepted in sequence; the status
 * packet is REau's keep-alive (every 2 s), so it must always carry the header the sequence number is written in.
 *
 * The header is `02 01 | 00 05 | "K1G "` at offsets 8..15 and the number goes in the byte after it (offset 16), where [K1GPacket.patchSeq] looks
 * for it. [K1GPacket.patchSeq] does not say when it finds no header (it leaves the number out and sends the packet), so nothing but this test
 * notices a status packet built without one.
 */
class StatusPacketSeqTest {
    private val header = byteArrayOf(0x02, 0x01, 0x00, 0x05, 0x4B, 0x31, 0x47, 0x20)
    private val status = DashCommands.PhoneStatus(batteryPercent = 80, charging = true, gpsOn = false, signalPresent = true, musicLevel = 4, callLevel = 7, bearingDeg = 270)

    private fun statusPackets(): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        for (weather in listOf(null, DashCommands.Weather(25, 5))) {
            for (phone in listOf(null, status)) {
                for (call in DashCommands.CallState.values()) {
                    out["heartbeat weather=${weather != null} phone=${phone != null} call=$call"] = DashCommands.heartbeat(weather, phone, call)
                }
            }
        }
        out["initialBurst last"] = DashCommands.initialBurst("host").last()
        out["initialBurst last with phone"] = DashCommands.initialBurst("host", status).last()
        return out
    }

    @Test
    fun `every status packet has the header at offset 8 and the magic where patchSeq looks for it`() {
        for ((name, pkt) in statusPackets()) {
            assertArrayEquals("$name: header", header, pkt.copyOfRange(8, 16))
        }
    }

    @Test
    fun `patchSeq numbers every status packet in the byte at offset 16 and touches nothing else`() {
        for ((name, pkt) in statusPackets()) {
            for (seq in listOf(0, 1, 0x7F, 0xFF)) {
                val numbered = K1GPacket.patchSeq(pkt, seq)
                assertEquals("$name seq=$seq: the number", seq, numbered[16].toInt() and 0xFF)
                assertEquals("$name seq=$seq: the size", pkt.size, numbered.size)
                for (i in pkt.indices) {
                    if (i != 16) assertEquals("$name seq=$seq: byte $i", pkt[i], numbered[i])
                }
            }
        }
    }

    @Test
    fun `every status packet is well formed, its length and its TLVs add up`() {
        for ((name, pkt) in statusPackets()) {
            assertEquals("$name: outer length", pkt.size, ((pkt[0].toInt() and 0xFF) shl 8) or (pkt[1].toInt() and 0xFF))
            var i = 17
            while (i + 4 <= pkt.size) {
                i += 4 + (((pkt[i + 2].toInt() and 0xFF) shl 8) or (pkt[i + 3].toInt() and 0xFF))
            }
            assertEquals("$name: the TLVs end exactly at the end of the packet", pkt.size, i)
        }
    }
}
