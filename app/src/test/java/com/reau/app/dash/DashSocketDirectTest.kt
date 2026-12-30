package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import com.reau.app.data.RideDiagnostics
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException

/** The trial [DashTrial.DIRECT_COMMANDS]: off, every command goes where it always went; on, to the dash's own address once the dash answered. Two loopback listeners stand for the two places. */
class DashSocketDirectTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val loopback = InetAddress.getLoopbackAddress()
    private val everyone = DatagramSocket(0, loopback).apply { soTimeout = 500 }
    private val dash = DatagramSocket(0, loopback).apply { soTimeout = 500 }
    private val logFile = java.nio.file.Files.createTempFile("direct", ".log").toFile()
    private var socket: DashSocket? = null

    @After
    fun tearDown() {
        socket?.close()
        everyone.close()
        dash.close()
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
        RideDiagnostics.testOnlyReset()
        logFile.delete()
    }

    private fun at(listener: DatagramSocket) = InetSocketAddress(loopback, listener.localPort)

    private fun open(direct: Boolean, directDest: InetSocketAddress = at(dash)): DashSocket {
        DashTrials.apply(if (direct) setOf(DashTrial.DIRECT_COMMANDS) else emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
        RideDiagnostics.testOnlySetFile(logFile)
        return DashSocket(ctrlDest = at(everyone), rtpDest = at(dash), directDest = directDest).also { socket = it }
    }

    private fun DatagramSocket.next(): ByteArray? = DatagramPacket(ByteArray(2048), 2048).let { p ->
        try {
            receive(p)
            p.data.copyOf(p.length)
        } catch (_: SocketTimeoutException) {
            null
        }
    }

    private fun logged(): String {
        RideDiagnostics.logAndWait("end", "marker", timeoutMs = 10_000)
        return logFile.readText()
    }

    @Test
    fun `the real direct destination is the dash's own address on the control port`() {
        val s = DashSocket().also { socket = it }
        assertEquals(InetSocketAddress(InetAddress.getByName(DashSocket.DASH_IP), DashSocket.CTRL_PORT), s.testOnlyDirectDest())
    }

    @Test
    fun `off, the dash's answer changes neither the destination nor a byte`() {
        val s = open(direct = false)
        s.send(DashCommands.projectionOn())
        val before = everyone.next()!!
        s.dashAnswered()
        s.send(DashCommands.projectionOn())
        val after = everyone.next()!!
        assertNull(dash.next())
        assertEquals("the same length", before.size, after.size)
        assertEquals("only the number of the command differs", 1, before.indices.count { before[it] != after[it] })
        assertTrue("direct" !in logged())
    }

    @Test
    fun `on, the commands before the answer go as ever and the ones after go to the dash`() {
        val s = open(direct = true)
        s.send(DashCommands.authRequest())
        assertTrue("the greeting goes as ever", everyone.next() != null)
        assertNull(dash.next())
        s.dashAnswered()
        val sent = DashCommands.projectionOn()
        s.send(sent)
        val got = dash.next()!!
        assertArrayEquals(com.reau.app.dash.protocol.K1GPacket.patchSeq(sent, 1), got)
        assertNull(everyone.next())
        s.close()
        assertTrue("1 sent to the dash's own address" in logged())
    }

    @Test
    fun `the trial is read when the link opens, a change counts from the next one`() {
        val s = open(direct = false)
        DashTrials.apply(setOf(DashTrial.DIRECT_COMMANDS), NoTimeTrial.AS_NOW, debugBuild = true)
        s.dashAnswered()
        s.send(DashCommands.projectionOn())
        assertTrue(everyone.next() != null)
        assertNull(dash.next())
    }

    @Test
    fun `on, a direct send that fails goes as ever with the same packet, and the link stays that way`() {
        // Port 0 is no destination: the system refuses the send.
        val s = open(direct = true, directDest = InetSocketAddress(loopback, 0))
        s.dashAnswered()
        assertTrue(s.send(DashCommands.projectionOn()))
        assertTrue("the packet was not lost", everyone.next() != null)
        s.dashAnswered()
        assertTrue(s.send(DashCommands.projectionStop()))
        assertTrue(everyone.next() != null)
        assertEquals(0, s.testOnlyTxFailStreak())
        s.close()
        val log = logged()
        assertEquals("said once", 1, Regex("direct commands failed").findAll(log).count())
        assertTrue("failed and went back" in log)
    }
}
