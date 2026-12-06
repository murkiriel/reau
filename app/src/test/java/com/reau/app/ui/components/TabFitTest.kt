package com.reau.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that gives every tab of a rail the same text size ([TabFit]): the biggest at which each label is on one line and no word is cut. */
class TabFitTest {
    @Test
    fun `labels that fit keep the usual size`() {
        assertEquals(1f, TabFit.choose({ true }, { true }), 0f)
    }

    @Test
    fun `the size goes down in steps of 0,05 until every label is on one line`() {
        assertEquals(0.8f, TabFit.choose(oneLine = { it <= 0.8f + 0.001f }, wordsFit = { true }), 0.001f)
    }

    @Test
    fun `a size that puts the labels on one line but cuts a word is not taken`() {
        // One line from 0.8 down, but the words of the lines under the labels fit only from 0.6 down.
        assertEquals(0.6f, TabFit.choose(oneLine = { it <= 0.8f + 0.001f }, wordsFit = { it <= 0.6f + 0.001f }), 0.001f)
    }

    @Test
    fun `when no size puts them on one line, the biggest at which no word is cut wins`() {
        assertEquals(0.7f, TabFit.choose(oneLine = { false }, wordsFit = { it <= 0.7f + 0.001f }), 0.001f)
    }

    @Test
    fun `when even the words do not fit, the floor`() {
        assertEquals(TabFit.FLOOR, TabFit.choose({ false }, { false }), 0f)
    }

    @Test
    fun `the factors asked never go over 1 nor under the floor, the biggest first`() {
        val asked = mutableListOf<Float>()
        TabFit.choose({ false }, { asked += it; false })
        // The two tiers ask the same sizes one after the other.
        val firstPass = asked.take(asked.size / 2)
        assertEquals(1f, asked.first(), 0f)
        assertEquals(TabFit.FLOOR, asked.last(), 0f)
        assertTrue(asked.all { it in TabFit.FLOOR..1f })
        assertEquals(firstPass.sortedDescending(), firstPass)
        assertEquals(firstPass, asked.drop(firstPass.size))
    }

    @Test
    fun `the room of a tab words on 400 dp of rail, the rail padding, the gaps and the tab's padding come out`() {
        // Three tabs: (400 - 8 - 2 x 4) / 3 - 12 = 116. Two: (400 - 8 - 4) / 2 - 12 = 182.
        assertEquals(116f, TabFit.textRoomDp(400f, 3), 0.001f)
        assertEquals(182f, TabFit.textRoomDp(400f, 2), 0.001f)
    }
}
