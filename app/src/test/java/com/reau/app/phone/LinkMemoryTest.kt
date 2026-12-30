package com.reau.app.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** What opening the headset's link by voice recognition came to before. */
class LinkMemoryTest {
    private var now = 5_000L
    private val memory = LinkMemory { now }

    private val long = LinkMemory.AT_ONCE_MS
    private val short = LinkMemory.AT_ONCE_MS - 1

    @Test
    fun `two failures in a row skip voice recognition for half an hour, and then it takes two again`() {
        assertNull(memory.noRecognition)
        memory.recognitionEnded(long, worked = false)
        assertNull(memory.noRecognition)
        now += LinkMemory.FORGET_MS - 1
        memory.recognitionEnded(long, worked = false)
        assertEquals("it brought no link that stayed the last 2 times", memory.noRecognition)
        now += LinkMemory.FORGET_MS - 1
        assertNotNull(memory.noRecognition)
        now += 1
        assertNull(memory.noRecognition)
        memory.recognitionEnded(long, worked = false)
        assertNull("the ones of before are forgotten", memory.noRecognition)
        memory.recognitionEnded(long, worked = false)
        assertNotNull(memory.noRecognition)
    }

    @Test
    fun `one that worked clears the failures, one that closed too soon to tell does not touch them`() {
        memory.recognitionEnded(long, worked = false)
        memory.recognitionEnded(long, worked = null)
        assertNull(memory.noRecognition)
        memory.recognitionEnded(long, worked = false)
        assertNotNull(memory.noRecognition)

        val other = LinkMemory { now }
        other.recognitionEnded(long, worked = false)
        other.recognitionEnded(long, worked = true)
        other.recognitionEnded(long, worked = false)
        assertNull(other.noRecognition)
    }

    @Test
    fun `three in a row that closed at once skip voice recognition for five minutes, with the headset or without it`() {
        memory.recognitionEnded(short, worked = true)
        memory.recognitionEnded(short, worked = null)
        assertNull(memory.noRecognition)
        memory.recognitionEnded(short, worked = null)
        assertEquals("the last 3 listenings closed as soon as it was started", memory.noRecognition)
        now += LinkMemory.CLOSED_FORGET_MS - 1
        assertNotNull(memory.noRecognition)
        now += 1
        assertNull("the rider may only have cancelled three times", memory.noRecognition)
    }

    @Test
    fun `after the wait one more that closes at once is enough, and one that goes on forgets them all`() {
        repeat(3) { memory.recognitionEnded(short, worked = true) }
        repeat(2) {
            now += 100 * LinkMemory.CLOSED_FORGET_MS
            assertNull(memory.noRecognition)
            memory.recognitionEnded(short, worked = true)
            assertNotNull("an assistant that closes costs one listening, not three", memory.noRecognition)
        }
        now += LinkMemory.CLOSED_FORGET_MS
        memory.recognitionEnded(long, worked = true)
        repeat(2) { memory.recognitionEnded(short, worked = true) }
        assertNull(memory.noRecognition)
    }

    @Test
    fun `one that went on breaks the row, one that brought no link says nothing of it`() {
        repeat(2) { memory.recognitionEnded(short, worked = null) }
        memory.recognitionEnded(long, worked = null)
        repeat(2) { memory.recognitionEnded(short, worked = null) }
        assertNull(memory.noRecognition)
        memory.recognitionEnded(short, worked = false)
        assertNull("the listening went on", memory.noRecognition)
        memory.recognitionEnded(short, worked = null)
        assertNotNull(memory.noRecognition)
    }
}
