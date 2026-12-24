package com.reau.app.service

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.card.LegibilityCard
import com.reau.app.card.PicturePlacement
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperProblem
import com.reau.app.card.WallpaperStore
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * What the card mode sends on the phone: the built-in wallpaper (the road at dusk), the legibility card, or the
 * picture picked in the settings.
 */
@RunWith(AndroidJUnit4::class)
class CardSetupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "card_setup_test.png")

    @After
    fun tearDown() {
        SettingsStore.open(context).save(REauSettings())
        clearGallery()
        file.delete()
    }

    private fun clearGallery() {
        File(context.filesDir, "wallpaper").deleteRecursively()
    }

    private fun sent(): Bitmap = LiveSides.Setup.forCard(context).card!!.invoke()

    private fun isTheLegibilityCard(bitmap: Bitmap) {
        val red = LegibilityCard.layout({ _, _ -> 0 }).patches.first { it.name == "red" }.rect
        assertEquals(LegibilityCard.layout({ _, _ -> 0 }).patches.first().color, bitmap.getPixel(red.x + red.w / 2, red.y + red.h / 2))
        assertEquals("the top of the glass's circle", LegibilityCard.OUTLINE_GREY, bitmap.getPixel(263, 0))
    }

    @Test
    fun withTheLegibilityCardChosenItIsTheLegibilityCard() {
        SettingsStore.open(context).save(REauSettings(cardImage = null))
        isTheLegibilityCard(sent())
    }

    /** The built-in wallpaper is the card's default: with no place to go by, the road at dusk (the resource keeps the grid's old name). */
    @Test
    fun withNothingPickedItIsTheBuiltInWallpaper() {
        SettingsStore.open(context).save(REauSettings(useLocation = false))
        val wallpaper = android.graphics.BitmapFactory.decodeResource(
            context.resources, com.reau.app.R.drawable.grade_medicao, android.graphics.BitmapFactory.Options().apply { inScaled = false },
        )
        assertEquals(526 to 300, wallpaper.width to wallpaper.height)
        val bitmap = sent()
        // Points inside the glass (centre 263,263, radius 263): the sun at the horizon, the road's centre stripe and three more; outside it (corners) the frame is black whatever the picture.
        for ((x, y) in listOf(263 to 170, 263 to 264, 263 to 150, 500 to 290, 40 to 260)) {
            assertEquals("pixel $x,$y", wallpaper.getPixel(x, y), bitmap.getPixel(x, y))
        }
        assertTrue("the sun is not the frame's black: the picture was drawn", bitmap.getPixel(263, 170) != Color.BLACK && bitmap.getPixel(263, 264) != Color.BLACK)
        assertEquals("black where the glass hides the picture", Color.BLACK, bitmap.getPixel(0, 0))
    }

    /** What the dash is sent: the first picture of the card's tries that can be drawn, as the ride does it. */
    private fun firstDrawn(): Bitmap {
        val setup = LiveSides.Setup.forCard(context)
        return (listOf(setup.card!!) + setup.cardFallbacks).firstNotNullOf { runCatching(it).getOrNull() }
    }

    private fun keepPicture(color: Int) {
        val bitmap = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val gallery = WallpaperImaging.galleryOf(context)
        val id = gallery.reserve()
        val outcome = gallery.store(id).import({ file.inputStream() })
        assertEquals(WallpaperStore.Outcome.Done, outcome)
        gallery.adopt(id)
    }

    /**
     * The copy kept at the choice is a JPEG (quality 90, see WallpaperImaging: lossy by design), so a flat colour comes back off by a
     * level or two per channel (pure blue as 0,0,254: the RGB to YCbCr round trip rounds). Two levels of 255 are invisible; a wrong
     * colour, a swapped channel or a lost picture is off by far more than [LEVELS]. The alpha must still be exact.
     */
    private fun assertNearly(expected: Int, actual: Int) {
        for ((name, shift) in listOf("alpha" to 24, "red" to 16, "green" to 8, "blue" to 0)) {
            val e = expected shr shift and 0xFF
            val a = actual shr shift and 0xFF
            assertTrue("$name: expected $e, was $a (within ${if (name == "alpha") 0 else LEVELS} levels)", Math.abs(e - a) <= if (name == "alpha") 0 else LEVELS)
        }
    }

    @Test
    fun aPickedPictureIsSentAsTheFrameThatWasKeptAtTheChoice() {
        keepPicture(Color.BLUE)
        SettingsStore.open(context).save(REauSettings(cardImage = REauSettings.OWN_CARD))
        // The file the rider picked is gone: the ride reads only the copy.
        file.delete()

        val bitmap = sent()
        val at = PicturePlacement.inFrame(400, 400)
        assertNearly(Color.BLUE, bitmap.getPixel(at.x + at.w / 2, at.y + at.h / 2))
        assertEquals("black beside it", Color.BLACK, bitmap.getPixel(at.x / 2, 150))
        assertEquals("black where the glass hides the picture", Color.BLACK, bitmap.getPixel(0, 0))
    }

    @Test
    fun aCopyThatIsGoneIsSaidAndTheDefaultWallpaperIsSentInItsPlace() {
        clearGallery()
        SettingsStore.open(context).save(REauSettings(cardImage = REauSettings.OWN_CARD, useLocation = false))

        val failure = runCatching { LiveSides.Setup.forCard(context).card!!.invoke() }.exceptionOrNull()
        assertEquals(WallpaperProblem.MISSING, (failure as WallpaperFailure).problem)
        val wallpaper = android.graphics.BitmapFactory.decodeResource(
            context.resources, com.reau.app.R.drawable.grade_medicao, android.graphics.BitmapFactory.Options().apply { inScaled = false },
        )
        assertEquals(wallpaper.getPixel(263, 170), firstDrawn().getPixel(263, 170))
        assertEquals(wallpaper.getPixel(263, 264), firstDrawn().getPixel(263, 264))
    }

    @Test
    fun anAddressOfAnEarlierVersionIsNotReadAndTheDefaultWallpaperIsSentInItsPlace() {
        SettingsStore.open(context).save(REauSettings(cardImage = Uri.fromFile(file).toString()))
        assertTrue("the first try is drawn: nothing is told", runCatching { LiveSides.Setup.forCard(context).card!!.invoke() }.isSuccess)
        assertEquals(526 to 300, firstDrawn().let { it.width to it.height })
    }

    private companion object {
        const val LEVELS = 2
    }
}
