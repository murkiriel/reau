@file:Suppress("TooManyFunctions") // one small composable per part of the screen; splitting them would only scatter the same thing

package com.reau.app.ui

import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.data.PhoneNow
import com.reau.app.service.PocketSwipe
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionService
import com.reau.app.service.ScreenLock
import com.reau.app.service.ScreenLockLog
import com.reau.app.ui.components.ComponentLogic
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.brandTitle
import com.reau.app.ui.theme.JetBrainsMono
import com.reau.app.ui.theme.reauTracking
import com.reau.app.ui.theme.AtencaoTextoNoEscuro
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.Ouro
import com.reau.app.ui.theme.OuroSuave
import com.reau.app.ui.theme.REauTheme
import com.reau.app.ui.theme.StatusAtencao
import com.reau.app.ui.theme.StatusSucesso
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The ground of the lock screen: ABSOLUTE black, `#000000`. A conscious exception to the Aurum rule of never using pure black (Grafite is the dark ground everywhere
 * else): on an AMOLED screen a black pixel is a pixel switched off, and this screen stays lit for as long as the ride lasts, so every lit pixel counts for the battery
 * and the heat. No large lit area, and no pure white.
 */
internal val LockBlack = Color(0xFF000000)

/**
 * The colours of the texts and the card (0.4.1, the owner's decision of 29/11/2026): the app's own ivory and soft gold, at full strength, with the phone's brightness. They are the only
 * look the texts have: since the owner's decision of 01/12/2026 (the fifth of the day) they no longer fade, [ScreenLockMode.DIM_AFTER_MS] (5 s) after the light they are not drawn at all (the
 * screen is black but for the track and the thumb), and they come back whole at the next light.
 */
internal object LockInk {
    val brand = Ouro
    val clock = Marfim
    val label = OuroSuave
    val value = Marfim
    val detail = Marfim
    val outline = OuroSuave.copy(alpha = 0.45f)
}

/**
 * The thumb and its track are as strong when the rest of the screen is dark as when it is not (0.4.1, from the Xiaomi pilot's ride of 28/11/2026: at 1 % in the daylight the rider could not
 * see where to drag, dragged beside the track five times and left by the power button). They have a colour and an alpha of their own, as strong as the screen gives:
 * the thumb a full ivory disc, the track a full ivory outline twice as thick, its words nearly as strong. They are small, so the lit area stays small.
 */
internal val LockThumb = Marfim
internal val LockTrack = Marfim.copy(alpha = 0.90f)
internal val LockTrackText = Marfim.copy(alpha = 0.85f)
private val TRACK_OUTLINE = 2.dp

