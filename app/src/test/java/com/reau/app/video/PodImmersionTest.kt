package com.reau.app.video

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The full screen asks the system to hide its bars again while the window settles, so no band of the navigation bar stays under the picture from the first opening. */
class PodImmersionTest {
    @Test
    fun `the request of the opening is made again a few times and the last is within three seconds`() {
        assertEquals(0L, PodImmersion.REASSERT_AT_MS.first())
        assertTrue("at least three requests after the opening's own", PodImmersion.REASSERT_AT_MS.size >= 4)
        assertEquals(PodImmersion.REASSERT_AT_MS.sorted(), PodImmersion.REASSERT_AT_MS)
        assertTrue("a swipe of the rider is not fought for long", PodImmersion.REASSERT_AT_MS.last() <= 3_000L)
    }

    @Test
    fun `the waits between the requests add up to the moments`() {
        val gaps = PodImmersion.gaps()
        assertEquals(PodImmersion.REASSERT_AT_MS.size, gaps.size)
        assertEquals(PodImmersion.REASSERT_AT_MS, gaps.runningFold(0L) { a, b -> a + b }.drop(1))
        assertTrue(gaps.all { it >= 0L })
    }

    @Test
    fun `the screen's window asks again at the opening's times and at every gain of focus`() {
        val src = File("src/main/java/com/reau/app/ui/PodScreenWindow.kt").readText()
        assertTrue("for (wait in PodImmersion.gaps()) {\n            delay(wait)\n            hideBars()" in src)
        assertTrue("OnWindowFocusChangeListener { focused -> if (focused) hideBars() }" in src)
        assertTrue("addOnWindowFocusChangeListener(onFocus)" in src && "removeOnWindowFocusChangeListener(onFocus)" in src)
        assertTrue(".hide(WindowInsetsCompat.Type.systemBars())" in src)
    }
}
