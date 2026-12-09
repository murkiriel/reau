package com.reau.app.card

import com.reau.app.R
import com.reau.app.ui.WallpaperSavedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** What the rider is told after the editor's "Salvar": nothing of the dash for a picture the dash does not show. */
class WallpaperEditingReachTest {
    @Test
    fun `a picture that is not marked is not shown, and the dash is not asked to draw anything`() {
        var asked = false
        assertEquals(WallpaperEditing.Reach.NOT_SHOWN, WallpaperEditing.reachOf(marked = false) { true.also { asked = true } })
        assertFalse("nothing of an unmarked picture goes to the dash", asked)
    }

    @Test
    fun `a marked picture is sent at once when the wallpaper is on the dash, and later when it is not`() {
        assertEquals(WallpaperEditing.Reach.DASH_NOW, WallpaperEditing.reachOf(marked = true) { true })
        assertEquals(WallpaperEditing.Reach.DASH_LATER, WallpaperEditing.reachOf(marked = true) { false })
    }

    @Test
    fun `the words follow the reach, and a picture the dash does not show has none about the dash`() {
        assertEquals(R.string.wallpaper_saved_live, WallpaperSavedText.of(WallpaperEditing.Reach.DASH_NOW))
        assertEquals(R.string.wallpaper_saved_later, WallpaperSavedText.of(WallpaperEditing.Reach.DASH_LATER))
        assertNull(WallpaperSavedText.of(WallpaperEditing.Reach.NOT_SHOWN))
    }
}
