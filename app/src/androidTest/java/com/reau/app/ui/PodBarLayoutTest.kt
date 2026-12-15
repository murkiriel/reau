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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
 * of a column, seen on a phone), the picture is the window less the bar's thickness and never follows a system bar that comes or goes (its surface changing size left a strip of background under it on a phone),
 * and a change of the bar's side keeps the picture's one view (no detach, no new surface).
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
            val pads = rememberBarPads(insets)
            BarLayout(
                edge, 32.dp, pads,
                bar = { place -> PodBar(place, edge, pads, PodScreenBack {}) },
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
                // The rooms at the sides (a navigation bar at the left or the right) are kept too, by a bar of any edge.
                assertTrue("$e $tag: not under the left room (${b.left} < $leftPx)", b.left >= leftPx - 1f || e == PodOrientation.BarEdge.RIGHT)
                assertTrue("$e $tag: not under the right room", b.right <= screen.right - rightPx + 1f || e == PodOrientation.BarEdge.LEFT)
                if (!e.vertical) {
                    assertTrue("$e $tag: horizontal bar, inside both side rooms", b.left >= leftPx - 1f && b.right <= screen.right - rightPx + 1f)
                }
            }
            val picture = bounds("picture")
            val thick = with(d) { 32.dp.toPx() }
            // The picture is the window less the bar's own thickness at the bar's edge: the system bars lie over it, they do not take room from it.
            assertEquals("$e: the picture's left", if (e == PodOrientation.BarEdge.LEFT) thick else 0f, picture.left, 1.5f)
            assertEquals("$e: the picture's right", if (e == PodOrientation.BarEdge.RIGHT) thick else 0f, screen.right - picture.right, 1.5f)
            assertEquals("$e: the picture's top", if (e == PodOrientation.BarEdge.TOP) thick else 0f, picture.top, 1.5f)
            assertEquals("$e: the picture's bottom", if (e == PodOrientation.BarEdge.BOTTOM) thick else 0f, screen.bottom - picture.bottom, 1.5f)
            // The bar's box grows by the system bar's room at its edge, and its buttons (the tagged area, inside that room) are as thick as the bar and sit out from under that system bar.
            when (e) {
                PodOrientation.BarEdge.TOP -> { assertEquals(thick, root.height, 1.5f); assertEquals(topPx, root.top, 1.5f) }
                PodOrientation.BarEdge.BOTTOM -> { assertEquals(thick, root.height, 1.5f); assertEquals(bottomPx, screen.bottom - root.bottom, 1.5f) }
                PodOrientation.BarEdge.LEFT -> { assertEquals(thick, root.width, 1.5f); assertEquals(leftPx, root.left, 1.5f) }
                PodOrientation.BarEdge.RIGHT -> { assertEquals(thick, root.width, 1.5f); assertEquals(rightPx, screen.right - root.right, 1.5f) }
            }
        }
    }

    @Test
    fun thePicturesAreaDoesNotChangeWhenTheSystemBarsComeAndGo() {
        var bars by mutableStateOf(WindowInsets(0.dp, 0.dp, 0.dp, 0.dp))
        compose.setContent {
            val pads = rememberBarPads(bars)
            BarLayout(
                edge, 32.dp, pads,
                bar = { place -> PodBar(place, edge, pads, PodScreenBack {}) },
                picture = { modifier -> AndroidView(factory = { View(it) }, modifier = modifier.testTag("picture")) },
            )
        }
        val shown = listOf(
            WindowInsets(0.dp, 0.dp, 0.dp, 0.dp), WindowInsets(0.dp, 0.dp, 0.dp, 105.dp), WindowInsets(0.dp, 40.dp, 0.dp, 0.dp),
            WindowInsets(48.dp, 40.dp, 48.dp, 105.dp), WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        )
        for (e in PodOrientation.BarEdge.entries) {
            edge = e
            bars = shown.first()
            compose.waitForIdle()
            val area = bounds("picture")
            for (insets in shown) {
                bars = insets
                compose.waitForIdle()
                assertEquals("$e: the picture is where it was with no bar", area, bounds("picture"))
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
    fun aTouchOnTheBarsFaceOverThePictureNeverReachesThePicture() {
        var touched = 0
        compose.setContent {
            val pads = rememberBarPads(WindowInsets(0.dp, 0.dp, 0.dp, 105.dp))
            BarLayout(
                PodOrientation.BarEdge.BOTTOM, 32.dp, pads,
                bar = { place -> PodBar(place, PodOrientation.BarEdge.BOTTOM, pads, PodScreenBack {}) },
                picture = { modifier ->
                    AndroidView(
                        factory = { c -> View(c).also { v -> v.setOnTouchListener { _, _ -> touched++; true } } },
                        modifier = modifier.testTag("picture"),
                    )
                },
            )
        }
        compose.waitForIdle()
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val picture = bounds("picture")
        val x = screen.center.x
        // The control: a touch in the picture, well above the bar, reaches it.
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(x, picture.top + picture.height / 4)) }
        compose.waitForIdle()
        assertTrue("a touch in the picture reaches it", touched > 0)
        touched = 0
        // The bar's box (its thickness and the room of the navigation bar) lies over the picture's last 105 dp: a touch there stays in the bar.
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(x, picture.bottom - 2f)) }
        compose.waitForIdle()
        assertEquals("a touch on the bar's face goes no further", 0, touched)
    }

    @Test
    fun theBarsButtonsStillTakeTheirTouchesUnderTheFace() {
        var back = 0
        compose.setContent {
            val pads = rememberBarPads(WindowInsets(0.dp, 0.dp, 0.dp, 105.dp))
            BarLayout(
                PodOrientation.BarEdge.BOTTOM, 32.dp, pads,
                bar = { place -> PodBar(place, PodOrientation.BarEdge.BOTTOM, pads, PodScreenBack { back++ }) },
                picture = { modifier -> AndroidView(factory = { View(it) }, modifier = modifier) },
            )
        }
        compose.onNodeWithTag("pod_screen_back").performClick()
        compose.waitForIdle()
        assertEquals("the arrow still leaves", 1, back)
    }

    @Test
    fun theArrowStillLeavesWhenTheFingerMovesALittleBetweenDownAndUp() {
        var back = 0
        compose.setContent {
            val pads = rememberBarPads(WindowInsets(0.dp, 0.dp, 0.dp, 105.dp))
            BarLayout(
                PodOrientation.BarEdge.BOTTOM, 32.dp, pads,
                bar = { place -> PodBar(place, PodOrientation.BarEdge.BOTTOM, pads, PodScreenBack { back++ }) },
                picture = { modifier -> AndroidView(factory = { View(it) }, modifier = modifier) },
            )
        }
        compose.onNodeWithTag("pod_screen_back").performTouchInput {
            down(center)
            repeat(4) { moveBy(androidx.compose.ui.geometry.Offset(1f, 1f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals("a real finger moves a little: the arrow still leaves", 1, back)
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

    @Test
    fun aDialogWhoseCardCountsAsATouchIsAnOpenWindowWhileItIsThere() {
        var open by mutableStateOf(false)
        compose.setContent {
            if (open) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = {}, confirmButton = {}, text = { androidx.compose.material3.Text("x") },
                    modifier = Modifier.countsAsTouch().testTag("dialog"),
                )
            }
        }
        compose.waitForIdle()
        assertTrue("none at the start", !OpenWindows.any)
        open = true
        compose.waitForIdle()
        compose.onNodeWithTag("dialog").assertExists()
        assertTrue("one while its card is there", OpenWindows.any)
        open = false
        compose.waitForIdle()
        assertTrue("none once it is gone", !OpenWindows.any)
    }

    @Test
    fun theAreaIsKeptWhateverSystemBarShows() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val store = com.reau.app.service.PodAreaStore.open(context)
        context.getSharedPreferences("pod_area", Context.MODE_PRIVATE).edit().clear().commit()
        val plan = com.reau.app.video.PodVideoPlan.plan(com.reau.app.video.PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0), resolution = 720)
        val token = com.reau.app.video.PodVideoNow.set(plan)
        try {
            val smaller = (plan.areaW - 100) to (plan.areaH - 150)
            compose.setContent { PodAreaWatch(smaller) }
            compose.mainClock.advanceTimeBy(2_000)
            compose.waitForIdle()
            Thread.sleep(300)
            assertEquals("the surface is the area: kept for the next Ligar", smaller, store.get(false))
        } finally {
            com.reau.app.video.PodVideoNow.clear(token)
            context.getSharedPreferences("pod_area", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