/**
 * The screen of the "Bloquear a tela" mode (0.3.95, in the style of the 0.4.0 prototype's lock screen): a small "REau", the time and the date, the seal "Projetando no
 * painel" (or, with the dash not receiving, "Reconectando ao painel": [ScreenLock.seal]), a card of three lines (Painel, Projeção, Bateria) with an outline and no fill, the
 * warning "Pare a moto antes de desbloquear" and, at the bottom, the track with the round thumb. Absolute black ground ([LockBlack]), no animation but the thumb's own.
 * Every touch is swallowed; only the thumb, dragged past [ScreenLock.UNLOCK_AT] of the track and let go, leaves the mode. The texts have their one look ([LockInk])
 * and the window the phone's own brightness when the lock begins; the same screen is the one over the phone's own lock screen when the screen-keep lights the screen
 * ([ScreenLockMode.overTheLock], 0.4.1), with one more thing, [KeepPause], in the whole texts; [ScreenLockMode.DIM_AFTER_MS] (5 s) later everything but the track and the thumb is gone (the screen is black,
 * not faded: the header, the card and the texts are not drawn at all), with the brightness still the phone's own ([ScreenLock.BrightnessRule.look], `FADED`), unless the phone is in a
 * pocket ([ScreenLockMode.screenDark]: the screen is off or black there, and the sensors decide). The thumb and the track keep their full colour and their brightness
 * ([LockThumb], [LockTrack]) until the screen goes black.
 *
 * The count of the times begins at the lock and again each time the screen is lit (0.4.1, the owner's decisions of 01/12/2026):
 *  - 0 to 5 s: as the phone has it;
 *  - 5 to 10 s: black but for the track and the thumb, the brightness the phone's own, and a touch ANYWHERE lights it again ([ScreenLock.BrightnessRule.touchAnywhere]);
 *  - from 10 s: the same, and only a touch on the track lights it (anywhere along the strip the thumb runs on);
 *  - from 30 s ([ScreenLock.BLACKOUT_AFTER_MS]): absolute black, the track and the thumb too ([BlackOut], a black layer over everything that takes no touch), and only now the
 *    window's brightness at the minimum ([ScreenLockMode.dim]); only a touch on the
 *    track's strip, where it is though it cannot be seen, lights it, and the thumb dragged past [ScreenLock.UNLOCK_AT] unlocks as always. While the notice of the guided repair of
 *    Android Auto is up ([ScreenLockMode.repairNotice]) it never goes dark and the brightness stays the phone's own: it is the one line the rider has to read. The notice going up
 *    lights the screen at once (the phone's own brightness, all the texts, the times begin again) and going out it begins them again from zero ([ScreenLock.BrightnessRule.notice]).
 * The screen lit again out of a pocket ([ScreenLockMode.litCount]) and REau coming back to the front with the mode on ([ScreenLockMode.frontCount]) bring the normal look back too,
 * and begin the times again. The brightness comes back to normal when this leaves the screen. One small line says not to use the power button.
 *
 * While the pocket's plan B is in ([ScreenLockMode.pocketDark]) none of it is drawn: the screen is absolute black and every touch is swallowed, the track's too.
 * The two are branches of `if`s, NEVER an early return out of the content: on the emulator, whose light sensor reads 0 lux, the plan B went in 5 s after the lock,
 * the content returned half way (`return@REauTheme`), and the composition's slot table was found broken when the activity was destroyed (ArrayIndexOutOfBounds in
 * its dispose, 28/11/2026).
 */
