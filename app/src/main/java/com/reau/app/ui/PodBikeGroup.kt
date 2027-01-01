package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.bikes.BikeShown
import com.reau.app.bikes.BikesShown
import com.reau.app.settings.PanelType
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.ValueRow

/**
 * With two motorcycles or more, and one that is not the one connected, what is said of it is what was kept: the Pod's serial and version are the book's.
 */
internal fun podOf(facts: com.reau.app.pod.PodFacts, bikes: BikesShown?): com.reau.app.pod.PodFacts {
    val bike = bikes?.takeIf { it.several }?.shown
    if (bike == null || bike.type != PanelType.POD || bikes.live == bike.number) return facts
    return facts.copy(serial = bike.name.ifEmpty { null }, version = bike.version.ifEmpty { null })
}

/** What "Dados da moto" has under the card: all that is of the panel in use, or, for a motorcycle with the other one, only what was kept of it. */
internal enum class BikeGroups { DASH, DASH_KEPT, POD, POD_KEPT }

/** [card] is the panel of the motorcycle on the card; with none, the groups are of the mode ([podMode]), where its panel is named or paired. */
internal fun bikeGroups(card: PanelType?, podMode: Boolean): BikeGroups = when (card) {
    PanelType.DASH -> if (podMode) BikeGroups.DASH_KEPT else BikeGroups.DASH
    PanelType.POD -> if (podMode) BikeGroups.POD else BikeGroups.POD_KEPT
    null -> if (podMode) BikeGroups.POD else BikeGroups.DASH
}

/** "Esquecer o Pod" forgets the one that is paired: under another motorcycle's card it is not offered. With none known to be paired it is, since a Pod may be paired whose serial was never said. */
internal fun forgetPodShown(bikes: BikesShown?): Boolean = forgetShown(bikes, PanelType.POD)

/** The same for the dash's "Esquecer": under the card of another motorcycle it would forget one that is not being looked at. A name typed that is of none known can be forgotten. */
internal fun forgetDashShown(bikes: BikesShown?): Boolean = forgetShown(bikes, PanelType.DASH)

private fun forgetShown(bikes: BikesShown?, type: PanelType): Boolean {
    val bike = bikes?.takeIf { it.several }?.shown ?: return true
    val paired = bikes.paired[type]
    return paired == null || bike.number == paired
}

/** The motorcycle that is paired for the type of the one on the card, when it is another: REau still connects to it. */
internal fun stillPaired(bikes: BikesShown?): BikeShown? {
    val bike = bikes?.takeIf { it.several }?.shown ?: return null
    val paired = bikes.paired[bike.type]?.takeIf { it != bike.number }
    return bikes.all.firstOrNull { it.number == paired }
}

/** A Pod's version and serial, shown in the Dash mode for the motorcycle that has one: nothing of the Pod that is paired is done from here. */
@Composable
internal fun PodBikeGroup(bike: BikeShown) {
    val notSaid = stringResource(R.string.bike_not_said)
    SettingsGroup(
        R.drawable.ic_ms_two_wheeler, stringResource(R.string.pod_data_group),
        listOf(
            { ValueRow(stringResource(R.string.pod_data_version), bike.version.ifEmpty { notSaid }, "pod_version", mono = bike.version.isNotEmpty()) },
            { ValueRow(stringResource(R.string.pod_data_serial), bike.name.ifEmpty { notSaid }, "pod_serial", mono = bike.name.isNotEmpty()) },
        ),
        tag = "group_moto_pod",
    )
}
