package com.reau.app.card

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.video.DashGlass
import com.reau.app.video.RectPx
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The card mode's pictures, drawn with the phone's own font: the legibility card as [LegibilityCard] lays it out,
 * and a picture of the rider's placed by [PicturePlacement]. Read back pixel by pixel, before any codec.
 */
@RunWith(AndroidJUnit4::class)
class CardPainterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val card = LegibilityCard.layout(CardPainter::measure)

    @Test
    fun theLegibilityCardIsTheDashsFrame() {
        val bitmap = CardPainter.legibility()
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, bitmap.width to bitmap.height)
    }

    @Test
    fun withTheRealFontEverythingIsStillWhollyOnTheGlassAndApart() {
        val boxes = card.labels.map { it.box } + card.lines.map { it.box } + card.arrows.map { it.box }
        for (box in boxes) assertEquals("$box", 1.0, DashGlass.visibleFraction(box), 0.0)
        for (i in boxes.indices) {
            for (j in i + 1 until boxes.size) {
                val (a, b) = boxes[i] to boxes[j]
                val apart = a.right + LegibilityCard.GAP <= b.x || b.right + LegibilityCard.GAP <= a.x ||
                    a.bottom + LegibilityCard.GAP <= b.y || b.bottom + LegibilityCard.GAP <= a.y
                assertTrue("$a and $b", apart)
            }
        }
    }

    /** Every road of the default wallpaper opens on the phone, is the dash's frame and is light enough for its video. */
    @Test
    fun everyRoadOpensAndIsLight() {
        val names = RoadMoment.entries.flatMap { m -> RoadSky.entries.flatMap { s -> RoadWallpaper.versions(m, s) } }.toSet()
        for (name in names) {
            val bitmap = CardPainter.defaultPicture(context, RoadLook(name))
            assertEquals(name, DashGlass.FRAME_W to DashGlass.FRAME_H, bitmap.width to bitmap.height)
            assertTrue(name, WallpaperPixels.estimateBytes(WallpaperImaging.photoOf(bitmap).argb) < WallpaperPixels.CEILING_BYTES)
            RoadWallpaper.asset(name)?.let { path -> context.assets.open(path).use { assertTrue(name, it.read() >= 0) } }
        }
    }

    private fun bytes(bitmap: android.graphics.Bitmap) = WallpaperPixels.estimateBytes(WallpaperImaging.photoOf(bitmap).argb)

    /** The moon of the night's roads is where it goes, lit on the side it says and only there, and leaves the rest of the picture alone. */
    @Test
    fun theMoonIsDrawnInItsPhase() {
        val moon = RoadMoon(90, 0, height = 3)
        for (name in listOf("1d-clear", "6a-partly", "6b-clear", "6c-clear", "7b-clear", "7c-clear", "7d-clear", "7d-fog", "7d-mostly", "8a-partly", "8b-clear")) {
            val half = CardPainter.defaultPicture(context, RoadLook(name, moon = moon))
            val spot = RoadWallpaper.moonSpot(name, moon)!!
            val (x, y) = spot.x.toInt() to spot.y.toInt()
            assertTrue(name, Color.red(half.getPixel(x + 6, y)) > 150)
            assertTrue(name, Color.red(half.getPixel(x - 6, y)) < 130)
            val none = CardPainter.defaultPicture(context, RoadLook(name))
            assertTrue(name, Color.red(none.getPixel(x + 6, y)) < 130)
            assertEquals(name, none.getPixel(263, 280), half.getPixel(263, 280))
            assertTrue(name, bytes(half) < WallpaperPixels.CEILING_BYTES)
        }
    }

    /** Each thing of the air changes the picture, more of it changes it more, the name stays whole, the same look is the same picture, and the heaviest is light enough for the dash's video. */
    @Test
    fun theAirIsDrawn() {
        fun drawn(look: RoadLook) = WallpaperImaging.photoOf(CardPainter.defaultPicture(context, look)).argb
        fun changed(look: RoadLook): Int = drawn(look).zip(drawn(RoadLook(look.picture))).count { (a, b) -> a != b }
        fun rain(amount: FallAmount, wind: Int = 0) = RoadLook("3a-rain", fall = RoadFall(snow = false, storm = false, amount, wind))
        fun snow(amount: FallAmount, wind: Int = 0) = RoadLook("7c-snow", fall = RoadFall(snow = true, storm = false, amount, wind))
        for (fall in listOf(::rain, ::snow)) {
            val more = FallAmount.entries.map { changed(fall(it, 0)) }
            assertTrue("$more", more[0] > 0 && more[0] < more[1] && more[1] < more[2])
        }
        val haze = (0..3).map { level -> drawn(RoadLook("3d-clear", haze = level)).let { Color.blue(it[150 * DashGlass.FRAME_W + 100]) } }
        assertTrue("$haze", haze.zipWithNext().all { (less, more) -> more < less })
        assertTrue(changed(RoadLook("4c-clear", rainbow = true)) > 1000)
        assertTrue(changed(RoadLook("2a-clear", frost = true)) > 10_000)
        assertTrue("the original too", changed(RoadLook(RoadWallpaper.ORIGINAL, haze = 2)) > 10_000)
        val all = listOf(
            rain(FallAmount.HEAVY, 2), snow(FallAmount.HEAVY, 2), RoadLook("8a-storm", fall = RoadFall(snow = false, storm = true, FallAmount.HEAVY, 2)),
            RoadLook("2b-mostly", rainbow = true, haze = 3, frost = true),
        )
        for (look in all) {
            assertTrue("$look", bytes(CardPainter.defaultPicture(context, look)) < WallpaperPixels.CEILING_BYTES)
            assertTrue("$look", drawn(look).contentEquals(drawn(look)))
            assertEquals("$look: black past the glass", Color.BLACK, drawn(look)[2 * DashGlass.FRAME_W + 20])
            // Inside the stem of the R.
            val stem = 78 * DashGlass.FRAME_W + 212
            assertEquals("$look", Color.red(drawn(RoadLook(look.picture))[stem]).toFloat(), Color.red(drawn(look)[stem]).toFloat(), 12f)
        }
    }

    @Test
    fun theControlPointsHaveTheirColours() {
        val bitmap = CardPainter.legibility()
        for (p in card.controlPoints()) assertEquals("(${p.x},${p.y})", p.color, bitmap.getPixel(p.x, p.y))
    }

    /** Text is drawn smoothed, as Waze's is: its pixels are bright, not all pure white. Lines and arrows are solid. */
    @Test
    fun everyTextLineAndArrowIsDrawnInWhite() {
        val bitmap = CardPainter.legibility()
        for (label in card.labels) {
            val bright = count(bitmap, label.box) { Color.red(it) >= 160 && Color.green(it) >= 160 && Color.blue(it) >= 160 }
            assertTrue("${label.text} drawn in ${label.box}: $bright bright pixels", bright >= label.sizePx)
        }
        for (arrow in card.arrows) assertTrue("arrow ${arrow.sizePx} in ${arrow.box}", whiteIn(bitmap, arrow.box) >= arrow.sizePx * arrow.sizePx / 4)
        for (line in card.lines) assertEquals("line ${line.widthPx} is solid", line.box.w * line.box.h, whiteIn(bitmap, line.box))
    }

    @Test
    fun nothingIsDrawnOutsideItsPlace() {
        val bitmap = CardPainter.legibility()
        val places = card.labels.map { it.box } + card.lines.map { it.box } + card.arrows.map { it.box } + card.patches.map { it.rect }
        val stray = mutableListOf<String>()
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (bitmap.getPixel(x, y) == Color.BLACK) continue
                if (places.any { inside(x, y, grow(it, 2)) } || onOutline(x, y)) continue
                stray += "($x,$y)"
            }
        }
        assertTrue("${stray.size} pixels drawn out of place: ${stray.take(10)}", stray.isEmpty())
    }

    @Test
    fun theOutlineIsDrawnOnTheCircleAndOnTheLine() {
        val bitmap = CardPainter.legibility()
        // The left and right ends of the circle's horizontal diameter, and its top; no line under the picture.
        assertEquals(LegibilityCard.OUTLINE_GREY, bitmap.getPixel(DashGlass.CENTER_X - DashGlass.RADIUS, DashGlass.CENTER_Y))
        assertEquals(LegibilityCard.OUTLINE_GREY, bitmap.getPixel(DashGlass.CENTER_X + DashGlass.RADIUS - 1, DashGlass.CENTER_Y))
        assertEquals(LegibilityCard.OUTLINE_GREY, bitmap.getPixel(DashGlass.CENTER_X, 0))
        assertEquals("the bottom row is not a line", Color.BLACK, bitmap.getPixel(100, DashGlass.FRAME_H - 1))
        assertEquals("opaque black elsewhere", Color.BLACK, bitmap.getPixel(DashGlass.CENTER_X, 100))
    }

    @Test
    fun aRidersPictureIsPlacedWholeAndBlackAroundIt() {
        val placed = CardPainter.picture(quadrants(800, 480))
        val at = PicturePlacement.inFrame(800, 480)
        assertEquals(DashGlass.FRAME_W to DashGlass.FRAME_H, placed.width to placed.height)
        assertEquals(Color.RED, placed.getPixel(at.x + at.w / 4, at.y + at.h / 4))
        assertEquals(Color.GREEN, placed.getPixel(at.x + 3 * at.w / 4, at.y + at.h / 4))
        assertEquals(Color.BLUE, placed.getPixel(at.x + at.w / 4, at.y + 3 * at.h / 4))
        assertEquals(Color.YELLOW, placed.getPixel(at.x + 3 * at.w / 4, at.y + 3 * at.h / 4))
        assertEquals("black beside it", Color.BLACK, placed.getPixel(at.x / 2, DashGlass.FRAME_H / 2))
    }

    private fun quadrants(w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val canvas = Canvas(it)
        val paint = Paint()
        for ((i, color) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW).withIndex()) {
            paint.color = color
            val left = (i % 2) * w / 2f
            val top = (i / 2) * h / 2f
            canvas.drawRect(left, top, left + w / 2f, top + h / 2f, paint)
        }
    }

    private fun whiteIn(bitmap: Bitmap, box: RectPx): Int = count(bitmap, box) { it == Color.WHITE }

    private fun count(bitmap: Bitmap, box: RectPx, which: (Int) -> Boolean): Int {
        var n = 0
        for (y in box.y until box.bottom) for (x in box.x until box.right) if (which(bitmap.getPixel(x, y))) n++
        return n
    }

    private fun onOutline(x: Int, y: Int): Boolean {
        val fromCentre = hypot(x + 0.5 - DashGlass.CENTER_X, y + 0.5 - DashGlass.CENTER_Y)
        val onCircle = abs(fromCentre - DashGlass.RADIUS) <= 2
        val onLine = abs(y - DashGlass.USABLE_BOTTOM) <= 2 && fromCentre <= DashGlass.RADIUS + 2
        return onCircle || onLine
    }

    private fun grow(r: RectPx, by: Int) = RectPx(r.x - by, r.y - by, r.w + 2 * by, r.h + 2 * by)

    private fun inside(x: Int, y: Int, r: RectPx) = x >= r.x && x < r.right && y >= r.y && y < r.bottom
}
