package com.reau.app.video

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The link between the preview screen and the running compositor. */
class PhonePreviewTest {
    private val seen = mutableListOf<PhonePreview.Shown?>()
    private val target: (PhonePreview.Shown?) -> Unit = { seen += it }

    @After
    fun tearDown() {
        PhonePreview.detach(target)
        PhonePreview.detachTouch(touchTarget)
        PhonePreview.detachFingers(fingersTarget)
        PhonePreview.hide()
    }

    private val touches = mutableListOf<Pair<com.reau.app.aa.PhoneTouch, PhonePreview.Shown?>>()
    private val touchTarget: (com.reau.app.aa.PhoneTouch, PhonePreview.Shown?) -> Unit = { t, s -> touches += t to s }

    @Test
    fun `a finger on the screen reaches the projection with the screen's size, and nothing once it left`() {
        val surface = Any()
        PhonePreview.show(surface, 1080, 1920)
        val down = com.reau.app.aa.PhoneTouch(com.reau.app.aa.PhoneTouch.Action.DOWN, 540f, 960f)
        PhonePreview.touch(down) // nobody listens yet: dropped
        PhonePreview.attachTouch(touchTarget)
        PhonePreview.touch(down)
        assertEquals(listOf(down to PhonePreview.Shown(surface, 1080, 1920)), touches)
        PhonePreview.detachTouch(touchTarget)
        PhonePreview.touch(down)
        assertEquals(1, touches.size)
    }

    @Test
    fun `a screen opened before the projection gets the picture as soon as the compositor is there`() {
        val surface = Any()
        PhonePreview.show(surface, 1080, 648)
        PhonePreview.attach(target)
        assertEquals(listOf(PhonePreview.Shown(surface, 1080, 648)), seen)
    }

    @Test
    fun `opening, resizing and closing the screen reach the running compositor`() {
        PhonePreview.attach(target)
        assertEquals(listOf<PhonePreview.Shown?>(null), seen) // nothing shown yet: no preview
        val surface = Any()
        PhonePreview.show(surface, 1080, 648)
        PhonePreview.show(surface, 2400, 1080)
        PhonePreview.hide()
        assertEquals(listOf(null, PhonePreview.Shown(surface, 1080, 648), PhonePreview.Shown(surface, 2400, 1080), null), seen)
    }

    @Test
    fun `a compositor that is gone hears nothing more`() {
        PhonePreview.attach(target)
        PhonePreview.detach(target)
        PhonePreview.show(Any(), 10, 10)
        assertEquals(listOf<PhonePreview.Shown?>(null), seen)
        assertNull(PhonePreview.attachedForTest)
    }

    private val fingers = mutableListOf<Pair<com.reau.app.aa.PodTouch, PhonePreview.Shown?>>()
    private val fingersTarget: (com.reau.app.aa.PodTouch, PhonePreview.Shown?) -> Unit = { t, s -> fingers += t to s }

    @Test
    fun `the fingers of the pod's full screen go to the pod's picture with the screen's size, apart from the dash's one-finger path`() {
        val down = com.reau.app.aa.PodTouch(com.reau.app.aa.PodTouch.Action.DOWN, 0, listOf(com.reau.app.aa.PodTouch.Pointer(0, 5f, 6f)))
        PhonePreview.fingers(down) // nobody listens: dropped
        PhonePreview.attachFingers(fingersTarget)
        PhonePreview.touch(com.reau.app.aa.PhoneTouch(com.reau.app.aa.PhoneTouch.Action.DOWN, 1f, 1f))
        PhonePreview.show(Any(), 1080, 2320)
        PhonePreview.fingers(down)
        assertEquals(listOf(down), fingers.map { it.first })
        assertEquals(1080 to 2320, fingers.single().second!!.let { it.width to it.height })
        assertEquals("the dash's path got nothing of it", 0, touches.size)
        PhonePreview.detachFingers(fingersTarget)
        PhonePreview.fingers(down)
        assertEquals(1, fingers.size)
    }

    @Test
    fun `a later listener of the fingers is not detached by an earlier one's detach`() {
        val other: (com.reau.app.aa.PodTouch, PhonePreview.Shown?) -> Unit = { _, _ -> }
        PhonePreview.attachFingers(fingersTarget)
        PhonePreview.detachFingers(other)
        PhonePreview.fingers(com.reau.app.aa.PodTouch(com.reau.app.aa.PodTouch.Action.CANCEL, 0, emptyList()))
        assertEquals(1, fingers.size)
    }
}
