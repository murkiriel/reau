package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.ui.MainLook.Warning
import com.reau.app.ui.components.BridgeCard
import com.reau.app.ui.components.BridgeSide
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.ComponentLogic
import com.reau.app.ui.components.LocalScreenCovered
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.PrimaryPowerButton
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.season.Season
import com.reau.app.ui.theme.REauMono
import com.reau.app.ui.theme.LocalREauNight
import com.reau.app.ui.theme.REauTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The app's look: the Aurum theme, dark or light as the rider's "Tema" says (automatic by the sun, always light,
 * always dark), handed down by MainActivity ([LocalREauNight]); dark by default.
 */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = LocalREauNight.current
    SystemBarIcons(dark)
    REauTheme(dark = dark) {
        Surface(modifier = Modifier.fillMaxSize(), content = content)
    }
}

/**
 * The main screen: the warnings while something is wrong, the bridge card with both sides (and, while stopped, the card
 * mode's button under them, [MainExtras.onCard]), Ligar/Desligar, the shortcuts, the installed Android Auto and REau's version.
 * Only the content under the fixed top bar scrolls, and Ligar/Desligar stays pinned under it, in sight however many warnings there are. [clock] is
 * SystemClock.elapsedRealtime, for the time on Desligar.
 */
@Suppress("LongParameterList") // the state, its four ways out, and the clock the tests set
@Composable
fun MainScreen(
    state: MainUiState,
    onToggle: () -> Unit,
    onOpenAndroidAutoSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    extras: MainExtras = MainExtras(),
    clock: () -> Long = { android.os.SystemClock.elapsedRealtime() },
) {
    val p = state.projection
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val say: (String) -> Unit = { text -> scope.launch { snackbar.showSnackbar(text) } }
    AppTheme {
        val elapsed = rememberElapsed(p, state.startedAtMs, clock)
        Column(Modifier.fillMaxSize()) {
            val seasonMoving = Season.moves(projecting = p.phase != Phase.STOPPED, covered = extras.screenCovered)
            REauTopBar(brandLink = !extras.screenCovered, actions = {
                // The "?" of this screen, and the Help page (all the questions, by screen), one tap from the main screen.
                HelpAction(HelpScreenId.HOME, PodLook.podSide(p, state.podInUse))
                IconButton(extras.onOpenHelp, Modifier.size(48.dp).testTag("open_help")) {
                    MsIcon(R.drawable.ic_ms_lightbulb, 24.dp, LocalContentColor.current, description = stringResource(R.string.help_title))
                }
            }, seasonMoving = seasonMoving, startAction = { DonateAction(beating = !extras.screenCovered, PodLook.podSide(p, state.podInUse)) })
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().testTag("main_scroll").verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val warnings = WallpaperProblemText.warnings(state.wallpaperProblem) +
                        PodLook.permissionWarnings(p, state.podInUse, state.podPermissionMissing) +
                        PodLook.bluetoothWarnings(p, state.podInUse, state.podBluetoothOff) +
                        MainLook.warnings(p, state.battery, state.vpnHoldsREau, state.locationOff, state.wifiRadioOff, state.podInUse) +
                        MainLook.alertWarnings(state.alertLevel) +
                        MainLook.systemClosedWarnings(state.systemClosedAtMs != null) +
                        MainLook.keepAliveWarnings(state.keepAliveDue, state.systemClosedAtMs != null) + headsetWarnings(state.headsetNotice)
                    for (warning in warnings) Warning(warning, state, onOpenAndroidAutoSettings, extras)
                    if (p.podMode && p.phase == Phase.RUNNING) PodFallbackWarning()
                    if (extras.firstStepsShown) FirstStepsCard(extras.onDismissFirstSteps, PodLook.podSide(p, state.podInUse))
                    if (extras.whatsNewShown) WhatsNewCard(extras.onSeeWhatsNew, extras.onDismissWhatsNew)
                    extras.updateCard?.let { UpdateAvailableCard(it, extras.onDismissUpdate) }
                    CompositionLocalProvider(LocalScreenCovered provides extras.screenCovered) { BridgeCard(
                        headlineText(p), rememberSub(p, state), androidAutoSide(state), dashSide(state),
                        on = p.phase != Phase.STOPPED, elapsed = elapsed, onToggle = onToggle, withButton = false,
                        // The network server's icon; the card mode sends a picture and has no server to show. The pod mode has one: a browser sees the pod's picture.
                        aaOverlay = {
                            if (PodLook.serverBadgeShown(p)) {
                                ServerBadge(state.server.networkOn, extras.onOpenServer, Modifier.align(Alignment.TopEnd))
                            }
                        },
                        stopping = p.stopping, action = tryAgain(p, extras), below = { WallpaperButton(p, PodLook.podSide(p, state.podInUse), extras.onCard) },
                    ) }
                    ModeButtons(p, state.lockModeOn, extras, PodLook.podSide(p, state.podInUse))
                    ShortcutsHead(state, extras, snackbar)
                    Shortcuts(state, onOpenAndroidAutoSettings, onOpenSettings, extras, say)
                    FootLines(state)
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) {
                    Snackbar(it, Modifier.testTag("snackbar"), shape = MaterialTheme.shapes.small)
                }
            }
            // Ligar/Desligar stays under what scrolls: two or three warnings push the rest down, never the button out of sight.
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp)) {
                PrimaryPowerButton(p.phase != Phase.STOPPED, elapsed, onToggle, stopping = p.stopping)
            }
        }
        if (extras.whatsNewSheet) WhatsNewSheet(extras.onCloseWhatsNew)
    }
}

