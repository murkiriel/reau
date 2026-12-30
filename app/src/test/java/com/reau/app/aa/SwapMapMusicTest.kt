package com.reau.app.aa

import com.reau.app.dash.EchoLabel
import com.reau.app.video.ScreenNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The joystick's "switch map and music" ([SwapMapMusic]): the decision from what the net sees (the map goes to the music; Spotify, the menu, another app and a
 * screen not sure all go to the map), how the screen watch's state is told in the net's words, the key a tap sends, the line it leaves in the ride log and the
 * echo it names. Nothing here needs a phone: what is in front and the log are given.
 */
class SwapMapMusicTest {
    private val navigationKey = AaCommand.Key(ServiceDiscoveryResponse.KEY_NAVIGATION)
    private val mediaKey = AaCommand.Key(ServiceDiscoveryResponse.KEY_MEDIA)

    private class Front(var screen: AaScreen = AaScreen.UNKNOWN, var app: AaApp = AaApp.UNKNOWN) {
        val lines = mutableListOf<String>()
        val swap = SwapMapMusic({ screen }, { app }, { lines += it })
    }

    // ── the decision ──

    @Test
    fun `the map goes to the music`() {
        assertEquals(SwapMapMusic.Target.MUSIC, SwapMapMusic.targetFor(ScreenNet.Screen.NAV))
    }

    @Test
    fun `Spotify, the menu, another app and a screen not sure all go to the map`() {
        for (seen in listOf(ScreenNet.Screen.SPOTIFY, ScreenNet.Screen.MENU, ScreenNet.Screen.OTHER, ScreenNet.Screen.UNSURE)) {
            assertEquals("$seen", SwapMapMusic.Target.MAP, SwapMapMusic.targetFor(seen))
        }
    }

    @Test
    fun `every screen the net can name has an answer, and only the map goes to the music`() {
        val toMusic = ScreenNet.Screen.entries.filter { SwapMapMusic.targetFor(it) == SwapMapMusic.Target.MUSIC }
        assertEquals(listOf(ScreenNet.Screen.NAV), toMusic)
    }

    @Test
    fun `the music is Android Auto's media button and the map its navigation button`() {
        assertEquals(ServiceDiscoveryResponse.KEY_MEDIA, SwapMapMusic.Target.MUSIC.keycode)
        assertEquals(ServiceDiscoveryResponse.KEY_NAVIGATION, SwapMapMusic.Target.MAP.keycode)
        assertEquals(65537, SwapMapMusic.Target.MUSIC.keycode)
        assertEquals(65538, SwapMapMusic.Target.MAP.keycode)
    }

    // ── the watch's state in the net's words ──

    @Test
    fun `the screen watch's state is told in the net's words`() {
        assertEquals(ScreenNet.Screen.NAV, SwapMapMusic.seen(AaScreen.NAV, AaApp.NONE))
        assertEquals(ScreenNet.Screen.MENU, SwapMapMusic.seen(AaScreen.MENU, AaApp.NONE))
        assertEquals(ScreenNet.Screen.SPOTIFY, SwapMapMusic.seen(AaScreen.APPS, AaApp.SPOTIFY))
        assertEquals(ScreenNet.Screen.OTHER, SwapMapMusic.seen(AaScreen.APPS, AaApp.OTHER))
        assertEquals("an app whose name is not settled yet is not the map", ScreenNet.Screen.OTHER, SwapMapMusic.seen(AaScreen.APPS, AaApp.UNKNOWN))
        assertEquals(ScreenNet.Screen.UNSURE, SwapMapMusic.seen(AaScreen.UNKNOWN, AaApp.UNKNOWN))
    }

    @Test
    fun `only the settled map screen reads as the map, whatever the app says`() {
        for (app in AaApp.entries) {
            for (screen in AaScreen.entries) {
                val toMusic = SwapMapMusic.targetFor(SwapMapMusic.seen(screen, app)) == SwapMapMusic.Target.MUSIC
                assertEquals("$screen/$app", screen == AaScreen.NAV, toMusic)
            }
        }
    }