@Suppress("LongMethod") // the screen's one composition: the effects and the state their lambdas share are read by the layers below
@Composable
internal fun ScreenLockScreen(mode: ScreenLockMode, rule: ScreenLock.BrightnessRule = rememberLockRule(mode)) {
    var touches by remember { mutableIntStateOf(0) }
    // What brought the brightness back, for the log: the mode going in, a touch on the track or anywhere, or a drag that went on after the brightness had gone down.
    var why by remember { mutableStateOf(ScreenLockLog.BRIGHT_ENTER) }
    // The look: whole for 5 s; after, black but for the track and the thumb (`faded`, the brightness still the phone's own); black all over after 30 s, and only then the brightness at the
    // minimum. Out of a pocket only (see the kdoc above).
    var faded by remember { mutableStateOf(false) }
    var black by remember { mutableStateOf(false) }
    LaunchedEffect(touches) {
        faded = false
        black = false
        mode.blackout(false, why)
        mode.dim(false, why)
        delay(rule.msUntilFade(SystemClock.elapsedRealtime()))
        if (rule.faded(SystemClock.elapsedRealtime(), mode.screenDark())) faded = true
        delay(rule.msUntilBlack(SystemClock.elapsedRealtime()))
        if (rule.black(SystemClock.elapsedRealtime(), mode.screenDark())) {
            black = true
            mode.dim(true)
            mode.blackout(true)
        }
    }
    // Lit again out of a pocket (the proximity uncovered, or the light back after the plan B): the phone's own brightness, and the times begin again, each time.
    // Only a light that comes after the screen is composed counts: a second lock of the session begins with the count the first one left (it is never zeroed), and reading
    // that as a light would log `pocket` at the start instead of `enter` (the same guard as the front's, below).
    val litAtStart = remember { mode.litCount }
    val lit = mode.litCount
    LaunchedEffect(lit) {
        if (lit > litAtStart) {
            why = ScreenLockLog.BRIGHT_POCKET
            rule.lit(SystemClock.elapsedRealtime())
            mode.trackLit(why)
            touches++
        }
    }
    // Back in front with the mode still on (the notification shade, a system dialog, a call): the same, the brightness, the texts and the times begin again together.
    val frontAtStart = remember { mode.frontCount }
    val front = mode.frontCount
    LaunchedEffect(front) {
        if (front > frontAtStart) {
            why = ScreenLockLog.BRIGHT_FRONT
            rule.lit(SystemClock.elapsedRealtime())
            mode.trackLit(why)
            touches++
        }
    }
    // The notice of the guided repair of Android Auto going up lights the screen at once, even from the black or the fade (the brightness and the texts normal, the times begin
    // again), and nothing fades or goes black while it is up ([ScreenLock.BrightnessRule.notice]); going out, the times begin again from zero.
    // The help sheet open is held as the notice is: the screen stays lit and whole while the rider reads it, and begins its times again when it closes.
    val repair = mode.repairNotice
    var helpOpen by remember { mutableStateOf(false) }
    val noticeUp = repair || helpOpen
    LaunchedEffect(noticeUp) {
        if (rule.notice(noticeUp, SystemClock.elapsedRealtime())) {
            why = ScreenLockLog.BRIGHT_NOTICE
            touches++
        }
    }
    DisposableEffect(Unit) { onDispose { mode.dim(false) } }
    // Only the track and the thumb stay once the 5 s are past; with the repair notice up the screen is whole whatever the effect has caught up with (see [ScreenLock.BrightnessRule.notice]).
    val onlyTrack = faded && !noticeUp
    REauTheme(dark = true) {
        // The pocket's plan B or the screen, each under its own `if`: never an early return out of this content (see above).
        if (mode.pocketDark) PocketBlack(mode)
        if (!mode.pocketDark) Surface(
            Modifier.fillMaxSize().swallowTouches {
                mode.touched()
                // The 5 s after the screen has gone dark: a touch anywhere lights the screen again (the track's own touch, which this sees after it, has lit it already and finds nothing to do).
                if (rule.touchAnywhere(SystemClock.elapsedRealtime(), mode.screenDark())) {
                    why = ScreenLockLog.BRIGHT_FREE
                    mode.trackLit(why)
                    touches++
                }
            },
            color = LockBlack,
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                // The texts take what the track's strip leaves (the strip has its own fixed height, [TrackArea]): whole, or nothing at all with only the track under it (the area stays, so the
                // track stays where it was). A branch of an `if` inside, never an early return out of the content.
                LockTextsArea(mode, show = !onlyTrack, onHelp = { helpOpen = true }, Modifier.weight(1f))
                TrackArea(
                    mode.trackSlot,
                    onTouch = {
                        why = ScreenLockLog.BRIGHT_TOUCH
                        mode.slideTouched()
                        rule.touch(SystemClock.elapsedRealtime())
                        // Only a touch that lights a dark screen moves the track, and not under the finger: the move waits for the finger to leave (and is dropped if it unlocks).
                        mode.trackTouched(faded, why)
                        touches++
                    },
                    // A drag that lasts more than 5 s is made in the normal brightness: every move of the thumb counts as a touch (refreshed once a second at most).
                    onMove = {
                        if (rule.move(SystemClock.elapsedRealtime())) {
                            why = ScreenLockLog.BRIGHT_DRAG
                            touches++
                        }
                    },
                    onAbort = mode::slideAborted,
                    onDone = mode::slideDone,
                    onRelease = mode::trackReleased,
                    refusedUnlocks = mode.unlockRefused,
                ) { mode.swiped() }
            }
            // The rule says no black while the notice is up; the `&&` hides the layer in the very frame the notice rises, before the effect has put `black` back.
            BlackOut(black && !noticeUp)
        }
        if (helpOpen) HelpSheet(HelpScreenId.LOCK) { helpOpen = false }
    }
}

/**
 * The rule of the times for one lock, counting from the moment the screen is composed. The notice of the guided repair already up when the mode begins is the rule's state from the
 * start, not a change. [ScreenLockScreen] takes it as a parameter only so that a screen test hands it one that began long ago (the black at once, with no wait for 30 s): the app never does.
 */
@Composable
private fun rememberLockRule(mode: ScreenLockMode): ScreenLock.BrightnessRule = remember {
    ScreenLock.BrightnessRule(ScreenLockMode.DIM_AFTER_MS, SystemClock.elapsedRealtime()).also { it.notice(mode.repairNotice, SystemClock.elapsedRealtime()) }
}

