package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SwitchRow

/**
 * The section "Compatibilidade do celular" (the id and the tag keep the first name, "Celular bloqueado"; renamed on 03/12/2026): what is there for the phones that do not
 * treat the app well. Two rows, the two most important together, both official (no "(teste)" or "(experimental)" in their names and no red letters, in the four languages):
 * - "Modo de bloqueio do REau": ONE switch for the whole function, the first setting of the screen after the section "Experimental" (which a release does not have). Its default depends
 *   on the phone's maker ([com.reau.app.settings.REauSettings.lockModeDefault]). On, it shows the button "Bloquear a tela" on the main screen, lights the screen again when it goes off,
 *   and shows REau over the lock screen when it lights. Read at each use, so it counts at once.
 * - "Codificador de vídeo" ([VideoEncoderChoice]), in every build since 03/12/2026: the phone's own encoder (the default) or Android's software one. Read when the video opens.
 */
@Composable
internal fun ScreenKeepGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    val rows = listOf<@Composable () -> Unit>({
        SwitchRow(
            stringResource(R.string.lock_mode_title), s.lockMode, { change(s.copy(lockMode = it)) }, "lock_mode", now = true,
            sub = stringResource(R.string.lock_mode_sub),
            info = Info(stringResource(R.string.lock_mode_title), stringResource(R.string.lock_mode_info)),
        )
    }, { VideoEncoderChoice(s, change) })
    SettingsGroup(R.drawable.ic_ms_smartphone, stringResource(R.string.group_screen_keep), rows, tag = "group_screen_keep")
}
