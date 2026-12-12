package com.reau.app.service

import com.reau.app.aa.AaVideoSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PodVideoSizeTest {
    @Test
    fun `the size asked is no warning`() {
        assertNull(PodVideoSize.warning(AaVideoSize.PORTRAIT_720X1280, 720, 1280))
        assertNull(PodVideoSize.warning(AaVideoSize.LANDSCAPE_800X480, 800, 480))
    }

    @Test
    fun `another size is a warning that says both`() {
        assertEquals(
            "pod video: Android Auto's picture is 800x480, not the 720x1280 that was asked; the preview follows the real size",
            PodVideoSize.warning(AaVideoSize.PORTRAIT_720X1280, 800, 480),
        )
        assertEquals(
            "pod video: Android Auto's picture is 736x1280, not the 720x1280 that was asked; the preview follows the real size",
            PodVideoSize.warning(AaVideoSize.PORTRAIT_720X1280, 736, 1280),
        )
        assertEquals(true, PodVideoSize.warning(AaVideoSize.PORTRAIT_720X1280, 720, 1281) != null)
        assertEquals(true, PodVideoSize.warning(AaVideoSize.PORTRAIT_720X1280, 721, 1280) != null)
    }
}
