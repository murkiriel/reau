package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.ShortcutTile

/** The six shortcuts' rows. */
@Composable
@Suppress("LongParameterList")
internal fun ShortcutRows(
    single: Boolean, extras: MainExtras, say: (String) -> Unit, onOpenAndroidAutoSettings: () -> Unit, onOpenSettings: () -> Unit,
    unavailable: String?, screenTitle: String, permissions: String, wifi: String, aaSub: String, weather: String, podData: PodDataTile? = null,
) {
    // In the pod mode ([podData] is only there then) the words of the panel (its fit, its settings) are the pod's.
    val pod = podData != null
    TileRow(single, {
        ShortcutTile(
            R.drawable.ic_ms_fit_screen, screenTitle, stringResource(if (pod) R.string.tile_aa_screen_sub_pod else R.string.tile_aa_screen_sub),
            extras.onShowAndroidAuto, it,
            enabled = unavailable == null, reason = unavailable, onUnavailable = { why -> say("$screenTitle: ${why.lowercase()}.") },
            tag = "show_aa_screen",
        )
    }, {
        if (podData == null) {
            ShortcutTile(
                R.drawable.ic_ms_two_wheeler, stringResource(R.string.tile_wifi), wifi,
                extras.onOpenWifi, it, tag = "tile_wifi",
            )
        } else {
            // The Tripper Pod mode: dimmed until the pod has answered (or one is kept), and a tap says why.
            val title = stringResource(R.string.tile_wifi)
            ShortcutTile(
                R.drawable.ic_ms_two_wheeler, title, podData.sub, extras.onOpenWifi, it,
                enabled = podData.on, reason = podData.sub, onUnavailable = { why -> say("$title: ${why.lowercase()}.") }, tag = "tile_wifi",
            )
        }
    })
    TileRow(single, {
        ShortcutTile(
            R.drawable.ic_ms_directions_car, stringResource(R.string.tile_aa), aaSub, onOpenAndroidAutoSettings, it,
            external = true, tag = "aa_settings_shortcut",
        )
    }, {
        ShortcutTile(
            R.drawable.ic_ms_tune, stringResource(R.string.action_settings),
            stringResource(if (pod) R.string.tile_settings_sub_pod else R.string.tile_settings_sub), onOpenSettings, it,
            tag = "open_settings",
        )
    })
    TileRow(single, {
        ShortcutTile(R.drawable.ic_ms_shield, stringResource(R.string.tile_permissions), permissions, extras.onOpenPermissions, it, tag = "open_permissions")
    }, {
        ShortcutTile(
            R.drawable.ic_ms_lock, stringResource(R.string.tile_data), stringResource(R.string.tile_data_sub), extras.onOpenAboutData, it,
            tag = "open_about_data",
        )
    })
    TileRow(single, {
        ShortcutTile(
            R.drawable.ic_ms_weather, stringResource(R.string.tile_weather), weather, extras.onOpenWeather, it,
            tag = "tile_weather",
        )
    }, null)
}

/** Two shortcuts side by side, of the same height; or one to a line with [single]. */
@Composable
private fun TileRow(single: Boolean, left: @Composable (Modifier) -> Unit, right: (@Composable (Modifier) -> Unit)?) {
    if (single) {
        // One to a line, each at the full width ([MainLook.tilesInOneColumn]).
        left(Modifier.fillMaxWidth())
        right?.invoke(Modifier.fillMaxWidth())
        return
    }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        left(Modifier.weight(1f).fillMaxHeight())
        // A last shortcut with no pair takes the whole line; with one more shortcut it is side by side again.
        right?.invoke(Modifier.weight(1f).fillMaxHeight())
    }
}