/**
 * The room the texts have: what the screen leaves over the track's strip (the weight of the screen's column; the strip is of a fixed height, so a text that does not fit can never
 * squeeze the track out of the screen, 01/12/2026). [show] false leaves the room empty (the 5 s: only the track). The texts are the header (the small "REau", the time, the date, the
 * seal, the repair notice) at the top and the card with the warning and the two small paragraphs half way between it and the track, as when the three were the column's children.
 *
 * The spaces (the top margin, the gaps, the blank line) give way by the HEIGHT there is, not by the font alone: the texts are laid out roomy and, if they come out taller than the room
 * ([ScreenLock.TextGaps.overflows]), once, tight ([ScreenLock.TextGaps.TIGHT]); it is asked again when the room or the repair notice changes. The text itself never shrinks here (the
 * hint's own step down, [LockHintText], is the only thing that does). If it does not fit even tight (a font at its largest, a short screen, the notice up) the texts scroll in
 * their room, clipped by it: the rider is stopped when he unlocks, and nothing is lost nor does the track lose a pixel.
 */
@Composable
private fun LockTextsArea(mode: ScreenLockMode, show: Boolean, onHelp: () -> Unit, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth().testTag("lock_texts_area")) {
        val room = constraints.maxHeight
        // What the texts keep for the time they are away (the 5 s take them out, each light brings them back): see [LockKept].
        val context = LocalContext.current
        val locale = LocalConfiguration.current.locales[0]
        val density = LocalDensity.current
        val kept = remember(context, locale, density, constraints.maxWidth) {
            LockKept(DateFormat.getTimeFormat(context), SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale))
        }
        var tight by remember(room, mode.repairNotice) { mutableStateOf(false) }
        val gaps = if (tight) ScreenLock.TextGaps.TIGHT else ScreenLock.TextGaps.ROOMY
        if (show) Column(
            Modifier.fillMaxWidth().testTag("lock_texts").verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
                .onSizeChanged { if (ScreenLock.TextGaps.overflows(it.height, room)) tight = true }
                .padding(top = gaps.topDp.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LockTexts(mode, gaps, kept)
        }
        // The "?" with the texts, at the top on the right (as they, it goes at the 5 s and comes back at each light): the sheet is the screen's own ([ScreenLockScreen]).
        if (show) HelpButton(
            HelpScreenId.LOCK, onHelp, Modifier.align(Alignment.TopEnd).padding(top = (gaps.topDp - 10f).dp, end = 12.dp), tint = LockInk.label,
        )
    }
}

/**
 * What the texts keep while the screen is composed, though the texts themselves leave it at the 5 s and come back at each light (01/12/2026, the review): the time and date formats (not made
 * again at each light) and the size each of the two small paragraphs found it fits at ([LockHintText]: they would begin again at [ScreenLock.HINT_SP] and shrink a step a frame, which
 * blinked). It is made again when the density, the font or the width changes, for the sizes depend on them.
 */
internal class LockKept(val timeFormat: java.text.DateFormat, val dateFormat: SimpleDateFormat) {
    /** The size, in sp, each hint (by its text) fitted at. Read when a hint comes back; written as one shrinks. */
    val hintSizes: MutableMap<String, Float> = HashMap()
}

/**
 * What the lock screen says, the two children the texts' column spreads from the top and the zero-height third that makes the card sit half way (header, card, nothing: the room that
 * is left is shared in two): all of it is here, so the 5 s can leave it out whole and keep only the track ([ScreenLockScreen]).
 */
@Composable
private fun LockTexts(mode: ScreenLockMode, gaps: ScreenLock.TextGaps, kept: LockKept) {
    LockHeader(mode, gaps, kept)
    Column(
        Modifier.padding(horizontal = TRACK_MARGIN), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gaps.cardDp.dp),
    ) {
        LockCard()
        Text(
            stringResource(R.string.lock_stop_first), style = MaterialTheme.typography.bodyMedium, color = LockInk.detail,
            textAlign = TextAlign.Center,
        )
        LockHint(gaps, kept)
        // Only on the screen the screen-keep put over the phone's own lock screen, and only here, with the whole texts (the 5 s take it out with them).
        if (mode.overTheLock) KeepPause(mode)
    }
    Spacer(Modifier.height(0.dp))
}

/**
 * The track's area: the strip [ScreenLock.TrackRotation.SLOTS] heights tall at the bottom of the screen, where the track and the thumb take the one [slot] says (the lowest is slot 0, the
 * place they always had), the others empty. The area is always the whole strip and of a FIXED height (the bottom margin and [ScreenLock.TrackRotation.stripDp]; the texts above take what is left of the
 * screen, [LockTextsArea]), so the texts never move with the track nor can they take its height; the heights are one over the other with [ScreenLock.TrackRotation.GAP_DP] between
 * them, none over another. Against burn-in of the OLED: each light of the screen gives the next slot ([ScreenLockMode.trackLit]).
 */
