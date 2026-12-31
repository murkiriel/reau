package com.reau.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.location.LocationListenerCompat
import com.reau.app.trips.AndroidTripPhone
import com.reau.app.trips.TripFix
import com.reau.app.trips.TripRules
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What the card "Onde estacionei" asks of the phone: the GPS and the compass, only while it is on show or at the rider's tap. Nothing read here is written anywhere but, at that tap, the point itself. Everything
 * that goes wrong is a reading that does not come, and is said nowhere: the place may be in the message of Android's error.
 */
internal object TripParkedSense {
    /** How long a good reading is waited for after the tap: a cold GPS takes some tens of seconds. */
    private const val FIX_WAIT_MS = 30_000L

    private const val VECTOR_SIZE = 4
    private const val MATRIX_SIZE = 9

    fun fine(context: Context): Boolean = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn(context: Context): Boolean = context.getSystemService(LocationManager::class.java)?.isLocationEnabled != false

    /** The readings of the GPS from now on, one each [periodMs], to [heard] on the main thread. What it gives back stops them; null when there is no permission or Android gives none. */
    @SuppressLint("MissingPermission") // checked just below, and a refusal is caught
    fun listen(context: Context, periodMs: Long, heard: (TripFix) -> Unit): (() -> Unit)? {
        val manager = context.getSystemService(LocationManager::class.java)?.takeIf { fine(context) } ?: return null
        val listener = LocationListenerCompat { heard(AndroidTripPhone.fixOf(it)) }
        val asked = runCatching { manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, periodMs, 0f, listener, Looper.getMainLooper()) }.isSuccess
        return if (asked) ({ runCatching { manager.removeUpdates(listener) }.let {} }) else null
    }

    /** The first reading good enough for a point ([TripRules.isGood]) from now on; null with none in time. A wait that is cancelled stops the GPS. */
    suspend fun freshFix(context: Context): TripFix? = withTimeoutOrNull(FIX_WAIT_MS) {
        suspendCancellableCoroutine { wait ->
            var stop: (() -> Unit)? = null
            stop = listen(context, 0) { fix ->
                if (wait.isActive && TripRules.isGood(fix, SystemClock.elapsedRealtime())) {
                    stop?.invoke()
                    wait.resume(fix)
                }
            }
            if (stop == null) wait.resume(null) else wait.invokeOnCancellation { stop.invoke() }
        }
    }

    /** [listen] under another name, for [phone], whose own [ParkedPhone.listen] hides it. */
    private fun gps(context: Context, periodMs: Long, heard: (TripFix) -> Unit) = listen(context, periodMs, heard)

    /** The phone as the card on show asks it, with the screen turned as [quarters] says. */
    fun phone(context: Context, quarters: () -> Int): ParkedPhone = object : ParkedPhone {
        override fun listen(periodMs: Long, heard: (TripFix) -> Unit) = gps(context, periodMs, heard)

        override fun compass(turned: (CompassReading) -> Unit) = compass(context, quarters, turned)

        override fun declination(fix: TripFix): Float = GeomagneticField(
            fix.lat.toFloat(), fix.lon.toFloat(), (fix.altitudeM ?: 0.0).toFloat(), System.currentTimeMillis(),
        ).declination

        override fun nowMs(): Long = SystemClock.elapsedRealtime()
    }

    /** The compass from now on, to [turned] on the main thread. What it gives back stops it; null on a phone with no sensor for it. */
    private fun compass(context: Context, quarters: () -> Int, turned: (CompassReading) -> Unit): (() -> Unit)? {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sensors.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) ?: return null
        val listener = object : SensorEventListener {
            private val matrix = FloatArray(MATRIX_SIZE)

            override fun onSensorChanged(event: SensorEvent) {
                // Some phones hand more numbers than the matrix takes; the fifth is the error it says of itself, -1 when it does not.
                SensorManager.getRotationMatrixFromVector(matrix, event.values.copyOf(minOf(event.values.size, VECTOR_SIZE)))
                turned(CompassReading(TripParkedLook.heading(matrix, quarters()), event.accuracy, event.values.getOrNull(VECTOR_SIZE)))
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (!sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)) return null
        return { sensors.unregisterListener(listener) }
    }
}
