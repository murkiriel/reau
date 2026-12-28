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
 * What the pace of the video goes by ([AaScreenWatch.screen], owner, 26/12/2026): a screen not recognised counts as the last one recognised in the same Android Auto session.
 */
class AaScreenLastKnownTest {
    private val watch = AaScreens.watch

    @Before
    fun clean() = AaScreens.projectionStarting()

    @After
    fun tearDown() = AaScreens.projectionStarting()

    private fun faster() = LightScreen.wanted(watch.screen.value)

    /** For 20 s from [fromMs] on, the net is sure of nothing in the picture. */
    private fun notRecognised(fromMs: Long) = (fromMs..fromMs + 20_000 step 500).forEach { watch.look(PictureLook.Kind.UNSURE, it) }

    @Test
    fun `with no screen read yet the pace is the navigation's`() {
        notRecognised(1_000)
        assertEquals(AaScreen.UNKNOWN, watch.screen.value)
        assertFalse(faster())
    }

    @Test
    fun `a screen not recognised right after the menu or an app keeps theirs`() {
        watch.homeSent(1_000)
        notRecognised(1_500)
        assertEquals(AaScreen.MENU, watch.screen.value)
        assertTrue(faster())

        watch.selectSent(30_000)
        notRecognised(30_500)
        assertEquals(AaScreen.APPS, watch.screen.value)
        assertTrue(faster())
    }

    @Test
    fun `a screen not recognised right after the navigation follows the navigation`() {
        watch.homeSent(500)
        for (at in listOf(1_000L, 4_000L, 4_500L, 5_000L, 5_500L)) watch.look(PictureLook.Kind.MAP, at)
        assertEquals(AaScreen.NAV, watch.screen.value)
        notRecognised(6_000)
        assertEquals(AaScreen.NAV, watch.screen.value)
        assertFalse(faster())
    }

    @Test
    fun `the memory does not pass from one Android Auto session to the next`() {
        for (over in listOf({ AaScreens.projection(false) }, { AaScreens.projectionStarting() })) {
            watch.homeSent(1_000)
            assertTrue(faster())
            over()
            assertFalse(faster())
        }
    }

    @Test
    fun `the video loop asks by the last screen recognised`() {
        val wired = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue("LightScreen.wanted(com.reau.app.aa.AaScreens.watch.screen.value)" in wired)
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
