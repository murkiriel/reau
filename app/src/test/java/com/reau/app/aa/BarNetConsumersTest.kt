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
    private val judge = BarJudge({ }) { now }.apply { on = true }
    private val result = ScreenNet.Result()
    private val swap = SwapMapMusic({ watch.screen.value }, { watch.app.value }, { })
    private val music = MusicMode()
    private val playing = MediaNow(playing = true, source = "Spotify")

    private fun look(rgba: ByteArray, times: Int) = repeat(times) {
        now += 1_000L
        val kind = judge.look(rgba, 800, 480, result)
        judge.tell(watch, kind, now, AaApp.of(result.screen), watch.epoch)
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

    @Test
    fun `with the bar saying not a map, the screen is never the map's, and the crop leaves the map`() {
        for (picture in others()) {
            watch.reset()
            look(frame(DAY_MAP), 8)
            val rgba = frame(DAY_APP, picture = picture)
            look(rgba, 12)
            assertEquals(BarJudge.Reader.BAR_NET, judge.reader)
            assertTrue("the crop", watch.crop.value == AaScreen.APPS || watch.crop.value == AaScreen.MENU)
            // The screen: what the bar's net names, or, not sure (a map of its included), what it was.
            val expected = when (result.screen) {
                ScreenNet.Screen.MENU -> AaScreen.MENU
                ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.OTHER -> AaScreen.APPS
                ScreenNet.Screen.UNSURE -> AaScreen.NAV
                ScreenNet.Screen.NAV -> error("a map with the bar saying not a map")
            }
            assertEquals(expected, watch.screen.value)
            assertEquals(if (expected == AaScreen.NAV) ServiceDiscoveryResponse.KEY_MEDIA else ServiceDiscoveryResponse.KEY_NAVIGATION, swapsTo())
            assertEquals(result.screen == ScreenNet.Screen.SPOTIFY, musicOn())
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
