package com.reau.app.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is made ahead for the encoder that is to take the output ([MadeAhead]): it goes to that one and to no other, and what nobody took is let go of once. */
class MadeAheadTest {
    private val made = mutableListOf<Any>()
    private val gone = mutableListOf<Any>()
    private var refuses = false
    private val ahead = MadeAhead<String, Any>(::makeOne) { gone += it }
    private val first = "one encoder"
    private val second = "another"

    private fun makeOne(encoder: String): Any {
        check(!refuses) { "refused to $encoder" }
        return Any().also { made += it }
    }

    @Test
    fun `it goes once to the one it was made for, and is that one's to let go of`() {
        ahead.prepare(first)
        assertNull("another encoder's", ahead.take(second))
        assertSame(made.single(), ahead.take(first))
        assertNull("taken already", ahead.take(first))
        ahead.drop(first)
        ahead.drop()
        assertEquals(emptyList<Any>(), gone)
    }

    @Test
    fun `what nobody took is let go of once, by the one it was made for or by the end`() {
        ahead.prepare(first)
        ahead.drop(second)
        assertEquals("not another's to let go of", emptyList<Any>(), gone)
        ahead.drop(first)
        ahead.drop(first)
        assertNull(ahead.take(first))
        assertEquals(made, gone)
        ahead.prepare(second)
        ahead.drop()
        ahead.drop()
        assertEquals(made, gone)
    }

    @Test
    fun `there is one at the most, and none when it is refused`() {
        ahead.prepare(first)
        ahead.prepare(second)
        assertEquals("the one before is let go of", listOf(made.first()), gone)
        refuses = true
        assertThrows(IllegalStateException::class.java) { ahead.prepare(first) }
        assertNull(ahead.take(first))
        assertNull(ahead.take(second))
        assertEquals(made, gone)
    }

    private fun source(path: String) = File("src/main/java/com/reau/app/video/$path").readText()

    private fun String.between(from: String, to: String) = substringAfter(from).substringBefore(to)

    /** EGL is not on the JVM: the compositor's side is read from the source, as the project does for its wiring (DashCompositorTest runs it, on a device). */
    @Test
    fun `the compositor makes the next surface with the output untouched, lets go of one not taken and says when one was refused`() {
        val gl = source("CompositorGl.kt")
        val attach = gl.between("    fun attachOutput(", "\n    }\n")
        assertTrue(attach, attach.trimEnd().endsWith("windowSurface = nextOutput.take(encoderSurface) ?: outputSurfaceOf(encoderSurface)"))
        assertTrue("    fun reserveOutput(encoderSurface: Surface) = nextOutput.prepare(encoderSurface)\n" in gl)
        assertTrue("    fun dropReserved(encoderSurface: Surface) = nextOutput.drop(encoderSurface)\n" in gl)
        assertTrue("the end of the compositor lets go of it too", "runCatching { nextOutput.drop() }\n" in gl.substringAfter("    fun release() {"))
        val compositor = source("DashCompositor.kt")
        val offer = compositor.between("    fun offerOutput(", "\n    }\n")
        assertFalse("nothing of the output in use is touched: $offer", "dropOutput" in offer || "turns" in offer || "attachOutput" in offer)
        assertTrue(offer, offer.indexOf("gl.reserveOutput(encoderSurface)") in 0 until offer.indexOf("val taken = made\n"))
        assertTrue("the answer is waited for: $offer", "        onGlThread(wait = true) {\n" in offer)
        val queued = compositor.between("    private fun onGlThreadThen(", "\n    }\n")
        assertTrue("waited for when it is asked to, and no longer than that: $queued", "        if (wait && !done.await(GL_WAIT_MS, TimeUnit.MILLISECONDS)) {\n" in queued)
        val letGo = "if (!taken) onGlThreadThen(ifNot, wait = false) { gl.dropReserved(encoderSurface) }\n        return taken"
        assertTrue("refused or late, the encoder's release comes after what was made for it: $offer", letGo in offer)
        val switch = compositor.between("    private fun switchOutput(", "\n    }\n")
        val order = listOf(
            "                dropOutput()\n",
            "                runCatching { gl.attachOutput(encoderSurface, size) }.onFailure { outputRefused = true }.getOrThrow()\n",
            "            }.onFailure { log(",
            "            gl.dropReserved(encoderSurface)\n",
        ).map { switch.indexOf(it) }
        assertTrue("$order in $switch", order.first() >= 0 && order == order.sorted())
        val drop = compositor.between("    private fun dropOutput() {", "\n    }\n")
        assertTrue("an output that is let go is not a refused one: $drop", "        outputRefused = false\n" in drop)
    }
}
