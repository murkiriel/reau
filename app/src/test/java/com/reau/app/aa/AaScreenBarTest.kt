package com.reau.app.aa

import com.reau.app.video.PictureLook
import org.junit.Assert.assertEquals
import org.junit.Test

/** A look that is an app's on the side bar's word alone ([com.reau.app.video.BarJudge.appsByBar]): the bar does not tell the menu from an app. */
class AaScreenBarTest {
    private val watch = AaScreenWatch { }
    private var now = 1L

    private fun looks(kind: PictureLook.Kind, byBar: Boolean, times: Int = 4) = repeat(times) {
        now += 1_000L
        watch.look(kind, now, appsByBar = byBar)
    }

    @Test
    fun `over the menu it says nothing`() {
        looks(PictureLook.Kind.MENU, byBar = false, times = 8)
        looks(PictureLook.Kind.APPS, byBar = true, times = 8)
        assertEquals(AaScreen.MENU, watch.screen.value)
        looks(PictureLook.Kind.APPS, byBar = false)
        assertEquals("the net's own app does leave the menu", AaScreen.APPS, watch.screen.value)
    }

    @Test
    fun `over the map it takes the apps' screen, and the menu that the net then sees still counts`() {
        looks(PictureLook.Kind.MAP, byBar = false, times = 8)
        looks(PictureLook.Kind.APPS, byBar = true)
        assertEquals(AaScreen.APPS, watch.screen.value)
        looks(PictureLook.Kind.MENU, byBar = false)
        assertEquals(AaScreen.MENU, watch.screen.value)
        looks(PictureLook.Kind.MAP, byBar = false)
        assertEquals(AaScreen.NAV, watch.screen.value)
    }
}
