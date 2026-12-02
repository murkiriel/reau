package com.reau.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the ride log says of a failure ([FailureText]): the class, a message with nothing personal in it, and the frames where it was thrown
 * (report of 02/12/2026: a start was refused with `IllegalStateException` and nothing else to find it by).
 */
class FailureTextTest {
    private fun frame(cls: String, method: String, line: Int = 10) = StackTraceElement(cls, method, "File.kt", line)

    private fun failure(message: String?, vararg frames: StackTraceElement, cause: Throwable? = null) =
        IllegalStateException(message, cause).also { it.stackTrace = frames.toList().toTypedArray() }

    @Test
    fun `the class, the message and the frames of the app are told, the app's package left out`() {
        val e = failure(
            "codec is released already",
            frame("android.media.MediaCodec", "start", 0),
            frame("com.reau.app.video.DashEncoder", "open", 52),
            frame("com.reau.app.service.LiveSides", "<init>", 140),
        )
        assertEquals(
            "IllegalStateException: codec is released already at android.media.MediaCodec.start < video.DashEncoder.open:52 < service.LiveSides.<init>:140",
            FailureText.of(e),
        )
    }

    @Test
    fun `no message is no colon, and no stack is said so`() {
        assertEquals("IllegalStateException at no stack", FailureText.of(failure(null)))
    }

    @Test
    fun `the frames of the system past the top three are left out and at most eight are told`() {
        val noise = (1..6).map { frame("java.util.concurrent.Noise$it", "run") }
        val ours = (1..10).map { frame("com.reau.app.service.Step$it", "go", it) }
        val told = FailureText.frames(noise + ours).split(" < ")
        assertEquals(FailureText.MAX_FRAMES, told.size)
        assertEquals("java.util.concurrent.Noise1.run:10", told[0])
        assertTrue(told.toString(), told.take(3).all { it.startsWith("java.util.concurrent.Noise") })
        assertTrue(told.toString(), told.drop(3).all { it.startsWith("service.Step") })
        assertFalse(told.toString(), told.any { it.contains("Noise4") })
    }

    @Test
    fun `the cause is told after the failure, shorter`() {
        val cause = IllegalArgumentException("bad surface").also {
            it.stackTrace = arrayOf(frame("com.reau.app.video.Gl", "attach", 7))
        }
        val text = FailureText.of(failure("could not start", frame("com.reau.app.service.A", "b", 1), cause = cause))
        assertEquals("IllegalStateException: could not start at service.A.b:1 | caused by IllegalArgumentException: bad surface at video.Gl.attach:7", text)
    }

    @Test
    fun `what could identify anyone is taken out of the message`() {
        val mac = "4c:11:" + "ae:00:12:ff"
        val position = "-23.5614" + "14"
        val said = FailureText.clean(
            "could not join 'RE_Name_01' at https://example.org/x?token=abc from $mac to 192.168.1.2 near $position, mail me@example.org ssid=Home password: hunter2",
        )
        for (secret in listOf("RE_Name", "example.org", "abc", mac, "192.168", "5614", "hunter2", "Home", "me@")) {
            assertFalse("$secret in: $said", said.contains(secret))
        }
        assertTrue(said, said.startsWith("could not join"))
    }

    @Test
    fun `a message is one line and no longer than the limit`() {
        val said = FailureText.clean("one\ntwo\r\n   three " + "x".repeat(500))
        assertFalse(said.contains("\n") || said.contains("\r"))
        assertTrue(said.length <= FailureText.MAX_MESSAGE)
        assertTrue(said.startsWith("one two three"))
        assertEquals("", FailureText.clean(null))
        assertEquals("", FailureText.clean("   "))
    }

    @Test
    fun `an ordinary message of the system stays as it is`() {
        assertEquals("Surface was abandoned", FailureText.clean("Surface was abandoned"))
        assertEquals("eglCreateContext failed", FailureText.clean("eglCreateContext failed"))
    }

    private fun assertHidden(secret: String, message: String) {
        val said = FailureText.clean(message)
        assertFalse("'$secret' in: $said", said.contains(secret))
    }

