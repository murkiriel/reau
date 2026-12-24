package com.reau.app.service

import com.reau.app.service.ProjectionEvent.AndroidAutoChanged
import com.reau.app.service.ProjectionEvent.PodChanged
import com.reau.app.service.ProjectionEvent.StartPodMode
import com.reau.app.service.ProjectionEvent.Stop
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pod mode's effects carried out: Android Auto, then the pod; on the stop, Android Auto, then the pod, then the release. Ports that know nothing of the pod are not asked. */
class ProjectionControllerPodTest {
    private val calls = mutableListOf<String>()

    private open inner class Plain : ProjectionController.Ports {
        override fun prepare(): String? = null.also { calls += "prepare" }
        override fun release() { calls += "release" }
        override fun startAndroidAuto() { calls += "startAndroidAuto" }
        override fun stopAndroidAuto() { calls += "stopAndroidAuto" }
        override fun startDash() { calls += "startDash" }
        override fun stopDash() { calls += "stopDash" }
        override fun startVideo() { calls += "startVideo" }
        override fun stopVideo() { calls += "stopVideo" }
        override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit = { }
    }

    private inner class WithPod : Plain() {
        override fun startPod() { calls += "startPod" }
        override fun stopPod() { calls += "stopPod" }
    }

    @Test
    fun `the pod mode starts Android Auto and the pod, and no dash and no video`() {
        val c = ProjectionController(WithPod())
        c.submit(StartPodMode)
        assertEquals(listOf("prepare", "startAndroidAuto", "startPod"), calls)
        c.submit(AndroidAutoChanged(com.reau.app.aa.AaLinkState.ACTIVE))
        c.submit(PodChanged(PodLink.READY))
        assertEquals(Headline.POD_READY, c.state.headline)
    }

    @Test
    fun `the stop lets Android Auto go, then the pod, then releases`() {
        val c = ProjectionController(WithPod())
        c.submit(StartPodMode)
        calls.clear()
        c.submit(Stop)
        assertEquals(listOf("stopAndroidAuto", "stopPod", "release"), calls)
    }

    @Test
    fun `ports that do not know the pod take its effects as nothing, and the old modes never ask`() {
        val c = ProjectionController(Plain())
        c.submit(StartPodMode)
        c.submit(Stop)
        assertEquals(listOf("prepare", "startAndroidAuto", "stopAndroidAuto", "release"), calls)
        calls.clear()
        val d = ProjectionController(WithPod())
        d.submit(ProjectionEvent.Start)
        d.submit(Stop)
        assertEquals(listOf("prepare", "startAndroidAuto", "startDash", "stopAndroidAuto", "stopDash", "release"), calls)
    }
}
