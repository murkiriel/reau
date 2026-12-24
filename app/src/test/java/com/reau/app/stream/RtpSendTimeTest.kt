package com.reau.app.stream

import com.reau.app.dash.RtpSendTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The longest `rtpSocket.send` since the poll last asked: the biggest one is kept, a smaller one never lowers it, and the read starts the next window. */
class RtpSendTimeTest {
    @Test
    fun `the longest send is kept until it is taken`() {
        RtpSendTime.takeMaxNs()
        RtpSendTime.note(2_000_000)
        RtpSendTime.note(13_000_000_000)
        RtpSendTime.note(5_000_000)
        assertEquals(13_000_000_000, RtpSendTime.takeMaxNs())
        assertEquals(0L, RtpSendTime.takeMaxNs())
        RtpSendTime.note(7)
        assertEquals(7L, RtpSendTime.takeMaxNs())
    }
}
