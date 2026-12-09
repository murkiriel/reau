package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperParamsTest {
    @Test
    fun `the parameters of a photo just chosen are the whole photo, centred`() {
        val p = WallpaperParams.DEFAULT
        assertEquals(1.0, p.zoom, 0.0)
        assertEquals(0.5, p.cx, 0.0)
        assertEquals(0.5, p.cy, 0.0)
        assertEquals(0, p.turns)
    }

    @Test
    fun `what is written is read back as it was`() {
        val p = WallpaperParams(zoom = 2.3456, cx = 0.31, cy = 0.9, turns = 3)
        assertEquals(p, WallpaperParams.parse(p.serialized()))
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse(WallpaperParams.DEFAULT.serialized()))
    }

    @Test
    fun `the line has a version, the fields in a fixed order and no file name or address`() {
        val line = WallpaperParams(zoom = 2.0, turns = 1).serialized()
        assertEquals("v1;zoom=2.0;cx=0.5;cy=0.5;turns=1", line)
    }

    @Test
    fun `a line of another version, an empty one or none is the default`() {
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse(null))
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse(""))
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse("v2;zoom=3.0;cx=0.1"))
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse("zoom=3.0"))
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams.parse("garbage"))
    }

    @Test
    fun `a field that does not read is its default and the others are kept`() {
        val p = WallpaperParams.parse("v1;zoom=abc;cx=0.25;cy=;turns=x;extra=1;lonely")
        assertEquals(1.0, p.zoom, 0.0)
        assertEquals(0.25, p.cx, 0.0)
        assertEquals(0.5, p.cy, 0.0)
        assertEquals(0, p.turns)
    }

    @Test
    fun `a line kept by an earlier version with tone and softness is read without them and written without them`() {
        val old = "v1;zoom=2.0;cx=0.3;cy=0.6;turns=1;brightness=0.5;contrast=-0.4;softness=STRONG"
        val p = WallpaperParams.parse(old)
        assertEquals(WallpaperParams(zoom = 2.0, cx = 0.3, cy = 0.6, turns = 1), p)
        assertEquals("v1;zoom=2.0;cx=0.3;cy=0.6;turns=1", p.serialized())
    }

    @Test
    fun `every number is brought into its range`() {
        val p = WallpaperParams(zoom = 0.2, cx = 7.0, cy = -3.0, turns = -1).sanitized()
        assertEquals(1.0, p.zoom, 0.0)
        assertEquals(1.0, p.cx, 0.0)
        assertEquals(0.0, p.cy, 0.0)
        assertEquals(3, p.turns)
        assertEquals(WallpaperParams.DEFAULT, WallpaperParams(zoom = Double.NaN, cx = Double.POSITIVE_INFINITY, cy = Double.NaN).sanitized())
        assertEquals(1, WallpaperParams(turns = 5).sanitized().turns)
    }

    @Test
    fun `numbers are kept to four places`() {
        assertEquals(1.3333, WallpaperParams(zoom = 4.0 / 3.0).sanitized().zoom, 0.0)
        assertEquals(1.3334, WallpaperParams(zoom = 1.33336).sanitized().zoom, 0.0)
    }

    @Test
    fun `each softness says its blur, and only auto leaves it to the picture`() {
        assertEquals(null, WallpaperSoftness.AUTO.sigma)
        assertEquals(0.0, WallpaperSoftness.OFF.sigma!!, 0.0)
        assertEquals(0.8, WallpaperSoftness.LIGHT.sigma!!, 0.0)
        assertEquals(1.2, WallpaperSoftness.MEDIUM.sigma!!, 0.0)
        assertEquals(1.8, WallpaperSoftness.STRONG.sigma!!, 0.0)
    }
}
