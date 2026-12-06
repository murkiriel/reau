package com.reau.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.reau.app.R

/**
 * The one thing the rider has to know while the lock screen is up: Android Auto froze after a change of the USB and what to do about it (the guided repair,
 * [ScreenLockMode.repairNotice]), in one line under the header. Nothing is drawn while the notice is not up (an `if`, never an early return out of the screen's content).
 */
@Composable
internal fun RepairNotice(mode: ScreenLockMode) {
    if (mode.repairNotice) {
        Text(
            stringResource(R.string.lock_aa_repair), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = LockTrackText, textAlign = TextAlign.Center, modifier = Modifier.testTag("lock_aa_repair"),
        )
    }
}
