package com.reau.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that sizes the words of a joystick cross's button ([PadLabelFit]): the biggest size that fits, the big icon first, the floor last. */
class PadLabelFitTest {
    @Test
    fun `words that fit at the biggest size keep it and the big icon`() {
        assertEquals(PadFit(30, 12f), PadLabelFit.choose { _, _ -> true })
    }

    @Test
    fun `the words shrink in half steps until they fit`() {
        // They fit from 10.5 sp down.
        assertEquals(PadFit(30, 10.5f), PadLabelFit.choose { _, size -> size <= 10.5f })
    }

    @Test
    fun `the big icon is kept down to 10 sp, the small icon takes over only after it`() {
        assertEquals(PadFit(30, 10f), PadLabelFit.choose { icon, size -> icon == 30 && size <= 10f })
        // The big icon never fits: the small icon starts again at the biggest size.
        assertEquals(PadFit(20, 12f), PadLabelFit.choose { icon, _ -> icon == 20 })
        assertEquals(PadFit(20, 8.5f), PadLabelFit.choose { icon, size -> icon == 20 && size <= 8.5f })
    }

    @Test
    fun `what fits nowhere gets the floor and the small icon, and the floor is 6 sp`() {
        val fit = PadLabelFit.choose { _, _ -> false }
        assertEquals(PadFit(20, 6f), fit)
        assertTrue(fit.sizeSp >= 6f)
    }

    @Test
    fun `the sizes asked never go over 12 sp nor under the floor, and the biggest is asked first`() {
        val asked = mutableListOf<Pair<Int, Float>>()
        PadLabelFit.choose { icon, size -> asked += icon to size; false }
        assertEquals(30 to 12f, asked.first())
        assertTrue(asked.all { it.second in 6f..12f })
        assertEquals(20 to 6f, asked.last())
        assertEquals("a size is never asked twice with the same icon", asked.size, asked.toSet().size)
    }

    @Test
    fun `the line height keeps the proportion of 14 to 12`() {
        assertEquals(14f, PadLabelFit.lineHeightSp(12f), 0.001f)
        assertEquals(7f, PadLabelFit.lineHeightSp(6f), 0.001f)
    }
}
