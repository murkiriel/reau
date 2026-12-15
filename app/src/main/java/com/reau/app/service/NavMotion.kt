package com.reau.app.service

import android.os.SystemClock
import com.reau.app.aa.NavGuidance
import com.reau.app.stream.NavSpeed

/**
 * Whether the bike was moving a moment ago, for the Tripper Pod mode's "Pod lost" phrase: the Pod is fed by the bike, so with the ignition off the link goes and the phrase would
 * be said at every arrival. The only speed the app has with no location permission and with the screen off is the route's ([NavSpeed], from the distance to the maneuver going down), so
 * this is "a speed of [FAST_KMH] or more was worked out within the last [RECENT_MS]". With no route there is no speed and the answer is no: the phrase is then not said (it is better
 * not to speak than to speak at a parking). The recent window is short on purpose: a rider who stops at the end of a ride has no recent speed when the ignition goes off, and a rider whose
 * link drops at speed has one, since the speed is read at every tick of the pod's loop. Fed from the guidance, read from any thread.
 */
internal class NavMotion(private val clockMs: () -> Long = SystemClock::elapsedRealtime, private val speed: NavSpeed = NavSpeed()) {
    @Volatile private var fastAtMs = NEVER

    /** A guidance of Android Auto: the route's speed takes it. */
    fun onGuidance(guidance: NavGuidance) {
        speed.onGuidance(guidance, clockMs())
        // The end of the route is the end of the ride, as far as this knows: nothing of the speed before it counts.
        if (!guidance.active) fastAtMs = NEVER else look()
    }

    /** Looks at the speed now (the pod's loop calls it each tick): remembers the last time it was [FAST_KMH] or more. */
    fun look() {
        val now = clockMs()
        val kmh = speed.kmhAt(now) ?: return
        if (kmh >= FAST_KMH) fastAtMs = now
    }

    /**
     * Whether a speed of [FAST_KMH] or more was seen within [RECENT_MS] and the route's distance is still going down (a reading within [NavSpeed.STALE_MS]): a bike that stopped
     * with the route still on, and then switched the ignition off, is not moving, whatever it did a few seconds before.
     */
    fun movingRecently(): Boolean {
        look()
        val at = fastAtMs
        val now = clockMs()
        return at != NEVER && now - at <= RECENT_MS && speed.advancedWithin(now, NavSpeed.STALE_MS)
    }

    /** A new run: nothing of the last one's speed counts. */
    fun reset() {
        fastAtMs = NEVER
        speed.onGuidance(NavGuidance.INACTIVE, clockMs())
    }

    companion object {
        /** Faster than a walk and than a bike pushed off its stand: the bike is under way. */
        const val FAST_KMH = 10.0

        /** How far back a speed counts as "a moment ago": the link of a bike that stopped before the ignition went off has none. */
        const val RECENT_MS = 15_000L

        private const val NEVER = Long.MIN_VALUE

        /** The one of the projection: the pod's sides feed it, the service's watch reads it. */
        val shared = NavMotion()
    }
}
