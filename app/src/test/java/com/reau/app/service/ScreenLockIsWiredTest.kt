package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the "Bloquear a tela" button reaches the window and what it asks of Android. These are of the text of the source (the places need an Activity, a
 * DisplayManager and a window, as in the other "...IsWired" tests); what the mode decides is held by ScreenLockTest.
 */
class ScreenLockIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private fun code(path: String): String {
        val comment = Regex("""^\s*(\*|//|/\*)""")
        return source(path).lines().filterNot { comment.containsMatchIn(it) }.joinToString("\n")
    }

    private val mode = source("ui/ScreenLockMode.kt")

    /** The text between two anchors, failing when either is gone (`substringAfter` of a missing anchor gives the whole text, and the check passes by chance). */
    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    private val enterMode get() = mode.between("fun enter(entry: ScreenLock.Entry = ScreenLock.Entry.BUTTON, learnt: Boolean = true) {", "/** The activity left the front")

    @Test
    fun `the window keeps the screen on while the mode lasts and lets it go on the way out`() {
        val enter = enterMode
        assertTrue(enter, "keep.want(SOURCE)" in enter)
        assertTrue(enter, "bars(hidden = true)" in enter && "ScreenLock.available(" in enter)
        val exit = mode.between("fun exit(reason: ScreenLock.Exit) {", "/** The window's brightness")
        assertTrue(exit, "keep.release(SOURCE)" in exit && "bars(hidden = false)" in exit)
        assertTrue(exit, "back?.remove()" in exit && "activity.unregisterReceiver(it)" in exit)
        assertTrue("the brightness comes back on the way out, not only when the composition is let go", "runCatching { dim(false) }" in exit)
        assertTrue("MainActivity hands it the side of the phone's lock screen, the same window's", "ScreenLockMode(this, keepOn, lockOver)" in source("MainActivity.kt"))
    }

    @Test
    fun `Android is never asked to unlock, to show the app over a lock screen or to turn the screen on`() {
        for (file in listOf("ui/ScreenLockMode.kt", "ui/ScreenLockScreen.kt", "service/ScreenLock.kt", "ui/MainModeButtons.kt")) {
            val text = code(file)
            for (forbidden in listOf("requestDismissKeyguard", "DISMISS_KEYGUARD", "setShowWhenLocked", "setTurnScreenOn", "SHOW_WHEN_LOCKED", "TURN_SCREEN_ON", "KeyguardManager", "DevicePolicy", "AccessibilityService")) {
                assertFalse("$file: $forbidden", forbidden in text)
            }
        }
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("no activity of its own", "ScreenKeepActivity" in manifest || "showWhenLocked" in manifest || "turnScreenOn" in manifest)
        assertEquals("WAKE_LOCK was already there", 1, Regex("""android\.permission\.WAKE_LOCK""").findAll(manifest).count())
        for (permission in listOf("SYSTEM_ALERT_WINDOW", "USE_FULL_SCREEN_INTENT", "BIND_DEVICE_ADMIN", "BIND_ACCESSIBILITY_SERVICE")) assertFalse(permission, permission in manifest)
    }

    @Test
    fun `the screen going off is read from the display's state, with the broadcast as a second source, and the listener is removed`() {
        val enter = enterMode
        assertTrue(enter, "watchTheDisplay()" in enter && "Intent.ACTION_SCREEN_OFF" in enter)
        val watch = mode.substringAfter("private fun watchTheDisplay()").substringBefore("private fun lookAtTheDisplay(")
        assertTrue(watch, "manager.registerDisplayListener(listener, main)" in watch && "displayId != Display.DEFAULT_DISPLAY" in watch)
        // Since 0.3.99 the off is looked at by lookAtTheDisplay, which ends the mode unless the proximity lock's own off explains it (ProximityIsWiredTest).
        assertTrue(watch, "if (change.off) {" in watch && "lookAtTheDisplay()" in watch && "ScreenWatch.displayChanged()" in watch)
        val look = mode.substringAfter("private fun lookAtTheDisplay()").substringBefore("private fun bars(")
        assertTrue(look, "exit(ScreenLock.Exit.SCREENOFF)" in look && "if (!covered) {" in look)
        assertTrue("unregisterDisplayListener(it)" in mode.substringAfter("fun exit(reason: ScreenLock.Exit)"))
    }

    @Test
    fun `leaving the front, the projection stopping and Back are each handled`() {
        assertTrue("exit(if (off) ScreenLock.Exit.SCREENOFF else ScreenLock.Exit.LEFT)" in mode.substringAfter("fun stopped()"))
        assertTrue("if (it.phase == Phase.STOPPED) exit(ScreenLock.Exit.PROJECTION)" in mode)
        val back = mode.substringAfter("override fun handleOnBackPressed()").substringBefore("}")
        assertTrue(back, "state.backIgnored(SystemClock.elapsedRealtime())?.let(::log)" in back && "exit(" !in back)
        val main = source("MainActivity.kt")
        assertTrue("lockMode.stopped()" in main.substringAfter("override fun onStop()"))
        assertTrue("lockMode.attach()" in main.substringAfter("override fun onPostCreate"))
        assertTrue("onLockScreen = { lockMode.enter() }" in main)
    }

    @Test
    fun `the screen swallows every touch and only the thumb dragged to the end leaves`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("every touch is taken", "private fun Modifier.swallowTouches(onDown: () -> Unit)" in screen && "Modifier.fillMaxSize().swallowTouches {\n                mode.touched()" in screen && "it.consume()" in screen.substringAfter("private fun Modifier.swallowTouches("))
        assertTrue("only a touch on the thumb drags", "ScreenLock.hitsThumb(" in screen && "if (onThumb) {" in screen)
        val drag = screen.between("private fun SlideTrack(", "private val THUMB")
        assertTrue("every move of the finger on the track counts as a touch for the brightness, whatever it dragged", "if (step != 0f) onMove()" in drag && "onMove: () -> Unit" in drag)
        assertTrue("and the screen refreshes the count with it (0.3.99: and says it was a drag that brought the brightness back)", "if (rule.move(SystemClock.elapsedRealtime())) {\n                            why = ScreenLockLog.BRIGHT_DRAG\n                            touches++" in screen)
        // 0.3.99: the drag that unlocks and the one let go short are written (onDone before onUnlock; onAbort in the else, before the thumb goes back).
        val gesture = screen.between("unlocking = onThumb && ScreenLock.unlocked(ScreenLock.progress(dragPx, travel))", "contentAlignment = Alignment.Center")
        assertTrue("past 90 percent leaves, else back to the start", "if (unlocking) {\n                        onDone(SystemClock.elapsedRealtime() - downAtMs)\n                        onUnlock()\n                    } else {" in gesture)
        assertTrue("the finger's leaving (up or cancel) but not the unlock makes the track's held move", "} finally {" in gesture && "if (!unlocking) onRelease()" in gesture)
        assertTrue("the drag let go short says how far it got, then the thumb goes back", gesture.indexOf("if (onThumb && farthest > 0f) onAbort(farthest)") in 0 until gesture.indexOf("dragPx = 0f"))
        assertTrue("onUnlock leaves by swipe (the mode also asks the phone's lock screen when it is over it)", ") { mode.swiped() }" in screen && "if (!active || !ScreenLock.swipeAsksThePhone(overTheLock, host != null)) return exit(ScreenLock.Exit.SWIPE)" in mode && "TrackArea(\n                    mode.trackSlot," in screen && "Modifier.padding(start = TRACK_MARGIN, end = TRACK_MARGIN, bottom = bottom + ScreenLock.TrackRotation.riseDp(slot).dp)," in screen)
        for (animated in listOf("animate", "InfiniteTransition", "Animatable", "AnimatedVisibility", "Canvas", "Image(", "painterResource")) assertFalse(animated, animated in code("ui/ScreenLockScreen.kt"))
        assertTrue("the texts fade after 5 s and the brightness goes to the minimum with the black, 30 s after the light, and comes back", "DIM_AFTER_MS = 5_000L" in mode && "BLACKOUT_AFTER_MS = 30_000L" in source("service/ScreenLock.kt") && "mode.dim(true)" in screen && "mode.dim(false)" in screen)
        for (text in listOf("R.string.lock_projecting", "R.string.lock_stop_first", "R.string.lock_slide", "R.string.lock_card_panel", "R.string.lock_card_projection", "R.string.lock_card_battery")) {
            assertTrue(text, text in screen)
        }
        assertTrue("the layer is on top of the screens, drawn only while the mode is on", "if (active) key(entries) { ScreenLockScreen(this@ScreenLockMode) }" in mode && "activity.addContentView(" in mode)
    }

    @Test
    fun `the words of the track sit in the room to the right of the thumb, centred, and shrink or break onto a second line instead of going under it`() {
        val screen = code("ui/ScreenLockScreen.kt")
        val words = screen.between("private fun BoxScope.SlideWords() {", "private val THUMB =")
        assertTrue("only to the right of the thumb at rest, to the end of the track less half a thumb", "padding(start = ScreenLock.SLIDE_START_DP.dp, end = ScreenLock.SLIDE_END_DP.dp)" in words && "Alignment.CenterEnd" in words)
        assertTrue("centred in that room, two lines at most", "textAlign = TextAlign.Center" in words && "maxLines = ScreenLock.SLIDE_LINES" in words)
        assertTrue("the size goes down until it fits, by lines or by height, and begins again when the font or the density changes", "ScreenLock.slideOverflows(it.hasVisualOverflow, it.size.height, roomPx)" in words && "ScreenLock.smallerSlide(size)" in words && "remember(text, density)" in words)
        assertTrue("the line height follows the size", "lineHeight = (size * SLIDE_LINE_HEIGHT).sp" in words)
        assertTrue("the track draws them", "        SlideWords()\n" in screen)
    }

    @Test
    fun `the hint is whole on the screen and the texts go at the 5 s only out of a pocket`() {
        val screen = code("ui/ScreenLockScreen.kt")
        val hint = screen.between("internal fun LockHintText(", "private fun LockHeader(")
        assertTrue("it may break onto a second line, inside the card's column", "softWrap = false" !in hint && "wrapContentWidth" !in hint && "unbounded" !in hint && "Modifier.fillMaxWidth().testTag(tag)" in hint && "tag: String = \"lock_hint_power\"" in hint)
        assertTrue("two lines at most, and a size that goes down until it fits", "maxLines = ScreenLock.HINT_LINES" in hint && "if (it.hasVisualOverflow) { size = ScreenLock.smallerHint(size); kept[text] = size }" in hint && "kept[text] ?: ScreenLock.HINT_SP" in hint)
        assertTrue("both paragraphs are drawn by it, in the same ink", "LockHintText(stringResource(R.string.lock_hint_power), LockInk.detail, kept = kept.hintSizes)" in screen && "LockHintText(stringResource(R.string.lock_hint_pocket), LockInk.detail, tag = \"lock_hint_pocket\", kept = kept.hintSizes)" in screen)
        val effect = screen.between("LaunchedEffect(touches) {", "val lit = mode.litCount")
        assertTrue("the texts are normal first, then fade (5 s) and only when the screen is not dark in a pocket", effect.contains("faded = false") && effect.contains("if (rule.faded(SystemClock.elapsedRealtime(), mode.screenDark())) faded = true"))
        assertFalse("the fade does not touch the brightness: it goes to the minimum only with the black", "faded = true\n            mode.dim(true)" in effect || effect.substringBefore("delay(rule.msUntilBlack(").contains("mode.dim(true)"))
        assertTrue("the minimum brightness goes with the black (30 s)", effect.substringAfter("delay(rule.msUntilBlack(").contains("black = true\n            mode.dim(true)\n            mode.blackout(true)"))
        assertTrue("the texts have one ink only: at the 5 s they are not drawn instead of dimmed (01/12/2026, the fifth decision)", "internal object LockInk {" in screen && "LockInkNormal" !in screen && "LockInkFaded" !in screen)
        assertTrue("the Android parts of the dark screen", "fun screenDark(): Boolean = pocketDark || displayOff" in code("ui/ScreenLockMode.kt"))
    }

    @Test
    fun `the seal of both screens reads the same state as the card, and the amber one is the app's attention colour`() {
        val screen = code("ui/ScreenLockScreen.kt")
        val seal = screen.between("private fun Seal() {", "private fun LockCard() {")
        assertTrue("the state is the projection's, mapped by ScreenLock.seal", "ProjectionService.projection.collectAsStateWithLifecycle()" in seal && "SealView(ScreenLock.seal(projection))" in seal)
        assertTrue("green for projecting, amber for reconnecting", "StatusSucesso else StatusAtencao" in seal && "R.string.lock_projecting else R.string.lock_reconnecting" in seal)
        assertTrue("the card's own line reads the same projection", "panelText(projection)" in screen && "ScreenText.dash(p)" in screen)
        // 0.4.1: the screen over the phone's own lock screen is this one, it draws no seal of its own.
        assertFalse("no second seal", "ScreenLock.seal(" in code("ui/LockOverHost.kt"))
    }

    @Test
    fun `the track is kept out of the gesture navigation's edges and its drag is excluded from the system's gestures`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("the whole track is excluded from the system gestures", ".systemGestureExclusion()" in screen.substringAfter("private fun SlideTrack("))
        assertTrue("a margin of 32 dp from each side", "private val TRACK_MARGIN = 32.dp" in screen && "Modifier.padding(start = TRACK_MARGIN, end = TRACK_MARGIN, bottom = bottom + ScreenLock.TrackRotation.riseDp(slot).dp)" in screen)
        assertTrue("up from the bottom edge: at least 72 dp, or the gesture inset plus 24 dp", "private val TRACK_BOTTOM_MIN = 72.dp" in screen &&
            "maxOf(TRACK_BOTTOM_MIN, WindowInsets.systemGestures.asPaddingValues().calculateBottomPadding() + 24.dp)" in screen)
    }

    @Test
    fun `the button is under the bridge card only with the projection on, gold like Ligar and with the same component, and the wallpaper stays for the stopped projection`() {
        val buttons = source("ui/MainModeButtons.kt").substringAfter("internal fun ColumnScope.ModeButtons(")
        assertTrue(buttons, "if (ModeButtonsLook.lockShown(p, lockModeOn, pod)) {" in buttons)
        // The rule itself, in the same file: the dash mode's (the lock mode is hidden in the pod mode, 13/12/2026).
        assertTrue(source("ui/ModeButtonsLook.kt"), "!pod && ScreenLock.buttonShown(lockModeOn, p.phase, p.dash)" in source("ui/ModeButtonsLook.kt"))
        assertTrue(buttons, "GoldBigButton(\n            R.drawable.ic_ms_lock, stringResource(R.string.action_lock_screen), extras.onLockScreen," in buttons)
        assertTrue(buttons, "Modifier.fillMaxWidth().height(56.dp).testTag(\"lock_screen\")" in buttons)
        assertTrue("a size smaller than Ligar's: 56 dp, 18 sp, a 26 dp icon", "iconSize = 26.dp, textSize = 18.sp" in buttons)
        val wallpaper = source("ui/MainModeButtons.kt").substringAfter("internal fun WallpaperButton(").substringBefore("\n}\n")
        assertTrue("the wallpaper only while stopped (and in the dash mode)", "if (ModeButtonsLook.cardShown(p, pod)) {" in wallpaper && "p.phase == Phase.STOPPED && !p.stopping && !pod" in source("ui/ModeButtonsLook.kt") && "onCard" in wallpaper)
        assertFalse("not a second gold one: the outlined stop is Desligar", "PrimaryPowerButton" in buttons)
        val bridge = source("ui/components/Bridge.kt")
        val gold = bridge.substringAfter("fun GoldBigButton(")
        assertTrue(gold, "textSize: TextUnit = 22.sp" in gold && "iconSize: Dp = 32.dp" in gold && "MsIcon(icon, iconSize, LocalContentColor.current)" in gold && "containerColor = colors.primary, contentColor = colors.onPrimary" in gold)
        assertTrue("Ligar is made of the same component", "GoldBigButton(R.drawable.ic_ms_power_settings_new," in bridge.substringAfter("fun PrimaryPowerButton("))
        assertTrue("under the bridge card", "ModeButtons(p, state.lockModeOn, extras, PodLook.podSide(p, state.podInUse))" in source("ui/MainScreen.kt"))
        assertTrue("val onLockScreen: () -> Unit = {}" in source("ui/UiState.kt"))
    }

    @Test
    fun `the lock screen is on absolute black, its texts normal and then dim, and its card has an outline and no fill`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("the ground is #000000, a conscious exception to Aurum", "internal val LockBlack = Color(0xFF000000)" in screen && "color = LockBlack" in screen)
        assertTrue("the exception says why", "AMOLED" in screen.substringBefore("internal val LockBlack"))
        assertFalse("the screen's ground is not the theme's", "MaterialTheme.colorScheme.background" in code("ui/ScreenLockScreen.kt"))
        val card = screen.substringAfter("private fun LockCard()").substringBefore("/** The dash's side of the card")
        assertTrue(card, ".border(1.dp, LockInk.outline, RoundedCornerShape(20.dp))" in card)
        assertFalse("no fill on the card", ".background(" in card || "Surface(" in card || "containerColor" in card)
        for (white in listOf("Color.White", "0xFFFFFFFF", "Color(0xFFFFFF")) assertFalse(white, white in screen)
        assertFalse("no faded ink is left: at the 5 s the texts go, they do not dim", "LockInkFaded" in screen || "alpha = 0.55f" in screen)
        val normal = screen.between("internal object LockInk {", "internal val LockThumb")
        assertTrue("the inks are the app's own ivory and soft gold at full strength, and there is no seal share left to carry (it was always 1)", "val clock = Marfim\n" in normal && "val label = OuroSuave\n" in normal && "val value = Marfim\n" in normal && "val detail = Marfim\n" in normal && "seal" !in normal)
        assertFalse("nor an `ink` handed down through the functions, and no alpha on the seal's colours", "ink: LockInk" in screen || "ink.seal" in screen || ".copy(alpha = ink" in screen)
        assertTrue("the seal's dot is an outline", "Box(Modifier.size(8.dp).border(1.5.dp, tone, CircleShape))" in screen)
    }

    @Test
    fun `the card's data comes from what the app already has, and the brightness comes back only by a touch on the thumb`() {
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("the projection and when it began", "ProjectionService.projection.collectAsStateWithLifecycle()" in screen && "ProjectionService.startedAt.collectAsStateWithLifecycle()" in screen)
        assertTrue("the battery of the last device look", "PhoneNow.batteryPctNow()" in screen && "PhoneNow.batteryTempNow()" in screen)
        assertTrue("the device look feeds the percent", "batteryPct = it.batteryPct" in source("service/DeviceStateReader.kt"))
        assertTrue("the thumb's touch alone", "rule.touch(SystemClock.elapsedRealtime())" in screen && "mode.trackTouched(faded, why)\n                        touches++" in screen && "onTouch()" in screen)
        val effect = screen.substringAfter("LaunchedEffect(touches) {").substringBefore("DisposableEffect")
        assertTrue(effect, "mode.dim(false, why)" in effect && "delay(rule.msUntilFade(SystemClock.elapsedRealtime()))" in effect && "mode.dim(true)" in effect)
        // 0.4.1: and the screen lit again out of a pocket (the third); the swallowing of the rest of the screen still brings no brightness back (it only tells the pocket's plan B that the phone is in a hand).
        // 30/11/2026: and REau back in front with the mode on (the fourth).
        // 01/12/2026: and a touch anywhere in the 5 s after the fade (the fifth, in the screen's swallowing handler, which is not the function of that name below).
        // 01/12/2026: and the repair notice going up or out (the sixth).
        assertEquals("the thumb's touch, its moves, the screen lit out of a pocket, REau back in front, the free touch and the repair notice", 6, Regex("""touches\+\+""").findAll(screen).count())
        assertTrue("the free touch only when the rule says so", "if (rule.touchAnywhere(SystemClock.elapsedRealtime(), mode.screenDark())) {\n                    why = ScreenLockLog.BRIGHT_FREE\n                    mode.trackLit(why)\n                    touches++" in screen)
        assertFalse("a touch outside the track is no touch for the brightness", "touches++" in screen.substringAfter("private fun Modifier.swallowTouches("))
    }

    @Test
    fun `the thumb reads how far the finger moved before it consumes the move, or it never leaves its place`() {
        val track = source("ui/ScreenLockScreen.kt").substringAfter("private fun SlideTrack(")
        val read = track.indexOf("val step = change.positionChangeIgnoreConsumed().x")
        val consumed = track.indexOf("change.consume()", startIndex = track.indexOf("awaitPointerEvent()"))
        assertTrue("the move is read", read >= 0)
        assertTrue("before the consume (26/11/2026: the thumb stood still on the owner's phone)", read in 0 until consumed)
        assertTrue("and that reading is what moves the thumb", "dx += step" in track)
    }
}
