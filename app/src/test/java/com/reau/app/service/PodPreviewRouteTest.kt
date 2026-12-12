package com.reau.app.service

import com.reau.app.video.PhonePreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the pod's picture does with what the screen "Tela do Android Auto" says it shows: draw the whole frame on its surface, or stop. */
class PodPreviewRouteTest {
    private val surface = Any()
    private val isSurface: (Any) -> Boolean = { it === surface }

    @Test
    fun `a screen that shows a surface gets the picture, with its size`() {
        val step = PodPreviewRoute.of(PhonePreview.Shown(surface, 1080, 2320), isSurface)
        assertEquals(PodPreviewRoute.Step.Show(surface, 1080, 2320), step)
        assertSame(surface, (step as PodPreviewRoute.Step.Show).surface)
    }

    @Test
    fun `a screen that left stops the preview`() {
        assertEquals(PodPreviewRoute.Step.Clear, PodPreviewRoute.of(null, isSurface))
    }

    @Test
    fun `something that is not a surface the compositor can draw on is a stop`() {
        assertEquals(PodPreviewRoute.Step.Clear, PodPreviewRoute.of(PhonePreview.Shown("text", 10, 10), isSurface))
    }

    @Test
    fun `the compositor's own listener is what the pod's picture attaches, and the dash's sides still have theirs`() {
        val pod = java.io.File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
        assertTrue("if (input != null) {\n            PhonePreview.attach(target)" in pod)
        assertTrue("PhonePreview.detach(target)" in pod)
        assertTrue("PodPreviewRoute.of(shown) { it is Surface }" in pod)
        assertTrue("compositor.setPreview(step.surface as Surface, step.width, step.height)" in pod)
        assertTrue("compositor.clearPreview()" in pod)
        val dash = java.io.File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("PhonePreview.attach(previewTarget)" in dash)
        assertTrue("\"preview\" to { PhonePreview.detach(previewTarget) }" in dash)
        assertTrue("the dash's sides know nothing of the pod's picture", "PodPicture" !in dash && "PodVideo" !in dash && "PodPreview" !in dash)
    }
}
