package com.reau.app.dash

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress

/** The longest `rtpSocket.send` of the window ([RtpSendTime]) counts the sends that end in an exception too: a send that hangs and then fails is exactly the one to see. */
class DashSocketSendTimeTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private var socket: DashSocket? = null
    private val loopback = InetSocketAddress(InetAddress.getLoopbackAddress(), 9)

    @After
    fun tearDown() {
        socket?.close()
    }

    @Test
    fun `a send that goes out is timed`() {
        RtpSendTime.takeMaxNs()
        val s = DashSocket(ctrlDest = loopback, rtpDest = loopback).also { socket = it }
        s.sendRtp(ByteArray(40))
        assertTrue(RtpSendTime.takeMaxNs() > 0L)
    }

    @Test
    fun `a send that ends in an exception is timed too`() {
        val s = DashSocket(ctrlDest = loopback, rtpDest = loopback).also { socket = it }
        s.close() // the socket is closed under the send: it throws
        RtpSendTime.takeMaxNs()
        s.sendRtp(ByteArray(40))
        assertTrue("the failed send was timed", RtpSendTime.takeMaxNs() > 0L)
    }
}
