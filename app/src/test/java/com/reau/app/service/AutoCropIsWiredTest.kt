package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the service (it needs Android) does with "Trocar o recorte automaticamente" is read from the source, as [LookGateWiredTest] does; what the
 * screen watch does with it is in [com.reau.app.aa.AaScreenPinTest].
 */
class AutoCropIsWiredTest {
    private val sides = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()

    private fun between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", start in sides)
        return sides.substringAfter(start).substringBefore(end)
    }

    @Test
    fun `off, nothing listens to the looks, and on again the listener is one made then`() {
        val follow = between("private fun followAutoCrop(", "\n    }\n")
        assertTrue(follow, "if (setup.card == null) watch.pin(settings.pinnedScreen)" in follow)
        assertTrue(follow, "compositor.onLook = if (settings.autoCrop) pictureLooks(watch.epoch) else null" in follow)
        assertTrue("pinned before the listener takes the count", follow.indexOf("watch.pin(") < follow.indexOf("watch.epoch"))
        assertEquals("no other place listens", 1, Regex("""compositor\.onLook =""").findAll(sides).count())
        assertTrue("compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, look, now, com.reau.app.aa.AaApp.of(compositor.lookedScreen), since)" in sides)
    }

    @Test
    fun `the start takes it before the rings are told the screen, and each start says it`() {
        val init = between("session.ringStep = setup.ringStep?.step ?: 0", "// The music mode")
        assertTrue(init, init.indexOf("followAutoCrop(setup.settings)") in 0 until init.indexOf("session.ringFollowsScreen("))
        assertTrue("the kept zoom from the start", init.indexOf("followAutoCrop(setup.settings)") < init.indexOf("shown.again()"))
        val start = between("override fun startAndroidAuto()", "override fun stopAndroidAuto()")
        assertTrue(start, "com.reau.app.aa.AaScreens.watch.pin(it.pinnedScreen)" in start && "sayAutoCrop(it)" in start)
        assertTrue("the kept zoom from the start", start.indexOf("watch.pin(") < start.indexOf("if (!it.autoCrop) shown.again()"))
        assertTrue("after the start's reset", start.indexOf("projectionStarting()") < start.indexOf("watch.pin("))
    }

    @Test
    fun `a change with the projection on is taken before the picture is placed again`() {
        val retune = between("fun retune(settings: REauSettings) {", "fun newAndroidAutoSession(")
        val crop = retune.substringAfter("if (LiveTuning.Step.AUTO_CROP in steps) {").substringBefore("}")
        assertTrue(crop, "followAutoCrop(settings)" in crop && "sayAutoCrop(settings)" in crop)
        val hold = "if (settings.autoCrop) com.reau.app.aa.AaScreens.cropHeld.value = before.fixedCrop.screen"
        assertTrue("held before the screen is set free", hold in crop && crop.indexOf(hold) < crop.indexOf("followAutoCrop("))
        assertTrue("a change of the rider's reaches the session on its way", "Step.REFIT in steps) shown.changed(fitOf(settings))" in retune)
        assertTrue("tuned first", retune.indexOf("tuned = settings") < retune.indexOf("Step.AUTO_CROP"))
        assertTrue("the screen first", retune.indexOf("Step.AUTO_CROP") < retune.indexOf("Step.REFIT in steps"))
        assertTrue("inTurn = { tuned?.autoCrop == false }," in sides)
        assertTrue("lastSent = { com.reau.app.aa.AaScreens.lastAppKey }," in sides)
        assertTrue("shown.await(fitOf(tuned ?: settings))" in sides)
        assertTrue("val mapping = shown.takeAwaited() ?: return" in sides)
        assertTrue("a session that comes while the crop is held is fitted too", "if (setup.card == null && started) shown.arrived(mapping)" in sides)
        assertTrue("the fit is the crop on the glass's", "AaScreens.cropScreen()): FrameFit.Mapping" in sides)
    }

    @Test
    fun `the log's line`() {
        val say = between("private fun sayAutoCrop(", "\n    }\n")
        assertTrue(say, "\"off, one crop for every screen: \${it.name.lowercase()}\"" in say)
        assertTrue("the chosen tab, not the screen taken", "settings.fixedCrop.takeUnless { settings.autoCrop }" in say)
        assertTrue(say, "\"aa-screen: automatic crop \${one ?: \"on, the picture says the screen\"}\"" in say)
    }
}
