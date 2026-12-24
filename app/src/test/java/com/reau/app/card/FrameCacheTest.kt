package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameCacheTest {
    @Test
    fun `a picture made once is not made again while what it is made from is the same`() {
        val cache = FrameCache<String>(3)
        var made = 0
        val first = cache.get("a", "1") { made++; "A" }
        val again = cache.get("a", "1") { made++; "A2" }
        assertEquals("A", first)
        assertEquals("A", again)
        assertEquals(1, made)
    }

    @Test
    fun `a picture edited since is made again`() {
        val cache = FrameCache<String>(3)
        cache.get("a", "1") { "old" }
        assertEquals("new", cache.get("a", "2") { "new" })
        assertTrue(cache.has("a", "2"))
        assertFalse(cache.has("a", "1"))
    }

    @Test
    fun `no more than the capacity are held, the one used longest ago goes first`() {
        val cache = FrameCache<String>(2)
        cache.get("a", "1") { "A" }
        cache.get("b", "1") { "B" }
        cache.get("a", "1") { "A" }
        cache.get("c", "1") { "C" }
        assertTrue(cache.has("a", "1"))
        assertFalse("b was the one used longest ago", cache.has("b", "1"))
        assertTrue(cache.has("c", "1"))
        cache.clear()
        assertFalse(cache.has("a", "1"))
    }
}