@Composable
@Suppress("LongParameterList") // the slot, the track's four callbacks and its unlock
private fun TrackArea(
    slot: Int,
    onTouch: () -> Unit,
    onMove: () -> Unit,
    onAbort: (Float) -> Unit,
    onDone: (Long) -> Unit,
    onRelease: () -> Unit,
    refusedUnlocks: Int,
    onUnlock: () -> Unit,
) {
    // Up from the bottom edge (the home gesture) and in from the sides (the back gesture): the track's margin, and its bottom padding, keep the thumb out of both.
    val bottom = maxOf(TRACK_BOTTOM_MIN, WindowInsets.systemGestures.asPaddingValues().calculateBottomPadding() + 24.dp)
    Box(
        Modifier.fillMaxWidth().height(bottom + ScreenLock.TrackRotation.stripDp().dp).testTag("lock_track_area"),
        contentAlignment = Alignment.BottomCenter,
    ) {
        SlideTrack(
            Modifier.padding(start = TRACK_MARGIN, end = TRACK_MARGIN, bottom = bottom + ScreenLock.TrackRotation.riseDp(slot).dp),
            onTouch, onMove, onAbort, onDone, onRelease, refusedUnlocks, onUnlock,
        )
    }
}

/**
 * The black of the screen after 30 s (0.4.1): a layer of absolute black over the whole screen, the track and the thumb included, drawn last. It has no touch handling of its own, so
 * every touch goes through it to what is under: the screen's swallowing of them and the track, which is still there and still answers, so a touch on its strip lights the
 * screen again and the thumb still unlocks. A branch of an `if`, never an early return (see [ScreenLockScreen]).
 */
@Composable
private fun BlackOut(on: Boolean) {
    if (on) Box(Modifier.fillMaxSize().background(LockBlack).testTag("lock_black"))
}

/**
 * The pocket's plan B on the screen: absolute black, nothing drawn, and every touch swallowed and counted for nothing but one thing: a long straight swipe of one finger
 * ([PocketSwipe]) takes the plan B out ([ScreenLockMode.pocketSwiped]), so the rider can always get the screen back with his hand, in the dark, with no sensor to agree.
 */
@Composable
private fun PocketBlack(mode: ScreenLockMode) {
    val swipe = remember { PocketSwipe() }
    Box(Modifier.fillMaxSize().background(LockBlack).pocketSwipe(swipe, mode::pocketSwiped).testTag("lock_pocket_dark"))
}

/** Swallows every touch and tells [onSwiped] once when [swipe] says the finger went the long way. */
private fun Modifier.pocketSwipe(swipe: PocketSwipe, onSwiped: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val changes = awaitPointerEvent().changes
            val down = changes.filter { it.pressed }
            val first = down.firstOrNull()
            when {
                first == null -> swipe.end()
                !swipe.following && changes.any { it.pressed && !it.previousPressed } && down.size == 1 ->
                    swipe.begin(first.position.x, first.position.y, first.uptimeMillis, size.width.toFloat())
                swipe.move(first.position.x, first.position.y, first.uptimeMillis, down.size) -> onSwiped()
            }
            changes.forEach { it.consume() }
        }
    }
}

/**
 * The two small paragraphs under "Stop the bike before unlocking", taking nothing away: the power button ends the lock (and on some phones is what lets the system close
 * REau), so the first says not to use it and the second says the screen will go off in a pocket. A blank line (one line of the text above) sits between that sentence and
 * these two; the paragraphs are each their own [LockHintText], so each one is whole by itself, and both go with the other texts at the 5 s (same [LockInk]).
 */
@Composable
private fun LockHint(gaps: ScreenLock.TextGaps, kept: LockKept) {
    // The blank line of the text above is one line; a text that does not fit the room gives it up ([ScreenLock.TextGaps.blankLine]).
    val blankLine = if (gaps.blankLine) with(LocalDensity.current) { MaterialTheme.typography.bodyMedium.lineHeight.toDp() } else 0.dp
    Column(Modifier.padding(top = blankLine), verticalArrangement = Arrangement.spacedBy(HINT_PARAGRAPHS_GAP)) {
        LockHintText(stringResource(R.string.lock_hint_power), LockInk.detail, kept = kept.hintSizes)
        LockHintText(stringResource(R.string.lock_hint_pocket), LockInk.detail, tag = "lock_hint_pocket", kept = kept.hintSizes)
    }
}

