package com.reau.app.aa

import com.reau.app.stream.LightScreen
import com.reau.app.video.BarFrames
import com.reau.app.video.BarFrames.DAY_APP
import com.reau.app.video.BarFrames.DAY_MAP
import com.reau.app.video.BarFrames.frame
import com.reau.app.video.BarJudge
import com.reau.app.video.LookAudit
import com.reau.app.video.PictureLook
import com.reau.app.video.ScreenNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the readers of the screen (the joystick's map and music button, the music mode, the light screen's pace) and the crop get from each of the three
 * answers of the bar, from pixels, by the compositor's own path: [BarJudge.look], then [BarJudge.tell].
 */
class BarNetConsumersTest {
    private var now = 1_000L
    private val watch = AaScreenWatch { }
    /** What the bar's net answers in the tests of its branch. */
    private var named = ScreenNet.Screen.UNSURE
    private val judge = BarJudge({ }, { now }).apply { on = true }
    private val injected = BarJudge({ }, { now }, { _, into ->
        into.screen = named
        into.best = named
        into.confidence = 0.95f
        when (named) {
            ScreenNet.Screen.NAV -> PictureLook.Kind.MAP
            ScreenNet.Screen.MENU -> PictureLook.Kind.MENU
            ScreenNet.Screen.UNSURE -> PictureLook.Kind.UNSURE
            else -> PictureLook.Kind.APPS
        }
    }).apply { on = true }
    private val result = ScreenNet.Result()
    private val swap = SwapMapMusic({ watch.screen.value }, { watch.app.value }, { })
    private val music = MusicMode()
    private val playing = MediaNow(playing = true, source = "Spotify")

    private fun look(rgba: ByteArray, times: Int, by: BarJudge = judge) = repeat(times) {
        now += 1_000L
        val kind = by.look(rgba, 800, 480, result)
        by.tell(watch, kind, now, AaApp.of(result.screen), watch.epoch)
    }

    private fun musicOn(): Boolean {
        music.update(watch.screen.value, watch.app.value, playing, now)
        return music.active(now)
    }

    private fun swapsTo() = (swap.resolve() as AaCommand.Key).keycode

    /** Every screen's pixels beside the bar, so that the colour of the bar alone tells the looks apart. */
    private fun others() = listOf(BarFrames.busy(), stripes(), grid())

    private fun stripes() = BarFrames.busy().also { px -> for (y in 0 until 40) for (x in 0 until 64) BarFrames.put(px, x, y, if (y % 6 < 2) 0xE0E0E0 else 0x121212) }

    private fun grid() = BarFrames.busy().also { px -> for (y in 0 until 40) for (x in 0 until 64) BarFrames.put(px, x, y, if (x % 8 in 2..5 && y % 8 in 2..5) 0xF0F0F0 else 0) }

    @Test
    fun `with the bar saying map, the screen, the crop, the joystick, the music and the pace are the map's, whatever the picture`() {
        for (picture in others()) {
            watch.reset()
            look(frame(DAY_MAP, picture = picture), 8)
            assertEquals(AaScreen.NAV, watch.screen.value)
            assertEquals(AaScreen.NAV, watch.crop.value)
            assertEquals(AaApp.NONE, watch.app.value)
            assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
            assertFalse(musicOn())
            assertFalse(LightScreen.wanted(watch.screen.value))
        }
    }

    @Test
    fun `from an app, the bar's map brings everything back in two looks`() {
        look(frame(DAY_APP), 8)
        assertEquals(AaScreen.APPS, watch.crop.value)
        look(frame(DAY_MAP), 2)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(AaScreen.NAV, watch.crop.value)
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, swapsTo())
    }

    private class Want(val named: ScreenNet.Screen, val screen: AaScreen, val crop: AaScreen, val swaps: Int, val music: Boolean)

    @Test
    fun `with the bar saying not a map, the screen is never the map's, and the crop leaves the map`() {
        val navigation = ServiceDiscoveryResponse.KEY_NAVIGATION
        val media = ServiceDiscoveryResponse.KEY_MEDIA
        val cases = listOf(
            Want(ScreenNet.Screen.MENU, AaScreen.MENU, AaScreen.MENU, navigation, false),
            Want(ScreenNet.Screen.SPOTIFY, AaScreen.APPS, AaScreen.APPS, navigation, true),
            Want(ScreenNet.Screen.OTHER, AaScreen.APPS, AaScreen.APPS, navigation, false),
            // Not sure, a map of its included: the screen stays what it was, and the crop goes to the apps on the bar's word.
            Want(ScreenNet.Screen.UNSURE, AaScreen.NAV, AaScreen.APPS, media, false),
            Want(ScreenNet.Screen.NAV, AaScreen.NAV, AaScreen.APPS, media, false),
        )
        for (want in cases) {
            watch.reset()
            look(frame(DAY_MAP), 8, injected)
            named = want.named
            look(frame(DAY_APP), 12, injected)
            val name = "the net says ${want.named}"
            assertEquals(name, want.screen, watch.screen.value)
            assertEquals(name, want.crop, watch.crop.value)
            assertEquals(name, want.swaps, swapsTo())
            assertEquals(name, want.music, musicOn())
        }
    }

    @Test
    fun `with the bar not recognised, everything is as the net of before reads it`() {
        for (picture in others()) {
            val rgba = frame(0x808080, picture = picture)
            val alone = AaScreenWatch { }
            val before = ScreenNet.Result()
            var at = 1_000L
            repeat(8) {
                at += 1_000L
                alone.look(PictureLook.of(rgba, 64, 40, before), at, AaApp.of(before.screen))
            }
            watch.reset()
            look(rgba, 8)
            assertEquals(alone.screen.value, watch.screen.value)
            assertEquals(alone.app.value, watch.app.value)
            assertEquals(alone.screen.value, watch.crop.value)
        }
    }

    @Test
    fun `the pace of a light screen never passes the dash's six`() {
        for (base in 1..com.reau.app.dash.DashConfig.PROFILE_FULL_FPS) assertTrue(LightScreen.fps(base, 30) <= 6)
    }

    @Test
    fun `the ride log's audit says which reading decided, only while the bar has a say`() {
        fun line() = LookAudit().line(judge.look(frame(DAY_MAP), 800, 480, result), result.confidence, now, null, judge.reader.label)
        assertEquals("picture look: MAP p=1.000 (was nothing, read by the side bar)", line())
        judge.on = false
        assertFalse("read by" in line().orEmpty())
    }
}
