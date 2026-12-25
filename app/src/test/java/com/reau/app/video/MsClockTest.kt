package com.reau.app.video

import com.reau.app.data.KeystoreBackedPrefsTest
import com.reau.app.service.LiveTuning
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import java.io.File
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The millisecond clock that measures the delay ([MsClock]): a debug build's only, off by default, one time source for the dash's video and for the phone. */
class MsClockTest {
    private val main = "src/main/java/com/reau/app"
    private fun source(path: String) = File("$main/$path").readText()
    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun `it is off by default, in the settings, in a stored file and in the compositor`() {
        assertFalse(REauSettings().msClock)
        assertFalse(SettingsStore(KeystoreBackedPrefsTest.FakePrefs()).load().msClock)
        assertFalse(REauSettings().overlay.clock.on)
        assertFalse(StatsOverlay().clock.on)
        assertFalse(MsClockLayer({ _, _ -> }, {}).look.on)
    }

    @Test
    fun `the rider's choice, place and size are stored and, in a debug build, drawn`() {
        val prefs = KeystoreBackedPrefsTest.FakePrefs()
        val chosen = REauSettings(msClock = true, msClockX = 100, msClockY = 150, msClockSize = 40)
        SettingsStore(prefs).save(chosen)
        assertEquals(true, prefs.map["ms_clock"])
        val read = SettingsStore(prefs).load()
        assertEquals(com.reau.app.BuildConfig.DEBUG, read.msClock)
        assertEquals(listOf(100, 150, 40), listOf(read.msClockX, read.msClockY, read.msClockSize))
        assertTrue(chosen.msClockInUse(debugBuild = true))
        assertTrue(chosen.sanitized(debugBuild = true).msClock)
        assertEquals(MsClockOverlay(com.reau.app.BuildConfig.DEBUG, 100, 150, 40), chosen.overlay.clock)
        val wild = REauSettings(msClockX = -5, msClockY = 9_000, msClockSize = 1).sanitized()
        assertEquals(listOf(0, DashGlass.FRAME_H, 10), listOf(wild.msClockX, wild.msClockY, wild.msClockSize))
    }

    @Test
    fun `a release never draws it, whatever is stored`() {
        assertFalse(REauSettings(msClock = true).msClockInUse(debugBuild = false))
        assertFalse(REauSettings(msClock = true).sanitized(debugBuild = false).msClock)
        assertTrue("the video's overlay takes the build's answer, not the stored one",
            "MsClockOverlay(msClockInUse(), msClockX, msClockY, msClockSize)" in source("settings/REauSettings.kt"))
        assertTrue("if (!debugBuild) return" in source("ui/MsClockSection.kt"))
    }

