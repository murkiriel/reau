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

    /** The built-in wallpaper (the road at dusk; the resource keeps the grid's old name) is the card's default. */
    @Test
    fun withNothingPickedItIsTheBuiltInGrid() {
        SettingsStore.open(context).save(REauSettings())
        val grid = android.graphics.BitmapFactory.decodeResource(
            context.resources, com.reau.app.R.drawable.grade_medicao, android.graphics.BitmapFactory.Options().apply { inScaled = false },
        )
        assertEquals(526 to 300, grid.width to grid.height)
        val bitmap = sent()
        for ((x, y) in listOf(0 to 0, 263 to 150, 100 to 50, 500 to 290, 40 to 260)) {
            assertEquals("pixel $x,$y", grid.getPixel(x, y), bitmap.getPixel(x, y))
        }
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

    @Test
    fun aPickedPictureIsSentAsTheFrameThatWasKeptAtTheChoice() {
        keepPicture(Color.BLUE)
        SettingsStore.open(context).save(REauSettings(cardImage = REauSettings.OWN_CARD))
        // The file the rider picked is gone: the ride reads only the copy.
        file.delete()

        val bitmap = sent()
        val at = PicturePlacement.inFrame(400, 400)
        assertEquals(Color.BLUE, bitmap.getPixel(at.x + at.w / 2, at.y + at.h / 2))
        assertEquals("black beside it", Color.BLACK, bitmap.getPixel(at.x / 2, 150))
        assertEquals("black where the glass hides the picture", Color.BLACK, bitmap.getPixel(0, 0))
    }

    @Test
    fun aCopyThatIsGoneIsSaidAndTheGridIsSentInItsPlace() {
        clearGallery()
        SettingsStore.open(context).save(REauSettings(cardImage = REauSettings.OWN_CARD))

        val failure = runCatching { LiveSides.Setup.forCard(context).card!!.invoke() }.exceptionOrNull()
        assertEquals(WallpaperProblem.MISSING, (failure as WallpaperFailure).problem)
        val grid = android.graphics.BitmapFactory.decodeResource(
            context.resources, com.reau.app.R.drawable.grade_medicao, android.graphics.BitmapFactory.Options().apply { inScaled = false },
        )
        assertEquals(grid.getPixel(100, 50), firstDrawn().getPixel(100, 50))
    }

    @Test
    fun anAddressOfAnEarlierVersionIsNotReadAndTheGridIsSentInItsPlace() {
        SettingsStore.open(context).save(REauSettings(cardImage = Uri.fromFile(file).toString()))
        val failure = runCatching { LiveSides.Setup.forCard(context).card!!.invoke() }.exceptionOrNull()
        assertEquals(WallpaperProblem.OLD_PICTURE, (failure as WallpaperFailure).problem)
        assertEquals(526 to 300, firstDrawn().let { it.width to it.height })
    }
}
