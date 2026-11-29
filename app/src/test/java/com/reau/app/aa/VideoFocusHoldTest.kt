package com.reau.app.aa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android Auto's video focus held away while the dash is analog ([VideoFocusHold]): nothing is granted while it is held, and each change says whether it changed anything. */
class VideoFocusHoldTest {
    private val hold = VideoFocusHold()

    @Test
    fun `at the start nothing is held and a gain may go`() {
        assertFalse(hold.held)
        assertTrue(hold.mayGrant())
    }

    @Test
    fun `held, no gain may go, and a second hold changes nothing`() {
        assertTrue(hold.hold())
        assertTrue(hold.held)
        assertFalse(hold.mayGrant())
        assertFalse("already held: nothing to send again", hold.hold())
        assertTrue(hold.held)
    }

    @Test
    fun `released, the gain may go again, and a second release changes nothing`() {
        hold.hold()
        assertTrue(hold.release())
        assertFalse(hold.held)
        assertTrue(hold.mayGrant())
        assertFalse("not held: nothing to give back", hold.release())
    }

    @Test
    fun `a release with nothing held gives nothing back, and a quick hold, release, hold ends held`() {
        assertFalse(hold.release())
        val said = listOf(hold.hold(), hold.release(), hold.hold())
        assertEquals(listOf(true, true, true), said)
        assertTrue(hold.held)
        assertFalse(hold.mayGrant())
    }
}
