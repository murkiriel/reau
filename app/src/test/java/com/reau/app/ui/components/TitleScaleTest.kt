package com.reau.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The inner screens' title beside a chip and a "?" at a big system font: it shrinks only while a word of it is broken in two. */
class TitleScaleTest {
    @Test
    fun `a title that breaks no word keeps its size`() = assertEquals(1f, titleScale { false }, 0f)

    @Test
    fun `it takes the largest size that breaks no word`() = assertEquals(0.8f, titleScale { it > 0.8f }, 0f)

    @Test
    fun `when every size breaks one it takes the smallest`() = assertEquals(0.5f, titleScale { true }, 0f)

    @Test
    fun `a line that begins inside a word breaks it`() {
        assertTrue(breaksAWord("Tela do Android Auto", listOf(8, 14)))
        assertTrue(breaksAWord("Écran", listOf(1)))
        assertTrue(breaksAWord("स्क्रीन", listOf(3)))
    }

    @Test
    fun `a line after a space or a hyphen breaks none`() {
        assertFalse(breaksAWord("Tela do Android Auto", listOf(8, 16)))
        assertFalse(breaksAWord("Android-Auto-Bildschirm", listOf(8, 13)))
        assertFalse(breaksAWord("one line", emptyList()))
    }

    @Test
    fun `Thai and Korean break between letters by their own rules`() {
        assertFalse(breaksAWord("หน้าจอ", listOf(4)))
        assertFalse(breaksAWord("화면설정", listOf(2)))
    }
}
