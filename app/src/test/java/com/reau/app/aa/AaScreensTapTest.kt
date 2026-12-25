package com.reau.app.aa

import com.reau.app.video.PictureLook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a tap on the phone's screen does to the process's screen watch ([AaScreens.tapSent]): where it lands on Android Auto's video decides. */
class AaScreensTapTest {
    @After
    fun tearDown() = AaScreens.watch.reset()

    /** An app (Spotify) shown, with [look] as the last look of the picture; the session's first moments are over. */
    private fun spotifyShown(look: PictureLook.Kind? = PictureLook.Kind.MAP): AaScreenWatch {
        val watch = AaScreens.watch
        watch.reset()
        watch.look(PictureLook.Kind.APPS, 1_000)
        for (t in listOf(4_000L, 4_500L, 5_000L)) watch.look(PictureLook.Kind.APPS, t)
        assertEquals(AaScreen.APPS, watch.screen.value)
        look?.let { watch.look(it, 9_500) }
        return watch
    }

    @Test
    fun `a tap on a shortcut of the side bar with an app in front waits, and the picture says the map when it comes`() {
        for (y in listOf(198, 275)) {
            val watch = spotifyShown()
            AaScreens.tapSent(45, y, nowMs = 10_000)
            assertNull("$y", watch.look(PictureLook.Kind.MAP, 10_100))
            assertEquals("$y", AaScreen.NAV, watch.look(PictureLook.Kind.MAP, 10_350))
        }
    }

    @Test
    fun `the media shortcut after a dark picture does not arm the picture, the navigation one does`() {
        val media = spotifyShown(look = PictureLook.Kind.APPS)
        AaScreens.tapSent(45, 275, nowMs = 10_000)
        // not armed: a map seen at once still needs its two looks, but the dark looks are not held back by a settle
        assertNull(media.look(PictureLook.Kind.APPS, 10_100))
        assertEquals(AaScreen.APPS, media.screen.value)
        val navigation = spotifyShown(look = PictureLook.Kind.APPS)
        AaScreens.tapSent(45, 198, nowMs = 10_000)
        navigation.look(PictureLook.Kind.MAP, 10_100)
        assertEquals(AaScreen.NAV, navigation.look(PictureLook.Kind.MAP, 10_350))
    }

    @Test
    fun `a tap on the picture, on the microphone, on the grid's button or on the old bar at the right does not wait`() {
        for ((x, y) in listOf(400 to 200, 45 to 352, 45 to 430, 755 to 198, 755 to 275)) {
            val watch = spotifyShown()
            AaScreens.tapSent(x, y, nowMs = 10_000)
            assertEquals("$x,$y", AaScreen.APPS, watch.screen.value)
            // Nothing waits: the menu seen three times right after the tap is taken (a wait of the side bar's would hold the looks back 800 ms).
            for (t in listOf(10_100L, 10_200L, 10_300L)) watch.look(PictureLook.Kind.MENU, t)
            assertEquals("$x,$y", AaScreen.MENU, watch.screen.value)
        }
    }

    /** Whether a tap at ([x], [y]) with Spotify in front was taken as one on a shortcut of the side bar; [side] is what a look of the picture saw of the bar before it. */
    private fun shortcut(x: Int, y: Int, vararg side: Boolean?): Boolean {
        val watch = spotifyShown(look = null)
        side.forEachIndexed { i, atRight -> watch.look(PictureLook.Kind.UNSURE, 9_000L + i, atRight = atRight) }
        // The media shortcut goes by the last look: a lit picture (Spotify's), one look of which changes no screen.
        watch.look(PictureLook.Kind.MAP, 9_500)
        AaScreens.tapSent(x, y, nowMs = 10_000)
        return watch.appsPending.value
    }

    @Test
    fun `with the bar seen at the right, the shortcuts are there and the left edge is picture`() {
        for (y in listOf(191, 273)) {
            assertTrue("right $y", shortcut(750, y, true))
            assertFalse("left $y", shortcut(45, y, true))
        }
    }

    @Test
    fun `with the bar seen at the left, or not seen yet, the shortcuts are at the left`() {
        for (y in listOf(198, 275)) {
            for (side in listOf(false, null)) {
                assertTrue("$side left $y", shortcut(45, y, side))
                assertFalse("$side right $y", shortcut(755, y, side))
            }
        }
    }

    @Test
    fun `a look that does not recognise the bar keeps the side, and one at the other side changes it`() {
        assertTrue(shortcut(750, 191, true, null))
        assertFalse(shortcut(45, 198, true, null))
        assertTrue(shortcut(45, 198, true, false))
        assertFalse(shortcut(750, 191, true, false))
        assertTrue(shortcut(750, 191, false, true))
    }

    @Test
    fun `the side is forgotten with the session, with the bar switched off, and a look of before the session says nothing`() {
        val watch = AaScreens.watch
        for (forget in listOf<() -> Unit>({ AaScreens.projection(false) }, { AaScreens.projectionStarting() }, { watch.barOff() })) {
            watch.look(PictureLook.Kind.MAP, 9_000, atRight = true)
            assertEquals(true, watch.barAtRight)
            forget()
            assertNull(watch.barAtRight)
        }
        watch.look(PictureLook.Kind.MAP, 9_000, since = watch.epoch - 1, atRight = true)
        assertNull(watch.barAtRight)
    }

    @Test
    fun `a tap in the menu is a select wherever it lands`() {
        AaScreens.watch.reset()
        AaScreens.watch.homeSent()
        assertEquals(AaScreen.MENU, AaScreens.watch.screen.value)
        AaScreens.tapSent(400, 200, nowMs = 10_000)
        assertEquals(AaScreen.APPS, AaScreens.watch.screen.value)
    }
}