    // ── the tap ──

    @Test
    fun `a tap on the map sends the media button and says so in the log`() {
        val front = Front(AaScreen.NAV, AaApp.NONE)
        assertEquals(mediaKey, front.swap.resolve())
        assertEquals(listOf("joystick swap: screen NAV -> music"), front.lines)
    }

    @Test
    fun `a tap on Spotify sends the navigation button and says so in the log`() {
        val front = Front(AaScreen.APPS, AaApp.SPOTIFY)
        assertEquals(navigationKey, front.swap.resolve())
        assertEquals(listOf("joystick swap: screen SPOTIFY -> map"), front.lines)
    }

    @Test
    fun `a tap on the menu, another app or a screen not known sends the navigation button`() {
        val cases = listOf(
            Triple(AaScreen.MENU, AaApp.NONE, "MENU"), Triple(AaScreen.APPS, AaApp.OTHER, "OTHER"), Triple(AaScreen.UNKNOWN, AaApp.UNKNOWN, "UNSURE"),
        )
        for ((screen, app, word) in cases) {
            val front = Front(screen, app)
            assertEquals(word, navigationKey, front.swap.resolve())
            assertEquals(word, listOf("joystick swap: screen $word -> map"), front.lines)
        }
    }

    @Test
    fun `the screen is read at the moment of each tap, not before`() {
        val front = Front(AaScreen.NAV, AaApp.NONE)
        assertEquals(mediaKey, front.swap.resolve())
        front.screen = AaScreen.APPS
        front.app = AaApp.SPOTIFY
        assertEquals(navigationKey, front.swap.resolve())
        front.screen = AaScreen.NAV
        front.app = AaApp.NONE
        assertEquals(mediaKey, front.swap.resolve())
        assertEquals(3, front.lines.size)
    }

    @Test
    fun `a tap writes one line, and the line has no name of an app or of a song`() {
        val front = Front(AaScreen.APPS, AaApp.SPOTIFY)
        front.swap.resolve()
        assertEquals(1, front.lines.size)
        // The screen the net named is a class of the net, not the app's name as Android Auto says it; the line is that and where the tap went, nothing more.
        assertTrue(front.lines.single(), Regex("""joystick swap: screen [A-Z]+ -> (music|map)""").matches(front.lines.single()))
    }

    @Test
    fun `the log line is the same words for every screen`() {
        assertEquals("joystick swap: screen NAV -> music", SwapMapMusic.logLine(ScreenNet.Screen.NAV, SwapMapMusic.Target.MUSIC))
        assertEquals("joystick swap: screen SPOTIFY -> map", SwapMapMusic.logLine(ScreenNet.Screen.SPOTIFY, SwapMapMusic.Target.MAP))
    }

    // ── the echo ──

    @Test
    fun `before any tap no target is known`() {
        assertNull(Front().swap.lastTarget)
    }

    @Test
    fun `the echo names where the tap went`() {
        val front = Front(AaScreen.NAV, AaApp.NONE)
        front.swap.resolve()
        assertEquals(SwapMapMusic.Target.MUSIC, front.swap.lastTarget)
        assertEquals(EchoLabel.SWAP_TO_MUSIC, SwapMapMusic.echoFor(EchoLabel.SWAP_MAP_MUSIC, front.swap.lastTarget))
        front.screen = AaScreen.APPS
        front.app = AaApp.OTHER
        front.swap.resolve()
        assertEquals(SwapMapMusic.Target.MAP, front.swap.lastTarget)
        assertEquals(EchoLabel.SWAP_TO_MAP, SwapMapMusic.echoFor(EchoLabel.SWAP_MAP_MUSIC, front.swap.lastTarget))
    }

