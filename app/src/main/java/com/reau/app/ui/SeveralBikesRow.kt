package com.reau.app.ui

import androidx.compose.runtime.Composable
import com.reau.app.R
import com.reau.app.settings.Advanced
import com.reau.app.settings.REauSettings

/**
 * "Parear mais de uma moto", off as it comes: a row of the debug build only, in the group "Avançado" ([AdvancedGroup]), in red, for both panels. A release has no row and keeps one pairing for each kind of panel
 * ([REauSettings.severalBikesInUse]).
 */
@Composable
internal fun SeveralBikes(s: REauSettings, change: (REauSettings) -> Unit, mode: ExperimentalMode = ExperimentalMode.PLAIN) {
    SettingSwitch(R.string.several_bikes_title, R.string.several_bikes_sub, R.string.several_bikes, s.severalBikes, Advanced.SEVERAL_BIKES, mode = mode) {
        change(s.copy(severalBikes = it))
    }
}
