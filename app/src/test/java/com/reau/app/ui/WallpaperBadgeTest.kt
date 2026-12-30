package com.reau.app.ui

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The "video" and "animation" badge of the wallpaper's miniatures stays on one line at a big system font. */
class WallpaperBadgeTest {
    private fun smallestAt(fontScale: Float) = Density(1f, fontScale).badgeSmallest(12.sp).value

    @Test
    fun `it shrinks no further than what 12 sp measure with the font as it comes`() {
        for (scale in listOf(1.5f, 2f)) assertEquals("at $scale", 12f, smallestAt(scale) * scale, 0.01f)
    }

    @Test
    fun `it is never over the size the badge has when there is room`() {
        assertEquals(12f, smallestAt(1f), 0.01f)
        assertEquals(12f, smallestAt(0.85f), 0.01f)
    }

    @Test
    fun `the badge is one line that shrinks, and is cut only when that is not enough`() {
        val badge = File("src/main/java/com/reau/app/ui/WallpaperGalleryRow.kt").readText().substringAfter("private fun MovingBadge(").substringBefore("\n}")
        for (part in listOf("maxLines = 1", "overflow = TextOverflow.Ellipsis", "autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = style.fontSize)")) {
            assertTrue(part, part in badge)
        }
    }
}