private val HINT_PARAGRAPHS_GAP = 4.dp

/**
 * "Apagar a tela nesta viagem" (0.4.1): the way out of the screen-keep for the ride, a discreet button under the two small paragraphs of the screen the screen-keep put over the phone's
 * own lock screen ([ScreenLockMode.overTheLock]). It keeps the old screen's function (the screen is not lit again until the next projection, the saved switch stays: [LockOverHost.pauseByRider]).
 * Its touch is its own (it consumes the press), so a touch on it never counts as a touch anywhere.
 */
@Composable
private fun KeepPause(mode: ScreenLockMode) {
    TextButton(onClick = mode::keepPause, Modifier.testTag("lock_keep_pause")) {
        Text(stringResource(R.string.screen_keep_lock_pause), style = MaterialTheme.typography.labelMedium, color = LockInk.label, textAlign = TextAlign.Center)
    }
}

/**
 * The hint's text, always whole (0.4.1: on a 1080 by 2400 phone the one line, with `softWrap = false` and no width limit, came out cut off on both sides). It takes the
 * width of the card's column and may break onto a second line, centred; if two lines are still not enough (a long translation, the system's text size at its largest) its
 * size goes down a step at a time ([ScreenLock.HINT_STEP_SP]) until it fits, never under [ScreenLock.HINT_MIN_SP]. Clipping is the last resort of a text that cannot fit even there.
 */
@Composable
internal fun LockHintText(
    text: String, color: Color, tag: String = "lock_hint_power",
    /** The sizes found so far, by text ([LockKept.hintSizes]): the hint comes back at the size that fitted, not at [ScreenLock.HINT_SP] shrinking again. By default its own, for as long as it is composed. */
    kept: MutableMap<String, Float> = remember(LocalDensity.current) { HashMap() },
) {
    var size by remember(text) { mutableFloatStateOf(kept[text] ?: ScreenLock.HINT_SP) }
    Text(
        text, style = MaterialTheme.typography.labelSmall.copy(fontSize = size.sp), color = color, textAlign = TextAlign.Center,
        maxLines = ScreenLock.HINT_LINES, overflow = TextOverflow.Clip,
        onTextLayout = { if (it.hasVisualOverflow) { size = ScreenLock.smallerHint(size); kept[text] = size } },
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/** The small "REau", the time, the date and the seal, and under them the one line of the guided repair while it is up ([RepairNotice]). */
@Composable
private fun LockHeader(mode: ScreenLockMode, gaps: ScreenLock.TextGaps, kept: LockKept) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(CLOCK_MS)
        }
    }
    Column(
        Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(gaps.headerDp.dp),
    ) {
        Text(
            brandTitle(stringResource(R.string.app_name), LockInk.brand),
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp), color = LockInk.clock,
        )
        Text(kept.timeFormat.format(now), style = MaterialTheme.typography.displaySmall.copy(fontSize = 64.sp, lineHeight = 68.sp), color = LockInk.clock)
        Text(kept.dateFormat.format(now), style = MaterialTheme.typography.bodyMedium, color = LockInk.label)
        Seal()
        RepairNotice(mode)
    }
}

/**
 * The seal under the date, from [ScreenLock.seal] (the same state the card's "Painel" line reads): "Projetando no painel" with a green dot, or "Reconectando ao painel" with an
 * amber one while the dash is lost or being looked for; the dot is drawn as an outline, not filled. Nothing for a state in which nothing is being tried again.
 */
@Composable
private fun Seal() {
    val projection by ProjectionService.projection.collectAsStateWithLifecycle()
    SealView(ScreenLock.seal(projection))
}

