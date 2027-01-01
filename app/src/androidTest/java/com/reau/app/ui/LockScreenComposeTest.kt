package com.reau.app.ui

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.R
import com.reau.app.service.ScreenLock
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The lock screen going into and out of the pocket's plan B, and then destroyed with its activity (28/11/2026). On the emulator the light sensor reads 0 lux, so the
 * plan B went in 5 s after every lock; the screen's content then returned half way (`return@REauTheme`), and the destruction of the activity threw
 * `ArrayIndexOutOfBoundsException` from the composition's dispose (SlotWriter.moveSlotGapTo), taking the whole run of the instrumented tests down. Each state is
 * composed, more than once, and the rule destroys the activity at the end: a broken slot table shows there.
 */
@RunWith(AndroidJUnit4::class)
class LockScreenComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var mode: ScreenLockMode

    private fun show() {
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        compose.setContent { ScreenLockScreen(mode) }
    }

    /** The screen with a rule that began [ago] ms ago, so the times it counts are already past (the black is there at the first composition, with no wait for 30 s). */
    private fun showLitSince(ago: Long): ScreenLock.BrightnessRule {
        val rule = ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, SystemClock.elapsedRealtime() - ago)
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        compose.setContent { ScreenLockScreen(mode, rule) }
        return rule
    }

    private fun dark(on: Boolean) {
        compose.runOnUiThread { mode.testOnlyPocketDark(on) }
        compose.waitForIdle()
    }

    // On a short phone (360 by 640 dp) the texts do not fit their room and scroll in it (LockTextsArea): the paragraphs under the card are scrolled to before they are looked at.

    @Test
    fun theLockScreenGoesIntoThePlanBAndOutOfItAndIsDestroyedWhole() {
        show()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("lock_pocket_dark").assertDoesNotExist()
        repeat(3) {
            dark(true)
            compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
            compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).assertDoesNotExist()
            dark(false)
            compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithTag("lock_pocket_dark").assertDoesNotExist()
        }
    }

    /**
     * One lock screen only (0.4.1): the one the screen-keep puts over the phone's own lock screen is this one, with one thing more, the rider's pause "Apagar a tela nesta viagem" under
     * the two small paragraphs. The button and the idle count's lock never show it; the screen-keep's does, and only while the texts are whole.
     */
    @Test
    fun theRidersPauseIsOnlyOnTheScreenTheScreenKeepPutsOverThePhonesLockScreen() {
        show()
        compose.onNodeWithTag("lock_hint_pocket", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("lock_keep_pause", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnUiThread { mode.testOnlyOverTheLock(true) }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_keep_pause", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.screen_keep_lock_pause)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnUiThread { mode.testOnlyOverTheLock(false) }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_keep_pause", useUnmergedTree = true).assertDoesNotExist()
    }

    /** The pause goes with the texts at the 5 s (only the track and the thumb are left), and the track stays where it is. */
    @Test
    fun theRidersPauseGoesWithTheTextsAtTheFiveSeconds() {
        showLitSince(6_000L)
        compose.runOnUiThread { mode.testOnlyOverTheLock(true) }
        compose.waitUntil(timeoutMillis = 5_000L) { compose.onAllNodesWithTag("lock_texts").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("lock_keep_pause", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
    }

    /**
     * The black of the lock screen (0.4.1) takes no touch: a touch on the track's strip goes through it to the track, which lights the screen again and begins the times from zero.
     * The rule is handed one that began 31 s ago, so the black is up as soon as the screen is composed. The black layer is gone after the touch and the rule is as if lit now (its
     * 30 s to the black are all there again).
     */
    @Test
    fun aTouchOnTheTrackThroughTheBlackLightsTheScreenAndBeginsTheTimesAgain() {
        val rule = showLitSince(31_000L)
        compose.waitUntil(timeoutMillis = 5_000L) { compose.onAllNodesWithTag("lock_black").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("lock_black").assertIsDisplayed()
        assertTrue("black, with the brightness at the minimum", rule.black(SystemClock.elapsedRealtime(), screenDark = false) && rule.dimmed(SystemClock.elapsedRealtime()))
        // The track is under the black, unseen; the touch goes through the layer to it.
        compose.onNodeWithTag("lock_track", useUnmergedTree = true).performTouchInput { click() }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_black").assertDoesNotExist()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        val now = SystemClock.elapsedRealtime()
        assertEquals("the times begin again: normal look", ScreenLock.Look.NORMAL, rule.look(now, screenDark = false))
        assertFalse("and the brightness is the phone's own", rule.dimmed(now))
        assertTrue("with nearly the whole 30 s ahead (${rule.msUntilBlack(now)} ms)", rule.msUntilBlack(now) > ScreenLock.BLACKOUT_AFTER_MS - 5_000L)
    }

    /**
     * At 5 s the screen is black but for the track and the thumb (the owner's decision of 01/12/2026): the header, the card and the texts are not on the screen at all (not dimmed),
     * the track and the thumb are, and the black layer of the 30 s is not there yet. A touch on the track brings all of it back. The rule is handed one that began 6 s ago, so the
     * 5 s are past as soon as the screen is composed (the 30 s are 24 s away: the test ends long before).
     */
    @Test
    fun atFiveSecondsOnlyTheTrackAndTheThumbRemainAndATouchOnTheTrackBringsEverythingBack() {
        val rule = showLitSince(6_000L)
        compose.waitUntil(timeoutMillis = 5_000L) { compose.onAllNodesWithTag("lock_hint_power", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("lock_hint_pocket", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.lock_stop_first)).assertDoesNotExist()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("lock_track", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("lock_black").assertDoesNotExist()
        assertEquals(ScreenLock.Look.FADED, rule.look(SystemClock.elapsedRealtime(), screenDark = false))
        compose.onNodeWithTag("lock_track", useUnmergedTree = true).performTouchInput { click() }
        compose.waitUntil(timeoutMillis = 5_000L) { compose.onAllNodesWithTag("lock_hint_power", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("lock_hint_power", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("lock_thumb", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(ScreenLock.Look.NORMAL, rule.look(SystemClock.elapsedRealtime(), screenDark = false))
    }

    @Test
    fun destroyedInThePlanBTheCompositionGoesWithNoError() {
        show()
        dark(true)
        compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
        // The activity is destroyed in this state (the phone in the pocket as the projection ends): the dispose of the composition must not throw.
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.DESTROYED)
    }

    @Test
    fun recreatedInThePlanBAndOutOfItTheCompositionGoesWithNoError() {
        show()
        dark(true)
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }

    @Test
    fun aLongSwipeAndATapOnThePlanBsBlackScreenAreTakenWithNoError() {
        // The mode is not active here (the swipe's way out needs it), so the screen stays black: what is tried is that the gesture's tracking and the swallowing of the
        // touches run in the composition with no error. The way out itself is in the unit tests (PocketDark, PocketSwipe).
        show()
        dark(true)
        compose.onNodeWithTag("lock_pocket_dark").performTouchInput { swipeRight() }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_pocket_dark").performTouchInput { click() }
        compose.onNodeWithTag("lock_pocket_dark").assertIsDisplayed()
    }

    private fun hintIn(tag: String, res: Int = R.string.lock_hint_power): String {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val config = Configuration(target.resources.configuration).also { it.setLocale(Locale.forLanguageTag(tag)) }
        return target.createConfigurationContext(config).getString(res)
    }

    /**
     * The hint (since 0.4.1 two paragraphs, "Não use o botão de bloqueio do celular" and "Guarde no bolso que a tela apagará", each its own text) on the phone of the owner's print, 1080 by 2400 at 420 dpi, was drawn in one line wider than the screen and
     * came out cut off on both sides. It is composed here in the width of the card's column (the screen's, less 32 dp each side) on such a screen, in each language and with the
     * system's text size at 1, 1.3 and 2: always whole, in two lines at most, inside the screen's limits, with no clipped line.
     */
    @Test
    fun theHintIsWholeInsideTheScreenOfA1080By2400PhoneInTheFourLanguages() {
        var text by mutableStateOf("")
        var tagOf by mutableStateOf("lock_hint_power")
        var fontScale by mutableStateOf(1f)
        compose.setContent {
            val density = Density(420 / 160f, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                Box(Modifier.requiredSize(with(density) { 1080.toDp() }, with(density) { 2400.toDp() }).background(LockBlack).testTag("phone")) {
                    Column(Modifier.padding(horizontal = 32.dp)) { LockHintText(text, LockInk.detail, tag = tagOf) }
                }
            }
        }
        for (paragraph in listOf("lock_hint_power" to R.string.lock_hint_power, "lock_hint_pocket" to R.string.lock_hint_pocket))
        for (scale in listOf(1f, 1.3f, 2f)) for (tag in listOf("pt", "en", "es", "hi", "it", "th", "de", "fr", "in")) {
            val expected = hintIn(tag, paragraph.second)
            compose.runOnUiThread { fontScale = scale; tagOf = paragraph.first; text = expected }
            compose.waitForIdle()
            val phone = compose.onNodeWithTag("phone", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val hint = compose.onNodeWithTag(paragraph.first, useUnmergedTree = true)
            hint.assertTextEquals(expected)
            val node = hint.fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
            val layout = layouts.single()
            val where = "${paragraph.first} in $tag at text size $scale"
            assertTrue("$where: ${layout.lineCount} lines", layout.lineCount in 1..2)
            assertFalse("$where: the text overflows its box", layout.hasVisualOverflow)
            assertEquals("$where: all the text is laid out", expected, layout.layoutInput.text.text)
            for (line in 0 until layout.lineCount) {
                assertFalse("$where: line $line is cut", layout.isLineEllipsized(line))
                assertTrue("$where: line $line starts left of its box", layout.getLineLeft(line) >= -0.5f)
                assertTrue("$where: line $line ends right of its box", layout.getLineRight(line) <= layout.size.width + 0.5f)
            }
            val margin = with(Density(420 / 160f)) { 32.dp.toPx() }
            assertTrue("$where: the box starts inside the margin", node.boundsInRoot.left >= phone.left + margin - 0.5f)
            assertTrue("$where: the box ends inside the margin", node.boundsInRoot.right <= phone.right - margin + 0.5f)
        }
    }

    /**
     * The whole lock screen on a 1080 by 2400 phone at 420 dpi and on a 720 by 1600 one at 320 dpi (360 by 800 dp, the short screen the review of 01/12/2026 feared), with the system
     * font at 1, 1.3 and 2, with the repair notice of Android Auto up and not, and the track in each of its three heights. What must hold in every one: the strip of the track is as tall
     * as the three heights need (the bottom margin and [ScreenLock.TrackRotation.stripDp], whatever the texts take), the track keeps its full height, the three heights are inside the
     * screen and do not touch one another, the texts' room ends where the strip begins, and nothing of the texts is lost: either they all fit their room (no line of the two small paragraphs
     * cut, two lines at most) or the room scrolls. On the 1080 by 2400 phone with the font at 1 and no notice they must fit with no scroll. Burn-in of the OLED: the track moves from light
     * to light, the texts do not.
     */
    @Test
    fun theThreeHeightsOfTheTrackFitUnderTheTextsAndNothingIsCutAtEveryScreenAndFontSize() {
        var fontScale by mutableStateOf(1f)
        var widthPx by mutableStateOf(1080)
        var heightPx by mutableStateOf(2400)
        var dpi by mutableStateOf(420 / 160f)
        compose.runOnUiThread { mode = ScreenLockMode(compose.activity, KeepScreenOn(compose.activity)) }
        // The rule begins now, so the 5 s of the whole screen last longer than the test.
        compose.setContent {
            val density = Density(dpi, fontScale)
            CompositionLocalProvider(LocalDensity provides density) {
                Box(Modifier.requiredSize(with(density) { widthPx.toDp() }, with(density) { heightPx.toDp() }).background(LockBlack).testTag("phone")) { ScreenLockScreen(mode) }
            }
        }
        for ((screen, notice) in listOf(Triple(1080, 2400, 420 / 160f), Triple(720, 1600, 320 / 160f)).flatMap { s -> listOf(false, true).map { s to it } }) {
            val (w, h, density) = screen
            val px = Density(density)
            for (scale in listOf(1f, 1.3f, 2f)) {
                val tracks = mutableListOf<androidx.compose.ui.geometry.Rect>()
                for (slot in 0 until ScreenLock.TrackRotation.SLOTS) {
                    compose.runOnUiThread {
                        widthPx = w; heightPx = h; dpi = density; fontScale = scale
                        mode.testOnlyRepairNotice(notice); mode.testOnlyTrackSlot(slot)
                    }
                    compose.waitForIdle()
                    val where = "on ${w}x$h at text size $scale, ${if (notice) "with" else "without"} the repair notice, track in height ${slot + 1}"
                    val phone = compose.onNodeWithTag("phone", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val area = compose.onNodeWithTag("lock_track_area", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val room = compose.onNodeWithTag("lock_texts_area", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val track = compose.onNodeWithTag("lock_track", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    val lastText = compose.onNodeWithTag("lock_hint_pocket", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    assertEquals("$where: the strip is as tall as the three heights need, the texts did not squeeze it",
                        px.run { (72f + ScreenLock.TrackRotation.stripDp()).dp.toPx() }, area.height, 1f)
                    assertEquals("$where: the track keeps its full height", px.run { ScreenLock.TrackRotation.HEIGHT_DP.dp.toPx() }, track.height, 1f)
                    assertTrue("$where: the strip is inside the screen", area.left >= phone.left && area.right <= phone.right && area.bottom <= phone.bottom + 0.5f)
                    assertTrue("$where: the track is inside its strip", track.top >= area.top - 0.5f && track.bottom <= area.bottom + 0.5f && track.left >= area.left && track.right <= area.right)
                    assertTrue("$where: the texts' room ends where the strip begins: ${room.bottom} against ${area.top}", room.bottom <= area.top + 0.5f && room.top >= phone.top - 0.5f)
                    val node = compose.onNodeWithTag("lock_texts", useUnmergedTree = true).fetchSemanticsNode()
                    val scrollKey = androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
                    val scrolls = node.config.contains(scrollKey) && node.config[scrollKey].maxValue() > 0f
                    val fits = lastText.bottom <= room.bottom + 0.5f
                    assertTrue("$where: the texts either all fit their room or the room scrolls (the last paragraph ends at ${lastText.bottom}, the room at ${room.bottom})", fits || scrolls)
                    if (w == 1080 && scale == 1f && !notice) assertTrue("$where: on this phone at the normal size the texts fit with no scroll", fits && !scrolls)
                    for (tag in listOf("lock_hint_power", "lock_hint_pocket")) {
                        val layouts = mutableListOf<TextLayoutResult>()
                        val hint = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
                        compose.runOnUiThread { hint.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
                        val layout = layouts.single()
                        assertTrue("$where: $tag in ${layout.lineCount} lines", layout.lineCount in 1..2)
                        assertFalse("$where: $tag overflows its box", layout.hasVisualOverflow)
                        for (line in 0 until layout.lineCount) assertFalse("$where: $tag line $line is cut", layout.isLineEllipsized(line))
                        assertTrue("$where: $tag is inside the screen's width", hint.boundsInRoot.left >= phone.left && hint.boundsInRoot.right <= phone.right)
                    }
                    tracks += track
                }
                // The three heights, one over the other, none touching another, the first the lowest.
                val byHeight = tracks.sortedByDescending { it.top }
                assertEquals("on ${w}x$h at text size $scale: the heights in order, the first the lowest", tracks, byHeight)
                for ((low, high) in byHeight.zipWithNext()) assertTrue("on ${w}x$h at text size $scale: a height is over another (${low.top} and ${high.bottom})", high.bottom < low.top)
            }
        }
    }

    /** The seal says "Projetando no painel" with the dash receiving and "Reconectando ao painel" while it is not, each in its own words, and nothing when nothing is being tried. */
    @Test
    fun theSealFollowsTheDashState() {
        var seal by mutableStateOf(com.reau.app.service.ScreenLock.Seal.PROJECTING)
        compose.setContent { SealView(seal) }
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithTag("lock_seal", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(target.getString(R.string.lock_projecting), useUnmergedTree = true).assertIsDisplayed()
        compose.runOnUiThread { seal = com.reau.app.service.ScreenLock.Seal.RECONNECTING }
        compose.waitForIdle()
        compose.onNodeWithText(target.getString(R.string.lock_reconnecting), useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(target.getString(R.string.lock_projecting), useUnmergedTree = true).assertDoesNotExist()
        compose.runOnUiThread { seal = com.reau.app.service.ScreenLock.Seal.NONE }
        compose.waitForIdle()
        compose.onNodeWithTag("lock_seal", useUnmergedTree = true).assertDoesNotExist()
    }
}
