package com.reau.app.ui

import com.reau.app.aa.AaVideoSize
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guards of the dash mode for each shared piece the Pod's full screen touched (the owner's rule of 12/12/2026: "the dash is perfect"): the touch of the panel, the "Tela do Android Auto" of the
 * panel, the mask, the cut, the announcement, the video and its 6 frames a second keep their code. [com.reau.app.aa.PanelModeGoldenTest] holds the bytes; these hold the places where the pod's code could have leaked in.
 */
class PodFullScreenGuardsTest {
    private val main = "src/main/java/com/reau/app/"
    private fun src(path: String) = File(main + path).readText()

    @Test
    fun `the dash's Android Auto screen, its touch and its mask know nothing of the pod`() {
        val screen = src("ui/AndroidAutoScreen.kt")
        assertEquals(0, Regex("(?i)pod").findAll(screen).count())
        for (line in listOf(
            "PhonePreview.touch(com.reau.app.aa.PhoneTouch(action, event.getX(0), event.getY(0)))",
            "android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> com.reau.app.aa.PhoneTouch.Action.UP",
            "update = { view -> view.setOnTouchListener(if (touch) FingerToAndroidAuto else null) },",
            "if (!full && mask != null) {",
            "PictureBox(full, touch, mask, fit != null, stats, button)",
        )) assertTrue("the dash's screen changed: $line", line in screen)
        assertEquals(0, Regex("(?i)pod").findAll(src("ui/AaFullScreen.kt")).count())
    }

    @Test
    fun `the dash branch of the screen's entry is the code of before`() {
        val activity = src("MainActivity.kt")
        for (line in listOf(
            "val dash = com.reau.app.ui.AaScreenTools.dashTools(settings.tripperPodInUse())",
            "onBack = onBack, touch = com.reau.app.ui.AaScreenTools.touch(settings.phoneTouch, dash),",
            "mask = if (dash) maskOf(settings, save, screen) else null,",
            "stats = if (dash) settings.overlay else null,",
            "button = if (dash) settings.buttonLook else null,",
        )) assertTrue("the dash's entry changed: $line", line in activity)
        assertTrue("the pod's own screen is chosen first and leaves the dash's alone", "if (pod) return com.reau.app.ui.PodAndroidAutoScreen(onBack, settings.podOrientation, settings.noDashStopMinutes)" in activity)
        assertTrue("the pod side is the one the main screen shows", "PodLook.podSide(live.projection, live.settings.tripperPodInUse())" in src("MainScreens.kt"))
    }

    @Test
    fun `the dash's sides never touch the pod's fingers, content or picture`() {
        val dash = src("service/LiveSides.kt")
        for (never in listOf("PodTouch", "PodFingers", "attachFingers", "fingers(", "setPreviewContent", "PodAreaStore", "PodOrientation", "AaCommand.Fingers")) {
            assertFalse("LiveSides names $never", never in dash)
        }
        // The pod's preview content is set by the pod's picture alone.
        val callers = File(main).walkTopDown().filter { it.extension == "kt" && "setPreviewContent" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("DashCompositor.kt", "PodPicture.kt"), callers)
        val fingerSenders = File(main).walkTopDown().filter { it.extension == "kt" && "AaCommand.Fingers(" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("PodSides.kt"), fingerSenders)
    }