/** The seal for a [seal] already decided (what the screen's own test composes). */
@Composable
internal fun SealView(seal: ScreenLock.Seal) {
    if (seal != ScreenLock.Seal.NONE) {
        val projecting = seal == ScreenLock.Seal.PROJECTING
        val tone = if (projecting) StatusSucesso else StatusAtencao
        Row(
            Modifier.border(1.dp, tone, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 7.dp).testTag("lock_seal"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).border(1.5.dp, tone, CircleShape))
            Text(
                stringResource(if (projecting) R.string.lock_projecting else R.string.lock_reconnecting),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (projecting) LockInk.value else AtencaoTextoNoEscuro,
            )
        }
    }
}

/**
 * The card of three lines, an outline and no fill: Painel (connected or not), Projeção (the time since it was switched on, minutes and seconds) and Bateria (the
 * percent and the temperature of the last device look). What the app does not have shows "-". Only this card is redrawn at each second.
 */
@Composable
private fun LockCard() {
    val projection by ProjectionService.projection.collectAsStateWithLifecycle()
    val startedAt by ProjectionService.startedAt.collectAsStateWithLifecycle()
    var tick by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var battery by remember { mutableStateOf(ScreenLock.batteryText(PhoneNow.batteryPctNow(), PhoneNow.batteryTempNow())) }
    LaunchedEffect(Unit) {
        while (true) {
            tick = SystemClock.elapsedRealtime()
            battery = ScreenLock.batteryText(PhoneNow.batteryPctNow(), PhoneNow.batteryTempNow())
            delay(TICK_MS)
        }
    }
    val rows = listOf(
        stringResource(R.string.lock_card_panel) to panelText(projection),
        stringResource(R.string.lock_card_projection) to (ComponentLogic.elapsedSince(startedAt != null, startedAt, tick) ?: "-"),
        stringResource(R.string.lock_card_battery) to battery,
    )
    Column(Modifier.fillMaxWidth().border(1.dp, LockInk.outline, RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 6.dp)) {
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) HorizontalDivider(thickness = 1.dp, color = LockInk.outline)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    label.uppercase(), color = LockInk.label,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMono, fontSize = 12.sp, letterSpacing = reauTracking(1.sp)),
                )
                Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp), color = LockInk.value)
            }
        }
    }
}

/** The dash's side of the card: the link's own words ("Conectado" ...); the pace is not known here, so it is not said. */
@Composable
private fun panelText(p: Projection): String = stringResource(ScreenText.dash(p))

/**
 * A touch anywhere does nothing: it is taken here, so it never reaches the screens under this one. [onDown] is told each finger that goes down, wherever it lands
 * (the track's own included, which this sees after it): the pocket's plan B counts a touched phone as one that is in a hand.
 */
private fun Modifier.swallowTouches(onDown: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent().changes.forEach {
                if (it.pressed && !it.previousPressed) onDown()
                it.consume()
            }
        }
    }
}

/**
 * The track with the round thumb at its left and "Arraste para desbloquear": the rider has to touch the thumb and drag it to the right; let go before
 * [ScreenLock.UNLOCK_AT] of the way and it goes back to the start, past it [onUnlock] is called. A touch that does not start on the thumb drags nothing.
 * It goes back to the start too when Android's own prompt turned the unlock down ([refusedUnlocks] went up: the PIN prompt cancelled, [ScreenLockMode.swiped]).
 */
