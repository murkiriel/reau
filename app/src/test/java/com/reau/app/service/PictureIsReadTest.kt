package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What the service (it needs Android) does with the picture's looks is read from the source, as [LookGateWiredTest] does. */
class PictureIsReadTest {
    private val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()

    private fun between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", start in sides)
        return sides.substringAfter(start).substringBefore(end)
    }

    @Test
    fun `the looks have a listener whatever the settings are, and the bar's word comes first`() {
        val follow = between("private fun followPicture() {", "\n    }\n")
        assertTrue(follow, Regex("""followBarMap\(\)\s+compositor\.onLook = pictureLooks\(\)""").containsMatchIn(follow))
        assertEquals("no other place listens", 1, Regex("""compositor\.onLook =""").findAll(sides).count())
        assertTrue("compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, look, now, com.reau.app.aa.AaApp.of(compositor.lookedScreen))" in sides)
    }

    @Test
    fun `the start listens before the rings are told the screen, and each start says it`() {
        val init = between("session.ringStep = setup.ringStep?.step ?: 0", "// The music mode")
        assertTrue(init, init.indexOf("followPicture()") in 0 until init.indexOf("session.ringFollowsScreen("))
        assertTrue("the kept zoom from the start", init.indexOf("followPicture()") < init.indexOf("if (started && card == null) shown.again()"))
        val start = between("override fun startAndroidAuto()", "override fun stopAndroidAuto()")
        assertTrue(start, "if (tuned != null) sayAutoCrop()" in start)
        assertTrue("\"aa-screen: automatic crop on, the picture says the screen\"" in sides)
    }

    @Test
    fun `the fit is the crop on the glass's, for a new session too`() {
        assertTrue("AaScreens.watch.crop.value): FrameFit.Mapping" in sides)
        assertTrue("shown.await(fitOf(tuned ?: settings))" in sides)
        assertTrue("val mapping = shown.takeAwaited() ?: return" in sides)
        assertTrue("if (setup.card == null && started) shown.arrived(mapping)" in sides)
        val retune = between("fun retune(settings: REauSettings) {", "fun newAndroidAutoSession(")
        assertTrue("Step.REFIT in steps) shown.changed(fitOf(settings))" in retune)
    }
}
