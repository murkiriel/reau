package com.reau.app.ui.components

import com.reau.app.ui.components.BesideOrBelowRule.Split
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rule that puts a text and its badge (or a label and its value) side by side or one under the other, so no word is cut in the middle ([BesideOrBelowRule]). */
class BesideOrBelowRuleTest {
    @Test
    fun `the end keeps its line and the start needs its widest word beside it`() {
        // Room 366, gap 8, a badge of 150: the title's word may be 208.
        assertEquals(BesideOrBelowRule.Plan(true, 150), BesideOrBelowRule.plan(Split.END_NATURAL, 208, 60, 150, 8, 366))
        assertTrue("a word that fills the room exactly fits", BesideOrBelowRule.plan(Split.END_NATURAL, 208, 60, 150, 8, 366).beside)
        assertFalse("one pixel over: the badge goes under", BesideOrBelowRule.plan(Split.END_NATURAL, 209, 60, 150, 8, 366).beside)
    }

    @Test
    fun `the joystick card of the banca of 02-12, the name's word 194 px and the badge 245 px in 366, goes stacked`() {
        assertFalse(BesideOrBelowRule.plan(Split.END_NATURAL, 194, 70, 245, 8, 366).beside)
        // At the owner's font of 1,15 the same words are 111 and 141 px: side by side, as always.
        assertTrue(BesideOrBelowRule.plan(Split.END_NATURAL, 111, 40, 141, 8, 366).beside)
    }

    @Test
    fun `a badge wider than the room is stacked, and gets no more than the room`() {
        val plan = BesideOrBelowRule.plan(Split.END_NATURAL, 50, 40, 900, 8, 366)
        assertFalse(plan.beside)
        assertEquals(366, plan.endPx)
    }

    @Test
    fun `an empty start has its end beside it`() {
        assertTrue(BesideOrBelowRule.plan(Split.END_NATURAL, 0, 0, 100, 8, 366).beside)
    }

    @Test
    fun `halves, each side's widest word must fit half of the room less the gap`() {
        // (366 - 12) / 2 = 177.
        assertEquals(BesideOrBelowRule.Plan(true, 177), BesideOrBelowRule.plan(Split.HALVES, 177, 177, 400, 12, 366))
        assertFalse("the title's word is one over", BesideOrBelowRule.plan(Split.HALVES, 178, 10, 10, 12, 366).beside)
        assertFalse("the value's word is one over", BesideOrBelowRule.plan(Split.HALVES, 10, 178, 178, 12, 366).beside)
    }

    @Test
    fun `halves, the length of the lines does not matter, only the words (the line breaker wraps the rest)`() {
        assertTrue(BesideOrBelowRule.plan(Split.HALVES, 120, 100, 1000, 12, 366).beside)
    }

    @Test
    fun `no room at all is stacked and never gives a negative width`() {
        val plan = BesideOrBelowRule.plan(Split.HALVES, 10, 10, 10, 12, 4)
        assertFalse(plan.beside)
        assertEquals(0, plan.endPx)
    }

    @Test
    fun `the badges stay beside a title of two lines and go under one of three`() {
        // The banca of 02/12 (360 dp, font 1,15): a line is 58 px, beside the chip, the (i) and the switch the title takes three, alone two.
        assertFalse(badgesBeside(lineHeightPx = 58, besideHeightPx = 173, aloneHeightPx = 116))
        assertTrue("two lines beside are fine", badgesBeside(lineHeightPx = 58, besideHeightPx = 116, aloneHeightPx = 116))
        assertTrue("one line beside", badgesBeside(lineHeightPx = 58, besideHeightPx = 58, aloneHeightPx = 58))
    }

    @Test
    fun `a title that takes three lines even alone keeps its badges beside it`() {
        // Going under would not give the title fewer lines: the badges stay where they were.
        assertTrue(badgesBeside(lineHeightPx = 58, besideHeightPx = 174, aloneHeightPx = 174))
        assertFalse("but not four where alone it takes three", badgesBeside(lineHeightPx = 58, besideHeightPx = 232, aloneHeightPx = 174))
    }
}
