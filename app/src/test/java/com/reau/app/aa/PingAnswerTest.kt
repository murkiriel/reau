package com.reau.app.aa

import com.reau.app.aa.proto.Control
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Android Auto's ping is answered with its own time ([pingAnswer]). */
class PingAnswerTest {
    private fun ping(time: Long, channel: Int = Channel.ID_CTR) =
        AapMessage(channel, Control.ControlMsgType.MESSAGE_PING_REQUEST_VALUE, Control.PingRequest.newBuilder().setTimestamp(time).build())

    @Test
    fun `the time of the ping goes back as it came`() {
        for (time in listOf(0L, 1L, 1_234_567_890L, Long.MAX_VALUE, -1L)) {
            val answer = pingAnswer(ping(time))
            assertEquals(Control.ControlMsgType.MESSAGE_PING_RESPONSE_VALUE, answer.type)
            assertEquals(time, answer.parse(Control.PingResponse.newBuilder()).build().timestamp)
        }
    }

    @Test
    fun `it goes by the channel the ping came by`() {
        for (channel in listOf(Channel.ID_CTR, Channel.ID_VID)) assertEquals(channel, pingAnswer(ping(5, channel)).channel)
    }

    @Test
    fun `a ping that comes is answered`() {
        val control = File("src/main/java/com/reau/app/aa/AapControl.kt").readText()
        val taken = control.substringAfter("MESSAGE_PING_REQUEST_VALUE -> {").substringBefore("}")
        assertTrue("return pingRequest(message)" in taken)
        assertTrue("aapTransport.send(pingAnswer(message))" in control.substringAfter("private fun pingRequest(").substringBefore("\n    }\n"))
    }
}