    @Test
    fun `the dash's preview is drawn with the whole picture unless a content was set, and the content is null from the start`() {
        val compositor = src("video/DashCompositor.kt")
        assertTrue("private var previewContent: RectPx? = null" in compositor)
        assertTrue("CompositorMath.previewDraw(sourceW, sourceH, previewW, previewH, previewContent)" in compositor)
        val gl = src("video/CompositorGl.kt")
        assertTrue("fun drawPreview(canvasW: Int, canvasH: Int, viewport: RectPx, window: CompositorMath.TexWindow = WHOLE_PICTURE): Boolean {" in gl)
        assertTrue("drawQuad(window, viewport)\n        return EGL14.eglSwapBuffers(eglDisplay, previewSurface)" in gl)
        // The web output draws the whole picture unless a window is given: the dash's never gives one (the web content is null from the start, and then the window is the whole picture).
        assertTrue("the web output still draws the whole picture by default", "fun drawWeb(canvasW: Int, canvasH: Int, stampNs: Long, window: CompositorMath.TexWindow = WHOLE_PICTURE): Boolean {" in gl)
        assertTrue("drawQuad(window, RectPx(0, 0, canvasW, canvasH))\n        EGLExt.eglPresentationTimeANDROID(eglDisplay, webSurface, stampNs)" in gl)
        assertTrue("private var webContent: RectPx? = null" in compositor)
        assertTrue("val window = CompositorMath.webWindow(sourceW, sourceH, webContent)" in compositor)
        val callers = File(main).walkTopDown().filter { it.extension == "kt" && "compositor.setWebContent(" in it.readText() }.map { it.name }.toSet()
        assertEquals("the web content is set by the pod's picture alone", setOf("PodPicture.kt"), callers)
    }

    @Test
    fun `the dash's input path - one finger, the tap watch, the map rail - is as it was`() {
        val receiver = src("aa/AaReceiver.kt")
        for (line in listOf(
            "is AaCommand.Touch -> input.sendTouch(command.action, command.x, command.y)",
            "if (command is AaCommand.Touch && taps.feed(command.action, command.x, command.y, SystemClock.elapsedRealtime())) {",
            "AaScreens.tapSent(command.x, command.y)",
        )) assertTrue("the receiver changed: $line", line in receiver)
        assertFalse("the fingers of the pod never feed the dash's tap watch", "taps.feed(command.fingers" in receiver)
        val preview = src("video/PhonePreview.kt")
        for (line in listOf("fun touch(touch: com.reau.app.aa.PhoneTouch) {", "touchTarget?.invoke(touch, shown)", "fun attachTouch(target: (com.reau.app.aa.PhoneTouch, Shown?) -> Unit) {")) {
            assertTrue("PhonePreview changed: $line", line in preview)
        }
    }

    @Test
    fun `the dash's video size is the first and default one, and the sizes asked of the dash keep their names and order`() {
        assertEquals(AaVideoSize.LANDSCAPE_800X480, AaVideoSize.entries.first())
        assertEquals(listOf("800x480", "720x1280", "1080x1920", "1280x720", "1920x1080"), AaVideoSize.entries.map { it.label })
        assertEquals(listOf(true, false, false, false, false), AaVideoSize.entries.map { it.dash })
    }

    @Test
    fun `the settings of the pod's full screen are in the pod's own group, and the dash's rows are not named by them`() {
        val ui = src("ui/PanelTypeUi.kt")
        assertTrue("PodOrientationRow" in ui)
        assertFalse("the finger's offset key is gone", "PodTouchOffsetRow" in ui || "PodZeroMetersRow" in ui)
        assertTrue("if (PanelChoice.podRowsShown(s)) {\n                add { PodOrientationRow(s, change, locked = !enabled) }" in ui)
        val screen = src("ui/SettingsScreen.kt")
        assertFalse("podOrientation" in screen)
    }

