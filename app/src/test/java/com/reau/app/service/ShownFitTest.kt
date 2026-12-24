package com.reau.app.service

import com.reau.app.aa.AaApp
import com.reau.app.aa.AaScreen
import com.reau.app.aa.AaScreenWatch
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

    /** The hold of another thread, set right after this one was read as none. */
    @OptIn(ExperimentalForInheritanceCoroutinesApi::class)
    private class SetAfterTheRead(private val real: MutableStateFlow<AaScreen?>) : MutableStateFlow<AaScreen?> by real {
        override var value: AaScreen?
            get() = real.value.also { real.value = AaScreen.NAV }
            set(to) { real.value = to }
    }

    @Test
    fun `a hold set by the switch while a fit is being placed is not lost`() {
        ShownFit(zoom, { watch.screen.value }, SetAfterTheRead(held)) { placed += it }.remap(settings.mapping)
        assertEquals(1, placed.size)
        assertEquals(AaScreen.NAV, held.value)
    }
}
