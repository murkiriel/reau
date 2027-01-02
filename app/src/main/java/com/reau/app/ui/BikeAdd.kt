@file:Suppress("MatchingDeclarationName")

package com.reau.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.bikes.BikeLinks
import com.reau.app.bikes.BikeWatch
import com.reau.app.bikes.BikesShown
import com.reau.app.bikes.addBike
import com.reau.app.bikes.projectionOff
import com.reau.app.settings.PanelType
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.SettingsGroup

/** "Adicionar outra moto": only where each motorcycle keeps its own pairing. [enabled] is false with the projection on, when none can begin to be added. */
internal class BikeAdd(val enabled: Boolean, val onClick: () -> Unit)

/** [BikeAdd] of the motorcycles [bikes], with the question of the panel over the page; null where each does not keep its own pairing. [onAdd] has the panel answered. */
@Composable
internal fun bikeAdd(bikes: BikesShown?, stopped: Boolean, onAdd: (PanelType) -> Unit): BikeAdd? {
    var asking by rememberSaveable { mutableStateOf(false) }
    if (bikes?.linked != true) return null
    if (asking && stopped && bikes.adding == null) {
        DialogTheme {
            PanelChoiceDialog({
                asking = false
                onAdd(it)
            }, other = true) { asking = false }
        }
    }
    return BikeAdd(enabled = stopped) { asking = true }
}

/** Begins to add a motorcycle with the panel [type]; [began] changes the panel's mode only when it did. One that could not says so. */
internal fun startAdding(context: Context, type: PanelType, began: () -> Unit) {
    val app = context.applicationContext
    addBike(app, type) { yes ->
        // The list's button is off with something on, so that is what came on since; else what is kept could not be read or written.
        if (yes) began() else Toast.makeText(app, if (projectionOff(app)) R.string.trip_way_failed else R.string.moto_add_running, Toast.LENGTH_LONG).show()
    }
}

/** The line of "Minhas motos" that adds one. */
@Composable
internal fun BikeAddRow(add: BikeAdd) {
    SettingsGroup(
        null, null,
        listOf({
            val sub = stringResource(if (add.enabled) R.string.moto_add_sub else R.string.moto_add_running)
            NavRow(stringResource(R.string.moto_add), add.onClick, "moto_add", sub, R.drawable.ic_ms_add, enabled = add.enabled)
        }),
    )
}

/** "Conectar uma moto com Tripper Pod" (or Dash), of the panel [type]: the first of it, where there is no [BikeAdd]. [enabled] is false with the projection on, as the choice of the settings is. */
internal class BikeConnect(val type: PanelType, val enabled: Boolean, val onClick: () -> Unit)

/** [BikeConnect] of [bikes]: when there are motorcycles of one panel alone and no [BikeAdd], which adds either; null otherwise. [onConnect] makes the choice of the panel. */
internal fun bikeConnect(bikes: BikesShown?, stopped: Boolean, onConnect: (PanelType) -> Unit): BikeConnect? {
    if (bikes == null || bikes.linked) return null
    val none = PanelType.entries.singleOrNull { type -> bikes.all.none { it.type == type } } ?: return null
    return BikeConnect(none, stopped) { onConnect(none) }
}

/** The line of "Minhas motos" of [BikeConnect]. */
@Composable
internal fun BikeConnectRow(connect: BikeConnect) {
    val title = stringResource(R.string.moto_connect_with, stringResource(PanelArt.name(connect.type)))
    val sub = if (connect.enabled) null else stringResource(R.string.moto_add_running)
    SettingsGroup(
        null, null,
        listOf({ NavRow(title, connect.onClick, "moto_connect", sub, R.drawable.ic_ms_add, enabled = connect.enabled) }),
    )
}

/** What the main screen's shortcut "Dados da moto" says while a motorcycle is being added, whatever is known of the panel: until it ends REau does not connect to the others. Null with none. */
@Composable
internal fun bikeAddingTile(): PodDataTile? {
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    return bikes?.adding?.let { PodDataTile(true, stringResource(R.string.moto_adding_short)) }
}

/** What the main screen's shortcut "Dados da moto" calls the motorcycle chosen, as its page does ([BikesShown.onTile]). */
@Composable
internal fun bikeTileName(type: PanelType): String? {
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    return bikes?.onTile(type)?.let { bikeTitle(it) }
}

/** The nickname that the rider gave to the motorcycle of that shortcut; null with none. */
@Composable
internal fun bikeTileNickname(type: PanelType): String? {
    val bikes by BikeWatch.shown.collectAsStateWithLifecycle()
    return bikes?.onTile(type)?.nickname?.takeIf { it.isNotEmpty() }
}

/** [then] each time that the connection goes to another motorcycle, or to none, for the one being added. */
@Composable
internal fun FollowBikeSwaps(then: () -> Unit) {
    val changes by BikeLinks.changes.collectAsStateWithLifecycle()
    LaunchedEffect(changes) { if (changes > 0) then() }
}
