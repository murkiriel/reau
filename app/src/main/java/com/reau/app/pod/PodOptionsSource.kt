package com.reau.app.pod

import com.reau.app.dash.nav.DrivingSide

/**
 * Where [PodNavOptions] come from in a ride: the rider's side of the road, day or night, the phone's 12 or 24 hours, the unit of the distances, a network that is gone and the
 * battery. Each is a function asked at each screen, so a change counts at once; the real readers (Android's) are made by whoever builds this, so it is tested on the JVM. The rest of
 * the options keeps its defaults (the bottom line is the total distance, the proximity band the long ramp, no heading).
 */
@Suppress("LongParameterList") // one reader for each thing the options say, each asked at each screen
class PodOptionsSource(
    private val drivingSide: () -> DrivingSide,
    private val night: () -> Boolean,
    private val is24Hour: () -> Boolean,
    private val imperial: () -> Boolean,
    private val noNetwork: () -> Boolean,
    private val battery: () -> BatteryReading?,
    /** The debug build's test key "seta sem distância, como 0 m" ([PodNavOptions.unknownAsZero]); never on in a release. */
    private val unknownAsZero: () -> Boolean = { false },
) {
    /** The battery as the phone says it: [percent] of full, and whether it is [charging] (or full). */
    data class BatteryReading(val percent: Int, val charging: Boolean)

    /** The options now. */
    fun now(): PodNavOptions = PodNavOptions(
        drivingSide = drivingSide(),
        night = night(),
        twelveHour = PodClockFormat.ofPhone(is24Hour()) == PodClockFormat.H12,
        imperial = imperial(),
        noNetwork = noNetwork(),
        batteryPercent = lowBattery(battery()),
        unknownAsZero = unknownAsZero(),
    )

    companion object {
        /** The battery the pod's screens act on: its percent when the phone is not charging, else -1 (not known: a charging phone is not about to die). */
        fun lowBattery(reading: BatteryReading?): Int = if (reading == null || reading.charging) NOT_KNOWN else reading.percent.coerceIn(0, MAX_PERCENT)

        private const val NOT_KNOWN = -1
        private const val MAX_PERCENT = 100
    }
}
