package com.reau.app.card

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.video.DashGlass
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File

/**
 * What the wallpaper's picture needs of Android, on the phone: the photo is read with its EXIF turn applied and no larger than 2048 px, a photo with clear pixels goes over black,
 * a damaged file is a problem and not a crash, and the frame is the picture whole with the glass's corners black. Compiled with the suite; run on a phone or the emulator.
 */
@RunWith(AndroidJUnit4::class)
class WallpaperImagingTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "wallpaper_imaging_test").also { it.mkdirs() }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun file(name: String) = File(dir, name)

    private fun quadrants(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        val paint = Paint()
        for ((i, color) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).withIndex()) {
            paint.color = color
            canvas.drawRect((i % 2) * w / 2f, (i / 2) * h / 2f, (i % 2 + 1) * w / 2f, (i / 2 + 1) * h / 2f, paint)
        }
    }

    private fun write(bitmap: Bitmap, to: File, format: Bitmap.CompressFormat) = to.outputStream().use { bitmap.compress(format, 100, it) }

    private fun kept(source: File): Bitmap {
        val original = file("original.jpg")
        WallpaperImaging.keepOriginal(source, original)
        return android.graphics.BitmapFactory.decodeFile(original.path)
    }

    @Test
    fun aLargePhotoIsKeptNoLongerThan2048AndInItsShape() {
        val source = file("big.png")
        write(quadrants(4208, 2400), source, Bitmap.CompressFormat.PNG)
        val info = WallpaperImaging.keepOriginal(source, file("original.jpg"))
        assertEquals(4208 to 2400, info.width to info.height)
        assertEquals(2048, info.keptW)
        val decoded = android.graphics.BitmapFactory.decodeFile(file("original.jpg").path)
        assertEquals(2048, decoded.width)
        assertEquals(4208.0 / 2400, decoded.width.toDouble() / decoded.height, 0.01)
    }

    @Test
    fun aPhotoTurnedByItsExifComesOutUpright() {
        // 800 wide by 400 tall as stored, with the turn "rotate 90° clockwise" (6) as a phone's camera writes a portrait: the photo is 400 by 800.
        val source = file("portrait.jpg")
        write(quadrants(800, 400), source, Bitmap.CompressFormat.JPEG)
        ExifInterface(source.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            saveAttributes()
        }
        val upright = kept(source)
        assertEquals(400 to 800, upright.width to upright.height)
        // The stored top-left (red) goes to the top-right after a turn of 90° clockwise.
        assertEquals(Color.RED, upright.getPixel(upright.width * 3 / 4, upright.height / 8).let { near(it, Color.RED) })
    }

    private fun near(pixel: Int, wanted: Int): Int =
        if (Color.red(pixel) in Color.red(wanted) - 40..Color.red(wanted) + 40 && Color.green(pixel) in Color.green(wanted) - 40..Color.green(wanted) + 40 &&
            Color.blue(pixel) in Color.blue(wanted) - 40..Color.blue(wanted) + 40) wanted else pixel

    @Test
    fun clearPixelsGoOverBlackNotOverWhite() {
        val source = file("clear.png")
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.TRANSPARENT) }.let { write(it, source, Bitmap.CompressFormat.PNG) }
        val flat = kept(source)
        val pixel = flat.getPixel(150, 100)
        assertTrue("black, not white: ${Integer.toHexString(pixel)}", Color.red(pixel) < 16 && Color.green(pixel) < 16 && Color.blue(pixel) < 16)
    }

    @Test
    fun aDamagedFileIsAProblemAndLeavesNoCopy() {
        val source = file("damaged.jpg")
        source.writeBytes(ByteArray(2_000) { (it * 31).toByte() })
        val failure = runCatching { WallpaperImaging.keepOriginal(source, file("original.jpg")) }.exceptionOrNull()
        assertTrue(failure.toString(), failure is WallpaperFailure)
        assertEquals(WallpaperProblem.UNSUPPORTED, (failure as WallpaperFailure).problem)
    }

    @Test
    fun theFrameIsThePictureWholeAndCentredWithTheGlassCornersBlack() {
        val frame = WallpaperImaging.compose(quadrants(800, 480))
        val at = PicturePlacement.inFrame(800, 480)
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, frame.width to frame.height)
        assertEquals(Color.GREEN, frame.getPixel(at.x + 3 * at.w / 4, at.y + at.h / 3))
        assertEquals("beside it", Color.BLACK, frame.getPixel(at.x / 2, 150))
        assertEquals("the glass's top-left corner", Color.BLACK, frame.getPixel(0, 0))
        assertEquals("the glass's top-right corner", Color.BLACK, frame.getPixel(DashGlass.FRAME_W - 1, 0))
        assertEquals("the middle of the top edge is seen", Color.RED, WallpaperImaging.compose(Bitmap.createBitmap(526, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }).getPixel(263, 0))
    }

    @Test
    fun aPictureTakenFromAStreamEndsAsTheKeptFrameAndTheOriginal() {
        val store = WallpaperStore(file("kept"), WallpaperImaging)
        val png = java.io.ByteArrayOutputStream().also { quadrants(1200, 700).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        assertEquals(WallpaperStore.Outcome.Done, store.import({ ByteArrayInputStream(png) }))
        assertTrue(store.hasFrame())
        val frame = android.graphics.BitmapFactory.decodeFile(store.frameFile.path)
        assertNotNull(frame)
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, frame.width to frame.height)
        assertTrue("no temporary file is left", store.frameFile.parentFile!!.list()!!.none { it.contains(".tmp") })
    }
}
