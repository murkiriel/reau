package com.reau.app.card

import com.reau.app.R
import com.reau.app.ui.WallpaperSavedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the rider is told after the editor's "Salvar": nothing of the dash for a picture the dash does not show. */
class WallpaperEditingReachTest {
    @Test
    fun `a picture that is not marked is not shown, and the dash is not asked to draw anything`() {
        var asked = false
        assertEquals(WallpaperEditing.Reach.NOT_SHOWN, WallpaperEditing.reachOf(marked = false, slides = 3) { true.also { asked = true } })
        assertFalse("nothing of an unmarked picture goes to the dash", asked)
    }

    @Test
    fun `a marked picture is sent at once when the wallpaper is on the dash, and later when it is not`() {
        assertEquals(WallpaperEditing.Reach.DASH_NOW, WallpaperEditing.reachOf(marked = true, slides = 1) { true })
        assertEquals(WallpaperEditing.Reach.DASH_LATER, WallpaperEditing.reachOf(marked = true, slides = 1) { false })
    }

    @Test
    fun `with two or more slides the dash shows the one that is on, so a marked picture is not said to be sent now`() {
        assertEquals(WallpaperEditing.Reach.DASH_IN_SLIDES, WallpaperEditing.reachOf(marked = true, slides = 2) { true })
        assertEquals(WallpaperEditing.Reach.DASH_IN_SLIDES, WallpaperEditing.reachOf(marked = true, slides = 5) { true })
        assertEquals("a wallpaper that is not on the dash is for the next time, slides or not", WallpaperEditing.Reach.DASH_LATER, WallpaperEditing.reachOf(marked = true, slides = 3) { false })
        assertEquals("one that is not marked is plain, however many slides there are", WallpaperEditing.Reach.NOT_SHOWN, WallpaperEditing.reachOf(marked = false, slides = 4) { true })
    }

    @Test
    fun `the words follow the reach, and a picture the dash does not show has a plain Saved with nothing about the dash`() {
        assertEquals(R.string.wallpaper_saved_live, WallpaperSavedText.of(WallpaperEditing.Reach.DASH_NOW))
        assertEquals(R.string.wallpaper_saved_later, WallpaperSavedText.of(WallpaperEditing.Reach.DASH_LATER))
        assertEquals(R.string.wallpaper_saved_slides, WallpaperSavedText.of(WallpaperEditing.Reach.DASH_IN_SLIDES))
        assertEquals(R.string.wallpaper_saved_plain, WallpaperSavedText.of(WallpaperEditing.Reach.NOT_SHOWN))
    }

    @Test
    fun `a save replaced by a later save of the same picture is saved, one for a picture gone is the picture missing, and a failure is said`() {
        val shown = WallpaperEditing.Reach.DASH_LATER
        assertEquals(WallpaperEditing.Result.Saved(shown), WallpaperEditing.resultOf(WallpaperStore.Outcome.Done) { shown })
        assertEquals(WallpaperEditing.Result.Saved(shown), WallpaperEditing.resultOf(WallpaperStore.Outcome.Replaced) { shown })
        assertEquals(WallpaperEditing.Result.Failed(WallpaperProblem.MISSING), WallpaperEditing.resultOf(WallpaperStore.Outcome.Superseded) { shown })
        assertEquals(
            WallpaperEditing.Result.Failed(WallpaperProblem.DRAW_FAILED),
            WallpaperEditing.resultOf(WallpaperStore.Outcome.Failed(WallpaperProblem.DRAW_FAILED)) { shown },
        )
    }

    @Test
    fun `the reach is not asked for a save that failed`() {
        var asked = false
        WallpaperEditing.resultOf(WallpaperStore.Outcome.Failed(WallpaperProblem.TOO_BIG)) { WallpaperEditing.Reach.DASH_NOW.also { asked = true } }
        assertFalse(asked)
        WallpaperEditing.resultOf(WallpaperStore.Outcome.Superseded) { WallpaperEditing.Reach.DASH_NOW.also { asked = true } }
        assertFalse("nothing is said of the dash for a save that kept nothing", asked)
        assertTrue(WallpaperEditing.resultOf(WallpaperStore.Outcome.Replaced) { WallpaperEditing.Reach.NOT_SHOWN } is WallpaperEditing.Result.Saved)
    }
}
