package com.reau.app.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.service.LockCountdown
import com.reau.app.service.PanelRecoveryUi
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.service.ScreenLock
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.components.GoldBigButton

/**
 * Under the bridge card. Stopped: the card mode's outlined "Mandar o wallpaper". With the switch "Modo de bloqueio do REau (teste)" on, the projection running and the dash
 * ready ([ScreenLock.buttonShown]): "Bloquear a tela", the gold button of the screen (Desligar is the outlined one then), Ligar's own component a size smaller. The wallpaper
 * is NOT offered with the projection on: the card mode replaces Android Auto, and a start of it while a projection runs is ignored by the machine
 * ([com.reau.app.service.ProjectionMachine]: a start that finds the phase not stopped changes nothing), so the button would do nothing.
 */
@Composable
internal fun ColumnScope.ModeButtons(p: Projection, lockModeOn: Boolean, extras: MainExtras) {
    if (p.phase == Phase.STOPPED && !p.stopping) {
        GhostButton(R.drawable.ic_ms_image, stringResource(R.string.action_card), "card", extras.onCard, Modifier.align(Alignment.CenterHorizontally))
    }
    if (ScreenLock.buttonShown(lockModeOn, p.phase, p.dash)) LockScreenButton(extras)
    RecoverPicture(p, extras)
}

/**
 * "Bloquear a tela" and, while its countdown runs ([LockCountdown], 0.4.1), the bar that fills in 5 s over it and the seconds left in its text ("Bloqueando em 5", "4"...). The
 * button is the same either way (a touch on it locks at once); its place on the window goes to [LockCountdownUi.bounds], so a touch on it is not taken for a touch beside it, and its
 * coming on the screen and leaving it are told to the countdown ([LockCountdownUi.onVisible]), which begins only with the button there.
 */
@Composable
private fun LockScreenButton(extras: MainExtras) {
    val countdown = LocalLockCountdown.current
    DisposableEffect(countdown) {
        countdown?.onVisible?.invoke(true)
        onDispose { countdown?.onVisible?.invoke(false) }
    }
    val since = countdown?.sinceMs
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(since) {
        if (since != null) {
            while (true) {
                elapsed = SystemClock.elapsedRealtime() - since
                androidx.compose.runtime.withFrameMillis { }
            }
        }
    }
    val seconds = LockCountdown.secondsLeft(elapsed)
    val label = if (since == null) stringResource(R.string.action_lock_screen) else stringResource(R.string.action_lock_countdown, seconds)
    val description = if (since == null) null else stringResource(R.string.action_lock_countdown_cd, seconds)
    Box(
        Modifier.fillMaxWidth().height(56.dp).onGloballyPositioned { countdown?.bounds = it.boundsInWindow() },
    ) {
        GoldBigButton(
            R.drawable.ic_ms_lock, label, extras.onLockScreen,
            Modifier.fillMaxSize().testTag("lock_screen").semantics { description?.let { stateDescription = it } },
            iconSize = 26.dp, textSize = 18.sp, lineHeight = 22.sp,
        )
        // Over the button, taking no touch (it has no handler of its own): the touch goes through to the button.
        if (since != null) {
            Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).testTag("lock_countdown")) {
                val bar = MaterialTheme.colorScheme.onPrimary.copy(alpha = BAR_ALPHA)
                Box(Modifier.fillMaxHeight().fillMaxWidth(LockCountdown.fraction(elapsed)).background(bar))
            }
        }
    }
}

private const val BAR_ALPHA = 0.22f

/**
 * "Recover the dash's picture", a debug build's tool ([com.reau.app.dash.PanelRecovery]): with the projection running and the dash ready, a small button and the line of what
 * to try, in order. A release never shows either ([PanelRecoveryUi.buttonShown]).
 */
@Composable
private fun ColumnScope.RecoverPicture(p: Projection, extras: MainExtras, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {
    if (!PanelRecoveryUi.buttonShown(p.phase, p.dash, debugBuild)) return
    GhostButton(
        R.drawable.ic_ms_restart_alt, stringResource(R.string.recover_button), "recover_picture", extras.onRecoverPicture,
        Modifier.align(Alignment.CenterHorizontally),
    )
    Text(
        stringResource(R.string.recover_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.align(Alignment.CenterHorizontally).testTag("recover_hint"),
    )
}