/** "Try again" on the card, only in its state ([askAgainShown]). */
@Composable
private fun tryAgain(p: Projection, extras: MainExtras): CardAction? =
    CardAction(stringResource(R.string.pod_back_try_again), "dash_try_again", extras.onAskDashAgain).takeIf { askAgainShown(p) }

/**
 * The time since the projection started, a second at a time, while it is not stopped. Handed down as a function and not as a
 * text: the second's tick is read only where the time is drawn (the button's own text), so it no longer recomposes the whole screen.
 */
@Composable
private fun rememberElapsed(p: Projection, startedAtMs: Long?, clock: () -> Long): () -> String? {
    val now = remember { mutableLongStateOf(clock()) }
    val running = p.phase != Phase.STOPPED && startedAtMs != null
    LaunchedEffect(running) {
        while (running) {
            now.longValue = clock()
            delay(TICK_MS)
        }
    }
    return { ComponentLogic.elapsedSince(running, startedAtMs, now.longValue) }
}

/** The Android Auto side, or the card mode's picture in its place. */
@Composable
private fun androidAutoSide(state: MainUiState): BridgeSide {
    val p = state.projection
    val kind = MainLook.androidAutoKind(p)
    return if (p.card) {
        BridgeSide(stringResource(R.string.side_label_picture), cardText(state.cardName), kind, "side_picture")
    } else {
        val value = ScreenText.androidAutoSide(p)
        BridgeSide(stringResource(R.string.side_label_android_auto), stringResource(value), kind, "side_android_auto")
    }
}

@Composable
private fun dashSide(state: MainUiState): BridgeSide {
    val p = state.projection
    val value = if (p.phase == Phase.PREPARING) R.string.link_connecting else ScreenText.dash(p)
    val art = PodLook.panelType(p, state.podInUse)
    // In the Tripper Pod mode the dash's place is the pod's: its name and its colour (stopped, the switch says which one the next start will use).
    if (PodLook.podSide(p, state.podInUse)) {
        val podValue = if (p.phase == Phase.STOPPED) R.string.link_off else value
        return BridgeSide(stringResource(R.string.side_label_pod), stringResource(podValue), PodLook.podKind(p), "side_pod", art)
    }
    return BridgeSide(stringResource(R.string.side_label_dash), stringResource(value), MainLook.dashKind(p), "side_dash", art)
}

/**
 * Which picture the card mode sends, as the home screen names it: "Wallpaper" for any picture, the built-in one or the rider's own (the owner's decision of
 * 17/12/2026: no "chosen picture (name)"), or the legibility card.
 */
@Composable
internal fun cardText(name: String?): String =
    if (name == null) stringResource(R.string.card_legibility) else stringResource(R.string.card_default)

@Composable
private fun headlineText(p: Projection): String {
    val route by com.reau.app.pod.PodRouteNow.route.collectAsStateWithLifecycle()
    return stringResource(ScreenText.headline(p.headline, route))
}

/**
 * The headline's line, as a function (see [rememberElapsed]); a start that failed says its reason there. While the dash is lost it
 * counts the seconds since it went, and only the text that shows it reads the clock.
 */
@Composable
private fun rememberSub(p: Projection, state: MainUiState): () -> String {
    val pod = PodLook.podSide(p, state.podInUse)
    val podPermissionMissing = state.podPermissionMissing
    // The resources of the configuration now in force. LocalResources is not enough: the activity's Resources is the same object after a change
    // of language (updated in place), so it never invalidated this function, and the line stayed in the old language until the app was reopened.
    // A configuration change gives LocalConfiguration a new value, hence new resources here, hence a new function handed to the card.
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val resources = remember(context, configuration) { context.createConfigurationContext(configuration).resources }
    val now = rememberNowWhile(p.headline == Headline.DASH_LOST)
    return {
        val away = p.dashAwayName
        if (p.headline == Headline.DASH_LOST && away != null) {
            resources.getString(R.string.dash_err_dash_gone, away)
        } else if (p.headline == Headline.DASH_LOST) {
            val (res, secs) = DashLostText.text(p.dashGoneAtMs, now.longValue)
            if (secs == null) resources.getString(res) else resources.getString(res, secs)
        } else {
            MainLook.sub(p, pod, podPermissionMissing)?.let { resources.getString(it) } ?: p.problem.orEmpty()
        }
    }
}

/** The monotonic clock, read again each second while [active]; a state, so that only what reads it is recomposed. */
@Composable
private fun rememberNowWhile(active: Boolean): LongState {
    val now = remember(active) { mutableLongStateOf(com.reau.app.util.MonotonicClock.nowMs()) }
    LaunchedEffect(active) {
        while (active) {
            now.longValue = com.reau.app.util.MonotonicClock.nowMs()
            delay(TICK_MS)
        }
    }
    return now
}

private const val TICK_MS = 1000L