    @Test
    fun `the pod's screen gives the orientation back as a fixed value, sets it only when it changes, and puts the bar by the real rotation`() {
        val screen = src("ui/PodAndroidAutoScreen.kt") + src("ui/PodScreenWindow.kt")
        assertTrue("every way the screen closes goes through the dispose, which gives the orientation back", "onDispose {\n            lifecycle.removeObserver(observer)\n            hold?.end()" in screen)
        assertTrue("activity?.let { PodScreenHold(ActivityHost(it), PodOrientationRestorer.engine, orientation.activityOrientation) }" in screen)
        assertFalse("the orientation is not put back by the screen's own line any more", "activity?.requestedOrientation = PodOrientation.RESTORED" in screen)
        val restorer = src("ui/PodOrientationRestorer.kt")
        assertTrue("PodOrientation.restorePlan(" in restorer && "PodOrientation.holdOver(" in restorer && "PodOrientation.saved(host.requestedOrientation, host.rotation())" in restorer)
        assertTrue("a destroyed activity is let go of", "override val gone: Boolean get() = activity.isFinishing || activity.isDestroyed" in restorer && "if (host.gone) {" in restorer)
        assertTrue("the position the activity had is read once", "if (!entered) {\n            saved = restore.open(host)" in restorer)
        assertTrue("host.requestedOrientation = lock" in restorer)
        assertTrue("the hold is made once for the activity, and the position reaches it as it changes", "val hold = remember(activity) {" in screen && "LaunchedEffect(hold, orientation) { hold?.relock(orientation.activityOrientation) }" in screen)
        assertTrue("the rotation read is the display's own", "override fun rotation(): Int? = readRotation(activity.window.decorView)" in restorer)
        assertFalse("not at every recomposition", "SideEffect { activity" in screen)
        assertTrue("val edge = rememberBarEdge(orientation, view)" in screen)
        assertFalse("the picture is one view in one place of the tree, never moved between parents", "movableContentOf" in screen)
        assertTrue("picture(Modifier.fillMaxSize().padding(pictureGap(edge, thickness)))" in screen)
        assertFalse("the picture's room never reads the system's bars, a bar that shows for an instant changes the size of its surface", "padding(gap)" in screen)
        val gap = src("ui/PodBarGeometry.kt").substringAfter("internal fun pictureGap(").substringBefore("\n)\n")
        assertTrue("the picture leaves the bar's thickness at the bar's edge and nothing at the others", "start = if (edge == PodOrientation.BarEdge.LEFT) thickness else 0.dp, end = if (edge == PodOrientation.BarEdge.RIGHT) thickness else 0.dp," in gap)
        assertTrue("top = if (edge == PodOrientation.BarEdge.TOP) thickness else 0.dp, bottom = if (edge == PodOrientation.BarEdge.BOTTOM) thickness else 0.dp," in gap)
        assertFalse("the gap has no system bar in it", "pads" in gap)
        assertTrue("the display's turns are followed through the display service", "DisplayManager.DisplayListener" in screen && "registerDisplayListener(listener, Handler(Looper.getMainLooper()))" in screen)
        assertTrue("PodOrientation.barEdgeNow(orientation, rotation, now - requestedAt, sinceChange)" in screen)
    }

    @Test
    fun `the pod's screen is a window of its own - its fit, insets and bars are the dialog's, and the activity's window keeps its decor`() {
        val screen = src("ui/PodAndroidAutoScreen.kt") + src("ui/PodScreenWindow.kt")
        assertTrue("Dialog(" in screen)
        assertTrue("dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false,\n)" in screen)
        assertTrue("Dialog(onDismissRequest = back::systemBack, properties = PodDialogProperties) {" in screen)
        assertTrue("(view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window" in screen)
        assertFalse("the activity's decor is not touched", "setDecorFitsSystemWindows" in screen)
        assertFalse("nor its immersive mode", "ImmersiveWhile" in screen)
        // The one thing of the activity's window that is touched is its cutout mode, in the hold's host ([ActivityHost]): the screen's own files never name the activity's window.
        assertEquals("the screen's files do not name the activity's window", 0, Regex("""activity\??\.window""").findAll(screen).count())
        assertTrue("activity.window?.attributes?.layoutInDisplayCutoutMode" in src("ui/PodOrientationRestorer.kt"))
    }

