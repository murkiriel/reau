package com.reau.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines of the phone lock's notice, with letters half as wide as they are tall. */
class LockCardLayoutTest {
    private val width = { text: String, letters: Float, _: Boolean -> text.length * letters / 2f }

    @Test
    fun `short words are one line each, in the biggest letters, on the call card's height`() {
        val card = LockCardLayout.card("Lock", "Stop", width)
        assertEquals(listOf("Lock"), card.title.map { it.text })
        assertEquals(18f, card.title[0].letters)
        assertEquals(14f, card.hint[0].letters)
        assertEquals(25f, card.title[0].baseline)
        assertEquals(42f, card.hint[0].baseline)
        assertEquals(CallCardLayout.HEIGHT, card.height)
    }

    @Test
    fun `long words go in two lines broken at the best space, the card grows and nothing is lost`() {
        val hint = "when you stop use the lock of the app instead"
        val card = LockCardLayout.card("a title that needs two lines here", hint, width)
        assertEquals(2, card.title.size)
        assertEquals(2, card.hint.size)
        assertEquals(hint, card.hint.joinToString(" ") { it.text })
        assertEquals(14f, card.hint[0].letters)
        assertTrue((card.title + card.hint).all { it.squeeze == 1f && width(it.text, it.letters, false) <= CallCardLayout.TEXT_MAX_W })
        assertTrue((card.title + card.hint).zipWithNext().all { (a, b) -> b.baseline - a.baseline == b.letters + LockCardLayout.LINE_GAP })
        assertTrue(card.height >= card.hint.last().baseline + LockCardLayout.PAD_BOTTOM && card.height > CallCardLayout.HEIGHT)
    }

    @Test
    fun `the letters shrink first, to their smallest, and then the line is squeezed and not cut`() {
        val card = LockCardLayout.card("a".repeat(20), "b".repeat(40), width)
        assertEquals(17f, card.title[0].letters)
        assertEquals("b".repeat(40), card.hint.single().text)
        assertEquals(13f, card.hint.single().letters)
        assertEquals(CallCardLayout.TEXT_MAX_W / 260f, card.hint.single().squeeze)
    }

    @Test
    fun `of the places to break, the one that leaves the narrowest lines is taken, not the first that fits`() {
        val card = LockCardLayout.card("x", "aa bbbbbbbbbbbb cccccccccccc ddddddd", width)
        assertEquals(listOf("aa bbbbbbbbbbbb", "cccccccccccc ddddddd"), card.hint.map { it.text })
    }

    @Test
    fun `the title is measured in the bold face and the hint is not`() {
        val wider = { text: String, letters: Float, bold: Boolean -> text.length * letters / 2f * if (bold) 1.2f else 1f }
        val card = LockCardLayout.card("a".repeat(18), "a".repeat(18), wider)
        assertEquals(16f, card.title.single().letters)
        assertEquals(14f, card.hint.single().letters)
    }
}
