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
        assertTrue("OnWindowFocusChangeListener { focused ->" in src && "if (focused) hideBars()" in src)
        assertTrue("addOnWindowFocusChangeListener(onFocus)" in src && "removeOnWindowFocusChangeListener(onFocus)" in src)
        assertTrue(".hide(WindowInsetsCompat.Type.systemBars())" in src)
    }

    @Test
    fun `the window's bars are drawn clear, so a bar that is up never lies as a flat colour over the picture`() {
        val src = File("src/main/java/com/reau/app/ui/PodScreenWindow.kt").readText()
        assertTrue("clearBarColors(window)\n            hideBars()" in src)
        assertTrue("window.statusBarColor = android.graphics.Color.TRANSPARENT" in src)
        assertTrue("window.navigationBarColor = android.graphics.Color.TRANSPARENT" in src)
        assertTrue("window.isStatusBarContrastEnforced = false" in src && "window.isNavigationBarContrastEnforced = false" in src)
    }

    @Test
    fun `the log says the opening, the closing, each change of the window's focus and what the bars were once it settled`() {
        val src = File("src/main/java/com/reau/app/ui/PodScreenWindow.kt").readText()
        assertTrue("\"pod screen: opened (${'$'}{barsReading(view)})\"" in src)
        assertTrue("\"pod screen: closed\"" in src)
        assertTrue("the window ${'$'}{if (focused) \"got\" else \"lost\"} the focus" in src)
        assertTrue("pod screen: after the window settled" in src)
    }

    @Test
    fun `the position's lock is let go while another screen is in front of REau and asked again when it is back, and the log says so`() {
        val src = File("src/main/java/com/reau/app/ui/PodScreenWindow.kt").readText()
        assertTrue("if (event == Lifecycle.Event.ON_PAUSE && hold?.held == true) {\n                hold.pause()" in src)
        assertTrue("} else if (event == Lifecycle.Event.ON_RESUME && hold?.held == false) {\n                hold.engage()" in src)
        assertTrue("the lifecycle's own events, not a composition that is not drawn behind another screen", "lifecycle.addObserver(observer)" in src)
        assertTrue("another screen came in front of REau, the position" in src && "REau is in front, the position" in src)
    }
}
