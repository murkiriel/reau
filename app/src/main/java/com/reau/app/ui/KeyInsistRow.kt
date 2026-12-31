package com.reau.app.ui

import androidx.compose.runtime.Composable
import com.reau.app.R
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings

/**
 * "Insistir quando o painel não responde ao ligar", on as it comes: a row of the debug build only, in the group "Avançado" ([AdvancedGroup]), in red. A release has no
 * row and always insists ([REauSettings.keyInsistInUse]). It counts when the dash is next turned on: no "now" chip.
 */
@Composable
internal fun KeyInsist(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(R.string.key_insist_title, R.string.key_insist_sub, R.string.key_insist, s.keyInsist, Advanced.KEY_INSIST, mode = mode) {
        change(s.copy(keyInsist = it))
    }
}
