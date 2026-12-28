package android.location

import android.os.Looper

/** Android's GPS as a test wants it, with who listens to it. It is in this package because nowhere else can a LocationManager be made. */
internal class TestGps : LocationManager() {
    /** One who listens, as asked: [everyMs] and [everyM] at the least between readings, on the thread of [looper]. */
    class Ask(val provider: String, val everyMs: Long, val everyM: Float, val listener: LocationListener, val looper: Looper?)

    val asks = ArrayList<Ask>()
    var phoneLocation = true

    /** What Android answers with instead of listening. */
    var refusal: RuntimeException? = null

    override fun isLocationEnabled() = phoneLocation

    override fun requestLocationUpdates(provider: String, minTimeMs: Long, minDistanceM: Float, listener: LocationListener, looper: Looper?) {
        refusal?.let { throw it }
        asks += Ask(provider, minTimeMs, minDistanceM, listener, looper)
    }

    override fun removeUpdates(listener: LocationListener) {
        refusal?.let { throw it }
        asks.removeAll { it.listener === listener }
    }
}

/** A reading of the GPS: the place, and with [full] the rest that a phone may say. The time of day in it is wrong on purpose. */
internal class TestLocation(private val full: Boolean) : Location("gps") {
    override fun getElapsedRealtimeNanos() = 7_654_321_000_000L

    override fun getTime() = 1L

    override fun getLatitude() = 10.5

    override fun getLongitude() = -20.25

    override fun hasAccuracy() = full

    override fun getAccuracy() = 4f

    override fun hasSpeed() = full

    override fun getSpeed() = 12f

    override fun hasAltitude() = full

    override fun getAltitude() = 750.0

    override fun hasVerticalAccuracy() = full

    override fun getVerticalAccuracyMeters() = 3f
}
