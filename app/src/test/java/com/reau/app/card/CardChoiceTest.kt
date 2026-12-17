package com.reau.app.card

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CardChoiceTest {
    private val own = REauSettings.OWN_CARD
    private val default = REauSettings.DEFAULT_CARD

    private fun kinds(image: String?, kept: Boolean) = CardChoice.tries(image, kept).map { it.kind }

    @Test
    fun `the rider's own picture is tried first, then the default wallpaper, then the legibility card`() {
        assertEquals(listOf(CardKind.OWN, CardKind.DEFAULT, CardKind.LEGIBILITY), kinds(own, kept = true))
    }

    @Test
    fun `the default is the built-in wallpaper, and the legibility card behind it`() {
        assertEquals(listOf(CardKind.DEFAULT, CardKind.LEGIBILITY), kinds(default, kept = true))
        assertEquals(listOf(CardKind.DEFAULT, CardKind.LEGIBILITY), kinds(default, kept = false))
    }

    @Test
    fun `none is the legibility card alone, which needs no file and no fall back`() {
        assertEquals(listOf(CardKind.LEGIBILITY), kinds(null, kept = false))
        assertEquals(listOf(CardKind.LEGIBILITY), kinds(null, kept = true))
    }

    @Test
    fun `a copy that is gone is said first and the default wallpaper goes in its place`() {
        val tries = CardChoice.tries(own, ownKept = false)
        assertEquals(CardTry(null, WallpaperProblem.MISSING), tries.first())
        assertEquals(listOf(CardKind.DEFAULT, CardKind.LEGIBILITY), tries.drop(1).map { it.kind })
    }

    @Test
    fun `an address of an earlier version is never read by the ride, it is said and the default wallpaper goes in its place`() {
        for (old in listOf("content://media/external/images/media/42", "file:///sdcard/Download/grade.png", "anything else")) {
            val tries = CardChoice.tries(old, ownKept = true)
            assertEquals(old, CardTry(null, WallpaperProblem.OLD_PICTURE), tries.first())
            assertEquals(old, listOf(CardKind.DEFAULT, CardKind.LEGIBILITY), tries.drop(1).map { it.kind })
        }
    }

    @Test
    fun `only an address is an old one`() {
        assertTrue(CardChoice.isOldAddress("content://x/1"))
        assertFalse(CardChoice.isOldAddress(null))
        assertFalse(CardChoice.isOldAddress(own))
        assertFalse(CardChoice.isOldAddress(default))
    }
}
