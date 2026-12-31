package com.reau.app.ui

import com.reau.app.trips.TripEntry
import com.reau.app.trips.TripTotals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which trip the page shows while the list catches up with a separation, and that nothing read of another is shown as its own. */
class TripShownTest {
    private fun trip(id: Long) = TripEntry(id, 0, 0, TripTotals())

    @Test
    fun `the page stays on the one open until the list has the next, and goes with it when it is in none`() {
        val joined = trip(1)
        val second = trip(2)
        assertEquals(joined, tripShown(listOf(joined), open = 1, next = 2))
        assertEquals(second, tripShown(listOf(second, joined), open = 1, next = 2))
        assertEquals(joined, tripShown(listOf(joined), open = 1, next = null))
        assertNull("erased", tripShown(listOf(second), open = 1, next = null))
        assertNull("none open", tripShown(listOf(second), open = null, next = 2))
    }

    @Test
    fun `what was read is of its trip alone`() {
        val read = TripRead(1L, "linhas")
        assertEquals("linhas", read.of(1))
        assertNull(read.of(2))
        assertNull(null.let { none: TripRead<String>? -> none.of(1) })
    }
}
