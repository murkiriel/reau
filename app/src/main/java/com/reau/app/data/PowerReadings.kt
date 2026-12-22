package com.reau.app.data

/**
 * What the `device …` line says of the battery's current and charge, from the raw numbers Android's BatteryManager gives. A phone
 * that cannot say a value answers `Int.MIN_VALUE` (or `Long.MIN_VALUE`), and one without a charge counter answers 0: those are null here,
 * written as `-` in the line, never a made-up number. The sign of the current is kept as the phone gives it (it varies by maker).
 *
 * Android documents the voltage in mV and the current in µA, but some phones answer in V and in mA (ride logs of 11 and 12/2026). They are told apart
 * by the size of the number, never by the model, and only where one unit cannot be the other; anything else is read as documented.
 */
object PowerReadings {
    private const val MICRO_PER_MILLI = 1000L

    // A battery is some thousands of mV: a number this small is whole volts.
    private const val MAX_WHOLE_VOLTS = 20
    private const val MV_PER_V = 1000

    // Unplugged and projecting, a phone draws far more than 10 mA (the least in the logs was 93 mA), so a number in this range cannot be µA; read as mA it is 20 mA to 10 A.
    private const val MIN_RAW_MA = 20
    private const val MAX_RAW_MA = 10_000

    /** `EXTRA_VOLTAGE` in mV, or null when the phone could not say (0 or less). The whole volts some phones give stay whole: 4 V is 4000 mV. */
    fun voltageMv(raw: Int): Int? = when {
        raw <= 0 -> null
        raw <= MAX_WHOLE_VOLTS -> raw * MV_PER_V
        else -> raw
    }

    /**
     * `BATTERY_PROPERTY_CURRENT_NOW` in mA, or null when the phone could not say. It is µA, except that with the phone [unplugged] a number too small to be µA
     * and right for mA is mA. Plugged in (or not known) the current may really be next to nothing, so nothing is told apart there.
     */
    fun currentMa(raw: Int, unplugged: Boolean = false): Int? = when {
        raw == Int.MIN_VALUE -> null
        unplugged && kotlin.math.abs(raw) in MIN_RAW_MA..MAX_RAW_MA -> raw
        else -> currentMa(raw.toLong())
    }

    fun currentMa(microAmps: Long): Int? = if (microAmps == Long.MIN_VALUE) null else (microAmps / MICRO_PER_MILLI).toInt()

    /** `BATTERY_PROPERTY_CHARGE_COUNTER` (µAh) in mAh, or null when the phone could not say or has no counter (0). */
    fun chargeMah(microAmpHours: Int): Int? = if (microAmpHours == Int.MIN_VALUE) null else chargeMah(microAmpHours.toLong())

    fun chargeMah(microAmpHours: Long): Int? =
        if (microAmpHours == Long.MIN_VALUE || microAmpHours == 0L) null else (microAmpHours / MICRO_PER_MILLI).toInt()
}

/**
 * The process's CPU use between two looks, in percent of ONE core (it can pass 100): the CPU time the process used since the look before
 * ([android.os.Process.getElapsedCpuTime], ms) over the wall-clock time that passed ([android.os.SystemClock.elapsedRealtime], ms). Pure, so it is
 * tested on the JVM. Null when there is nothing to compare: the first look, a window of 0 ms or less, a clock or a CPU time that went back.
 * Whatever the answer, this look is the one the next is compared with.
 */
class CpuWindow {
    private var lastCpuMs: Long? = null
    private var lastClockMs = 0L

    fun offer(cpuMs: Long, clockMs: Long): Int? {
        val beforeCpu = lastCpuMs
        val beforeClock = lastClockMs
        lastCpuMs = cpuMs
        lastClockMs = clockMs
        val window = clockMs - beforeClock
        val used = cpuMs - (beforeCpu ?: return null)
        return if (window <= 0L || used < 0L) null else Math.round(PERCENT * used / window.toDouble()).toInt()
    }

    private companion object {
        const val PERCENT = 100.0
    }
}
