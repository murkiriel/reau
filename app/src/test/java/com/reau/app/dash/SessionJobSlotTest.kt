package com.reau.app.dash

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The slot of a session's coroutine: a job of a session that was replaced, coming late, neither cancels nor takes the place of the next session's (10/12/2026). */
class SessionJobSlotTest {
    private fun job(): Job = CompletableDeferred<Unit>()

    @Test
    fun `an empty slot holds nothing`() {
        val slot = SessionJobSlot()
        assertFalse(slot.isHeld)
        assertFalse(slot.isActive)
    }

    @Test
    fun `a job is stored and a later one of the same session replaces and ends it`() {
        val slot = SessionJobSlot()
        val first = job()
        val again = job()
        assertTrue(slot.take(1, first))
        assertTrue(slot.isActive)
        assertTrue(slot.take(1, again))
        assertTrue("the replaced job was left running", first.isCancelled)
        assertFalse(again.isCancelled)
        assertTrue(slot.isActive)
    }

    @Test
    fun `the next session's job replaces and ends the earlier session's`() {
        val slot = SessionJobSlot()
        val old = job()
        val next = job()
        slot.take(1, old)
        assertTrue(slot.take(2, next))
        assertTrue(old.isCancelled)
        assertFalse(next.isCancelled)
    }

    @Test
    fun `an earlier session's job that comes late is turned away and the next session's is left alone`() {
        val slot = SessionJobSlot()
        val next = job()
        val late = job()
        slot.take(2, next)
        assertFalse(slot.take(1, late))
        assertTrue("the late job was not cancelled", late.isCancelled)
        assertFalse("the next session's job was cancelled by the late one", next.isCancelled)
        assertTrue(slot.isActive)
    }

    @Test
    fun `an earlier session's job that comes late is turned away after the slot was ended too`() {
        val slot = SessionJobSlot()
        slot.take(2, job())
        slot.end()
        val late = job()
        assertFalse(slot.take(1, late))
        assertTrue(late.isCancelled)
        assertFalse(slot.isHeld)
    }

    @Test
    fun `cancel ends the job and keeps it stored, end forgets it`() {
        val slot = SessionJobSlot()
        val a = job()
        slot.take(1, a)
        slot.cancel()
        assertTrue(a.isCancelled)
        assertTrue(slot.isHeld)
        assertFalse(slot.isActive)
        slot.end()
        assertFalse(slot.isHeld)
    }

    @Test
    fun `release ends the job and forgets it only while it is the stored one`() {
        val slot = SessionJobSlot()
        val a = job()
        slot.take(1, a)
        slot.release(a)
        assertTrue(a.isCancelled)
        assertFalse(slot.isHeld)

        val old = job()
        val next = job()
        slot.take(1, old)
        slot.take(2, next)
        slot.release(old)
        assertTrue("a job of the next session was forgotten by the release of the older one", slot.isHeld)
        assertFalse(next.isCancelled)
    }
}
