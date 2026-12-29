package com.reau.app.ui

import android.os.PowerManager
import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.trips.TripHindrance
import com.reau.app.trips.TripLog
import com.reau.app.trips.TripMoment
import com.reau.app.trips.TripStatus
import com.reau.app.trips.TripTrouble
import java.time.DayOfWeek
import java.time.temporal.WeekFields
import java.util.Locale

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

    /** What is said of the ride log of a trip, besides its signs; [log] is null while it is being read. */
    fun log(log: TripLog?): List<Int> = when {
        log == null -> listOf(R.string.trip_log_reading)
        log.spots.isEmpty() && log.signs.isEmpty() -> listOf(R.string.trip_log_none)
        else -> listOfNotNull(R.string.trip_log_quiet.takeIf { log.signs.isEmpty() }, R.string.trip_log_part.takeIf { !log.whole })
    }

    @StringRes
    fun sign(trouble: TripTrouble): Int = when (trouble) {
        TripTrouble.DASH_GONE -> R.string.trip_sign_dash_gone
        TripTrouble.POD_GONE -> R.string.trip_sign_pod_gone
        TripTrouble.DASH_MUTE -> R.string.trip_sign_dash_mute
        TripTrouble.AUTO_CLOSED -> R.string.trip_sign_auto_closed
        TripTrouble.AUTO_USB -> R.string.trip_sign_auto_usb
        TripTrouble.AUTO_NO_PICTURE -> R.string.trip_sign_auto_no_picture
        TripTrouble.PICTURE_STILL -> R.string.trip_sign_picture_still
        TripTrouble.PICTURE_POOR -> R.string.trip_sign_picture_poor
        TripTrouble.WEAK_SIGNAL -> R.string.trip_sign_weak_signal
        TripTrouble.PHONE_HOT -> R.string.trip_sign_phone_hot
        TripTrouble.ENDED -> R.string.warn_system_closed_title
        TripTrouble.CLEARED -> R.string.trip_sign_cleared
        TripTrouble.CRASHED -> R.string.trip_sign_crashed
        TripTrouble.NO_GPS -> R.string.trip_sign_no_gps
    }

    /** The day that a week begins with in [region] ("BR"), as calendars there have it; Monday when the phone does not say where it is from. */
    fun weekStart(region: String): DayOfWeek =
        if (region.isEmpty()) DayOfWeek.MONDAY else WeekFields.of(Locale.Builder().setRegion(region).build()).firstDayOfWeek

    /** Whether Android stops the GPS with the screen off, by [mode] ([PowerManager.getLocationPowerSaveMode], which says nothing while the battery saver is off). Since Android 12 it spares an app like REau. */
    fun saverStopsGps(mode: Int): Boolean = mode in SAVER_STOPS

    private val SAVER_STOPS = setOf(
        PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF, PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF,
        PowerManager.LOCATION_MODE_THROTTLE_REQUESTS_WHEN_SCREEN_OFF,
    )
}