    @Test
    fun `the switch is on the Android Auto screen with the two other texts, and not in Depuração`() {
        val block = source("ui/FitPanel.kt").substringAfter("if (com.reau.app.BuildConfig.DEBUG) {\n").substringBefore("FpsTestCardSection(s, change)")
        for (row in listOf("MsClockSection", "StatsSection", "ButtonSection")) assertTrue(block, "$row(s, change)" in block)
        assertFalse("msClock" in source("ui/SettingsDebug.kt"))
        val section = source("ui/MsClockSection.kt")
        assertTrue("change(s.copy(msClock = it))" in section && "\"ms_clock\"" in section)
        for (folder in listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("ms_clock_title", "ms_clock")) assertTrue("$folder/$name", Regex("""<string name="$name">[^<]+</string>""").containsMatchIn(xml))
        }
    }

    @Test
    fun `the time is written as hours, minutes, seconds and milliseconds, with the zeros`() {
        assertEquals("00:00:00.000", MsClock.text(0L, utc))
        assertEquals("01:02:03.004", MsClock.text(3_723_004L, utc))
        assertEquals("23:59:59.999", MsClock.text(86_399_999L, utc))
        assertEquals("00:00:00.001", MsClock.text(86_400_001L, utc))
        assertEquals("21:00:00.050", MsClock.text(50L, TimeZone.getTimeZone("GMT-03:00")))
    }

    @Test
    fun `off, a frame reads no time and draws nothing`() {
        var reads = 0
        var paints = 0
        var drops = 0
        val layer = MsClockLayer({ _, _ -> paints++ }, { drops++ }) { reads++; 0L }
        repeat(3) { layer.draw() }
        assertNull("off to off says nothing", layer.set(MsClockOverlay(x = 7)))
        layer.draw()
        assertEquals(listOf(0, 0, 0), listOf(reads, paints, drops))
    }

    @Test
    fun `on, each frame carries the time it is drawn at, at the chosen place, and off again stops it`() {
        var at = 1_000L
        val painted = mutableListOf<Pair<String, MsClockOverlay>>()
        var drops = 0
        val layer = MsClockLayer({ text, look -> painted += text to look }, { drops++ }) { at }
        val first = MsClockOverlay(on = true)
        val moved = first.copy(x = 10, size = 40)
        assertEquals("compositor: millisecond clock on", layer.set(first))
        layer.draw()
        at = 1_250L
        assertNull("a new place is not a new switch", layer.set(moved))
        layer.draw() // a repeated frame: a new time
        assertEquals(listOf(MsClock.text(1_000L) to first, MsClock.text(1_250L) to moved), painted)
        assertEquals("compositor: millisecond clock off", layer.set(moved.copy(on = false)))
        layer.draw()
        assertEquals(2, painted.size)
        assertEquals(1, drops)
    }

    @Test
    fun `a clock that fails to draw goes off, says so once and never stops the frame`() {
        var tries = 0
        var drops = 0
        val failures = mutableListOf<String?>()
        val layer = MsClockLayer({ _, _ -> tries++; error("no memory") }, { drops++ }, { failures += it.message }) { 0L }
        layer.set(MsClockOverlay(on = true))
        repeat(3) { layer.draw() }
        assertFalse(layer.look.on)
        assertEquals(listOf(1, 1), listOf(tries, drops))
        assertEquals(listOf<String?>("no memory"), failures)
    }

    @Test
    fun `the switch, the place and the size reach the running video, and nothing else is restarted`() {
        val on = REauSettings(msClock = true)
        val step = setOf(LiveTuning.Step.STATS_OVERLAY)
        assertEquals(step, LiveTuning.steps(REauSettings(), on))
        assertEquals(step, LiveTuning.steps(on, REauSettings()))
        for (moved in listOf(on.copy(msClockX = 10), on.copy(msClockY = 10), on.copy(msClockSize = 40))) assertEquals(step, LiveTuning.steps(on, moved))
    }

    @Test
    fun `the dash's video and the phone use the same source, format and ink`() {
        assertTrue("private val time: () -> Long = MsClock::now" in source("video/MsClock.kt"))
        assertTrue("paint(MsClock.text(time()), look)" in source("video/MsClock.kt"))
        assertFalse("the ink's layer keeps the default source", "time =" in source("video/MsClockInk.kt"))
        val phone = source("ui/components/MsClockPreview.kt")
        assertTrue("every frame of the phone, not only the first", "while (true) withFrameMillis { text = MsClock.text(MsClock.now()) }" in phone)
        assertTrue("MsClockInk.draw(" in phone)
        assertTrue("if (stats?.clock?.on == true) MsClockPreview(mask.takeUnless { full }" in source("ui/AndroidAutoScreen.kt"))
    }

    @Test
    fun `the compositor stamps every frame of the dash, over everything, and nothing the classifier reads`() {
        val compositor = source("video/DashCompositor.kt")
        val frame = compositor.substringAfter("private fun drawAndPost(").substringBefore("private val webIdle")
        assertEquals(1, Regex("""msClock\.draw\(\)""").findAll(compositor).count())
        assertTrue("after both kinds of frame, before the post", frame.indexOf("drawNotices()") < frame.indexOf("msClock.draw()"))
        assertTrue(frame.indexOf("msClock.draw()") < frame.indexOf("gl.post(stampMs)"))
        assertTrue("outside the two branches", "\n        msClock.draw()\n" in frame)
        assertTrue("msClock.set(overlay.clock)?.let(log)" in compositor)
        val gl = source("video/CompositorGl.kt")
        val look = gl.substringAfter("fun look(): ByteArray?").substringBefore("fun latch()")
        assertFalse(look, "Clock" in look)
        assertFalse("a texture made with the others would change the GL of a build with the clock off", "clockTexture" in gl.substringAfter("private fun initOverlay()").substringBefore("fun drawOverlay("))
    }

    @Test
    fun `at the default places the three texts do not overlap, and the clock is well inside the round glass`() {
        val (width, height) = MsClockOverlay.box(MsClockOverlay.DEFAULT_SIZE)
        val box = RectPx(MsClockOverlay.DEFAULT_X, MsClockOverlay.DEFAULT_Y, width, height)
        assertEquals(1.0, DashGlass.visibleFraction(box), 0.0)
        assertTrue(box.x >= 100 && DashGlass.FRAME_W - box.right >= 100 && DashGlass.FRAME_H - box.bottom >= 30)
        // Three lines each (the stats text's; a press and two lines of what it did), the last two at 0.7 of the letters, as the phone's bold face lays them (2400/2048 of
        // the letters a line), and the border. The ink itself needs Android.
        val statsBottom = StatsOverlay.DEFAULT_Y + StatsOverlay.DEFAULT_SIZE * (1 + 2 * 0.7) * 1.172 + 10
        val buttonBottom = ButtonOverlay.DEFAULT_Y + ButtonOverlay.DEFAULT_SIZE * (1 + 2 * 0.7) * 1.172 + 12
        assertTrue("stats ends at $statsBottom", ButtonOverlay.DEFAULT_Y >= statsBottom)
        assertTrue("button ends at $buttonBottom", box.y >= buttonBottom)
    }

    @Test
    fun `at the default place the clock ends where the picture stuck badge begins`() {
        // The badge's box is its ink's (StaleBadgeInk, which needs Android): letters of 20 in the phone's bold face, 6 above and below, 10 over the frame's bottom edge.
        val badge = source("video/StaleBadgeInk.kt")
        for (line in listOf("LETTERS = 20f", "PAD_Y = 6f", "BOTTOM_GAP = 10")) assertTrue(line, "private const val $line" in badge)
        val badgeTop = DashGlass.FRAME_H - kotlin.math.ceil(20 * 1.172 + 2 * 6).toInt() - 10
        val clockBottom = MsClockOverlay.DEFAULT_Y + MsClockOverlay.box(MsClockOverlay.DEFAULT_SIZE).second
        assertTrue("the clock ends at $clockBottom, the badge begins at $badgeTop", clockBottom <= badgeTop)
    }
}
