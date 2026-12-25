package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import com.reau.app.dash.protocol.K1GPacket
import com.reau.app.service.PhoneStatusReader
import com.reau.app.service.SignalStepsLog
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The trial [DashTrial.SIGNAL_STEPS]: off, the status packet is what it always was whatever the level; on, the level the phone gives goes as it is. */
class DashSignalStepsTest {
    @After
    fun tearDown() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun on() = DashTrials.apply(setOf(DashTrial.SIGNAL_STEPS), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun status(level: Int?) = PhoneStatusReader.statusOf(50, 100, 0, true, level)!!

    private fun packet(level: Int?) = DashCommands.heartbeat(status = status(level))

    private fun signalByte(packet: ByteArray) = DashDump.outgoingTlvs(packet).single { it.type == 0x06 && it.sub == 0x01 }.value.single().toInt()

    @Test
    fun `off, every level above none makes the same packet, the one of ever`() {
        val asEver = DashCommands.heartbeat(status = DashCommands.PhoneStatus(50, charging = false, gpsOn = true, signalPresent = true))
        for (level in listOf(1, 2, 3, 4, null)) assertArrayEquals("level $level", asEver, packet(level))
        assertNull(status(3).signalSteps)
        assertEquals(1, signalByte(packet(4)))
        assertEquals(0, signalByte(packet(0)))
    }

    @Test
    fun `on, the level goes as the phone gives it`() {
        on()
        for (level in 0..4) assertEquals(level, signalByte(packet(level)))
    }

    @Test
    fun `on, a phone that gives no level, or one out of its scale, is as ever`() {
        on()
        assertEquals(1, signalByte(packet(null)))
        assertNull(status(null).signalSteps)
        assertEquals(1, signalByte(packet(7)))
        assertNull(status(7).signalSteps)
        assertNull(status(-1).signalSteps)
    }

    @Test
    fun `the log says each step as it changes, and nothing with the trial off`() {
        val said = mutableListOf<String>()
        val log = SignalStepsLog { said += it }
        log.read(false, 3)
        log.read(true, 3)
        log.read(true, 3)
        log.read(true, 2)
        log.read(true, null)
        log.read(false, 2)
        assertEquals(
            listOf(
                "signal in steps: level 3 of 4", "signal in steps: level 2 of 4",
                "signal in steps: this phone gives no level, the dash is told as ever",
            ),
            said,
        )
    }
}
