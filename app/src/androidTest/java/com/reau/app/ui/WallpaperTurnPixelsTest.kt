package com.reau.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.card.WallpaperEditing
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperStore
import com.reau.app.video.DashGlass
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.min

/**
 * The quarter turn of the editor, in pixels: the photo is turned by the editor's canvas while it is edited, and by the frame's own drawing when it is saved; the two are two pieces of code, and
 * this test says they turn the same way. The photo is four blocks of colour, so a turn the wrong way, or none, puts other colours where the canvas and the saved frame are looked at.
 * Compiled with the suite; run on a phone or the emulator (it works on the app's own wallpaper folder).
 */
@RunWith(AndroidJUnit4::class)
class WallpaperTurnPixelsTest {
    @get:Rule val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val gallery = WallpaperImaging.galleryOf(context)
    private var saved: WallpaperEditing.Reach? = null

    @Before
    fun setUp() {
        java.io.File(context.filesDir, "wallpaper").deleteRecursively()
        val id = gallery.reserve()
        assertEquals(WallpaperStore.Outcome.Done, gallery.store(id).import({ ByteArrayInputStream(fourBlocks()) }))
        gallery.adopt(id)
        compose.setContent { WallpaperEditorScreen(onClose = {}, onSaved = { saved = it }) }
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithTag("wallpaper_editor_canvas").assertIsDisplayed() }.isSuccess }
    }

    @After
    fun tearDown() {
        java.io.File(context.filesDir, "wallpaper").deleteRecursively()
    }

    /** A photo twice as wide as it is tall: red above yellow on the left, green above blue on the right. */
    private fun fourBlocks(): ByteArray {
        val bitmap = Bitmap.createBitmap(PHOTO_W, PHOTO_H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint()
        val colours = listOf(Color.RED, Color.YELLOW, Color.GREEN, Color.BLUE)
        for ((index, colour) in colours.withIndex()) {
            paint.color = colour
            val left = (index / 2) * PHOTO_W / 2f
            val top = (index % 2) * PHOTO_H / 2f
            canvas.drawRect(left, top, left + PHOTO_W / 2f, top + PHOTO_H / 2f, paint)
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun near(a: Int, b: Int): Boolean =
        abs(Color.red(a) - Color.red(b)) <= TOLERANCE && abs(Color.green(a) - Color.green(b)) <= TOLERANCE && abs(Color.blue(a) - Color.blue(b)) <= TOLERANCE

    @Test
    fun theTurnDrawnOnTheCanvasIsTheTurnOfTheSavedFrame() {
        compose.onNodeWithTag("wallpaper_turn").performClick()
        compose.onNodeWithTag("wallpaper_editor_save").performScrollTo().performClick()
        compose.waitUntil(10_000) { saved != null }
        val store = gallery.store(gallery.state().focus!!)
        assertEquals("one quarter turn was saved", 1, store.params().turns)
        val frame = BitmapFactory.decodeFile(store.frameFile.path)
        assertNotNull(frame)
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, frame.width to frame.height)

        // The canvas as the editor draws it, and the window of the dash's frame in it: the same arithmetic as the editor's (the window is as large as the area allows, less a margin all round).
        val canvas = compose.onNodeWithTag("wallpaper_editor_canvas").captureToImage().asAndroidBitmap()
        val pad = with(compose.density) { WINDOW_PAD_DP.dp.toPx() }
        val k = min((canvas.width - 2 * pad) / DashGlass.FRAME_W, (canvas.height - 2 * pad) / DashGlass.FRAME_H).coerceAtLeast(0.1f)
        val left = (canvas.width - DashGlass.FRAME_W * k) / 2
        val top = (canvas.height - DashGlass.FRAME_H * k) / 2

        // The turned photo is upright and whole in the middle of the frame: four points, one in each block, well inside the glass.
        val points = listOf(-DX to -DY, DX to -DY, -DX to DY, DX to DY).map { (dx, dy) -> DashGlass.FRAME_W / 2 + dx to DashGlass.FRAME_H / 2 + dy }
        val inFrame = points.map { (x, y) -> frame.getPixel(x, y) }
        assertEquals("the four blocks are four colours in the saved frame", 4, inFrame.toSet().size)
        for ((index, point) in points.withIndex()) {
            val onCanvas = canvas.getPixel((left + point.first * k).toInt(), (top + point.second * k).toInt())
            assertTrue(
                "block $index: the canvas has ${Integer.toHexString(onCanvas)}, the saved frame ${Integer.toHexString(inFrame[index])}",
                near(onCanvas, inFrame[index]),
            )
        }
    }

    private companion object {
        const val PHOTO_W = 600
        const val PHOTO_H = 300

        // The editor's margin round the window (WINDOW_PAD_DP of WallpaperEditorScreen).
        const val WINDOW_PAD_DP = 12
        const val TOLERANCE = 70

        // Where the four points are, from the frame's middle: inside the turned photo (a column of 150 px in the middle) and inside the glass.
        const val DX = 35
        const val DY = 70
    }
}
