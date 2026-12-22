package com.reau.app.aa

import com.reau.app.video.PictureLook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The screen watch with the automatic crop off ([AaScreenWatch.pin]): one screen, which no key, tap or look changes; on again, a clean start;
 * and a look of a listener made before the switch is dropped.
 */
class AaScreenPinTest {
    private val said = mutableListOf<String>()
    private val watch = AaScreenWatch { said += it }

    @Before
    fun clean() = AaScreens.watch.reset()

    @After
    fun tearDown() {
        AaScreens.projection(false)
    }

    /** Looks of [kind] from [from] on, enough to change any screen. */
    private fun looks(w: AaScreenWatch, kind: PictureLook.Kind, from: Long, since: Int = w.epoch) {
        for (i in 0 until 6) w.look(kind, from + i * 1_000L, AaApp.SPOTIFY, since)
    }

    /** The joystick's keys and the taps that move the screen. */
    private fun keys(w: AaScreenWatch) {
        w.homeSent(10_000)
        w.selectSent(10_000)
        w.selectSent(10_000, rail = AaRail.Slot.MEDIA)
        w.selectSent(10_000, rail = AaRail.Slot.NAVIGATION)
        w.navSent(10_000)
        w.appSent(10_000, "Phone")
    }

    @Test
    fun `pinned, no key and no look changes the screen or the app`() {
        for ((screen, app) in listOf(AaScreen.NAV to AaApp.NONE, AaScreen.APPS to AaApp.OTHER)) {
            watch.pin(screen)
            keys(watch)
            for (kind in PictureLook.Kind.entries) looks(watch, kind, 20_000)
            assertEquals(screen, watch.screen.value)
            assertEquals(app, watch.app.value)
            assertFalse(watch.appsPending.value)
        }
        assertEquals(emptyList<String>(), said)
    }

    @Test
    fun `a new session keeps the pin`() {
        watch.pin(AaScreen.NAV)
        watch.reset()
        assertEquals(AaScreen.NAV, watch.screen.value)
        looks(watch, PictureLook.Kind.MENU, 0)
        assertEquals(AaScreen.NAV, watch.screen.value)
    }

    @Test
    fun `the Home key leaves no wait behind`() {
        watch.pin(AaScreen.APPS)
        watch.homeSent(10_000)
        watch.pin(null)
        watch.look(PictureLook.Kind.MAP, 10_100)
        watch.look(PictureLook.Kind.MAP, 10_200)
        assertEquals("the map is read at once", AaScreen.NAV, watch.screen.value)
    }

    @Test
    fun `on again the screen is not known until the picture says it, with no wait for a session's first moments`() {
        looks(watch, PictureLook.Kind.APPS, 1_000)
        assertEquals(AaScreen.APPS, watch.screen.value)
        watch.pin(AaScreen.NAV)
        watch.pin(null)
        assertEquals(AaScreen.UNKNOWN, watch.screen.value)
        assertEquals(AaApp.UNKNOWN, watch.app.value)
        watch.look(PictureLook.Kind.MAP, 100_000)
        watch.look(PictureLook.Kind.MAP, 100_100)
        assertEquals(AaScreen.NAV, watch.screen.value)
    }

    @Test
    fun `a look read before the switch changes nothing`() {
        val before = watch.epoch
        watch.pin(AaScreen.NAV)
        looks(watch, PictureLook.Kind.MENU, 1_000, since = before)
        assertEquals(AaScreen.NAV, watch.screen.value)
        watch.pin(null)
        looks(watch, PictureLook.Kind.MENU, 10_000, since = before)
        assertEquals("switched off and on again, the old listener's look is still dropped", AaScreen.UNKNOWN, watch.screen.value)
        looks(watch, PictureLook.Kind.MENU, 20_000)
        assertEquals(AaScreen.MENU, watch.screen.value)
    }

    @Test
    fun `the same screen pinned again, or nothing pinned freed, forgets nothing`() {
        looks(watch, PictureLook.Kind.APPS, 1_000)
        val epoch = watch.epoch
        watch.pin(null)
        assertEquals(AaScreen.APPS, watch.screen.value)
        assertEquals(epoch, watch.epoch)
        watch.pin(AaScreen.NAV)
        val pinned = watch.epoch
        watch.pin(AaScreen.NAV)
        assertEquals(pinned, watch.epoch)
    }

    @Test
    fun `the end of a projection takes the pin with it, a start does not`() {
        AaScreens.watch.pin(AaScreen.NAV)
        AaScreens.projectionStarting()
        assertEquals(AaScreen.NAV, AaScreens.watch.screen.value)
        AaScreens.projection(false)
        assertEquals(AaScreen.UNKNOWN, AaScreens.watch.screen.value)
        AaScreens.watch.homeSent()
        assertEquals(AaScreen.MENU, AaScreens.watch.screen.value)
    }

    @Test
    fun `a crop held from the last projection never holds the next one's first, and it only counts while the screen is not known`() {
        for (over in listOf({ AaScreens.projection(false) }, { AaScreens.projectionStarting() })) {
            AaScreens.watch.reset()
            AaScreens.cropHeld.value = AaScreen.NAV
            assertEquals(AaScreen.NAV, AaScreens.cropScreen())
            AaScreens.watch.homeSent()
            assertEquals("the screen shown wins", AaScreen.MENU, AaScreens.cropScreen())
            over()
            assertNull(AaScreens.cropHeld.value)
            assertEquals(AaScreen.UNKNOWN, AaScreens.cropScreen())
        }
    }

    @Test
    fun `the music mode is off with the screen pinned, whatever plays`() {
        val music = MusicMode()
        val playing = MediaNow(playing = true, source = "Spotify")
        assertTrue("it would be on for Spotify", spotifyInFront(AaScreen.APPS, AaApp.UNKNOWN, playing))
        for (screen in listOf(AaScreen.NAV, AaScreen.APPS)) {
            watch.pin(screen)
            music.update(watch.screen.value, watch.app.value, playing, 1_000, watch.appsPending.value)
            assertFalse("$screen", music.active(1_000))
        }
        assertNull(music.expiresAtMs())
    }
}
