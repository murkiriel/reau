package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.data.LogFiles
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripSign
import com.reau.app.trips.TripTrouble
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SettingsGroup

/** Reads what the ride log has of a trip, with [read], only in the Dev build ([debugBuild]): the public app says nothing of it, so it reads nothing for that. */
internal suspend fun tripLogIfShown(debugBuild: Boolean, read: suspend () -> TripLog?): TripLog? = if (debugBuild) read() else null

/**
 * What the ride log has of the trip ([log], null while it is being read): each thing that may call attention, how many times and at what hours, and the files themselves. A tap on an hour opens the log at the line that
 * tells of it, and one on a file where the trip begins in it ([onOpen]).
 */
@Composable
internal fun TripLogGroup(log: TripLog?, onOpen: (LogFiles.Spot) -> Unit) {
    SettingsGroup(null, stringResource(R.string.trip_log), buildList<@Composable () -> Unit> {
        for ((trouble, signs) in log?.signs.orEmpty().groupBy { it.trouble }) add { SignRow(trouble, signs, onOpen) }
        for (words in TripLook.log(log)) add { Said(words, "trip_log_state") }
        for (spot in log?.spots.orEmpty()) add {
            NavRow(stringResource(R.string.action_view_logs), { onOpen(spot) }, "trip_log_open", spot.file.name, R.drawable.ic_ms_description)
        }
    }, tag = "trip_log")
}

@Composable
private fun SignRow(trouble: TripTrouble, signs: List<TripSign>, onOpen: (LogFiles.Spot) -> Unit) {
    val hours = signs.take(MOST_HOURS).map { sign -> RowAction(tripHour(sign.atMs, sign.offsetMin), "trip_sign_hour") { onOpen(sign.spot) } }
    ActionsRow(stringResource(TripLook.sign(trouble)), hours, pluralStringResource(R.plurals.trip_sign_times, signs.size, signs.size), "trip_sign")
}

/** Past this many of the same, more hours tell nothing. */
private const val MOST_HOURS = 24
