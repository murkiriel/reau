package com.reau.app.video

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two video loops that overlap: the compositor's output is the later one's, whatever the older one still has to do. */
class OutputTurnTest {
    private val turns = OutputTurn()

    @Test
    fun `an older loop that stops late does not take the output from the later one`() {
        assertTrue(turns.takes(1))
        assertTrue(turns.takes(2))
        assertFalse(turns.leaves(1))
        assertTrue(turns.leaves(2))
    }

    @Test
    fun `an older loop that ends its start late does not get the output, nor lets go of it`() {
        assertTrue(turns.takes(2))
        assertFalse(turns.takes(1))
        assertFalse(turns.leaves(1))
        assertTrue("still the later one's", turns.leaves(2))
    }

    @Test
    fun `a loop changes its own encoder, and the next one takes the output after a stop`() {
        assertTrue(turns.takes(3))
        assertTrue("the encoder rebuilt", turns.takes(3))
        assertTrue(turns.leaves(3))
        assertTrue(turns.takes(5))
        assertTrue("whoever has it", turns.leaves(null))
    }

    @Test
    fun `the loop says its number each time it takes or lets go of the output, and the number is the slot's`() {
        val loop = File("src/main/java/com/reau/app/stream/VideoLoop.kt").readText()
        assertTrue(loop.contains("compositor.setOutput(checkNotNull(fresh.inputSurface), settings.frame, onFrameSubmitted = fresh::frameSubmitted, turn = turn)"))
        assertTrue(loop.contains("onFrameSubmitted = fresh::frameSubmitted, turn = turn) { old?.release() }"))
        assertTrue(loop.contains("compositor.clearOutput(turn) { stopping?.release() }"))
        val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue(sides.substringAfter("fun newLoop(turn: Long): VideoLoop? {").substringBefore("return fresh").contains("turn = turn,"))
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        assertTrue(compositor.contains("if (!turns.takes(turn)) return@runCatching"))
        assertTrue(compositor.contains("if (!turns.leaves(turn)) return@runCatching\n                dropOutput()"))
    }
}