@Composable
private fun SlideTrack(
    modifier: Modifier,
    onTouch: () -> Unit,
    onMove: () -> Unit,
    onAbort: (Float) -> Unit,
    onDone: (Long) -> Unit,
    onRelease: () -> Unit, refusedUnlocks: Int,
    onUnlock: () -> Unit,
) {
    val density = LocalDensity.current
    val thumbPx = with(density) { THUMB.toPx() }
    val padPx = with(density) { PAD.toPx() }
    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragPx by remember(refusedUnlocks) { mutableFloatStateOf(0f) }
    val travel = (widthPx - thumbPx - 2 * padPx).coerceAtLeast(0f)
    Box(
        modifier.fillMaxWidth().height(ScreenLock.TrackRotation.HEIGHT_DP.dp).systemGestureExclusion().clip(CircleShape)
            .border(TRACK_OUTLINE, LockTrack, CircleShape).testTag("lock_track").onSizeChanged { widthPx = it.width.toFloat() }
            // The refused unlocks are a key too: each one gives the thumb a new place, and a gesture that did not begin again would go on moving the old one, which is no longer drawn.
            .pointerInput(travel, refusedUnlocks) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    // A little wider than the disc itself ([ScreenLock.THUMB_SLOP]): a gloved thumb that lands just beside it still takes it.
                    val onThumb = ScreenLock.hitsThumb(
                        down.position.x, down.position.y, padPx + thumbPx / 2, size.height / 2f, thumbPx / 2, padPx + thumbPx / 2 * ScreenLock.THUMB_SLOP,
                    )
                    // Any touch that lands on the track, along its whole strip, brings the brightness back.
                    onTouch()
                    var dx = 0f
                    // For the log: when the finger went down and how far along the track the thumb got.
                    val downAtMs = SystemClock.elapsedRealtime()
                    var farthest = 0f
                    var unlocking = false
                    try {
                        do {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            // The move is read before the change is consumed: positionChange() of a consumed change is zero, which left the thumb still
                            // (0.3.93 on the owner's phone, 26/11/2026). The ignore-consumed reading also stands if something above consumed it first.
                            val step = change.positionChangeIgnoreConsumed().x
                            change.consume()
                            if (step != 0f) onMove()
                            if (onThumb) {
                                dx += step
                                dragPx = dx.coerceIn(0f, travel)
                                farthest = maxOf(farthest, ScreenLock.progress(dragPx, travel))
                            }
                        } while (change.pressed)
                        unlocking = onThumb && ScreenLock.unlocked(ScreenLock.progress(dragPx, travel))
                    } finally {
                        // The finger is up, or the gesture was cancelled (the input restarted, the screen left): the track's move that a light on this touch held back is made now. An
                        // unlock never moves it: the mode ends and drops it.
                        if (!unlocking) onRelease()
                    }
                    if (unlocking) {
                        onDone(SystemClock.elapsedRealtime() - downAtMs)
                        onUnlock()
                    } else {
                        // A drag let go short of the end (the thumb moved at all) is said, with how far it got.
                        if (onThumb && farthest > 0f) onAbort(farthest)
                        dragPx = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        SlideWords()
        Box(
            Modifier.align(Alignment.CenterStart).offset { IntOffset((padPx + dragPx).roundToInt(), 0) }.size(THUMB).clip(CircleShape)
                .background(LockThumb).testTag("lock_thumb"),
            contentAlignment = Alignment.Center,
        ) {
            MsIcon(R.drawable.ic_ms_chevron_right, 28.dp, LockBlack)
        }
    }
}

/**
 * "Arraste para desbloquear", only in the room to the right of the thumb at rest, centred in it, never under the thumb (0.4.1: at the font scale of 2.0 the words were
 * centred in the whole track and the thumb covered their beginning). They may take two lines and, when two lines are still too much for the track's height or for its
 * width (a long translation, the system's text at its largest), their size goes down a step at a time ([ScreenLock.smallerSlide]) until they fit.
 */
@Composable
private fun BoxScope.SlideWords() {
    val text = stringResource(R.string.lock_slide)
    val density = LocalDensity.current
    val roomPx = with(density) { ScreenLock.SLIDE_ROOM_DP.dp.roundToPx() }
    var size by remember(text, density) { mutableFloatStateOf(ScreenLock.SLIDE_SP) }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = size.sp, lineHeight = (size * SLIDE_LINE_HEIGHT).sp),
        color = LockTrackText, textAlign = TextAlign.Center, maxLines = ScreenLock.SLIDE_LINES, overflow = TextOverflow.Clip,
        onTextLayout = {
            if (ScreenLock.slideOverflows(it.hasVisualOverflow, it.size.height, roomPx)) size = ScreenLock.smallerSlide(size)
        },
        modifier = Modifier.align(Alignment.CenterEnd).padding(start = ScreenLock.SLIDE_START_DP.dp, end = ScreenLock.SLIDE_END_DP.dp)
            .fillMaxWidth().testTag("lock_slide_text"),
    )
}

private const val SLIDE_LINE_HEIGHT = 1.25f

private val THUMB = ScreenLock.TrackRotation.THUMB_DP.dp

/** The track's margin from each side of the screen, and the least its bottom padding is: out of the gesture navigation's edges. */
private val TRACK_MARGIN = 32.dp
private val TRACK_BOTTOM_MIN = 72.dp
private val PAD = ScreenLock.TrackRotation.PAD_DP.dp
private const val CLOCK_MS = 15_000L
private const val TICK_MS = 1_000L
