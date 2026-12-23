package com.reau.app.aa

import com.reau.app.stream.LightScreen
import com.reau.app.video.BarLook
import com.reau.app.video.LookAudit
import com.reau.app.video.PictureLook
import com.reau.app.video.PictureLook.Kind.APPS
import com.reau.app.video.PictureLook.Kind.MAP
import com.reau.app.video.PictureLook.Kind.MENU
import com.reau.app.video.PictureLook.Kind.UNSURE
import com.reau.app.video.ScreenNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What each reader of the screen does when a net that reads differently says Spotify, the menu or "not sure" where the map was: the joystick's map and
 * music button, the music mode, the light screen's pace, the focus clearer (all by the net's screen) and the crop (by the bar's word).
 */
class BarNetConsumersTest {
    private var now = 1_000L
    private val watch = AaScreenWatch { }
    private val swap = SwapMapMusic({ watch.screen.value }, { watch.app.value }, { })
    private val music = MusicMode()
    private val playing = MediaNow(playing = true, source = "Spotify")

    private fun look(net: PictureLook.Kind, seen: ScreenNet.Screen, times: Int, bar: BarLook.Answer = BarLook.Answer.UNKNOWN) = repeat(times) {
        now += 1_000L
        val joined = if (bar == BarLook.Answer.UNKNOWN) null else BarLook.join(bar, net, net)
        watch.look(net, now, AaApp.of(seen), bar = joined)
    }

    private fun musicOn(): Boolean {
        music.update(watch.screen.value, watch.app.value, playing, now)
        return music.active(now)
    }

    private fun swapsTo() = (swap.resolve() as AaCommand.Key).keycode

    private fun onTheMap() {
        look(MAP, ScreenNet.Screen.NAV, 6)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
        assertFalse(musicOn())
        assertFalse(LightScreen.wanted(watch.screen.value))
    }

    @Test
    fun `a map read as Spotify takes the screen only after three looks, then the joystick and the music take it for Spotify`() {
        onTheMap()
        look(APPS, ScreenNet.Screen.SPOTIFY, 2)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
        look(APPS, ScreenNet.Screen.SPOTIFY, 1)
        assertEquals(AaScreen.APPS, watch.screen.value)
        assertEquals(AaApp.SPOTIFY, watch.app.value)
        assertEquals("the music cannot be reached from the map while it is read so", ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
        assertTrue("the sides become the song's with Spotify playing", musicOn())
        assertTrue(LightScreen.wanted(watch.screen.value))
    }

    @Test
    fun `a map read as Spotify with the bar saying map keeps the map's crop, and the joystick still takes Spotify`() {
        onTheMap()
        look(APPS, ScreenNet.Screen.SPOTIFY, 4, bar = BarLook.Answer.MAP)
        assertEquals(AaScreen.NAV, watch.crop.value)
        assertEquals(AaScreen.APPS, watch.screen.value)
        assertEquals(ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
        assertTrue(musicOn())
    }

    @Test
    fun `a map read as the menu`() {
        onTheMap()
        look(MENU, ScreenNet.Screen.MENU, 3)
        assertEquals(AaScreen.MENU, watch.screen.value)
        assertEquals(AaApp.NONE, watch.app.value)
        assertEquals(ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
        assertFalse(musicOn())
        assertTrue(LightScreen.wanted(watch.screen.value))
        watch.selectSent(now)
        assertEquals("a select is taken for one in the menu", AaScreen.APPS, watch.screen.value)
    }

    @Test
    fun `a map read as not sure changes nothing, however long`() {
        onTheMap()
        look(UNSURE, ScreenNet.Screen.UNSURE, 20)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(AaApp.NONE, watch.app.value)
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
        assertFalse(musicOn())
    }

    @Test
    fun `a map read as not sure after the Media key is taken for an app after three seconds`() {
        onTheMap()
        watch.appSent(now, "Media")
        look(UNSURE, ScreenNet.Screen.UNSURE, 4)
        assertEquals(AaScreen.APPS, watch.screen.value)
        assertEquals(AaApp.UNKNOWN, watch.app.value)
        assertEquals(ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
    }

    @Test
    fun `Spotify read as not sure keeps Spotify, and the music mode`() {
        onTheMap()
        look(APPS, ScreenNet.Screen.SPOTIFY, 4)
        assertTrue(musicOn())
        look(UNSURE, ScreenNet.Screen.UNSURE, 20)
        assertEquals(AaApp.SPOTIFY, watch.app.value)
        assertTrue(musicOn())
    }

    @Test
    fun `Spotify read as Spotify where it was taken for the map turns the music mode on and the button back to the map`() {
        onTheMap()
        look(APPS, ScreenNet.Screen.SPOTIFY, 3)
        assertEquals(ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
        assertTrue(musicOn())
        look(MAP, ScreenNet.Screen.NAV, 2)
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
        assertFalse(musicOn())
    }

    @Test
    fun `the pace of a light screen never passes the dash's six, whatever the net says`() {
        for (base in 1..com.reau.app.dash.DashConfig.PROFILE_FULL_FPS) assertTrue(LightScreen.fps(base, 30) <= 6)
    }

    @Test
    fun `the ride log's audit writes each change of what was read`() {
        val audit = LookAudit()
        val lines = listOf(MAP, APPS, MENU, UNSURE).mapIndexed { i, kind -> audit.line(kind, 0.99f, i * 2_000L) }
        assertEquals(4, lines.filterNotNull().size)
    }
}
