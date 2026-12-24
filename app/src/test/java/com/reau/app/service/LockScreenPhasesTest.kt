package com.reau.app.service

import com.reau.app.service.ScreenLock.Look
import com.reau.app.ui.ScreenLockMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The looks of the lock screen by the time since the screen was lit (0.4.1, the owner's decision of 01/12/2026): as the phone has it for 5 s, the texts and the card faded from then
 * (the brightness still the phone's own, the thumb and the track in their full colour), a touch anywhere lights it again in the 5 s after the fade and only a touch on the track
 * after that, absolute black with the brightness at the minimum at 30 s, and every light begins all the times again. Pure, with the clock handed in.
 */
class LockScreenPhasesTest {
    private fun source(path: String) = java.io.File("src/main/java/com/reau/app/$path").readText()
    private fun String.between(start: String, end: String): String {
        val from = indexOf(start)
        assertTrue("`$start` is in the text", from >= 0)
        val to = indexOf(end, from + start.length)
        assertTrue("`$end` comes after it", to >= 0)
        return substring(from, to)
    }

    private val locked = 1_000_000L
    private fun rule() = ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, locked)
    private fun ScreenLock.BrightnessRule.lookAfter(after: Long, dark: Boolean = false) = look(locked + after, dark)

    @Test
    fun `the times are 5 s to the fade, 5 s of free touch after it, and 30 s to the black`() {
        assertEquals(5_000L, ScreenLockMode.DIM_AFTER_MS)
        assertEquals(5_000L, ScreenLock.FREE_TOUCH_MS)
        assertEquals(30_000L, ScreenLock.BLACKOUT_AFTER_MS)
    }

    @Test
    fun `from the lock it is as the phone has it for 5 s, faded after, black from 30 s`() {
        val rule = rule()
        assertEquals(Look.NORMAL, rule.lookAfter(0L))
        assertEquals(Look.NORMAL, rule.lookAfter(4_999L))
        assertEquals(Look.FADED, rule.lookAfter(5_000L))
        assertEquals(Look.FADED, rule.lookAfter(10_000L))
        assertEquals(Look.FADED, rule.lookAfter(29_999L))
        assertEquals(Look.BLACK, rule.lookAfter(30_000L))
        assertEquals(Look.BLACK, rule.lookAfter(600_000L))
        assertEquals(5_000L, rule.msUntilFade(locked))
        assertEquals(30_000L, rule.msUntilBlack(locked))
        assertEquals(25_000L, rule.msUntilBlack(locked + 5_000L))
        assertEquals(0L, rule.msUntilBlack(locked + 31_000L))
    }

    @Test
    fun `at 5 s the texts fade with the brightness still the phone's own, and the brightness goes to the minimum only at 30 s with the black`() {
        val rule = rule()
        assertFalse("4.999 s", rule.faded(locked + 4_999L, screenDark = false))
        assertTrue("5 s: the texts and the card fade", rule.faded(locked + 5_000L, screenDark = false))
        assertFalse("5 s: the brightness is not touched", rule.dimmed(locked + 5_000L))
        assertFalse("10 s", rule.dimmed(locked + 10_000L))
        assertFalse("29.999 s: faded, and still the phone's own brightness", rule.dimmed(locked + 29_999L))
        assertTrue(rule.faded(locked + 29_999L, screenDark = false))
        assertFalse("not black yet", rule.black(locked + 29_999L, screenDark = false))
        assertTrue(rule.black(locked + 30_000L, screenDark = false))
        assertTrue("30 s: black, and now the brightness is at the minimum", rule.dimmed(locked + 30_000L))
        assertTrue(rule.faded(locked + 30_000L, screenDark = false))
        assertEquals("black and the brightness at the minimum come at the same moment", rule.msUntilBlack(locked), ScreenLock.BLACKOUT_AFTER_MS)
    }

    @Test
    fun `the thumb and the track are in their full colour, with the window's own brightness, from the lock until the black`() {
        val screen = java.io.File("src/main/java/com/reau/app/ui/ScreenLockScreen.kt").readText()
        val track = screen.substringAfter("private fun SlideTrack(").substringBefore("private val THUMB = ")
        assertTrue("full ivory, drawn the same in every look", "internal val LockThumb = Marfim\n" in screen && ".background(LockThumb)" in track && ".border(TRACK_OUTLINE, LockTrack, CircleShape)" in track)
        assertFalse("nothing of the track reads the fade", "faded" in track || "LockInkFaded" in track)
        val effect = screen.substringAfter("LaunchedEffect(touches) {").substringBefore("val lit = mode.litCount")
        assertEquals("the brightness is lowered in one place only, with the black", 1, Regex("""mode\.dim\(true\)""").findAll(screen).count())
        assertTrue(effect.indexOf("delay(rule.msUntilBlack(") in 0 until effect.indexOf("mode.dim(true)"))
        assertTrue("the black layer is the only thing that hides the track", "BlackOut(black && !noticeUp)" in screen)
    }

    @Test
    fun `in the 5 s after the fade a touch anywhere lights the screen and begins all the times again`() {
        val rule = rule()
        assertFalse("before the fade there is nothing to bring back", rule.touchAnywhere(locked + 4_999L, screenDark = false))
        assertEquals("and it does not begin the times again", Look.FADED, rule.lookAfter(5_000L))
        assertTrue(rule.freeTouch(locked + 5_000L, screenDark = false))
        assertTrue(rule.freeTouch(locked + 9_999L, screenDark = false))
        assertFalse("10 s: the window is closed", rule.freeTouch(locked + 10_000L, screenDark = false))
        assertTrue("a touch at 7 s", rule.touchAnywhere(locked + 7_000L, screenDark = false))
        assertEquals(Look.NORMAL, rule.lookAfter(7_000L))
        assertEquals(Look.NORMAL, rule.lookAfter(11_999L))
        assertEquals("5 s after that touch", Look.FADED, rule.lookAfter(12_000L))
        assertEquals("30 s after that touch", Look.BLACK, rule.lookAfter(37_000L))
    }

    @Test
    fun `after the free 5 s a touch anywhere does nothing and only a touch on the track lights the screen`() {
        val rule = rule()
        assertFalse(rule.touchAnywhere(locked + 10_000L, screenDark = false))
        assertEquals("still faded", Look.FADED, rule.lookAfter(10_000L))
        assertFalse(rule.touchAnywhere(locked + 20_000L, screenDark = false))
        assertEquals("a touch outside the track is not told to the rule, so it stays faded", Look.FADED, rule.lookAfter(20_000L))
        rule.touch(locked + 21_000L) // on the track
        assertEquals(Look.NORMAL, rule.lookAfter(21_000L))
        assertEquals(Look.FADED, rule.lookAfter(26_000L))
    }

    @Test
    fun `at 30 s the screen is black and only a touch on the track's strip lights it, and then the times begin again`() {
        val rule = rule()
        assertFalse("anywhere else", rule.touchAnywhere(locked + 30_000L, screenDark = false))
        assertFalse(rule.touchAnywhere(locked + 31_000L, screenDark = false))
        assertEquals(Look.BLACK, rule.lookAfter(31_000L))
        assertEquals(Look.BLACK, rule.lookAfter(32_000L))
        rule.touch(locked + 40_000L) // the strip where the track is, though it cannot be seen
        assertEquals(Look.NORMAL, rule.lookAfter(40_000L))
        assertEquals(Look.FADED, rule.lookAfter(45_000L))
        assertTrue("and the free 5 s are back", rule.freeTouch(locked + 46_000L, screenDark = false))
        assertEquals("black again 30 s after the light", Look.BLACK, rule.lookAfter(70_000L))
    }

    @Test
    fun `a drag that goes on keeps the screen lit, so the thumb that unlocks is seen the whole way`() {
        val rule = rule()
        rule.touch(locked + 31_000L)
        var now = locked + 31_000L
        while (now < locked + 90_000L) {
            now += 100L
            rule.move(now)
            assertEquals("a drag of ${(now - locked - 31_000L) / 1_000} s", Look.NORMAL, rule.look(now, false))
        }
        assertEquals("let go, it is faded 5 s after the last move", Look.FADED, rule.look(now + 5_000L, false))
    }

    @Test
    fun `lit out of a pocket or back in front the times begin again`() {
        val rule = rule()
        assertEquals(Look.BLACK, rule.lookAfter(40_000L))
        assertTrue(rule.dimmed(locked + 40_000L))
        rule.lit(locked + 40_000L)
        assertFalse("the brightness is the phone's own again", rule.dimmed(locked + 40_000L))
        assertEquals(Look.NORMAL, rule.lookAfter(40_000L))
        assertEquals(Look.NORMAL, rule.lookAfter(44_999L))
        assertEquals(Look.FADED, rule.lookAfter(45_000L))
        assertEquals(Look.BLACK, rule.lookAfter(70_000L))
    }

    @Test
    fun `with the screen dark in a pocket there is nothing to fade or to black, and no touch is free, what the sensors say stands`() {
        val rule = rule()
        assertEquals(Look.NORMAL, rule.lookAfter(60_000L, dark = true))
        assertFalse(rule.faded(locked + 60_000L, screenDark = true))
        assertFalse(rule.black(locked + 60_000L, screenDark = true))
        assertFalse(rule.freeTouch(locked + 6_000L, screenDark = true))
        assertFalse(rule.touchAnywhere(locked + 6_000L, screenDark = true))
        // Out of the pocket it is as the times say.
        assertEquals(Look.BLACK, rule.lookAfter(60_000L, dark = false))
        rule.lit(locked + 60_000L)
        assertEquals(Look.NORMAL, rule.lookAfter(60_000L))
    }

    @Test
    fun `the log says the black going in and coming out, once each, with why and for how long`() {
        val track = ScreenLockLog.DimTrack()
        assertNull("not black: nothing to say", track.blackout(false, null, 0L))
        assertEquals("blackout on reason=idle", track.blackout(true, null, 30_000L))
        assertNull("the same again", track.blackout(true, null, 31_000L))
        assertEquals("blackout off reason=touch after=12s", track.blackout(false, ScreenLockLog.BRIGHT_TOUCH, 42_500L))
        assertNull(track.blackout(false, ScreenLockLog.BRIGHT_TOUCH, 43_000L))
        assertEquals("blackout on reason=idle", track.blackout(true, null, 80_000L))
        assertEquals("the way out says exit", "blackout off reason=exit after=5s", track.blackout(false, null, 85_000L))
        assertEquals("a touch anywhere in the free 5 s has its own word", "free-touch", ScreenLockLog.BRIGHT_FREE)
        assertEquals("brightness bright reason=free-touch", ScreenLockLog.brightnessLine("brightness", false, ScreenLockLog.BRIGHT_FREE))
    }

    @Test
    fun `at 5 s the screen is black but for the track and the thumb, which are never behind a condition, and the texts are not drawn at all`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("whole with the notice up, whatever the effect has caught up with", "val onlyTrack = faded && !noticeUp\n" in screen)
        val content = screen.between("                // The texts take what the track's strip leaves", "                TrackArea(")
        assertTrue(content, "LockTextsArea(mode, show = !onlyTrack, onHelp = { helpOpen = true }, Modifier.weight(1f))" in content)
        val texts = screen.between("private fun LockTexts(mode: ScreenLockMode, gaps: ScreenLock.TextGaps, kept: LockKept) {", "\n}\n")
        for (text in listOf("LockHeader(mode, gaps, kept)", "LockCard()", "R.string.lock_stop_first", "LockHint(gaps, kept)")) assertTrue(text, text in texts)
        assertTrue("the room itself stays when the texts go (the track stays where it was) and only the texts are under the `if`", "if (show) Column(" in screen.between("private fun LockTextsArea(", "\n}\n"))
        assertFalse("the one `if` of the whole is not around the track", "onlyTrack" in screen.substringAfter("LockTextsArea(mode, show = !onlyTrack, onHelp = { helpOpen = true }, Modifier.weight(1f))").substringBefore("BlackOut("))
        assertTrue("the track is still drawn after them, in every phase", screen.indexOf("TrackArea(\n                    mode.trackSlot") > screen.indexOf("LockTextsArea(mode, show = !onlyTrack, onHelp"))
        assertFalse("never an early return out of the content", "return@" in screen.substringAfter("internal fun ScreenLockScreen(").substringBefore("private fun BlackOut"))
        assertTrue("the texts have one ink, no faded one", "LockInkFaded" !in screen && "internal object LockInk {" in screen)
    }

    @Test
    fun `with the repair notice up nothing goes dark and the brightness stays the phone's own, however long it stays`() {
        val rule = rule()
        assertTrue("the notice going up is a change", rule.notice(true, locked + 1_000L))
        assertFalse("the same state again is none", rule.notice(true, locked + 2_000L))
        for (after in listOf(1_000L, 5_000L, 6_000L, 29_999L, 30_000L, 31_000L, 600_000L)) {
            assertEquals("$after ms after the lock", Look.NORMAL, rule.lookAfter(after))
            assertFalse(rule.faded(locked + after, screenDark = false))
            assertFalse("the brightness is not at the minimum", rule.dimmed(locked + after))
            assertFalse(rule.black(locked + after, screenDark = false))
            assertFalse("there is nothing faded to touch anywhere", rule.touchAnywhere(locked + after, screenDark = false))
        }
    }

    @Test
    fun `the notice going up lights a screen that is faded or black, and going out begins the times again from zero`() {
        for (idle in listOf(10_000L, 45_000L)) {
            val rule = rule()
            assertTrue("the screen was ${rule.lookAfter(idle)}", rule.lookAfter(idle) != Look.NORMAL)
            assertTrue(rule.notice(true, locked + idle))
            assertEquals("lit at once, with the phone's own brightness", Look.NORMAL, rule.lookAfter(idle))
            assertFalse(rule.dimmed(locked + idle))
            assertTrue("the notice going out is a change", rule.notice(false, locked + idle + 100_000L))
            val out = idle + 100_000L
            assertEquals("the cycle begins from zero", Look.NORMAL, rule.lookAfter(out))
            assertEquals(Look.NORMAL, rule.lookAfter(out + 4_999L))
            assertEquals("5 s", Look.FADED, rule.lookAfter(out + 5_000L))
            assertTrue("the free touch window", rule.freeTouch(locked + out + 9_999L, screenDark = false))
            assertFalse(rule.freeTouch(locked + out + 10_000L, screenDark = false))
            assertEquals("30 s", Look.FADED, rule.lookAfter(out + 29_999L))
            assertEquals(Look.BLACK, rule.lookAfter(out + 30_000L))
        }
    }

    @Test
    fun `a notice already up when the mode begins is the state, not a change, and the log has a word for the light it brings`() {
        val rule = rule()
        assertTrue(rule.notice(true, locked))
        assertEquals(Look.NORMAL, rule.lookAfter(60_000L))
        assertEquals("repair-notice", ScreenLockLog.BRIGHT_NOTICE)
        assertEquals("brightness bright reason=repair-notice", ScreenLockLog.brightnessLine("brightness", false, ScreenLockLog.BRIGHT_NOTICE))
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("the screen puts the rule at the notice's state from the start, so the first composition is no change", ".also { it.notice(mode.repairNotice, SystemClock.elapsedRealtime()) }" in screen)
        val effect = screen.between("LaunchedEffect(noticeUp) {", "DisposableEffect(Unit)")
        assertTrue(effect, "rule.notice(noticeUp, SystemClock.elapsedRealtime())" in effect && "ScreenLockLog.BRIGHT_NOTICE" in effect && "touches++" in effect)
    }

    // -- the three heights of the track, against burn-in -------------------------------------------------------------------------------------

    @Test
    fun `each light gives the next height, 1 then 2 then 3 then 1, and with the screen lit the track never moves`() {
        val rotation = ScreenLock.TrackRotation()
        assertEquals("three heights", 3, ScreenLock.TrackRotation.SLOTS)
        assertEquals("the first light of the rotation is the lowest, where the track always was", 0, rotation.lit())
        assertEquals(0, rotation.slot)
        assertEquals("reading it, or time passing, moves nothing", 0, rotation.slot)
        assertEquals(1, rotation.lit())
        assertEquals(2, rotation.lit())
        assertEquals("and round again", 0, rotation.lit())
        assertEquals(listOf(1, 2, 0, 1, 2, 0), List(6) { rotation.lit() })
        assertEquals(0, ScreenLock.TrackRotation().also { it.lit() }.slot)
    }

    @Test
    fun `a light by a finger on the track waits for the finger to leave, and the slot never changes under it`() {
        val rotation = ScreenLock.TrackRotation()
        assertEquals(0, rotation.lit())
        rotation.litOnRelease()
        assertEquals("the finger is down: the slot is where it was", 0, rotation.slot)
        assertTrue(rotation.pending)
        assertEquals("the finger left: the next height", 1, rotation.released())
        assertEquals(1, rotation.slot)
        assertFalse(rotation.pending)
        assertNull("once", rotation.released())
        assertEquals(1, rotation.slot)
        rotation.litOnRelease()
        rotation.litOnRelease()
        assertEquals("said twice before the finger leaves it is one move", 2, rotation.released())
        assertNull(rotation.released())
    }

    @Test
    fun `a drag that unlocks, or the mode ending, drops the wait and the track does not move`() {
        val rotation = ScreenLock.TrackRotation()
        rotation.lit()
        rotation.litOnRelease()
        rotation.cancelled()
        assertFalse(rotation.pending)
        assertNull("nothing waits any more", rotation.released())
        assertEquals("the slot stayed", 0, rotation.slot)
    }

    @Test
    fun `a light that comes while the finger is down is the one that moves the track, not a second one`() {
        val rotation = ScreenLock.TrackRotation()
        rotation.lit()
        rotation.litOnRelease()
        assertEquals("the pocket's light, say, moves it at once", 1, rotation.lit())
        assertNull("and the finger leaving has nothing left to move", rotation.released())
        assertEquals(1, rotation.slot)
        assertEquals("a release with no light on the touch (a lit screen) does not move it", null, ScreenLock.TrackRotation().released())
    }

    @Test
    fun `the spaces of the texts give way by the height there is, never the text, and the tight ones are no bigger than the roomy`() {
        val roomy = ScreenLock.TextGaps.ROOMY
        val tight = ScreenLock.TextGaps.TIGHT
        assertEquals("the screen as it was drawn", listOf(40f, 10f, 16f, true), listOf(roomy.topDp, roomy.headerDp, roomy.cardDp, roomy.blankLine))
        assertTrue(tight.topDp < roomy.topDp && tight.headerDp < roomy.headerDp && tight.cardDp < roomy.cardDp)
        assertTrue("the blank line goes with the tight ones", roomy.blankLine && !tight.blankLine)
        assertFalse("a room that is as tall as the texts fits", ScreenLock.TextGaps.overflows(contentPx = 1_400, roomPx = 1_400))
        assertFalse(ScreenLock.TextGaps.overflows(contentPx = 900, roomPx = 1_400))
        assertTrue("one pixel more and the spaces give way", ScreenLock.TextGaps.overflows(contentPx = 1_401, roomPx = 1_400))
        assertTrue("a room of nothing", ScreenLock.TextGaps.overflows(contentPx = 1, roomPx = 0))
    }

    @Test
    fun `the track's strip is of a fixed height and the texts, with the weight, take only what is left and scroll if they do not fit`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val area = screen.between("private fun TrackArea(", "\n}\n")
        assertTrue(area, "Modifier.fillMaxWidth().height(bottom + ScreenLock.TrackRotation.stripDp().dp)" in area)
        assertFalse("the strip has no weight and no minimum of its own: nothing can take its height", "weight" in area || "heightIn" in area)
        val texts = screen.between("private fun LockTextsArea(", "\n}\n")
        assertTrue(texts, "Modifier.weight(1f)" in screen && "verticalScroll(rememberScrollState())" in texts && ".heightIn(min = maxHeight)" in texts)
        assertTrue("it asks the pure rule, and only ever goes tight", "ScreenLock.TextGaps.overflows(it.height, room)) tight = true" in texts)
        assertTrue("asked again when the room or the notice changes", "remember(room, mode.repairNotice) { mutableStateOf(false) }" in texts)
        assertFalse("the font scale no longer decides it", "fontScale" in screen || "isTight" in screen)
    }

    @Test
    fun `the repair notice going up is no light for the track, in the pocket or out of it, and only the lights of the pocket move it`() {
        val far: Boolean? = false
        val pocket = PocketDark()
        val rotation = ScreenLock.TrackRotation()
        rotation.lit()
        // What the mode does with each change of the plan B: the ones that light the screen are a light for the track.
        fun told(change: PocketDark.Change?) { if (change != null && change.lit) rotation.lit() }
        var at = 0L
        while (at <= 5_000L) { told(pocket.light(0.5f, at, far)); at += 500L }
        assertTrue("the plan B is in", pocket.dark)
        assertEquals("going in is no light", 0, rotation.slot)
        told(pocket.notice(true, 6_000L))
        assertFalse("the notice took the plan B out", pocket.dark)
        assertEquals("and the track stays where it was: the notice is no light of the pocket", 0, rotation.slot)
        told(pocket.notice(false, 20_000L))
        assertEquals("going out is none either", 0, rotation.slot)
        // A notice with the plan B out.
        val out = PocketDark()
        told(out.notice(true, 0L))
        assertEquals(0, rotation.slot)
        // A light of the pocket still moves it, once.
        val night = PocketDark()
        var t = 0L
        while (t <= 5_000L) { night.light(0.5f, t, far); t += 500L }
        told(night.light(50f, 6_000L, far))
        assertEquals("the light coming back is a light", 1, rotation.slot)
    }

    @Test
    fun `the notice's own road lights the screen, with its own word in the log, and the mode's notice does not count a light`() {
        val mode = source("ui/ScreenLockMode.kt")
        val changed = mode.between("private fun repairNoticeChanged(", "\n    }\n")
        assertFalse("nothing here moves the track or counts a light", "trackLit" in changed || "litCount" in changed)
        assertTrue("the notice is the plan B's own business and the screen's repair effect, not the pocket's light", "if (change.lit) screenLit()" in mode.between("private fun pocketChanged(", "\n    }\n"))
        val screen = source("ui/ScreenLockScreen.kt")
        val effect = screen.between("LaunchedEffect(noticeUp) {", "DisposableEffect(Unit)")
        assertTrue("it lights the screen with the repair-notice reason", "rule.notice(noticeUp" in effect && "why = ScreenLockLog.BRIGHT_NOTICE" in effect && "touches++" in effect && "trackLit" !in effect)
    }

    @Test
    fun `one pass out of a pocket is one light however many signals it makes, and the window is 500 ms from the last light counted`() {
        assertEquals(500L, ScreenLock.LIGHT_WINDOW_MS)
        val lights = ScreenLock.LightDedup()
        assertTrue("the first signal (the proximity going far)", lights.counts(10_000L))
        assertFalse("the display on again, 40 ms later: the same pass", lights.counts(10_040L))
        assertFalse("and a third", lights.counts(10_499L))
        assertTrue("500 ms after the one counted is another pass", lights.counts(10_500L))
        assertFalse(lights.counts(10_700L))
        // The window runs from the light counted, not from the last signal heard: a stream cannot hold the count off for good.
        val stream = ScreenLock.LightDedup()
        val counted = (0L..3_000L step 100L).filter { stream.counts(it) }
        assertEquals(listOf(0L, 500L, 1_000L, 1_500L, 2_000L, 2_500L, 3_000L), counted)
        // The rotation moves once per pass.
        val rotation = ScreenLock.TrackRotation()
        rotation.lit()
        val pass = ScreenLock.LightDedup()
        for (signal in listOf(20_000L, 20_030L)) if (pass.counts(signal)) rotation.lit()
        assertEquals("the proximity and the display of one pass moved the track one height, not two", 1, rotation.slot)
        for (signal in listOf(60_000L, 60_200L)) if (pass.counts(signal)) rotation.lit()
        assertEquals("the next pass, one more", 2, rotation.slot)
        pass.reset()
        assertTrue("a new lock begins with nothing counted", pass.counts(60_300L))
        assertTrue("a clock that went back is not held off", ScreenLock.LightDedup().also { it.counts(5_000L) }.counts(4_000L))
    }

    @Test
    fun `the mode counts a lit screen in one place`() {
        val mode = source("ui/ScreenLockMode.kt")
        assertEquals("the one count", 1, mode.split("litCount++").size - 1)
        assertTrue(mode.between("private fun screenLit() {", "\n    }\n"), "if (lights.counts(SystemClock.elapsedRealtime())) litCount++" in mode)
        assertTrue("the proximity's light and the display's both go through it", "if (change.lit) screenLit()" in mode && "if (displayOff) screenLit()" in mode)
        assertTrue("the mode going in forgets the lights before it", "lights.reset()" in mode.between("fun enter(", "active = true"))
    }

    @Test
    fun `what the texts found out is kept outside the part that leaves at 5 s, so it does not start over (and blink) at each light`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val area = screen.between("private fun LockTextsArea(", "\n}\n")
        val keptAt = area.indexOf("val kept = remember(context, locale, density, constraints.maxWidth) {")
        assertTrue("made in the room that stays, before the `if (show)` that takes the texts out", keptAt in 0 until area.indexOf("if (show) Column("))
        assertTrue("it holds the formats and the hint sizes", "class LockKept(val timeFormat: java.text.DateFormat, val dateFormat: SimpleDateFormat)" in screen && "val hintSizes: MutableMap<String, Float> = HashMap()" in screen)
        val header = screen.between("private fun LockHeader(", "\n}\n")
        assertFalse("the header does not make the formats again at each light", "SimpleDateFormat(" in header || "DateFormat.getTimeFormat" in header)
        val hint = screen.between("internal fun LockHintText(", "private fun LockHeader(")
        assertTrue("a hint begins at the size it fitted at, and writes down each step", "mutableFloatStateOf(kept[text] ?: ScreenLock.HINT_SP)" in hint && "kept[text] = size" in hint)
        // The shrinking rule itself, which the kept size feeds: one step down at a time, never under the minimum.
        var size = ScreenLock.HINT_SP
        val kept = HashMap<String, Float>()
        repeat(10) { size = ScreenLock.smallerHint(size); kept["a hint"] = size }
        assertEquals(ScreenLock.HINT_MIN_SP, kept["a hint"]!!, 0f)
        assertEquals("and a hint that comes back begins from it, not from ${ScreenLock.HINT_SP}", ScreenLock.HINT_MIN_SP, kept["a hint"] ?: ScreenLock.HINT_SP, 0f)
    }

    @Test
    fun `the three heights are one over the other with a gap, none over another, all at the bottom, and the log says which one`() {
        val heights = (0 until ScreenLock.TrackRotation.SLOTS).map { it to (ScreenLock.TrackRotation.riseDp(it) to ScreenLock.TrackRotation.riseDp(it) + ScreenLock.TrackRotation.HEIGHT_DP) }
        assertEquals("the lowest is where it always was, on the bottom margin", 0f, heights[0].second.first, 0f)
        for ((a, b) in heights.zipWithNext()) {
            assertTrue("height ${b.first + 1} is over height ${a.first + 1}, not touching it: ${a.second} ${b.second}", b.second.first - a.second.second >= ScreenLock.TrackRotation.GAP_DP)
            assertTrue(b.second.first >= a.second.second)
        }
        assertEquals("the strip that holds them all", heights.last().second.second, ScreenLock.TrackRotation.stripDp(), 0f)
        assertEquals("the track is the thumb and the padding each side that the screen draws, not a number of its own", ScreenLock.TrackRotation.HEIGHT_DP, ScreenLock.TrackRotation.THUMB_DP + 2 * ScreenLock.TrackRotation.PAD_DP, 0f)
        assertEquals("56 dp of thumb", 56f, ScreenLock.TrackRotation.THUMB_DP, 0f)
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("the screen draws the thumb and the padding from the same numbers", "private val THUMB = ScreenLock.TrackRotation.THUMB_DP.dp" in screen && "private val PAD = ScreenLock.TrackRotation.PAD_DP.dp" in screen)
        assertTrue("and the track's own box is the height the strip counts", ".height(ScreenLock.TrackRotation.HEIGHT_DP.dp)" in screen)
        assertEquals("track=1 reason=enter", ScreenLockLog.trackLine(0, ScreenLockLog.BRIGHT_ENTER))
        assertEquals("track=3 reason=touch", ScreenLockLog.trackLine(2, ScreenLockLog.BRIGHT_TOUCH))
    }

    @Test
    fun `the track takes the next height at every light, and only at a light, and the texts stay where they are`() {
        val screen = source("ui/ScreenLockScreen.kt")
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("the mode holds the rotation, so it goes on from one lock to the next", "private val rotation = ScreenLock.TrackRotation()" in mode && "trackSlot = rotation.lit()" in mode)
        val touched = mode.between("fun trackTouched(", "fun trackReleased(")
        assertTrue("the touch on the track only marks the wait, it does not move the slot", "rotation.litOnRelease()" in touched && "trackLit(" !in touched && "trackSlot =" !in touched)
        assertTrue("the finger leaving makes the move and logs it then", "rotation.released()" in mode.between("fun trackReleased(", "fun trackUnlocked(") && "ScreenLockLog.trackLine(slot" in mode.between("fun trackReleased(", "fun trackUnlocked("))
        assertTrue("the mode ending drops the wait", "trackUnlocked()\n        // First of all" in mode)
        assertTrue("the lock going in is a light", "trackLit(ScreenLockLog.BRIGHT_ENTER)\n" in mode)
        assertTrue("the pocket's light", "mode.trackLit(why)\n            touches++" in screen.between("LaunchedEffect(lit) {", "val frontAtStart"))
        assertTrue("back in front", "mode.trackLit(why)\n            touches++" in screen.between("LaunchedEffect(front) {", "val repair"))
        assertTrue("a touch anywhere in the free 5 s", "why = ScreenLockLog.BRIGHT_FREE\n                    mode.trackLit(why)\n                    touches++" in screen)
        assertTrue("a touch on the track moves it only when the screen was dark, and when the finger leaves", "mode.trackTouched(faded, why)\n                        touches++" in screen && "onRelease = mode::trackReleased," in screen)
        assertEquals("the lit screen's own moves, the repair notice and the thumb's drag do not move it", 3, Regex("""\.trackLit\(""").findAll(screen).count())
        assertEquals("the touch on the track never moves it at once", 1, Regex("""\.trackTouched\(""").findAll(screen).count())
        assertFalse("the drag does not move it", "trackLit" in screen.between("onMove = {", "onAbort"))
        assertFalse("nor the repair notice", "trackLit" in screen.between("LaunchedEffect(noticeUp) {", "DisposableEffect(Unit)"))
        val area = screen.between("private fun TrackArea(", "\n}\n")
        assertTrue(area, "bottom = bottom + ScreenLock.TrackRotation.riseDp(slot).dp" in area && "ScreenLock.TrackRotation.stripDp().dp" in area && "testTag(\"lock_track_area\")" in area)
        assertTrue("the strip is always the whole three heights, so the texts above never move with the track", "mode.trackSlot," in screen)
    }
}
