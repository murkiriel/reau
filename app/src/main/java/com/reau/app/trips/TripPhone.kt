package com.reau.app.trips

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import com.reau.app.service.Phase
import com.reau.app.service.PodRiderSigns
import com.reau.app.service.ProjectionService
import com.reau.app.settings.REauSettings
import com.reau.app.util.MonotonicClock
import java.util.TimeZone

/** What the recorder asks of the phone and of the projection; a test has its own. */
internal interface TripPhone : TripClock {
    /** Everything that decides whether the GPS is listened to, as it is now; the room is the recorder's to say. */
    fun facts(): TripFacts

    /** The projection is on, read on its own at every reading of the GPS. */
    fun isOn(): Boolean

    /** The last sign that the rider is there with a Pod that ended its link ([PodRiderSigns]), on the clock of [sinceStartMs]; null with none, or with the dash. */
    fun riderSignMs(): Long?

    fun freeBytes(): Long

    /** The number of the motorcycle connected now ([com.reau.app.bikes.BikeWatch.live]); null when none is, or it is not known which. */
    fun bike(): Int? = null

    /** Listens to the GPS from now on; false when Android gives none. */
    fun startGps(): Boolean

    fun stopGps()
}

/**
 * The phone itself. The GPS is asked for here, apart from [com.reau.app.service.GpsWatch]: that one is the info ring's, and whoever listens through it makes the dash be told the heading too. Android joins the two asks into one, so
 * two of them take no more battery than one. The readings come on the thread of [looper].
 */
internal class AndroidTripPhone(
    private val context: Context,
    private val looper: Looper,
    private val settings: () -> REauSettings,
    private val heard: (TripFix) -> Unit,
) : TripPhone {
    private val manager = managerOf(context)

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = heard(fixOf(location))

        // The callbacks older Android versions still call: without them the app would crash there. The recorder looks at the phone's Location by itself.
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun sinceStartMs(): Long = SystemClock.elapsedRealtime()

    override fun wallMs(): Long = System.currentTimeMillis()

    override fun offsetMin(wallMs: Long): Int = offsetOf(wallMs)

    override fun facts(): TripFacts = factsOf(context, settings())

    override fun isOn(): Boolean = ProjectionService.projection.value.phase == Phase.RUNNING

    override fun riderSignMs(): Long? {
        if (!ProjectionService.projection.value.podMode) return null
        // The call is not looked at here (it would count as a sign seen by the service): only the last sign there was. It is on another clock, so it is its age that counts.
        return PodRiderSigns.shared.look(onCall = false)?.let { sinceStartMs() - (MonotonicClock.nowMs() - it) }
    }

    override fun freeBytes(): Long = freeBytesOf(context)

    override fun bike(): Int? = com.reau.app.bikes.BikeWatch.live

    @SuppressLint("MissingPermission") // the rule asks for the GPS only with the permission given, and a refusal is caught
    override fun startGps(): Boolean = runCatching {
        checkNotNull(manager).requestLocationUpdates(LocationManager.GPS_PROVIDER, PERIOD_MS, 0f, listener, looper)
    }.isSuccess

    override fun stopGps() {
        runCatching { manager?.removeUpdates(listener) }
    }

    companion object {
        private const val PERIOD_MS = 1_000L
        private const val NS_PER_MS = 1_000_000L
        private const val MS_PER_MINUTE = 60_000

        fun offsetOf(wallMs: Long): Int = TimeZone.getDefault().getOffset(wallMs) / MS_PER_MINUTE

        private fun managerOf(context: Context) = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        fun freeBytesOf(context: Context): Long = StatFs(context.noBackupFilesDir.path).availableBytes

        fun factsOf(context: Context, settings: REauSettings): TripFacts {
            fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            return TripFacts(
                wanted = settings.recordsTrips,
                useLocation = settings.useLocation,
                keepsSpot = settings.parkedPlace,
                place = when {
                    granted(Manifest.permission.ACCESS_FINE_LOCATION) -> PlaceAccess.PRECISE
                    granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> PlaceAccess.APPROXIMATE
                    else -> PlaceAccess.NONE
                },
                phoneLocation = managerOf(context)?.isLocationEnabled != false,
                serviceLocates = ProjectionService.acceptedTypes and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0,
            ).with(ProjectionService.projection.value)
        }

        /** The time is the reading's own, on the clock since the phone started: never [Location.getTime], which is a time of day. */
        fun fixOf(location: Location) = TripFix(
            atMs = location.elapsedRealtimeNanos / NS_PER_MS,
            lat = location.latitude,
            lon = location.longitude,
            errorM = if (location.hasAccuracy()) location.accuracy else null,
            speedMps = if (location.hasSpeed()) location.speed else null,
            altitudeM = if (location.hasAltitude()) location.altitude else null,
            altitudeErrorM = if (location.hasVerticalAccuracy()) location.verticalAccuracyMeters else null,
        )
    }
}
