package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the screens find of the running pod session's picture: the plan while it runs, nothing after it, and a later session's own is never taken away by an earlier one. */
class PodVideoNowTest {
    private val phone = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
    private val first = PodVideoPlan.plan(phone)
    private val second = PodVideoPlan.plan(phone, highRes = true)

    @Test
    fun `it holds what the session set, and clearing it leaves nothing`() {
        PodVideoNow.set(first)
        assertEquals(first, PodVideoNow.video.value)
        PodVideoNow.clear(first)
        assertNull(PodVideoNow.video.value)
    }

    @Test
    fun `an earlier session's end does not clear the later one's picture`() {
        PodVideoNow.set(first)
        PodVideoNow.set(second)
        PodVideoNow.clear(first)
        assertEquals(second, PodVideoNow.video.value)
        PodVideoNow.clear(second)
        assertNull(PodVideoNow.video.value)
    }
}
