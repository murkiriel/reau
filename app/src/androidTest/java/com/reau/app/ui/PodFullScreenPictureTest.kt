package com.reau.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.video.DashCompositor
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodOrientation
import com.reau.app.video.RectPx
import com.reau.app.video.TestPattern
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Tripper Pod's full screen with a real compositor and a picture made like Android Auto's upright one (1088x1920 frame, the usable 904x1920 at x 88): the row of icons at the bottom of Android Auto's
 * picture must be on the phone's screen, down to its last row, and not cut off or left under a black band (seen on a phone).
 */
@RunWith(AndroidJUnit4::class)
class PodFullScreenPictureTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val log = CopyOnWriteArrayList<String>()
    private val compositor = DashCompositor { log += it }
    private val listener: (PhonePreview.Shown?) -> Unit = { shown ->
        if (shown != null) compositor.setPreview(shown.surface as Surface, shown.width, shown.height) else compositor.clearPreview()
    }

    /** The keyboard tip has its own test; here it is turned off so it never lies over the picture these tests look at. */
    @org.junit.Before
    fun noTip() {
        com.reau.app.service.PodHintStore.open(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext).turnOff()
    }

    @After
    fun tearDown() {
        PhonePreview.detach(listener)
        PhonePreview.hide()
        compositor.release()
    }

    /** A frame like Android Auto's: dark, a blue strip at the top of the usable rectangle, a green row of icons in its last 130 rows, the margins grey. */
    private fun draw(surface: Surface) {
        val canvas = surface.lockCanvas(null)
        try {
            val paint = Paint()
            canvas.drawColor(Color.rgb(60, 60, 60))
            paint.color = Color.rgb(25, 25, 25)
            canvas.drawRect(88f, 0f, 992f, 1920f, paint)
            paint.color = Color.BLUE
            canvas.drawRect(88f, 0f, 992f, 60f, paint)
            paint.color = Color.GREEN
            canvas.drawRect(88f, 1790f, 992f, 1920f, paint)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    @Test
    fun theRowOfIconsAtTheBottomOfThePicturesFrameIsOnTheScreenDownToItsLastRow() {
        assertTrue("the compositor is up: $log", compositor.start(1088, 1920) || TestPattern.startCompositor(compositor, log))
        compositor.setPreviewContent(RectPx(88, 0, 904, 1920))
        PhonePreview.attach(listener)
        compose.setContent { PodAndroidAutoScreen(onBack = {}, chosen = PodOrientation.DEG_0) }
        val input = checkNotNull(compositor.inputSurface)
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            draw(input)
            Thread.sleep(100)
        }
        compose.waitForIdle()
        val picture = compose.onNodeWithTag("pod_screen_picture").fetchSemanticsNode().boundsInRoot
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "pod-fs.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val x = (picture.left + picture.width / 2).toInt()
        val bottom = picture.bottom.toInt().coerceAtMost(shot.height) - 1
        // 20 px above the picture's last row, in the usable rectangle's own columns: Android Auto's row of icons (green), at any scale the picture was drawn at.
        val last = shot.getPixel(x, bottom - 20)
        val top = shot.getPixel(x, picture.top.toInt() + 20)
        android.util.Log.i("PodDetalhes", "picture $picture screen ${shot.width}x${shot.height} bottom pixel ${Integer.toHexString(last)} top pixel ${Integer.toHexString(top)} log=${log.takeLast(4)}")
        assertTrue("the row of icons is on the screen: ${Integer.toHexString(last)}", Color.green(last) > 150 && Color.red(last) < 80 && Color.blue(last) < 80)
        assertTrue("and the top strip of the picture is at its top: ${Integer.toHexString(top)}", Color.blue(top) > 150 && Color.red(top) < 80)
        assertTrue("the picture reaches the window's last row: bottom ${picture.bottom} of ${shot.height}", picture.bottom >= shot.height - 1)
    }

    /** The root view of the full screen's own window (the dialog): the one that holds the picture's view. */
    private fun dialogRoot(): android.view.View? {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val names = global.javaClass.getMethod("getViewRootNames").invoke(global) as Array<*>
        val getRoot = global.javaClass.getMethod("getRootView", String::class.java)
        fun holdsPicture(v: android.view.View): Boolean =
            v.javaClass.simpleName == "PodPictureView" || (v is android.view.ViewGroup && (0 until v.childCount).any { holdsPicture(v.getChildAt(it)) })
        return names.mapNotNull { getRoot.invoke(global, it) as? android.view.View }.firstOrNull { holdsPicture(it) }
    }

    @Test
    fun aNavigationBarThatIsUpOverTheWindowNeverCoversTheRowOfIconsWithAFlatColour() {
        val why = "SKIPPED: the navigation bar is brought up with View.windowInsetsController, Android 11's"
        assumeTrue(why, android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R)
        assertTrue("the compositor is up: $log", compositor.start(1088, 1920) || TestPattern.startCompositor(compositor, log))
        compositor.setPreviewContent(RectPx(88, 0, 904, 1920))
        PhonePreview.attach(listener)
        compose.setContent { PodAndroidAutoScreen(onBack = {}, chosen = PodOrientation.DEG_0) }
        val input = checkNotNull(compositor.inputSurface)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // As on a phone where the window had no focus to hide the bars: the navigation bar is up when the picture is drawn.
            dialogRoot()?.windowInsetsController?.show(android.view.WindowInsets.Type.navigationBars())
        }
        val deadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < deadline) {
            draw(input)
            Thread.sleep(100)
        }
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "pod-fs-bar.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // The last rows of the screen: Android Auto's row of icons (green here) or, with the bar's own colour over it, a flat grey. The picture may be smaller (the bar's room is kept), never covered.
        val rows = (1..40).map { shot.getPixel(shot.width / 2, shot.height - it * 6) }
        android.util.Log.i("PodDetalhes", "screen ${shot.width}x${shot.height} last rows ${rows.take(6).map { Integer.toHexString(it) }} log=${log.takeLast(3)}")
        assertTrue("the picture's row of icons is on the screen with the bar up: ${rows.map { Integer.toHexString(it) }}", rows.any { Color.green(it) > 150 && Color.red(it) < 80 })
    }
}
