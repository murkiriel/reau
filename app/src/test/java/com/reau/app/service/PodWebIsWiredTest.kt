package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The network server of the pod's mode is wired as it was designed (read from the sources, since the sides need a phone): the picture's compositor is the source of the video, the finger is converted as
 * the full screen's is, the picture is the announced rectangle fitted, the switches count at once, the log says what is served, and nothing of the dash's picture is in it. And the dash's mode is wired as before.
 */
class PodWebIsWiredTest {
    private val sides = File("src/main/java/com/reau/app/service/PodSides.kt").readText()
    private val picture = File("src/main/java/com/reau/app/service/PodPicture.kt").readText()
    private val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
    private val serverScreen = File("src/main/java/com/reau/app/ui/ServerScreen.kt").readText()
    private val webSection = File("src/main/java/com/reau/app/ui/WebSection.kt").readText()

    private fun has(source: String, text: String) = assertTrue("not in the source: $text", text in source)

    @Test
    fun `the pod's sides make the server only when the picture has a compositor, and bring it up with the rider's switches`() {
        has(sides, "private val web: WebBridge? = if (picture.canServeWeb) makeWeb() else null")
        has(sides, "PhonePreview.attachFingers(fingerTarget)\n        // The rider's switches of the start count at once")
        has(sides, "\n        web?.apply(settings.webView, settings.webTouch)\n        if (web == null && settings.webView) note(")
        has(sides, "if (before.webView != settings.webView || before.webTouch != settings.webTouch) web?.apply(settings.webView, settings.webTouch)")
        // The pod announces no sound: the switch of the sound is not given to the server (it stays on the phone).
        assertFalse("no sound for the browser", "webAudio" in sides.substringAfter("private fun makeWeb()").substringBefore("init {"))
        assertFalse(".apply(settings.webView, settings.webTouch, settings.webAudio" in sides)
    }

    @Test
    fun `the video is the picture's compositor drawing the usable rectangle, with no decoder of its own`() {
        has(sides, "video = { out -> checkNotNull(picture.webVideo(out, { RideDiagnostics.log(\"web\", it) }, ::webPicture)) },")
        has(picture, "if (picked.viaCompositor) WebVideoOutput(compositor, onOutput, picture, log) else null")
        has(picture, "if (picked.viaCompositor) compositor.setWebContent(video.content)")
        has(picture, "compositor.setSource(width, height); compositor.setPreviewContent(content); compositor.setWebContent(webContent)")
        has(picture, "fun setContent(content: RectPx) {\n        if (picked.viaCompositor) later { compositor.setPreviewContent(content) }")
        has(picture, "fun setWebContent(content: RectPx) {\n        if (picked.viaCompositor) compositor.setWebContent(content)")
        assertFalse("no second decoder", "MediaCodec" in picture)
        assertFalse("none of the dash's picture", Regex("DashGlass|DashConfig|DashMask|setMapping|setOutput").containsMatchIn(sides.substringAfter("private fun makeWeb()").substringBefore("init {")))
    }

    @Test
    fun `the browser's finger is converted by the pod's conversion, with a finger set and an offset reader of its own, and ends with the session`() {
        has(sides, "private val webTouch = PodWebTouch(")
        has(sides, "plan = { webPlan.plan }, picture = ::webPicture, offset = PodTouchOffsetReader { offsetStore.podTouchOffsetNow() },")
        has(sides, "send = { sent -> receiver.sendInput(AaCommand.Fingers(sent.action, sent.actionIndex, sent.fingers)) },")
        has(sides, "sendTouch = ::webTouched,")
        has(sides, "val sent = webTouch.touched(touch) ?: return\n        val down = sent.pressed\n")
        has(sides, "private fun webTouched(touch: PhoneTouch.Sent) {\n        if (!sessionUp) return")
        has(sides, "handler.post { fingers.reset() }\n            // The browser's finger is not either; and the browsers are told whether Android Auto is up.\n            webTouch.reset()\n            web?.androidAutoChanged(state == AaLinkState.ACTIVE)")
    }

    @Test
    fun `the picture is the announced rectangle fitted, and the server says it to the page and to the log`() {
        has(sides, "private fun webPicture(): WebPicture = webPlan.picture")
        has(sides, "picture = ::webPicture,")
    }

    @Test
    fun `the plan B and the end of the run keep the server right`() {
        has(sides, "runCatching { worker.execute { receiver.reconfigure(config); restartWeb() } }")
        has(sides, "if (released) return\n        val restarted = bridge.restart {\n            webPlan.adopt(video)\n            picture.setWebContent(webPlan.plan.content)\n        }")
        has(sides, "@Volatile private var released = false\n\n    override fun release() {\n        podOn = false\n        released = true")
        assertFalse("the server is never brought up by apply in the plan B", "bridge.apply(true" in sides)
        has(picture, "if (picked.viaCompositor) runCatching { compositor.clearWebOutput() }\n        if (picked.viaCompositor) runCatching { compositor.release() }")
        has(sides, "fun startSettings(context: Context): REauSettings {\n            val store = SettingsStore.open(context)\n            com.reau.app.web.WebSwitch.atStart(store)")
        has(sides, "settings: REauSettings = startSettings(context),")
        has(sides, "import com.reau.app.aa.FirstOfProcess\nimport com.reau.app.aa.PhoneTouch\nimport com.reau.app.aa.PodFingers")
        has(sides, "val plan = webPlan.plan\n        val sent = webTouch.touched(touch) ?: return")
        // The server goes before the compositor that draws its video.
        val release = sides.substringAfter("private fun releasePicture() {").substringBefore("\n    }\n")
        assertTrue(release.indexOf("web?.release()") in 0 until release.indexOf("picture.release()"))
        assertTrue("webDelayer.shutdown()" in release)
    }