    @Test
    fun `only the swap's label is changed by the target`() {
        for (label in EchoLabel.entries - EchoLabel.SWAP_MAP_MUSIC) {
            assertEquals("$label", label, SwapMapMusic.echoFor(label, SwapMapMusic.Target.MUSIC))
            assertEquals("$label", label, SwapMapMusic.echoFor(label, SwapMapMusic.Target.MAP))
        }
        assertEquals("with no target the legend's name stays", EchoLabel.SWAP_MAP_MUSIC, SwapMapMusic.echoFor(EchoLabel.SWAP_MAP_MUSIC, null))
        assertFalse(EchoLabel.SWAP_TO_MUSIC.changesSong || EchoLabel.SWAP_TO_MAP.changesSong)
    }

    // ── the map read as the menu: the tap before is remembered ─────────────────────────────────────────────

    private class Remembering(var screen: AaScreen = AaScreen.MENU, var app: AaApp = AaApp.NONE) {
        var now = 100_000L
        val lines = mutableListOf<String>()
        val swap = SwapMapMusic({ screen }, { app }, { lines += it }, { now })

        /** A tap [afterMs] after what came before: where it went. */
        fun tap(afterMs: Long): SwapMapMusic.Target? {
            now += afterMs
            swap.resolve()
            return swap.lastTarget
        }

        /** The watch says another thing [afterMs] after what came before. */
        fun reads(afterMs: Long, to: AaScreen, app: AaApp = AaApp.NONE) {
            now += afterMs
            screen = to
            this.app = app
            swap.screenChanged(SwapMapMusic.seen(to, app))
        }
    }

    private val toMap = SwapMapMusic.Target.MAP
    private val toMusic = SwapMapMusic.Target.MUSIC

    @Test
    fun `the tap after one that asked for the map goes to the music while the screen still reads as the menu`() {
        val front = Remembering()
        assertEquals(toMap, front.tap(0))
        assertEquals(toMusic, front.tap(4_000))
        assertEquals("joystick swap: screen MENU -> music (the map was already asked for)", front.lines.last())
        assertEquals(EchoLabel.SWAP_TO_MUSIC, SwapMapMusic.echoFor(EchoLabel.SWAP_MAP_MUSIC, front.swap.lastTarget))
        assertEquals("and the one after goes back", toMap, front.tap(4_000))
        assertEquals("joystick swap: screen MENU -> map", front.lines.last())
        assertEquals(toMusic, front.tap(4_000))
    }

    @Test
    fun `a tap while the picture may still be on its way repeats the one before, and counts from the first one`() {
        val front = Remembering()
        assertEquals(toMap, front.tap(0))
        assertEquals("a double tap", toMap, front.tap(300))
        assertEquals("1 ms short of the settle", toMap, front.tap(2_199))
        assertEquals("exactly the settle, from the first tap", toMusic, front.tap(1))
        assertEquals("a double tap on the music stays on the music", toMusic, front.tap(300))
        assertEquals("and counts from its own first tap", toMusic, front.tap(2_199))
        assertEquals(toMap, front.tap(1))
    }

    @Test
    fun `tapping every 2 s still reaches the music`() {
        val front = Remembering()
        assertEquals(listOf(toMap, toMap, toMusic, toMusic, toMap), List(5) { front.tap(2_000) })
    }

    @Test
    fun `an app read for sure goes to the map whatever was asked before, and a screen not sure is as the menu`() {
        for (app in listOf(AaApp.SPOTIFY, AaApp.OTHER)) {
            val front = Remembering()
            front.tap(0)
            front.reads(1_000, AaScreen.APPS, app)
            assertEquals("$app", toMap, front.tap(3_000))
            assertEquals("$app, again", toMap, front.tap(4_000))
            assertFalse(SwapMapMusic.REMEMBERED in front.lines.last())
        }
        val quick = Remembering()
        quick.tap(0)
        assertEquals(toMusic, quick.tap(3_000))
        quick.reads(1_000, AaScreen.APPS, AaApp.SPOTIFY)
        assertEquals("the music is there already: the map, at once", toMap, quick.tap(500))
        val unsure = Remembering(AaScreen.UNKNOWN)
        unsure.tap(0)
        assertEquals(toMusic, unsure.tap(3_000))
    }

