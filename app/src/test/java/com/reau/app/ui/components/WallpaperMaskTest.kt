package com.reau.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperMaskTest {
    private val ui = File("src/main/java/com/reau/app/ui")

    @Test
    fun `the wallpaper's mask has no maneuver ring, and the Android Auto screen's keeps it`() {
        assertFalse(MaskLayer.MANEUVER_RING in MaskLayers.forWallpaper())
        assertTrue(MaskLayer.MANEUVER_RING in MaskLayers.forAndroidAutoScreen())
        assertEquals("the same shades and rim in both, the ring on top of the Android Auto screen's", MaskLayers.forAndroidAutoScreen().dropLast(1), MaskLayers.forWallpaper())
    }

    @Test
    fun `the wallpaper's mask is drawn from its layers and never draws the ring`() {
        val mask = File(ui, "components/WallpaperMask.kt").readText()
        assertTrue(mask, "MaskLayers.forWallpaper()" in mask)
        assertTrue(mask, "MaskLayer.MANEUVER_RING -> Unit" in mask)
        val code = mask.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/**") }.joinToString("\n")
        for (word in listOf("BUBBLE", "bubble", "DashMask", "OuroSuave", "drawCircle")) assertFalse("the wallpaper's mask uses $word", word in code)
    }

    @Test
    fun `the Android Auto screen's mask still draws the ring, with the shades the wallpaper's mask shares`() {
        val panel = File(ui, "components/PanelMask.kt").readText()
        assertTrue(panel, "drawCircle(Marfim, m.bubble.r, Offset(m.bubble.cx, m.bubble.cy))" in panel)
        assertTrue(panel, "internal const val OUTSIDE_SHADE = 0.50f" in panel)
        assertTrue(panel, "internal const val OFF_GLASS_SHADE = 0.40f" in panel)
    }

    @Test
    fun `the glass is the circle of the dash's own measure placed on the window`() {
        val mask = File(ui, "components/WallpaperMask.kt").readText()
        assertTrue(mask, "window.left + DashGlass.CENTER_X * k, window.top + DashGlass.CENTER_Y * k), DashGlass.RADIUS * k" in mask)
    }
}
