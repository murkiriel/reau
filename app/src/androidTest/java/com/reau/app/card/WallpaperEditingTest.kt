package com.reau.app.card

import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.video.DashGlass
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The wallpaper's examples and the editor's save, on the phone: each built-in example is taken through the store into a frame of the dash's size, an edit keeps its parameters beside it
 * and draws a frame that says them, and a frame drawn again from the kept photo follows them. Compiled with the suite; run on a phone or the emulator.
 */
@RunWith(AndroidJUnit4::class)
class WallpaperEditingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "wallpaper_editing_test")
    private val store get() = WallpaperStore(dir, WallpaperImaging)

    @Before
    fun setUp() {
        dir.deleteRecursively()
        dir.mkdirs()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun frame() = BitmapFactory.decodeFile(store.frameFile.path)

    @Test
    fun everyExampleBecomesAFrameOfTheDashWithTheGlassCornersBlack() {
        for (example in WallpaperExamples.all) {
            val outcome = store.import({ context.resources.openRawResource(example.image) })
            assertEquals(example.id, WallpaperStore.Outcome.Done, outcome)
            val frame = frame()
            assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, frame.width to frame.height)
            assertEquals("the top left corner is hidden by the glass", 0xFF000000.toInt(), frame.getPixel(0, 0))
            assertEquals(WallpaperParams.DEFAULT, store.params())
        }
    }

    @Test
    fun anEditKeepsItsParametersAndDrawsTheFrameWithThem() {
        val example = WallpaperExamples.all.first()
        store.import({ context.resources.openRawResource(example.image) })
        val plain = frame().getPixel(263, 150)
        val edited = WallpaperParams(zoom = 1.0, brightness = 0.6, softness = WallpaperSoftness.OFF)
        assertEquals(WallpaperStore.Outcome.Done, store.edit(edited))
        assertEquals(edited, store.params())
        val lighter = frame().getPixel(263, 150)
        assertTrue("brightness shows in the frame", (lighter and 0xFF) >= (plain and 0xFF))
        store.frameFile.delete()
        assertTrue(store.rebuildFrame())
        assertEquals("the frame drawn again follows the kept parameters", lighter, frame().getPixel(263, 150))
    }

    @Test
    fun aTurnedAndZoomedEditStillGivesAFrameOfTheDashSize() {
        store.import({ context.resources.openRawResource(WallpaperExamples.all.last().image) })
        val turned = WallpaperTransform.turned(WallpaperParams(zoom = 2.0), 526, 300)
        assertEquals(WallpaperStore.Outcome.Done, store.edit(turned))
        val frame = frame()
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, frame.width to frame.height)
        assertEquals(1, store.params().turns)
    }

    @Test
    fun aMissingPhotoIsSaidAndTheEditorDoesNotDrawAnything() {
        assertEquals(WallpaperStore.Outcome.Failed(WallpaperProblem.MISSING), store.edit(WallpaperParams(zoom = 2.0)))
        assertTrue(!store.frameFile.exists())
    }
}
