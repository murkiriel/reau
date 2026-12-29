package com.reau.app.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** What the ways of opening the headset's link came to before, and what two listenings hold at once. */
class LinkMemoryTest {
    private var now = 5_000L
    private val memory = LinkMemory { now }

    private val long = LinkMemory.AT_ONCE_MS
    private val short = LinkMemory.AT_ONCE_MS - 1

    @Test
    fun `two failures in a row skip the mode for half an hour, and then it takes two again`() {
        assertNull(memory.noMode)
        memory.modeEnded(long, worked = false)
        assertNull(memory.noMode)
        now += LinkMemory.FORGET_MS - 1
        memory.modeEnded(long, worked = false)
        assertEquals("it opened no link the last 2 times", memory.noMode)
        now += LinkMemory.FORGET_MS - 1
        assertNotNull(memory.noMode)
        now += 1
        assertNull(memory.noMode)
        memory.modeEnded(long, worked = false)
        assertNull("the ones of before are forgotten", memory.noMode)
        memory.modeEnded(long, worked = false)
        assertNotNull(memory.noMode)
    }

    @Test
    fun `one that worked clears the failures, one that closed too soon to tell does not touch them`() {
        memory.modeEnded(long, worked = false)
        memory.modeEnded(long, worked = null)
        assertNull(memory.noMode)
        memory.modeEnded(long, worked = false)
        assertNotNull(memory.noMode)

        val other = LinkMemory { now }
        other.modeEnded(long, worked = false)
        other.modeEnded(long, worked = true)
        other.modeEnded(long, worked = false)
        assertNull(other.noMode)
    }

    @Test
    fun `three in a row that closed at once are the assistant's doing, with the headset or without it, and are not forgotten`() {
        memory.modeEnded(short, worked = true)
        memory.modeEnded(short, worked = null)
        assertNull(memory.noMode)
        memory.modeEnded(0, worked = null)
        assertEquals("the last 3 listenings closed as soon as it was taken", memory.noMode)
        now += 100 * LinkMemory.FORGET_MS
        assertNotNull(memory.noMode)
    }

    @Test
    fun `one that went on breaks the row, an owner that kept the mode says nothing of it`() {
        repeat(2) { memory.modeEnded(short, worked = null) }
        memory.modeEnded(long, worked = null)
        repeat(2) { memory.modeEnded(short, worked = null) }
        assertNull(memory.noMode)
        memory.modeEnded(short, worked = false)
        assertNull("the listening went on", memory.noMode)
        memory.modeEnded(short, worked = null)
        assertNotNull(memory.noMode)
    }

    @Test
    fun `voice recognition has its own count`() {
        repeat(2) { memory.modeEnded(long, worked = false) }
        assertNull(memory.noRecognition)
        repeat(2) { memory.recognitionEnded(worked = null) }
        assertNull(memory.noRecognition)
        repeat(2) { memory.recognitionEnded(worked = false) }
        assertEquals("it opened no link the last 2 times", memory.noRecognition)
        memory.recognitionEnded(worked = true)
        assertNull(memory.noRecognition)
        assertNotNull("not of the mode", memory.noMode)
    }

    @Test
    fun `what two listenings hold is taken by each and given back only by the last`() {
        val done = mutableListOf<String>()
        val hold = SharedHold({ done += "take" }, { done += "give" })
        hold.hold()
        hold.hold()
        hold.letGo()
        assertEquals("the late close of the first does not take it from the second", listOf("take", "take"), done)
        hold.letGo()
        assertEquals(listOf("take", "take", "give"), done)
        hold.letGo()
        assertEquals("nothing held, nothing given back", 3, done.size)
        hold.hold()
        hold.letGo()
        assertEquals(listOf("take", "give"), done.drop(3))
    }

    @Test
    fun `what was only half taken is given back like the rest`() {
        var given = 0
        val hold = SharedHold({ throw SecurityException("x") }, { given++ })
        assertThrows(SecurityException::class.java) { hold.hold() }
        hold.letGo()
        assertEquals(1, given)
    }
}
