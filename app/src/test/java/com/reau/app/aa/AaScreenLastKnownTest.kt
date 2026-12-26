package com.reau.app.aa

import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.stream.LightScreen
import com.reau.app.stream.VideoLoop
import com.reau.app.video.PictureLook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * What the pace of the video goes by ([AaScreenWatch.lastKnown], owner, 26/12/2026): a screen not recognised counts as the last one recognised in the same Android Auto session.
 */
class AaScreenLastKnownTest {
    private val watch = AaScreens.watch

    @Before
    fun clean() = AaScreens.projectionStarting()

    @After
    fun tearDown() = AaScreens.projectionStarting()

    private fun faster() = LightScreen.wanted(watch.lastKnown)

    @Test
    fun `with no screen read yet the pace is the navigation's`() {
        assertEquals(AaScreen.UNKNOWN, watch.lastKnown)
        assertFalse(faster())
    }

    @Test
    fun `a screen not recognised right after the menu or an app keeps theirs`() {
        watch.homeSent(1_000)
        assertEquals(AaScreen.MENU, watch.lastKnown)
        watch.reset()
        assertEquals(AaScreen.UNKNOWN, watch.screen.value)
        assertEquals(AaScreen.MENU, watch.lastKnown)
        assertTrue(faster())

        watch.homeSent(2_000)
        watch.selectSent(3_000)
        watch.reset()
        assertEquals(AaScreen.APPS, watch.lastKnown)
        assertTrue(faster())
    }

    @Test
    fun `a screen not recognised right after the navigation follows the navigation`() {
        watch.homeSent(500)
        for (at in listOf(1_000L, 4_000L, 4_500L, 5_000L, 5_500L)) watch.look(PictureLook.Kind.MAP, at)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertEquals(AaScreen.NAV, watch.lastKnown)
        watch.reset()
        assertEquals(AaScreen.NAV, watch.lastKnown)
        assertFalse(faster())
    }

    @Test
    fun `the memory does not pass from one Android Auto session to the next`() {
        watch.homeSent(1_000)
        AaScreens.projection(false)
        assertEquals("the session ended", AaScreen.UNKNOWN, watch.lastKnown)
        watch.homeSent(2_000)
        AaScreens.projectionStarting()
        assertEquals("a new one starts", AaScreen.UNKNOWN, watch.lastKnown)
        assertFalse(faster())
    }

    @Test
    fun `the video loop asks by the last screen recognised`() {
        val wired = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("LightScreen.wanted(com.reau.app.aa.AaScreens.watch.lastKnown)" in wired)
    }

    @Test
    fun `the wallpaper has no Android Auto, so its stream asks nothing for a faster screen`() {
        for (pace in VideoPace.entries) {
            val rider = VideoLoop.Settings().withRider(REauSettings(videoPace = pace).sanitized(debugBuild = false))
            assertEquals("$pace", 6, rider.lightScreenFps)
            assertEquals("$pace", pace.fullFps, rider.withoutAndroidAuto().lightScreenFps)
        }
        val wired = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("if (wallpaper) video.withoutAndroidAuto() else video" in wired)
        assertEquals("the first stream, the rider's and every new one", 3, Regex("""ofThisMode\((setup\.video|riderVideo\.withRider)""").findAll(wired).count())
    }
}
