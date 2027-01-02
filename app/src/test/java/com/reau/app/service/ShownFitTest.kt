package com.reau.app.service

import com.reau.app.aa.AaApp
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreenWatch
import com.reau.app.settings.Fit
import com.reau.app.settings.FitParams
import com.reau.app.settings.REauSettings
import com.reau.app.video.FrameFit
import com.reau.app.video.LiveZoom
import com.reau.app.video.PictureLook
import com.reau.app.video.ZoomMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fit given to the compositor ([ShownFit]) with the real screen watch and follower. */
class ShownFitTest {
    private val watch = AaScreenWatch {}
    private val placed = mutableListOf<FrameFit.Mapping>()
    private var settings = REauSettings(navFit = FitParams(Fit.CROP, 70, 12, 40, 2, -3))
    private val zoom = LiveZoom(object : ZoomMemory { override var percent = 150 })
    private val shown = ShownFit(zoom, { watch.screen.value }) { placed += it }
    private val follower = FitFollower({ settings }, shown::remap) {}

    private fun look(kind: PictureLook.Kind, from: Long) = (0..4).forEach { watch.look(kind, from + it * 500L, AaApp.NONE) }

    private fun onTheMap() {
        look(PictureLook.Kind.UNSURE, 1_000)
        look(PictureLook.Kind.MAP, 10_000)
        assertEquals(AaScreen.NAV, watch.screen.value)
    }

    @Test
    fun `the kept zoom counts from the start, whoever read the screen first`() {
        // The sides start with the fit as saved, and the follower only listens after the screen was taken.
        shown.startedWith(settings.navMapping)
        onTheMap()
        shown.again()
        assertEquals(listOf(zoom.apply(settings.navMapping)), placed)
    }

    @Test
    fun `with the map's crop always, the joystick's zoom is on every screen`() {
        settings = settings.copy(mapCropAlways = true)
        var now = AaScreen.UNKNOWN
        val always = ShownFit(zoom, { settings.cropScreen(now) }) { placed += it }
        for (screen in AaScreen.entries) {
            now = screen
            always.remap(settings.mappingFor(screen))
        }
        assertEquals(List(AaScreen.entries.size) { zoom.apply(settings.navMapping) }, placed)
    }

    @Test
    fun `a screen not known takes the apps' crop`() {
        follower.on(AaScreen.UNKNOWN)
        assertEquals(listOf(settings.mapping), placed)
    }

    @Test
    fun `a fit waiting for the new session is not applied stale after the rider changed it`() {
        shown.await(settings.mappingFor(AaScreen.APPS))
        shown.changed(settings.navMapping)
        assertEquals(settings.navMapping, shown.takeAwaited())
        assertNull("once", shown.takeAwaited())
        shown.changed(settings.mapping)
        assertNull("with none waiting a change makes none wait", shown.takeAwaited())
    }

    @Test
    fun `the fit of the session now up does not replace the one left for the next session`() {
        shown.await(settings.navMapping)
        val first = checkNotNull(shown.takeAwaited())
        // Another session was asked for before the first one's fit was placed.
        shown.await(settings.mapping)
        shown.arrived(first)
        assertEquals("placed", listOf(settings.navMapping), placed)
        assertEquals("the next session's own", settings.mapping, shown.takeAwaited())
    }

    @Test
    fun `the screen read while the new session comes up counts for it`() {
        shown.changed(settings.mapping)
        shown.await(settings.mapping)
        // The picture says the map before the session is up.
        look(PictureLook.Kind.UNSURE, 1_000)
        look(PictureLook.Kind.MAP, 10_000)
        follower.on(watch.screen.value)
        placed.clear()
        shown.arrived(checkNotNull(shown.takeAwaited()))
        assertEquals(listOf(zoom.apply(settings.navMapping)), placed)
    }

    /** The fits of a session on its way: [a] on the glass, and the ones asked for after. */
    private val a get() = settings.mapping
    private val b get() = settings.navMapping
    private val c get() = settings.copy(navFit = settings.navFit.copy(cropPercent = 50)).navMapping
    private val d get() = settings.copy(navFit = settings.navFit.copy(cropPercent = 90)).navMapping

    private fun running() {
        onTheMap()
        shown.changed(a)
        placed.clear()
        assertEquals("four fits apart", 4, setOf(a, b, c, d).size)
    }

    private fun sessionUp() = shown.arrived(checkNotNull(shown.takeAwaited()))

    @Test
    fun `the new session gets the fit that was left for it`() {
        running()
        shown.await(b)
        sessionUp()
        assertEquals(listOf(zoom.apply(b)), placed)
    }

    @Test
    fun `before the new session is up the glass keeps its fit, a zoom step included`() {
        running()
        shown.await(b)
        assertEquals("nothing placed", emptyList<FrameFit.Mapping>(), placed)
        zoom.step(1)
        shown.again()
        assertEquals(listOf(zoom.apply(a)), placed)
        placed.clear()
        sessionUp()
        assertEquals(listOf(zoom.apply(b)), placed)
    }

    @Test
    fun `a change made after the session's fit wins over it`() {
        running()
        shown.await(b)
        shown.changed(c)
        sessionUp()
        assertEquals(zoom.apply(c), placed.last())
    }

    @Test
    fun `a screen read after the session's fit was left counts for the new session`() {
        running()
        shown.await(b)
        shown.remap(d)
        sessionUp()
        assertEquals(zoom.apply(d), placed.last())
    }

    @Test
    fun `the taken fit arriving after a change does not undo it`() {
        running()
        shown.await(b)
        val taken = checkNotNull(shown.takeAwaited())
        shown.changed(c)
        shown.arrived(taken)
        assertEquals(zoom.apply(c), placed.last())
    }

    @Test
    fun `a change before yet another session is left does not let the taken fit back`() {
        running()
        shown.await(b)
        val taken = checkNotNull(shown.takeAwaited())
        shown.changed(c)
        shown.await(d)
        shown.arrived(taken)
        assertEquals(zoom.apply(c), placed.last())
        assertEquals(d, shown.takeAwaited())
    }

    @Test
    fun `a change that needs a new session tells of no refit, so its fit comes only by the one left for the session`() {
        val before = settings
        val after = before.copy(marginW = before.marginW + 100)
        assertTrue("the fit does change", before.refitNeeded(after))
        val steps = LiveTuning.steps(before, after)
        assertTrue(LiveTuning.Step.NEW_ANDROID_AUTO_SESSION in steps)
        assertFalse(LiveTuning.Step.REFIT in steps)
    }

    @Test
    fun `a change that another thread makes while a fit is being placed is what stays`() {
        val first = settings.mapping
        val second = settings.navMapping
        lateinit var fit: ShownFit
        var other = true
        fit = ShownFit(zoom, { watch.screen.value }) {
            if (other) {
                other = false
                // The other thread's placing lands first, and this older one over it.
                fit.changed(second)
            }
            placed += it
        }
        fit.remap(first)
        assertEquals(second, placed.last())
    }

    @Test
    fun `a zoom step while a fit is being placed is what stays`() {
        onTheMap()
        lateinit var fit: ShownFit
        var other = false
        fit = ShownFit(zoom, { watch.screen.value }) {
            if (other) {
                other = false
                zoom.step(1)
                fit.again()
            }
            placed += it
        }
        fit.remap(settings.navMapping)
        other = true
        fit.again()
        assertEquals(zoom.apply(settings.navMapping), placed.last())
        assertEquals(175, zoom.percent)
    }
}
