package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the screens find of the running pod session's picture: the plan while it runs, nothing after it, and a later session's own is never taken away by an earlier one, even with the same plan. */
class PodVideoNowTest {
    private val phone = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
    private val first = PodVideoPlan.plan(phone)
    private val second = PodVideoPlan.plan(phone, resolution = 1080)

    @Test
    fun `it holds what the session set, and clearing it leaves nothing`() {
        val token = PodVideoNow.set(first)
        assertEquals(first, PodVideoNow.video.value)
        PodVideoNow.clear(token)
        assertNull(PodVideoNow.video.value)
    }

    @Test
    fun `an earlier session's end does not clear the later one's picture`() {
        val earlier = PodVideoNow.set(first)
        val later = PodVideoNow.set(second)
        PodVideoNow.clear(earlier)
        assertEquals(second, PodVideoNow.video.value)
        PodVideoNow.clear(later)
        assertNull(PodVideoNow.video.value)
    }

    @Test
    fun `two sessions with the very same plan are two owners`() {
        val earlier = PodVideoNow.set(first)
        val later = PodVideoNow.set(PodVideoPlan.plan(phone))
        assertNotEquals(earlier, later)
        PodVideoNow.clear(earlier)
        assertEquals("the end of the earlier one leaves the later one's picture", first, PodVideoNow.video.value)
        PodVideoNow.clear(later)
        assertNull(PodVideoNow.video.value)
    }

    @Test
    fun `a token that was cleared clears nothing again`() {
        val token = PodVideoNow.set(first)
        PodVideoNow.clear(token)
        val next = PodVideoNow.set(second)
        PodVideoNow.clear(token)
        assertEquals(second, PodVideoNow.video.value)
        PodVideoNow.clear(next)
    }

    @Test
    fun `the plan B replaces the owner's picture, and only the owner's`() {
        val earlier = PodVideoNow.set(first)
        val later = PodVideoNow.set(first)
        PodVideoNow.replace(earlier, second)
        assertEquals(first, PodVideoNow.video.value)
        PodVideoNow.replace(later, second)
        assertEquals(second, PodVideoNow.video.value)
        PodVideoNow.clear(later)
        assertNull(PodVideoNow.video.value)
    }

    @Test
    fun `nobody's token is never a valid one - no first owner and no holder that has not set anything can clear or replace`() {
        assertNotEquals(PodVideoNow.NONE, PodVideoNow.set(first).also { PodVideoNow.clear(it) })
        PodVideoNow.replace(PodVideoNow.NONE, second)
        assertNull("replace with nobody's token sets nothing, even with no owner", PodVideoNow.video.value)
        val token = PodVideoNow.set(first)
        PodVideoNow.clear(PodVideoNow.NONE)
        PodVideoNow.replace(PodVideoNow.NONE, second)
        assertEquals("nobody's token touches no owner's picture", first, PodVideoNow.video.value)
        PodVideoNow.clear(token)
        assertNull(PodVideoNow.video.value)
    }
}
