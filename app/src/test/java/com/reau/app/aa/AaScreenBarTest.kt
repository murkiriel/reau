package com.reau.app.aa

import com.reau.app.video.PictureLook
import com.reau.app.video.PictureLook.Kind.APPS
import com.reau.app.video.PictureLook.Kind.MAP
import com.reau.app.video.PictureLook.Kind.MENU
import com.reau.app.video.PictureLook.Kind.UNSURE
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The side bar's word ([com.reau.app.video.BarLook]) moves the crop alone: what the joystick, the music mode and the focus clearer read is the net's and the
 * keys', as with no bar at all.
 */
class AaScreenBarTest {
    private val lines = mutableListOf<String>()
    private val watch = AaScreenWatch { lines += it }
    private var now = 1L

    private fun looks(net: PictureLook.Kind, bar: PictureLook.Kind?, times: Int = 4, seen: AaApp = AaApp.UNKNOWN, step: Long = 1_000L) = repeat(times) {
        now += step
        watch.look(net, now, seen, bar = bar, appsByBar = bar == APPS && net != APPS)
    }

    // Past the session's first moments, whose looks are not read.
    init {
        looks(UNSURE, null)
    }

    private fun front() = spotifyInFront(watch.screen.value, watch.app.value, MediaNow(playing = true, source = "Spotify"), watch.appsPending.value)

    @Test
    fun `with no bar the crop is the screen`() {
        for (net in listOf(MAP, APPS, MENU, UNSURE, MAP)) {
            looks(net, null)
            assertEquals(watch.screen.value, watch.crop.value)
        }
    }

    @Test
    fun `whatever the bar says, the screen, the app and the wait are those of a watch with no bar`() {
        // The bar's answer is drawn at each step, then held for long runs (the crop's watch lives only while it has a say).
        for (change in listOf(1, 80)) {
            val plain = AaScreenWatch { }
            val barred = AaScreenWatch { }
            val random = Random(18)
            val kinds = PictureLook.Kind.entries
            var clock = 1L
            var bar: PictureLook.Kind? = null
            var apart = 0
            repeat(20_000) {
                clock += random.nextLong(50, 900)
                val key = random.nextInt(40)
                for (w in listOf(barred, plain)) {
                    when (key) {
                        0 -> w.homeSent(clock)
                        1 -> w.navSent(clock)
                        2 -> w.appSent(clock)
                        3 -> w.selectSent(clock)
                        4 -> w.selectSent(clock, AaRail.Slot.MEDIA)
                        5 -> w.selectSent(clock, AaRail.Slot.NAVIGATION)
                    }
                }
                assertEquals("crop after the key, step $it", plain.screen.value, plain.crop.value)
                val net = kinds[random.nextInt(kinds.size)]
                if (random.nextInt(change) == 0) bar = (kinds + null)[random.nextInt(kinds.size + 1)]
                val seen = AaApp.entries[random.nextInt(AaApp.entries.size)]
                barred.look(net, clock, seen, bar = bar, appsByBar = bar == APPS && net != APPS)
                plain.look(net, clock, seen)
                assertEquals("crop after the look, step $it", plain.screen.value, plain.crop.value)
                assertEquals("step $it", plain.screen.value, barred.screen.value)
                assertEquals("step $it", plain.app.value, barred.app.value)
                assertEquals("step $it", plain.appsPending.value, barred.appsPending.value)
                if (barred.crop.value != barred.screen.value) apart++
            }
            assertTrue("the crop did go its own way: $apart", apart > 1_000)
        }
    }

    @Test
    fun `a select reaches the crop's watch at once`() {
        looks(MENU, MENU)
        looks(MAP, MENU)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(AaScreen.MENU, watch.crop.value)
        watch.selectSent(now)
        assertEquals("before any look", AaScreen.APPS, watch.crop.value)
    }

    @Test
    fun `the Navigation key makes the crop's watch wait as well`() {
        looks(APPS, APPS)
        watch.navSent(now)
        assertEquals(AaScreen.APPS, watch.crop.value)
        assertTrue(lines.toString(), "aa-screen: bar's crop: waiting for a map (the Navigation key)" in lines)
        looks(APPS, MENU, times = 3, step = 100L)
        assertEquals("the menu still leaving is no news", AaScreen.APPS, watch.crop.value)
    }

