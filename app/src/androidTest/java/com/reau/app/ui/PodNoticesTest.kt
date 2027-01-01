package com.reau.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.aa.PodTouch
import com.reau.app.debug.PodScreenHostActivity
import com.reau.app.service.PodHintStore
import com.reau.app.video.PhonePreview
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodScreenSpec
import com.reau.app.video.PodVideoNow
import com.reau.app.video.PodVideoPlan
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The notices over the Tripper Pod's full screen, with REAL touches through the system's input: a finger on a notice reaches Android Auto's picture and only its button is the notice's, the button stays on the
 * screen with the largest font and the phone on its side, the keyboard tip waits for the notice, and a position the system does not give is said (and one it gives is not).
 */
@RunWith(AndroidJUnit4::class)
class PodNoticesTest {
    @get:Rule val compose = createEmptyComposeRule()
    private var scenario: ActivityScenario<PodScreenHostActivity>? = null
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val fingers = java.util.concurrent.CopyOnWriteArrayList<PodTouch>()
    private val listener: (PodTouch, PhonePreview.Shown?) -> Unit = { t, _ -> fingers += t }
    private var session = 0L
    private var fontBefore = "1.0"

    @Before
    fun before() {
        PodHintStore.open(instrumentation.targetContext).turnOff()
        fontBefore = shell("settings get system font_scale").trim().ifEmpty { "1.0" }.replace("null", "1.0")
        PhonePreview.attachFingers(listener)
    }

    @After
    fun after() {
        scenario?.close()
        PodVideoNow.clear(session)
        PhonePreview.detachFingers(listener)
        PhonePreview.hide()
        PodHintStore.open(instrumentation.targetContext).turnOff()
        shell("cmd window set-ignore-orientation-request reset")
        shell("settings put system font_scale $fontBefore")
        shell("settings put system accelerometer_rotation 1")
    }

    private fun shell(command: String): String =
        instrumentation.uiAutomation.executeShellCommand(command).let { java.io.FileInputStream(it.fileDescriptor).bufferedReader().readText() }

    private fun reserve(position: PodOrientation) {
        val phone = PodScreenSpec(1080, 2400, 393f, 393f, 420, 80, 0)
        session = PodVideoNow.set(PodVideoPlan.landscapeFallback(PodVideoPlan.plan(phone, orientation = position), 160))
    }

    private fun open(position: PodOrientation) {
        val intent = Intent(instrumentation.targetContext, PodScreenHostActivity::class.java).putExtra(PodScreenHostActivity.DEGREES, position.degrees)
        scenario = ActivityScenario.launch(intent)
        Thread.sleep(PodOrientation.SETTLE_MS + 1_500)
        compose.waitForIdle()
    }

    private fun shown(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun boxOf(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow

    private fun waitFor(what: String, ms: Long, ok: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < until && !ok()) pass(100)
        assertTrue(what, ok())
    }

    /** [ms] go by for the phone and for the screen: the waits inside a composition run on the test's own clock, which stands still by itself. */
    private fun pass(ms: Long) {
        Thread.sleep(ms)
        compose.mainClock.advanceTimeBy(ms)
    }

    /** What the ride log says of the position since the test began: the look at the display really ran. */
    private fun looked() = java.io.File(instrumentation.targetContext.filesDir, "diag").walk().filter { it.isFile }
        .sumOf { f -> f.readLines().count { "the display service says rotation" in it } }

    private fun tap(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        for ((action, at) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 80)) {
            val event = MotionEvent.obtain(down, at, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
            Thread.sleep(80)
        }
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        val file = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "pod_notice_$name.png")
        instrumentation.uiAutomation.takeScreenshot()?.let { shot -> file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    /** The reserve picture's notice in [position]: whole on the screen with its button, its words let a finger through, and the button closes it for good. */
    private fun checkReserve(position: PodOrientation, name: String) {
        reserve(position)
        open(position)
        val notice = boxOf(FALLBACK)
        val button = boxOf("${FALLBACK}_close")
        val screen = boxOf("pod_screen")
        picture(name)
        assertTrue("the button is whole on the screen: $button in $screen", button.height > 0f && button.top >= screen.top && button.bottom <= screen.bottom && button.right <= screen.right)
        assertTrue("and in the notice: $button in $notice", button.bottom <= notice.bottom + 1f && button.top >= notice.top)
        assertTrue("the words have room: $notice, $button", button.top - notice.top > 20f)
        fingers.clear()
        tap(notice.center.x, (notice.top + button.top) / 2f)
        assertTrue("a finger on the notice's words reaches Android Auto: $fingers", fingers.any { it.action == PodTouch.Action.DOWN })
        assertTrue("and does not close it", shown(FALLBACK))
        fingers.clear()
        tap(button.center.x, button.center.y)
        assertTrue("the button closes it", !shown(FALLBACK))
        assertEquals("and its touch is not Android Auto's", emptyList<PodTouch>(), fingers.filter { it.action == PodTouch.Action.DOWN })
    }

    @Test fun uprightOnlyTheButtonTakesTheTouch() = checkReserve(PodOrientation.DEG_0, "upright")

    @Test fun onItsSideOnlyTheButtonTakesTheTouch() = checkReserve(PodOrientation.DEG_90, "side")

    @Test
    fun withTheLargestFontTheButtonStaysOnTheScreen() {
        shell("settings put system font_scale 2.0")
        Thread.sleep(1_000)
        checkReserve(PodOrientation.DEG_90, "side_font2")
    }

    @Test
    fun theKeyboardTipWaitsForTheNotice() {
        instrumentation.targetContext.applicationContext.getSharedPreferences("pod_hint", android.content.Context.MODE_PRIVATE).edit().clear().commit()
        reserve(PodOrientation.DEG_0)
        open(PodOrientation.DEG_0)
        assertTrue("the notice is up", shown(FALLBACK))
        assertTrue("and the tip is not", !shown("pod_keyboard_hint"))
        Thread.sleep(PodHintStore.SHOWN_MS + 500)
        val button = boxOf("${FALLBACK}_close")
        tap(button.center.x, button.center.y)
        waitFor("the tip has its turn after the notice", 3_000) { shown("pod_keyboard_hint") }
    }

    @Test
    fun aPositionTheSystemGivesIsNotSaid() {
        val before = looked()
        open(PodOrientation.DEG_90)
        repeat(40) {
            assertTrue("no notice with the position given", !shown(ROTATION))
            pass(300)
        }
        waitFor("the display was looked at", 3_000) { looked() > before }
    }

    @Test
    fun aPositionTheSystemIgnoresIsSaid() {
        val why = "SKIPPED: the system is made to ignore a position with `cmd window set-ignore-orientation-request`, which is Android 12's"
        assumeTrue(why, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        shell("cmd window set-ignore-orientation-request true")
        open(PodOrientation.DEG_90)
        waitFor("the notice of the position is up", 12_000) { shown(ROTATION) }
        picture("ignored")
        // The activity is in a band of the display here, so a finger's place on the display is not the window's.
        compose.onNodeWithTag("${ROTATION}_close").performClick()
        compose.waitForIdle()
        assertTrue("the button closes it", !shown(ROTATION))
        repeat(20) { pass(300) }
        assertTrue("and it does not come back while nothing changes", !shown(ROTATION))
    }

    private companion object {
        const val FALLBACK = "pod_screen_fallback"
        const val ROTATION = "pod_screen_rotation"
    }
}