    @Test
    fun `the server screen of the pod side has its own words, asks no question, has no rule about the dash and no sound`() {
        has(serverScreen, "val pod = PodLook.podSide(state.projection, state.podInUse)")
        has(serverScreen, "if (!pod) AudioSection(settings, change)")
        has(serverScreen, "if (!pod) {\n                Text(\n                    stringResource(R.string.server_rule)")
        has(serverScreen, "if (pod) R.string.server_screen_info_pod else R.string.server_screen_info")
        has(webSection, "if (projectionOn && pod) {")
        has(webSection, "R.string.web_view_title, R.string.web_view_sub_pod, R.string.web_view_long_pod, s.webView, \"web_view\",\n                ) { change(s.copy(webView = it)) }")
        // The pod's branch is before the dash's, which is the one that asks.
        assertTrue(webSection.indexOf("projectionOn && pod") < webSection.indexOf("WebSwitch.needsConfirmation(it, projectionOn, dashInUse)"))
        has(webSection, "stringResource(if (pod) R.string.web_view_long_pod else R.string.web_view_long)")
    }

    @Test
    fun `the dash's mode builds its server as it always did - the compositor's whole picture, 800x480, no pod`() {
        has(live, "com.reau.app.web.WebVideoOutput(compositor, out) { RideDiagnostics.log(\"web\", it) }")
        has(live, "web?.apply(settings.webView, settings.webTouch, settings.webAudio)")
        has(live, "if (before.webView != settings.webView) report(ProjectionEvent.NetworkServer(settings.webView))")
        assertFalse("the dash's sides know nothing of the pod's picture", Regex("WebPicture|PodWebTouch|setWebContent|forPod").containsMatchIn(live))
        val bridge = File("src/main/java/com/reau/app/web/WebBridge.kt").readText()
        has(bridge, "val picture: (() -> WebPicture?) = { null },")
        has(File("src/main/java/com/reau/app/web/WebVideoOutput.kt").readText(), "private val picture: () -> WebPicture = { WebPicture.PANEL },\n    private val log: (String) -> Unit,")
        has(File("src/main/java/com/reau/app/web/WebEncoder.kt").readText(), "private val picture: WebPicture = WebPicture.PANEL,")
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        has(compositor, "fun setWebOutput(surface: Surface, width: Int, height: Int, minGapMs: Long = 0L)")
        has(compositor, "private var webContent: RectPx? = null\n    private var webMinGapMs = 0L")
        has(compositor, "gl.drawWeb(webW, webH, lastWebDrawNs, window)")
        has(File("src/main/java/com/reau/app/video/CompositorGl.kt").readText(), "stampNs: Long, window: CompositorMath.TexWindow = WHOLE_PICTURE): Boolean {")
    }

    @Test
    fun `the compositor draws what waited for its time, one frame at a time, and forgets it with the output`() {
        val compositor = File("src/main/java/com/reau/app/video/DashCompositor.kt").readText()
        has(compositor, "val waitMs = CompositorRules.webWaitMs(System.nanoTime(), lastWebDrawNs, webMinGapMs)\n        if (waitMs > 0) {\n            if (!webTrailPending) {\n                webTrailPending = true\n                handler.postDelayed(webTrail, waitMs)\n            }\n            return\n        }")
        has(compositor, "private val webTrail = Runnable {\n        webTrailPending = false\n        if (gl.hasWeb && hasImage) drawWeb()\n    }")
        has(compositor, "webMinGapMs = minGapMs\n            handler.removeCallbacks(webTrail)\n            webTrailPending = false")
        has(compositor, "handler.removeCallbacks(webIdle)\n        handler.removeCallbacks(webTrail)\n        webTrailPending = false")
        has(compositor, "webContent = content\n        if (gl.hasWeb && hasImage) drawWeb()")
        has(File("src/main/java/com/reau/app/web/WebVideoOutput.kt").readText(), "compositor.setWebOutput(surface, made.width, made.height, made.minGapMs)")
        val encoder = File("src/main/java/com/reau/app/web/WebEncoder.kt").readText()
        has(encoder, "MediaFormat.createVideoFormat(MIME, picture.width, picture.height)")
        has(encoder, "setInteger(MediaFormat.KEY_BIT_RATE, picture.bitrate)")
        has(encoder, "setInteger(MediaFormat.KEY_FRAME_RATE, picture.fps)")
    }

    @Test
    fun `the strings of the pod's server are in the four languages`() {
        for (dir in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in")) {
            val strings = File("src/main/res/$dir/strings.xml").readText()
            for (name in listOf("web_view_sub_pod", "web_view_long_pod", "server_screen_info_pod")) {
                assertEquals("$name in $dir", 1, Regex("name=\"$name\"").findAll(strings).count())
            }
        }
    }
}