    @Test
    fun `a quoted name goes whatever its quotes are, and whatever is inside them`() {
        assertHidden("Maria", "Failed to join \"Maria's iPhone\" now")
        assertHidden("Maria", "Failed to join 'Maria's iPhone' now")
        assertHidden("Maria", "Failed to join \u201CMaria's iPhone\u201D now")
        assertHidden("Maria", "Failed to join `Maria's iPhone` now")
        assertHidden("Casa", "no network 'Casa do Joao' in the scan")
        // The text around a quote stays, and an apostrophe inside a word is no quote.
        assertEquals("Failed to join '…' now", FailureText.clean("Failed to join \"Maria's iPhone\" now"))
        assertEquals("can't open '…' for writing", FailureText.clean("can't open 'x.log' for writing"))
        assertEquals("the app's surface was abandoned", FailureText.clean("the app's surface was abandoned"))
        // A possessive plural ("users'") does not open a quote that runs to the next one.
        assertEquals("the users' files, can't use '…'", FailureText.clean("the users' files, can't use 'x'"))
        assertEquals("the users' files and the cats' toys", FailureText.clean("the users' files and the cats' toys"))
    }

    @Test
    fun `a label hides what it names up to the end of its phrase`() {
        for (message in listOf("SSID: Casa do Joao failed", "ssid=Casa.5G do Joao, retrying", "password: hunter 2 (wrong)", "token Abc 123; stop", "name Maria Silva")) {
            val said = FailureText.clean(message)
            assertTrue(said, said.contains("<hidden>"))
            for (secret in listOf("Casa", "Joao", "hunter", "Abc", "Silva", "Maria")) assertFalse("$secret in: $said", said.contains(secret))
        }
        assertEquals("SSID <hidden>, retrying", FailureText.clean("SSID: Casa do Joao, retrying"))
        assertEquals("user <hidden>", FailureText.clean("user: Joao da Silva"))
    }

    @Test
    fun `a phone number goes in its usual forms, and the dash's ports stay`() {
        for (phone in listOf("+5511999998888", "+55 (11) 99999-8888", "11 99999-8888", "(11) 99999-8888", "11999998888", "555-123-4567")) {
            val said = FailureText.clean("calling $phone failed")
            assertEquals(said, "calling <phone> failed", said)
        }
        assertEquals("ports 2000 2002 5000 5277 busy", FailureText.clean("ports 2000 2002 5000 5277 busy"))
        assertEquals("ports 2000, 2002, 5000, 5277 busy", FailureText.clean("ports 2000, 2002, 5000, 5277 busy"))
        assertEquals("Address 192.0.2.7 busy".replace("192.0.2.7", "<ip>"), FailureText.clean("Address 192.0.2.7 busy"))
    }

    @Test
    fun `a position goes, with its label from two decimals and with none from four`() {
        for (message in listOf("lat=-23.55 lng=-46.63", "latitude: 23.55, longitude: 46.63", "lon -46.63", "at -23.5561 -46.6388")) {
            val said = FailureText.clean(message)
            assertFalse(said, Regex("\\d\\.\\d\\d").containsMatchIn(said))
        }
        assertEquals("took 12.5 ms", FailureText.clean("took 12.5 ms"))
        assertEquals("version 1.25 of the codec", FailureText.clean("version 1.25 of the codec"))
        assertEquals("latency 12.50 ms", FailureText.clean("latency 12.50 ms"))
    }

    @Test
    fun `an IPv6 address goes, a clock and a method reference stay`() {
        for (address in listOf("fe80::1a2b:3c4d:5e6f:7a8b", "fe80::1a2b:3c4d:5e6f:7a8b%wlan0", "2001:db8:0:0:0:0:0:1", "::1", "2001:db8::")) {
            assertEquals(address, "connect to <ip> refused", FailureText.clean("connect to $address refused"))
        }
        assertEquals("at 12:30:45 it failed", FailureText.clean("at 12:30:45 it failed"))
        assertEquals("Foo::bar failed", FailureText.clean("Foo::bar failed"))
    }

    @Test
    fun `the technical messages that tell what went wrong stay readable`() {
        for (message in listOf(
            "Address already in use",
            "bind failed: EADDRINUSE (Address already in use)",
            "java.net.BindException: bind failed: EADDRINUSE",
            "Network is unreachable",
            "network unreachable",
            "com.reau.app.dash.DashSocket could not open port 2000",
            "ports 2000/2002/5000/5277 are held",
            "Cannot assign requested address",
            "Failed to connect to the host on port 5277",
        )) {
            assertEquals(message, FailureText.clean(message))
        }
    }
}
