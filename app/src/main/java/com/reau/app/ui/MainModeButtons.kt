package com.reau.app.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.service.PanelRecoveryUi
import com.reau.app.service.Projection
import com.reau.app.service.ScreenLock
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.components.GoldBigButton

/**
 * Under the bridge card. Stopped: the card mode's outlined "Mandar o wallpaper". With the switch "Modo de bloqueio do REau (teste)" on, the projection running and the dash
 * ready ([ScreenLock.buttonShown]): "Bloquear a tela", the gold button of the screen (Desligar is the outlined one then), Ligar's own component a size smaller. The wallpaper
 * is NOT offered with the projection on: the card mode replaces Android Auto, and a start of it while a projection runs is ignored by the machine
 * ([com.reau.app.service.ProjectionMachine]: a start that finds the phase not stopped changes nothing), so the button would do nothing. Neither button is there in the pod mode
 * ([pod], [PodLook.podSide]): the pod has no picture to send, and the lock mode is the dash's ([ModeButtonsLook]).
 */
@Composable
internal fun ColumnScope.ModeButtons(p: Projection, lockModeOn: Boolean, extras: MainExtras, pod: Boolean = false) {
    if (ModeButtonsLook.cardShown(p, pod)) {
        GhostButton(R.drawable.ic_ms_image, stringResource(R.string.action_card), "card", extras.onCard, Modifier.align(Alignment.CenterHorizontally))
    }
    if (ModeButtonsLook.lockShown(p, lockModeOn, pod)) {
        GoldBigButton(
            R.drawable.ic_ms_lock, stringResource(R.string.action_lock_screen), extras.onLockScreen,
            Modifier.fillMaxWidth().height(56.dp).testTag("lock_screen"), iconSize = 26.dp, textSize = 18.sp, lineHeight = 22.sp,
        )
    }
    RecoverPicture(p, extras)
}

/**
 * "Recover the dash's picture (experimental)", a debug build's tool ([com.reau.app.dash.PanelRecovery]): with the projection running and the dash ready, a small button, in red
 * as every experimental text, and the line of what to try, in order. A release never shows either ([PanelRecoveryUi.buttonShown]).
 */
@Composable
private fun ColumnScope.RecoverPicture(p: Projection, extras: MainExtras, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG) {
    if (!PanelRecoveryUi.buttonShown(p.phase, p.dash, debugBuild)) return
    GhostButton(
        R.drawable.ic_ms_restart_alt, stringResource(R.string.recover_button), "recover_picture", extras.onRecoverPicture,
        Modifier.align(Alignment.CenterHorizontally), experimental = true,
    )
    Text(
        stringResource(R.string.recover_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.align(Alignment.CenterHorizontally).testTag("recover_hint"),
    )
}
