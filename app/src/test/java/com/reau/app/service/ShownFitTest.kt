package com.reau.app.service

import com.reau.app.aa.AaApp
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreenWatch
import com.reau.app.aa.AaScreens
import com.reau.app.settings.Fit
import com.reau.app.settings.FitParams
import com.reau.app.settings.FixedCrop
import com.reau.app.settings.REauSettings
import com.reau.app.video.FrameFit
import com.reau.app.video.LiveZoom
import com.reau.app.video.PictureLook
import com.reau.app.video.ZoomMemory
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fit given to the compositor ([ShownFit]) with the automatic crop switched off and on, with the real screen watch and follower. */
class ShownFitTest {
    private val watch = AaScreenWatch {}
    private val held = MutableStateFlow<AaScreen?>(null)
    private val placed = mutableListOf<FrameFit.Mapping>()
    private var settings = REauSettings(navFit = FitParams(Fit.CROP, 70, 12, 40, 2, -3))
    private val zoom = LiveZoom(object : ZoomMemory { override var percent = 150 })
    private val shown = ShownFit(zoom, { watch.screen.value }, held) { placed += it }
    private val follower = FitFollower({ settings }, shown::remap) {}

    private fun off(crop: FixedCrop) {
        settings = settings.copy(autoCrop = false, fixedCrop = crop)
        watch.pin(settings.pinnedScreen)
    }

    private fun look(kind: PictureLook.Kind, from: Long) = (0..4).forEach { watch.look(kind, from + it * 500L, AaApp.NONE) }

    @Test
    fun `off, the screen stays on the map, the tab changes the crop at once and the zoom goes over it`() {
        off(FixedCrop.APPS)
        follower.on(watch.screen.value)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(zoom.apply(settings.mapping), placed.last())
        settings = settings.copy(fixedCrop = FixedCrop.NAV)
        assertEquals("the screen does not move", AaScreen.NAV, watch.screen.value)
        shown.changed(settings.mappingFor(watch.screen.value))
        assertEquals(zoom.apply(settings.navMapping), placed.last())
        assertNotEquals(settings.navMapping, placed.last())
    }

    @Test
    fun `the kept zoom counts from the start, whoever read the screen first`() {
        // The sides start with the fit as saved, and the follower only listens after the screen was taken.
        shown.startedWith(settings.navMapping)
        off(FixedCrop.NAV)
        shown.again()
        assertEquals(listOf(zoom.apply(settings.navMapping)), placed)
    }

    @Test
    fun `on again, the crop on the glass stays until the picture reads the screen`() {
        off(FixedCrop.NAV)
        follower.on(watch.screen.value)
        placed.clear()
        settings = settings.copy(autoCrop = true)
        held.value = FixedCrop.NAV.screen
        watch.pin(null)
        follower.on(watch.screen.value)
        assertEquals("no jump to the apps' crop", emptyList<FrameFit.Mapping>(), placed)
        shown.changed(settings.mappingFor(FixedCrop.NAV.screen))
        assertEquals("the same crop, with its zoom", listOf(zoom.apply(settings.navMapping)), placed)
        // The rider changes that crop before the picture reads the screen: seen at once.
        settings = settings.copy(navFit = settings.navFit.copy(cropPercent = 50))
        shown.changed(settings.mappingFor(FixedCrop.NAV.screen))
        assertEquals(zoom.apply(settings.navMapping), placed.last())
        assertEquals(2, placed.size)
        placed.clear()
        look(PictureLook.Kind.UNSURE, 1_000)
        assertEquals(AaScreen.UNKNOWN, watch.screen.value)
        look(PictureLook.Kind.MAP, 10_000)
        follower.on(watch.screen.value)
        assertEquals(listOf(zoom.apply(settings.navMapping)), placed)
        assertNull(held.value)
        // And from then on as ever: an unknown screen takes the apps' crop.
        follower.on(AaScreen.APPS)
        assertEquals(2, placed.size)
    }

    @Test
    fun `with nothing held, a screen not known takes the apps' crop as before`() {
        follower.on(AaScreen.UNKNOWN)
        assertEquals(listOf(settings.mapping), placed)
    }

