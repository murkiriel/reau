package com.reau.app.trips

import java.io.File

/** The phone's clocks, moved by the test. The two go together until one of them is set. */
internal class FakeClock(private var bootMs: Long = MadeUpRide.START_MS, private var wall: Long = NOON, var offset: Int = -180) : TripClock {
    override fun sinceStartMs() = bootMs

    override fun wallMs() = wall

    override fun offsetMin(wallMs: Long) = offset

    fun pass(ms: Long) = apply {
        bootMs += ms
        wall += ms
    }

    /** The network, or the rider, sets the time of day. */
    fun set(ms: Long) {
        wall += ms
    }

    /** The phone is turned off and on, [ms] later. */
    fun restart(ms: Long) {
        bootMs = 20_000
        wall += ms
    }

    companion object {
        /** 21/03/2026 at 15:00 UTC. */
        const val NOON = 1_774_105_200_000L
    }
}

/** A recording with files, as the recorder does it: a reading a second, and what it writes. */
internal class TripFiles(val dir: File, val clock: FakeClock = FakeClock(), put: ((File, ByteArray) -> Boolean)? = null) {
    val store = TripStore(dir, put = put) { clock.offset }
    var writer = TripWriter(store, clock)
    var boundary = TripBoundary(writer).apply { connected(clock.sinceStartMs()) }
    private var motion = TripMotion()

    /** REau is turned on (again): nothing of before is in the memory. */
    fun turnOn() = apply {
        writer = TripWriter(store, clock)
        boundary = TripBoundary(writer).apply { connected(clock.sinceStartMs()) }
        motion = TripMotion()
        writer.resume(boundary)
        writer.settle()
    }

    fun turnOff() = apply {
        boundary.take(motion.end())
        writer.finish()
    }

    /** Rides [seconds] at 15 m/s to the north, from where the last ride ended. */
    fun ride(seconds: Int) = apply {
        repeat(seconds) {
            clock.pass(1_000)
            metres += 15
            boundary.take(motion.take(TripFix(clock.sinceStartMs(), 10 + metres / 111_195.0, 20.0, 5f, 15f, 100.0, 5f), clock.sinceStartMs(), TripPanel.HERE))
        }
    }

    private var metres = 0
}
