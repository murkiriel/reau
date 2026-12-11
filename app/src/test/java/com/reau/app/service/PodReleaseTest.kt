package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

/** How the pod mode's sides let go: in order, each step on its own, the link's end on the pod's thread and, there too, the transport's after it. */
class PodReleaseTest {
    private val calls = ArrayList<String>()
    private val failures = ArrayList<String>()

    private fun release(
        stopAndroidAuto: () -> Unit = { calls += "android-auto" },
        releaseDrain: () -> Unit = { calls += "drain" },
        endLink: () -> Unit = { calls += "end-link" },
        clearTransport: () -> Unit = { calls += "transport" },
        post: (() -> Unit) -> Unit = { calls += "post"; it() },
    ) = PodRelease({ calls += "desk" }, stopAndroidAuto, releaseDrain, endLink, clearTransport, post) { step, _ -> failures += step }

    @Test
    fun `the steps go in order and the link ends on the pod's thread, the transport after it`() {
        assertEquals(0, release().run())
        assertEquals(listOf("desk", "android-auto", "drain", "post", "end-link", "transport"), calls)
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a receiver that cannot stop keeps nothing else held`() {
        val failed = release(stopAndroidAuto = { calls += "android-auto"; error("no stop") }).run()
        assertEquals(1, failed)
        assertEquals(listOf("desk", "android-auto", "drain", "post", "end-link", "transport"), calls)
        assertEquals(listOf("Android Auto"), failures)
    }

    @Test
    fun `a drain that cannot be let go still lets the link end`() {
        release(releaseDrain = { error("no drain") }).run()
        assertEquals(listOf("desk", "android-auto", "post", "end-link", "transport"), calls)
        assertEquals(listOf("video drain"), failures)
    }

    @Test
    fun `a link that cannot end still lets the transport go, and says so`() {
        release(endLink = { calls += "end-link"; error("no stop") }).run()
        assertEquals(listOf("desk", "android-auto", "drain", "post", "end-link", "transport"), calls)
        assertEquals(listOf("end of the link"), failures)
    }

    @Test
    fun `a pod's thread that cannot be posted to is a failure said, with the earlier steps done`() {
        val failed = release(post = { error("no handler") }).run()
        assertEquals(1, failed)
        assertEquals(listOf("desk", "android-auto", "drain"), calls)
        assertEquals(listOf("pod link"), failures)
    }

    @Test
    fun `nothing runs on the pod's thread until it is posted to, and nothing before the steps before it`() {
        val posted = ArrayList<() -> Unit>()
        release(post = { posted += it }).run()
        assertEquals(listOf("desk", "android-auto", "drain"), calls)
        posted.single()()
        assertEquals(listOf("desk", "android-auto", "drain", "end-link", "transport"), calls)
    }
}