    @Test
    fun `a fit waiting for the new session is not applied stale after the switch or the tab changed`() {
        shown.await(settings.mappingFor(AaScreen.APPS))
        off(FixedCrop.NAV)
        shown.changed(settings.mappingFor(watch.screen.value))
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
        watch.pin(AaScreen.NAV)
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
        fit = ShownFit(zoom, { watch.screen.value }, held) {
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
        watch.pin(AaScreen.NAV)
        lateinit var fit: ShownFit
        var other = false
        fit = ShownFit(zoom, { watch.screen.value }, held) {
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

    /** The screens of the process ([AaScreens]) with the switch as the service does it: the hold, the watch set free, the rider's change. */
    private class Switch(var settings: REauSettings) {
        val placed = mutableListOf<FrameFit.Mapping>()
        val zoom = LiveZoom(object : ZoomMemory { override var percent = 150 })
        val shown = ShownFit(zoom, { AaScreens.watch.crop.value }, AaScreens.cropHeld) { placed += it }
        val follower = FitFollower({ settings }, shown::remap) {}

        fun see(kind: PictureLook.Kind, from: Long) {
            (0..10).forEach { AaScreens.watch.look(kind, from + it * 500L, AaApp.NONE) }
            follower.on(AaScreens.watch.crop.value)
        }

        fun off(crop: FixedCrop) {
            settings = settings.copy(autoCrop = false, fixedCrop = crop)
            AaScreens.watch.pin(settings.pinnedScreen)
            follower.on(AaScreens.watch.crop.value)
        }

        fun on() {
            AaScreens.cropHeld.value = settings.fixedCrop.screen
            settings = settings.copy(autoCrop = true)
            AaScreens.watch.pin(null)
            shown.changed(settings.mappingFor(AaScreens.cropScreen()))
            follower.on(AaScreens.watch.crop.value)
        }
    }

    private fun process(test: Switch.() -> Unit) {
        AaScreens.projectionStarting()
        AaScreens.watch.pin(null)
        try {
            Switch(settings).test()
        } finally {
            AaScreens.projection(false)
        }
    }

    @Test
    fun `on again, the crop is at once that of the last screen read in this session`() = process {
        see(PictureLook.Kind.APPS, 10_000)
        assertEquals(AaScreen.APPS, AaScreens.watch.crop.value)
        off(FixedCrop.NAV)
        settings = settings.copy(cropPercent = 60)
        on()
        assertEquals("the apps' crop with the change made while off, and no zoom over an app", settings.mapping, placed.last())
        assertEquals(AaScreen.APPS, AaScreens.cropScreen())
    }

    @Test
    fun `on again with the map read last, its crop and its zoom`() = process {
        see(PictureLook.Kind.MAP, 10_000)
        off(FixedCrop.APPS)
        on()
        assertEquals(zoom.apply(settings.navMapping), placed.last())
    }

    @Test
    fun `on again with no screen read in this session, the crop a session starts with`() {
        // A screen read in the session before is not this one's.
        process { see(PictureLook.Kind.MAP, 10_000) }
        process {
            off(FixedCrop.NAV)
            on()
            assertEquals(settings.mapping, placed.last())
            assertNull(AaScreens.cropHeld.value)
        }
    }

    @Test
    fun `a screen read in one session is forgotten at its end and at the next start`() {
        process { see(PictureLook.Kind.MAP, 10_000) }
        // Without the start's own forgetting: only the end of the session before.
        AaScreens.watch.pin(AaScreen.NAV)
        AaScreens.cropHeld.value = AaScreen.NAV
        AaScreens.watch.pin(null)
        assertNull("forgotten at the end", AaScreens.cropHeld.value)
        Switch(settings).see(PictureLook.Kind.MAP, 20_000)
        AaScreens.projectionStarting()
        AaScreens.watch.pin(AaScreen.NAV)
        AaScreens.cropHeld.value = AaScreen.NAV
        AaScreens.watch.pin(null)
        assertNull("forgotten at the start", AaScreens.cropHeld.value)
        AaScreens.projection(false)
    }

    /** The hold of another thread, set right after this one was read as none. */
    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    private class SetAfterTheRead(private val real: MutableStateFlow<AaScreen?>) : MutableStateFlow<AaScreen?> by real {
        private var set = false

        override var value: AaScreen?
            get() = real.value.also {
                if (!set) real.value = AaScreen.NAV
                set = true
            }
            set(to) { real.value = to }
    }

    @Test
    fun `a hold set by the switch while a fit is being placed is not lost`() {
        ShownFit(zoom, { watch.screen.value }, SetAfterTheRead(held)) { placed += it }.remap(settings.mapping)
        assertEquals(1, placed.size)
        assertEquals(AaScreen.NAV, held.value)
    }
}
