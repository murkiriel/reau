package com.fake.app.util

import standin.os.SystemClock

/** REau's own clock, on the time of the test's phone. */
object MonotonicClock {
    fun nowMs(): Long = SystemClock.elapsedRealtime()
}
