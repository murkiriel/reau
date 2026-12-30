package standin.os

/** Android's clock, as the test's phone gives it. */
object SystemClock {
    var now: () -> Long = { 0L }

    @JvmStatic fun elapsedRealtime(): Long = now()

    @JvmStatic fun elapsedRealtimeNanos(): Long = now() * 1_000_000
}

class Build {
    object VERSION {
        @JvmField var SDK_INT = 0
    }
}

class PowerManager(private val on: () -> Boolean) {
    fun isInteractive(): Boolean = on()
}