    @Test
    fun `the memory lasts 30 seconds`() {
        val front = Remembering()
        front.tap(0)
        assertEquals("the last millisecond", toMusic, front.tap(30_000))
        front.swap.forgetTap()
        front.tap(0)
        assertEquals("a millisecond late", toMap, front.tap(30_001))
    }

    @Test
    fun `on the menu or on Spotify one tap goes to the map`() {
        assertEquals(toMap, Remembering(AaScreen.MENU).tap(0))
        assertEquals(toMap, Remembering(AaScreen.APPS, AaApp.SPOTIFY).tap(0))
    }

    @Test
    fun `a reading of the map ends the memory, even a moment after the tap`() {
        val front = Remembering()
        front.tap(0)
        front.reads(700, AaScreen.NAV)
        front.reads(5_000, AaScreen.MENU)
        assertEquals(toMap, front.tap(100))
        val brief = Remembering()
        brief.tap(0)
        brief.reads(700, AaScreen.NAV)
        brief.reads(500, AaScreen.MENU)
        assertEquals("the map was there for a moment, and the menu came sooner than the tap's own wait", toMap, brief.tap(3_000))
    }

    @Test
    fun `a tap that finds the map goes to the music and remembers nothing`() {
        val front = Remembering()
        front.tap(0)
        front.screen = AaScreen.NAV
        assertEquals(toMusic, front.tap(500))
        front.screen = AaScreen.MENU
        assertEquals(toMap, front.tap(3_000))
        val quick = Remembering(AaScreen.NAV)
        assertEquals(toMusic, quick.tap(0))
        quick.screen = AaScreen.MENU
        assertEquals("a quick tap does not repeat the one that found the map", toMap, quick.tap(500))
    }

    @Test
    fun `the tap's own screen coming in keeps the memory, a later change ends it`() {
        val own = Remembering(AaScreen.APPS, AaApp.SPOTIFY)
        own.tap(0)
        own.reads(1_800, AaScreen.MENU)
        assertEquals("the map opened and was read as the menu", toMusic, own.tap(8_000))
        val other = Remembering()
        other.tap(0)
        other.reads(2_500, AaScreen.UNKNOWN)
        assertEquals(toMap, other.tap(3_000))
        val edge = Remembering()
        edge.tap(0)
        edge.reads(2_499, AaScreen.UNKNOWN)
        assertEquals(toMusic, edge.tap(3_000))
    }

    @Test
    fun `the screen that comes in after a run of quick taps is the last one's, and keeps the memory`() {
        val front = Remembering(AaScreen.UNKNOWN)
        front.tap(0)
        assertEquals(toMap, front.tap(2_000))
        front.reads(1_000, AaScreen.MENU)
        assertEquals("the map opened and was read as the menu", toMusic, front.tap(4_000))
        val late = Remembering(AaScreen.UNKNOWN)
        late.tap(0)
        late.tap(2_000)
        late.reads(2_500, AaScreen.MENU)
        assertEquals(toMap, late.tap(1_000))
    }

    @Test
    fun `forgetting, for another button or a new session, leaves the next tap to the screen`() {
        val front = Remembering()
        front.tap(0)
        front.swap.forgetTap()
        assertEquals(toMap, front.tap(3_000))
    }

    @Test
    fun `the projection forgets on any other button, on a change of the link and on the screen's changes`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        assertTrue(live.contains("if (command != AaCommand.SwapMapMusic) swapMapMusic.forgetTap()"))
        assertTrue(Regex("\\{ state ->\\s+// [^\n]*\\s+swapMapMusic\\.forgetTap\\(\\)").containsMatchIn(live))
        assertTrue(live.contains(".collect { swapMapMusic.screenChanged(it) }"))
    }
}
