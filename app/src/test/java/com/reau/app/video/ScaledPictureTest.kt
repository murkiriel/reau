package com.reau.app.video

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shaders of the high resolution are made from the compositor's own by replacing text: a change there that leaves a replacement with nothing to take is caught here. */
class ScaledPictureTest {
    @Test
    fun `the vertex shader takes the window into the picture's place in the texture, and the black is still decided by the picture`() {
        assertTrue("uniform vec4 uContent;" in ScaledPicture.VERTEX)
        assertTrue("vec4(uContent.xy + vec2(u, v) * uContent.zw, 0.0, 1.0)" in ScaledPicture.VERTEX)
        assertTrue("vPicture = vec2(u, v);" in ScaledPicture.VERTEX)
        assertFalse("uContent" in CompositorGl.VERTEX_SOURCE)
    }

    @Test
    fun `the copy of the 800x480 area reads a plain texture`() {
        for (source in listOf(CompositorGl.BOX_FRAGMENT_SOURCE, CompositorGl.FILTER_FRAGMENT_SOURCE)) {
            val copy = ScaledPicture.copyOf(source)
            assertTrue("uniform sampler2D sTexture;" in copy)
            assertFalse("samplerExternalOES" in copy)
            assertFalse("#extension" in copy)
        }
    }
}