    @Test
    fun `the Media key makes the crop's watch wait as well`() {
        looks(MAP, MAP)
        watch.appSent(now)
        assertEquals(AaScreen.NAV, watch.crop.value)
        assertTrue(lines.toString(), "aa-screen: bar's crop: waiting for an app (the Media key)" in lines)
        looks(MAP, APPS, times = 3, step = 100L)
        assertEquals("nothing counts until the settle", AaScreen.NAV, watch.crop.value)
    }

    @Test
    fun `an app said by the bar alone never turns the music mode on, and an old Spotify drops with the net's two maps`() {
        looks(APPS, APPS, seen = AaApp.SPOTIFY)
        assertTrue("the net said Spotify", front())
        looks(MAP, APPS, times = 1)
        assertTrue("one look of a map is not news", front())
        looks(MAP, APPS, times = 1)
        assertFalse(front())
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals("the crop stays the apps'", AaScreen.APPS, watch.crop.value)
        looks(MAP, APPS, times = 8)
        assertFalse("nor is Spotify presumed from the music that plays", front())
    }

    @Test
    fun `the switch off gives the crop back at once`() {
        looks(MAP, APPS)
        assertEquals(AaScreen.APPS, watch.crop.value)
        watch.barOff()
        assertEquals(AaScreen.NAV, watch.crop.value)
        looks(MAP, null)
        assertEquals(AaScreen.NAV, watch.crop.value)
    }

    @Test
    fun `a look the bar has no say in gives the crop back too`() {
        looks(MAP, APPS)
        looks(MAP, null, times = 1)
        assertEquals(AaScreen.NAV, watch.crop.value)
    }

    @Test
    fun `the crop holds the menu against the bar's apps until ten seconds after the net last saw it`() {
        looks(MENU, MENU)
        val seenAt = now
        looks(MAP, APPS, times = 9)
        assertEquals("9 s after", AaScreen.MENU, watch.crop.value)
        assertEquals("the screen is the net's, a map", AaScreen.NAV, watch.screen.value)
        looks(MAP, APPS, times = 1, step = seenAt + 9_999L - now)
        assertEquals(AaScreen.MENU, watch.crop.value)
        looks(MAP, APPS, times = 3, step = 250L)
        assertEquals(AaScreen.APPS, watch.crop.value)
    }

    @Test
    fun `the Home key counts as a sight of the menu`() {
        looks(MAP, MAP, times = 8)
        now += 20_000L
        watch.homeSent(now)
        looks(MAP, APPS, times = 8)
        assertEquals(AaScreen.MENU, watch.crop.value)
        looks(MAP, APPS, times = 4)
        assertEquals(AaScreen.APPS, watch.crop.value)
    }

    @Test
    fun `the media shortcut goes by the net's last look, not by the bar's`() {
        looks(APPS, APPS, seen = AaApp.OTHER)
        looks(MAP, APPS, times = 1)
        watch.selectSent(now, AaRail.Slot.MEDIA)
        assertTrue("lit for the net: the shortcut waits for the picture, as with no bar", watch.appsPending.value)
        watch.reset()
        looks(APPS, APPS, times = 8, seen = AaApp.OTHER)
        watch.selectSent(now, AaRail.Slot.MEDIA)
        assertFalse("the net's last look was no map: the shortcut opens Spotify, nothing to wait for", watch.appsPending.value)
    }

    @Test
    fun `the bar's watch says its own changes apart, and a reset forgets it`() {
        looks(MAP, APPS)
        assertTrue(lines.toString(), lines.any { it.startsWith("aa-screen: bar's crop: apps") })
        watch.reset()
        assertEquals(AaScreen.UNKNOWN, watch.crop.value)
        looks(MAP, null)
        assertNull(lines.lastOrNull { it.startsWith("aa-screen: bar's crop: nav") })
    }
}
