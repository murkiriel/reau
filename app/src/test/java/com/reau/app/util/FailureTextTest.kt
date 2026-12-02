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
}