    @Test
    fun `the system's bars are read from the dialog's own window and only the bar's buttons keep out from under them, the picture's area never follows them`() {
        val screen = src("ui/PodAndroidAutoScreen.kt")
        val inside = screen.substringAfter("Dialog(onDismissRequest = back::systemBack, properties = PodDialogProperties) {")
        assertTrue("val pads = rememberBarPads(WindowInsets.systemBars)" in inside)
        assertTrue("BarLayout(\n                    edge, barDp, pads," in inside)
        assertTrue("val room = barRoom(edge, thickness, pads)" in screen)
        assertTrue("PodAreaWatch(surface)" in screen.substringBefore("Dialog(onDismissRequest"))
        assertFalse("the activity's insets are not read", "WindowInsets.systemBars" in screen.substringBefore("Dialog(onDismissRequest"))
        assertFalse("the picture's area does not depend on whether a system bar shows", "barsHidden" in screen || "ReportBarsHidden" in screen)
    }

    @Test
    fun `the activity draws into the cutout while the screen is open and gets back the mode it had, and nothing else in the app sets a cutout mode`() {
        val host = src("ui/PodOrientationRestorer.kt")
        assertEquals(1, android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES)
        assertEquals(0, android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT)
        assertTrue("internal const val ACTIVITY_CUTOUT_WHILE_OPEN = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES" in host)
        assertFalse("no fixed mode is given back any more", "ACTIVITY_CUTOUT_RESTORED" in host)
        assertTrue("the hold takes the mode it had, once, at its first engage", "cutoutBefore = host.cutoutMode" in host)
        // The default given back is the one the activity had: nothing else of the app sets a cutout mode, in code, in the manifest or in a theme.
        val setters = File(main).walkTopDown().filter { it.extension == "kt" && "layoutInDisplayCutoutMode" in it.readText() }.map { it.name }.toSet()
        assertEquals(setOf("PodScreenWindow.kt", "PodOrientationRestorer.kt"), setters)
        val res = File("src/main").walkTopDown().filter { it.extension == "xml" && "ayoutInDisplayCutout" in it.readText() }.map { it.name }.toList()
        assertEquals(emptyList<String>(), res)
    }

    @Test
    fun `the rotation the bar goes by is the display service's own, read again when the display changes, once registered and when the wait is over`() {
        val window = src("ui/PodScreenWindow.kt")
        assertTrue("view.context.applicationContext.getSystemService(DisplayManager::class.java)?.getDisplay(displayIdOf(view))?.rotation" in window)
        assertTrue("the turn of another display is none of the bar's business", "if (displayId != displayIdOf(view)) return\n                refresh()" in window)
        assertTrue("}.getOrNull() ?: view.display?.rotation ?: runCatching {" in window)
        assertEquals("read again: at each change of the display, once registered, and when the wait is over", 3, Regex("""\brefresh\(\)""").findAll(window).count())
        assertTrue("once registered", "displays?.registerDisplayListener(listener, Handler(Looper.getMainLooper()))\n        // A change between the read in `remember` and the registration would be missed: read again once registered.\n        refresh()" in window)
        assertTrue("the position asked and what the display says are in the log, always", "the display service says rotation" in window)
    }

    @Test
    fun `the bar's face is a touch target over the picture that consumes nothing, so none goes down to the picture and the buttons' taps are whole`() {
        val screen = src("ui/PodAndroidAutoScreen.kt")
        assertTrue("val face = modifier.background(Grafite).blocksTouchBelow().padding(inner).testTag(\"pod_screen_bar\")" in screen)
        assertTrue("awaitPointerEventScope { while (true) awaitPointerEvent() }" in screen)
        assertFalse("the face consumes nothing (the buttons' taps give up on a consumed move)", "consume()" in screen)
        assertTrue("val inner = barInner(edge, pads)" in screen)
        assertTrue("Column(face," in screen && "Row(face," in screen)
    }

    @Test
    fun `the surface's area is kept whatever system bar shows, because the picture's area does not depend on one`() {
        val window = src("ui/PodScreenWindow.kt")
        assertTrue("fun PodAreaWatch(surface: Pair<Int, Int>) {" in window)
        assertTrue("LaunchedEffect(surface, plan) {" in window)
        assertTrue("val current = plan ?: return@LaunchedEffect" in window)
        assertFalse("barsHidden" in window || "ReportBarsHidden" in window || "pads.none" in window)
    }
}
