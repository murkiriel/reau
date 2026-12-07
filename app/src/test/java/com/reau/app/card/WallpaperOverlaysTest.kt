package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** In the wallpaper mode nothing is drawn over the picture: the info ring, the volume card, the call card and the joystick's legend are held back, whatever their switches say. */
class WallpaperOverlaysTest {
    @Test
    fun `a card is held back in the wallpaper mode and drawn as it is anywhere else`() {
        assertNull(WallpaperOverlays.drawn(wallpaper = true, shown = "volume 12"))
        assertEquals("volume 12", WallpaperOverlays.drawn(wallpaper = false, shown = "volume 12"))
        assertNull(WallpaperOverlays.drawn(wallpaper = false, shown = null as String?))
        assertNull(WallpaperOverlays.drawn(wallpaper = true, shown = null as String?))
    }

    @Test
    fun `the info ring is drawn only outside the wallpaper mode and when the switch asks`() {
        assertEquals(false, WallpaperOverlays.infoRing(wallpaper = true, wanted = true))
        assertEquals(false, WallpaperOverlays.infoRing(wallpaper = true, wanted = false))
        assertEquals(true, WallpaperOverlays.infoRing(wallpaper = false, wanted = true))
        assertEquals(false, WallpaperOverlays.infoRing(wallpaper = false, wanted = false))
    }
}
