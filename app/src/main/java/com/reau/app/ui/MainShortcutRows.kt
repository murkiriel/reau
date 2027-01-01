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
import com.reau.app.settings.PanelType
import com.reau.app.ui.components.ShortcutTile

/** The shortcuts' rows: [shortcuts] two by two, the last one with no pair on the whole line. */
@Composable
@Suppress("LongParameterList")
internal fun ShortcutRows(
    single: Boolean, extras: MainExtras, say: (String) -> Unit, onOpenAndroidAutoSettings: () -> Unit, onOpenSettings: () -> Unit,
    unavailable: String?, screenTitle: String, permissions: String, wifi: String, aaSub: String, weather: String, podData: PodDataTile? = null,
    trips: String? = null,
) {
    // In the pod mode ([podData] is only there then) the words of the panel (its fit, its settings) are the pod's.
    val pod = podData != null
    val tile: @Composable (Shortcut, Modifier) -> Unit = { which, modifier ->
        when (which) {
            Shortcut.AA_SCREEN -> ShortcutTile(
                R.drawable.ic_ms_fit_screen, screenTitle, stringResource(if (pod) R.string.tile_aa_screen_sub_pod else R.string.tile_aa_screen_sub),
                extras.onShowAndroidAuto, modifier,
                enabled = unavailable == null, reason = unavailable, onUnavailable = { why -> say("$screenTitle: ${why.lowercase()}.") },
                tag = "show_aa_screen",
            )
            Shortcut.TRIPS -> TripsTile(trips.orEmpty(), extras, modifier)
            Shortcut.WALLPAPER -> WallpaperTile(extras, modifier)
            Shortcut.WEATHER -> WeatherTile(weather, extras, modifier)
            // While a motorcycle is being added it says so, in either mode: that is where it is given up.
            Shortcut.BIKE_DATA -> BikeTile(bikeAddingTile() ?: podData, wifi, extras, say, modifier)
            Shortcut.SETTINGS -> ShortcutTile(
                R.drawable.ic_ms_tune, stringResource(R.string.action_settings),
                stringResource(if (pod) R.string.tile_settings_sub_pod else R.string.tile_settings_sub), onOpenSettings, modifier,
                tag = "open_settings",
            )
            Shortcut.ANDROID_AUTO -> ShortcutTile(
                R.drawable.ic_ms_directions_car, stringResource(R.string.tile_aa), aaSub, onOpenAndroidAutoSettings, modifier,
                external = true, tag = "aa_settings_shortcut",
            )
            Shortcut.PERMISSIONS -> ShortcutTile(
                R.drawable.ic_ms_shield, stringResource(R.string.tile_permissions), permissions, extras.onOpenPermissions, modifier, tag = "open_permissions",
            )
            Shortcut.YOUR_DATA -> DataTile(extras, modifier)
        }
    }
    shortcuts(pod, trips != null).chunked(2).forEach { pair ->
        val second = pair.getOrNull(1)
        val right: (@Composable (Modifier) -> Unit)? = if (second == null) null else { m -> tile(second, m) }
        TileRow(single, { tile(pair[0], it) }, right)
    }
}

/** "Dados da moto": the dash's, or in the Tripper Pod mode ([podData]) the pod's. */
@Composable
private fun BikeTile(podData: PodDataTile?, wifi: String, extras: MainExtras, say: (String) -> Unit, modifier: Modifier) {
    if (podData == null) {
        ShortcutTile(
            R.drawable.ic_ms_two_wheeler, stringResource(R.string.tile_wifi), wifi,
            extras.onOpenWifi, modifier, tag = "tile_wifi", oneLine = wifi == bikeTileNickname(PanelType.DASH),
        )
    } else {
        // The Tripper Pod mode: dimmed until the pod has answered (or one is kept), and a tap says why.
        val title = stringResource(R.string.tile_wifi)
        ShortcutTile(
            R.drawable.ic_ms_two_wheeler, title, podData.sub, extras.onOpenWifi, modifier,
            enabled = podData.on, reason = podData.sub, onUnavailable = { why -> say("$title: ${why.lowercase()}.") }, tag = "tile_wifi",
            oneLine = podData.sub == bikeTileNickname(PanelType.POD),
        )
    }
}

@Composable
private fun WallpaperTile(extras: MainExtras, modifier: Modifier) {
    ShortcutTile(
        R.drawable.ic_ms_image, stringResource(R.string.group_card), stringResource(R.string.tile_card_sub), extras.onOpenWallpaper, modifier,
        tag = "open_wallpaper",
    )
}

@Composable
private fun WeatherTile(weather: String, extras: MainExtras, modifier: Modifier) {
    ShortcutTile(R.drawable.ic_ms_weather, stringResource(R.string.tile_weather), weather, extras.onOpenWeather, modifier, tag = "tile_weather")
}

@Composable
private fun DataTile(extras: MainExtras, modifier: Modifier) {
    ShortcutTile(
        R.drawable.ic_ms_lock, stringResource(R.string.tile_data), stringResource(R.string.tile_data_sub), extras.onOpenAboutData, modifier,
        tag = "open_about_data",
    )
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
