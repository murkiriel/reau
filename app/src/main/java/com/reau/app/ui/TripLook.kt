package com.reau.app.ui

import android.os.PowerManager
import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripHindrance
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripStatus

/** What the page of the trips and its shortcut say, and when they are there. No Android in it but the names of the texts: tested on the JVM. */
internal object TripLook {
    /**
     * The switch "Gravar os trajetos" as the shortcut shows it; null in a release, which has neither the shortcut nor another way to the page, and records nothing
     * ([REauSettings.tripHistoryInUse]).
     */
    fun switch(settings: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean? = settings.tripHistory.takeIf { debugBuild }

    /** The line "Situação" with the switch on: what is in the way, or else how the recording stands. */
    @StringRes
    fun state(status: TripStatus, pod: Boolean): Int = status.hindrance?.let(::hindrance) ?: when (status.moment) {
        TripMoment.OFF -> R.string.trips_state_off
        TripMoment.WAITING -> if (pod) R.string.trips_state_waiting_pod else R.string.trips_state_waiting
        TripMoment.SEARCHING -> R.string.trips_state_searching
        TripMoment.READY -> R.string.trips_state_ready
        TripMoment.MOVING -> R.string.trips_state_moving
        TripMoment.STANDING -> R.string.trips_state_standing
        TripMoment.FAILED -> R.string.trips_state_failed
    }

    @StringRes
    private fun hindrance(what: TripHindrance): Int = when (what) {
        TripHindrance.NO_PERMISSION -> R.string.trips_no_permission
        TripHindrance.ONLY_APPROXIMATE -> R.string.trips_only_approximate
        TripHindrance.LOCATION_NOT_USED -> R.string.trips_location_not_used
        TripHindrance.PHONE_LOCATION_OFF -> R.string.warn_location_title
        TripHindrance.NO_ROOM -> R.string.trips_no_room
        TripHindrance.SERVER_ONLY -> R.string.trips_server_only
        TripHindrance.TURN_ON_AGAIN -> R.string.trips_turn_on_again
    }

    /** What REau itself can do about what is in the way: the button under the line. */
    enum class Way { ASK_PRECISE, USE_LOCATION }

    fun way(status: TripStatus): Way? = when (status.hindrance) {
        TripHindrance.NO_PERMISSION, TripHindrance.ONLY_APPROXIMATE -> Way.ASK_PRECISE
        TripHindrance.LOCATION_NOT_USED -> Way.USE_LOCATION
        else -> null
    }

    /** The shortcut's line; null when it says how many trips there are. */
    @StringRes
    fun tile(on: Boolean, status: TripStatus): Int? = when {
        !on -> R.string.trips_tile_off
        status.hindrance == TripHindrance.NO_ROOM -> R.string.trips_tile_no_room
        status.hindrance != null || status.moment == TripMoment.FAILED -> R.string.trips_tile_not
        status.current != null -> R.string.trips_state_moving
        else -> null
    }

    /** Whether Android stops the GPS with the screen off, by [mode] ([PowerManager.getLocationPowerSaveMode], which says nothing while the battery saver is off). Since Android 12 it spares an app like REau. */
    fun saverStopsGps(mode: Int): Boolean = mode in SAVER_STOPS

    private val SAVER_STOPS = setOf(
        PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF, PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
        PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
    )
}
