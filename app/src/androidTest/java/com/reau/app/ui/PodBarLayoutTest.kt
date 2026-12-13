package com.reau.app.ui

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.reau.app.video.PodOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The bar and the picture of the Tripper Pod's full screen, in each edge: the buttons stay out from under the system's bars when they show over the window (they ate the touches of a bar at the top and the bottom
 * of a column, seen on a phone), the picture leaves the bar's room and never touches it, and a change of the bar's side keeps the picture's one view (no detach, no new surface).
 */
@RunWith(AndroidJUnit4::class)
class PodBarLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var edge by mutableStateOf(PodOrientation.BarEdge.TOP)

    /** A picture view that counts how it is made, attached and let go. */
    private class CountingView(context: Context) : View(context) {
        var attached = 0
        var detached = 0

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            attached++
        }

        override fun onDetachedFromWindow() {
            super.onDetachedFromWindow()
            detached++
        }
    }

    private var made = 0
    private var view: CountingView? = null

    private fun show(insets: WindowInsets) {
        compose.setContent {
            val density = LocalDensity.current
            BarLayout(
                edge, 32.dp, insets,
                bar = { place, pads -> PodBar(place, edge, pads, PodScreenBack {}) },
                picture = { modifier ->
                    AndroidView(factory = { CountingView(it).also { v -> made++; view = v } }, modifier = modifier.testTag("picture"))
                },
            )
            check(density.density > 0f)
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun theButtonsStayOutFromUnderTheSystemBarsAtEveryEdge() {
        val top = 40.dp
        val bottom = 30.dp
        val left = 20.dp
        val right = 25.dp
        show(WindowInsets(left, top, right, bottom))
        val d = compose.density
        val topPx = with(d) { top.toPx() }
        val bottomPx = with(d) { bottom.toPx() }
        val leftPx = with(d) { left.toPx() }
        val rightPx = with(d) { right.toPx() }
        for (e in PodOrientation.BarEdge.entries) {
            edge = e
            compose.waitForIdle()
            val root = compose.onNodeWithTag("pod_screen_bar").fetchSemanticsNode().boundsInRoot
            val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
            for (tag in listOf("pod_screen_back", "pod_screen_help")) {
                val b = bounds(tag)
                assertTrue("$e $tag: below the status bar's room (${b.top} < $topPx)", b.top >= topPx - 1f || e == PodOrientation.BarEdge.BOTTOM)
                assertTrue("$e $tag: above the navigation bar's room", b.bottom <= screen.bottom - bottomPx + 1f || e == PodOrientation.BarEdge.TOP)
                if (e.vertical) {
                    assertTrue("$e $tag: below the top room", b.top >= topPx - 1f)
                    assertTrue("$e $tag: above the bottom room", b.bottom <= screen.bottom - bottomPx + 1f)
                }
                assertTrue("$e $tag: inside the bar", b.left >= root.left - 1f && b.right <= root.right + 1f && b.top >= root.top - 1f && b.bottom <= root.bottom + 1f)
            }
            val picture = bounds("picture")
            val thick = with(d) { 32.dp.toPx() }
            // The room the bar takes: its thickness and the system bar's room at its edge; the picture takes all the rest.
            when (e) {
                PodOrientation.BarEdge.TOP -> assertEquals("the bar grows by the status bar's room", thick + topPx, picture.top, 1.5f)
                PodOrientation.BarEdge.BOTTOM -> assertEquals(thick + bottomPx, screen.bottom - picture.bottom, 1.5f)
                PodOrientation.BarEdge.LEFT -> assertEquals(thick + leftPx, picture.left, 1.5f)
                PodOrientation.BarEdge.RIGHT -> assertEquals(thick + rightPx, screen.right - picture.right, 1.5f)
            }
        }
    }

    @Test
    fun withNoSystemBarsTheBarIsItsThicknessAndNothingMore() {
        show(WindowInsets(0.dp, 0.dp, 0.dp, 0.dp))
        val thick = with(compose.density) { 32.dp.toPx() }
        for (e in PodOrientation.BarEdge.entries) {
            edge = e
            compose.waitForIdle()
            val b = bounds("pod_screen_bar")
            assertEquals("$e", thick, if (e.vertical) b.width else b.height, 1.5f)
        }
    }

    @Test
    fun aChangeOfTheBarsSideKeepsThePicturesOneViewAttached() {
        show(WindowInsets(0.dp, 24.dp, 0.dp, 16.dp))
        compose.waitForIdle()
        for (e in listOf(PodOrientation.BarEdge.LEFT, PodOrientation.BarEdge.BOTTOM, PodOrientation.BarEdge.RIGHT, PodOrientation.BarEdge.TOP, PodOrientation.BarEdge.LEFT)) {
            edge = e
            compose.waitForIdle()
        }
        assertEquals("one view was made", 1, made)
        assertEquals("and attached once", 1, view!!.attached)
        assertEquals("and never let go by a change of side", 0, view!!.detached)
    }
}
