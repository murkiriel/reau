package com.reau.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.reau.app.settings.LocationUse
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A current place, asked of Android just before the weather is fetched ([com.reau.app.weather.WeatherKeeper]), so the forecast is for where the
 * phone is now and not for where it was when REau was last on the screen. One fix of balanced accuracy (the fused provider on Android 12 and
 * after, the network one before, the GPS only when neither is on and the precise permission is there): the place is rounded to a tenth of a degree
 * (about 11 km) at once, so nothing finer is needed or kept ([SunPlace]), and it waits at most [ASK_TIMEOUT_MS].
 *
 * Only where [LocationUse.mayReadPlace] allows: the switch "Usar a localização" on and a location permission given; otherwise nothing is asked
 * of Android at all. With no fix in time, or the phone's location off, or Android refusing it, the place kept stays and the fetch goes on with it.
 *
 * Android 10 and after give an app in the background no location unless its foreground service carries the location type, which the projection's
 * does when the precise permission was given at its start ([ForegroundTypes]). So the weather asked by the projection (with the phone's screen off, with
 * another app on top) is covered; REau asks nothing of its own in the background (there is no background-location permission, and none is wanted):
 * with REau closed and no projection nothing runs, so nothing is fetched. Where Android gives none anyway, the ask ends empty and the place kept is used.
 * Never in the ride log: the callers say only that the place was refreshed or kept.
 */
object PlaceNow {
    /** How long a fix is waited for: a balanced one comes in a few seconds, and the fetch must not hang on it. */
    const val ASK_TIMEOUT_MS = 15_000L

    /** What came of the ask. */
    enum class Outcome { NOT_ALLOWED, REFRESHED, KEPT_LAST }

    /**
     * Asks Android for a current place and keeps it ([SunPlace.save]), unless [stillWanted] (read again once the answer is in: the rider may have
     * switched the location or the weather off meanwhile, and then nothing is kept) says no.
     */
    suspend fun refresh(context: Context, useLocation: Boolean, stillWanted: () -> Boolean): Outcome {
        fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        return refresh(
            useLocation = useLocation,
            fineGranted = granted(Manifest.permission.ACCESS_FINE_LOCATION),
            coarseGranted = granted(Manifest.permission.ACCESS_COARSE_LOCATION),
            timeoutMs = ASK_TIMEOUT_MS,
            stillWanted = stillWanted,
            source = { current(context) },
            save = { SunPlace.save(context, it) },
        )
    }

    /** [refresh] with Android's answer ([source]) and the store ([save]) handed in, and the permissions already asked. */
    @Suppress("LongParameterList") // the rule's every input, so a test can walk each one
    internal suspend fun refresh(
        useLocation: Boolean,
        fineGranted: Boolean,
        coarseGranted: Boolean,
        timeoutMs: Long,
        stillWanted: () -> Boolean,
        source: suspend () -> DayNight.Place?,
        save: (DayNight.Place) -> Unit,
    ): Outcome {
        if (!LocationUse.mayReadPlace(useLocation, fineGranted, coarseGranted)) return Outcome.NOT_ALLOWED
        val here = withTimeoutOrNull(timeoutMs) {
            // Android refusing (no permission in the background, a provider gone) is only "no fix"; the wait being cancelled is not swallowed.
            runCatching { source() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        }
        val fix = here?.takeIf { it.isNumber() }
        return if (fix != null && stillWanted()) {
            save(SunPlace.rounded(fix.lat, fix.lng))
            Outcome.REFRESHED
        } else {
            Outcome.KEPT_LAST
        }
    }

    private fun DayNight.Place.isNumber(): Boolean = lat.isFinite() && lng.isFinite()

    /**
     * The provider to ask, by what the phone has on ([enabled], by name) and the precise permission ([fineGranted]), or null with none: the fused
     * one from Android 12 ([sdk] 31), then the network one (both coarse, cheap), the GPS last and only with the precise permission.
     */
    @SuppressLint("InlinedApi") // FUSED_PROVIDER is used only where [sdk] has it
    internal fun provider(sdk: Int, fineGranted: Boolean, enabled: (String) -> Boolean): String? = listOfNotNull(
        LocationManager.FUSED_PROVIDER.takeIf { sdk >= Build.VERSION_CODES.S },
        LocationManager.NETWORK_PROVIDER,
        LocationManager.GPS_PROVIDER.takeIf { fineGranted },
    ).firstOrNull(enabled)

    @SuppressLint("MissingPermission") // the caller went through LocationUse.mayReadPlace; a SecurityException is caught as "no fix"
    private suspend fun current(context: Context): DayNight.Place? {
        val manager = context.getSystemService(LocationManager::class.java) ?: return null
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val provider = provider(Build.VERSION.SDK_INT, fine) { manager.isProviderEnabled(it) } ?: return null
        return suspendCancellableCoroutine { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, Executor { it.run() }) { location: Location? ->
                if (cont.isActive) cont.resume(location?.let { DayNight.Place(it.latitude, it.longitude) })
            }
        }
    }
}
