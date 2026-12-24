package com.reau.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.card.WallpaperEditing
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperParams
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The wallpaper's editor on the phone, with the gestures simulated: the canvas takes a pinch, a drag and a double tap; the shortcuts, the turn and the reset work; "Salvar"
 * keeps a frame and the parameters, "Cancelar" changes nothing. Compiled with the suite; run on a phone or the emulator (it works on the app's own wallpaper folder).
 */
@RunWith(AndroidJUnit4::class)
class WallpaperEditorScreenTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gallery = WallpaperImaging.galleryOf(context)
    private val store get() = gallery.store(gallery.state().focus!!)
    private var closed = 0
    private var saved: WallpaperEditing.Reach? = null

    @Before
    fun setUp() {
        java.io.File(context.filesDir, "wallpaper").deleteRecursively()
        val id = gallery.reserve()
        gallery.store(id).import({ context.resources.openRawResource(WallpaperExamples.all.first().image) })
        gallery.adopt(id)
        compose.setContent { WallpaperEditorScreen(onClose = { closed++ }, onSaved = { saved = it }) }
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("wallpaper_editor_canvas").assertIsDisplayed() }.isSuccess }
    }

    @After
    fun tearDown() {
        java.io.File(context.filesDir, "wallpaper").deleteRecursively()
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test
    fun theCanvasTakesAPinchADragAndADoubleTap() {
        compose.onNodeWithTag("wallpaper_editor_canvas").performTouchInput {
            pinch(Offset(centerX - 40, centerY), Offset(centerX - 120, centerY), Offset(centerX + 40, centerY), Offset(centerX + 120, centerY))
            swipe(Offset(centerX, centerY), Offset(centerX + 80, centerY + 30))
            doubleClick(center)
        }
        compose.onNodeWithTag("wallpaper_editor_save").assertIsDisplayed()
    }

    @Test
    fun theShortcutsTheTurnAndTheResetWork() {
        for (tag in listOf("wallpaper_fit_cover", "wallpaper_fit_whole", "wallpaper_fit_height", "wallpaper_zoom_in", "wallpaper_zoom_out", "wallpaper_center", "wallpaper_reset")) tap(tag)
        compose.onNodeWithTag("wallpaper_turn").performClick()
        compose.onNodeWithTag("wallpaper_reset").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theShortcutTouchedIsTheOneMarkedEvenWhereTwoAreTheSamePicture() {
        // The example is a frame-shaped picture, where the whole, the height and the cover are all one picture: the one touched is the one marked.
        for (tag in listOf("wallpaper_fit_height", "wallpaper_fit_cover", "wallpaper_fit_whole")) {
            tap(tag)
            compose.onNodeWithTag(tag).assertIsSelected()
        }
    }

    @Test
    fun saveKeepsTheFrameAndTheParametersAndCancelChangesNothing() {
        tap("wallpaper_fit_cover")
        tap("wallpaper_zoom_in")
        tap("wallpaper_editor_save")
        compose.waitUntil(10_000) { saved != null }
        assertEquals("the picture is marked and no wallpaper is on the dash in the test", WallpaperEditing.Reach.DASH_LATER, saved)
        assertTrue(store.paramsFile.isFile)
        assertTrue(store.params().zoom >= 1.0)
        val before = store.params()
        tap("wallpaper_fit_whole")
        tap("wallpaper_editor_cancel")
        assertEquals(1, closed)
        assertEquals("cancel keeps what was saved", before, store.params())
        assertTrue(store.params() != WallpaperParams.DEFAULT)
    }
}
