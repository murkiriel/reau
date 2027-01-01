package com.reau.app.trips

import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

/** The phone of a test: it says what it is told to, and its GPS is on or off. */
internal class FakePhone(clock: FakeClock) : TripPhone, TripClock by clock {
    var settings = TripFacts(wanted = true)
    var projection = Projection()
    var signMs: Long? = null
    var free = 10L shl 30

    /** Android gives no GPS. */
    var refuses = false
    var gps = false
        private set
    var asked = 0
        private set

    override fun facts() = settings.with(projection)

    override fun isOn() = projection.phase == Phase.RUNNING

    override fun riderSignMs() = signMs

    override fun freeBytes() = free

    var bike: Int? = null

    override fun bike() = bike

    override fun startGps(): Boolean {
        asked++
        gps = !refuses
        return gps
    }

    override fun stopGps() {
        gps = false
    }
}

/** REau with the trip history on: the projection, the phone and the time as the test says, and the real recorder and files. A bike at 15 m/s goes north from [lat], [lon]. */
internal class TripRig(val dir: File, private val lat: Double = 10.0, private val lon: Double = 20.0) {
    val clock = FakeClock()
    val phone = FakePhone(clock)
    val store = TripStore(dir) { clock.offset }
    val status = MutableStateFlow(TripStatus())
    val log = ArrayList<String>()
    lateinit var recorder: TripRecorder
        private set
    private var metres = 0.0
    private var seconds = 0

    val moment get() = status.value.moment
    val trips get() = store.entries()

    fun turnOn(state: Projection = SEARCHING) = apply {
        phone.projection = state
        recorder = TripRecorder(store, phone, status) { log += it }
        recorder.begin()
    }

    /** The projection says something else. */
    fun now(state: Projection) = apply {
        phone.projection = state
        recorder.look()
    }

    fun turnOff() = apply {
        phone.projection = Projection(stopping = true)
        recorder.end()
    }

    /** Desligar on an app that the phone ended before: nothing is told to the recorder. */
    fun killed() = apply {
        phone.stopGps()
        phone.projection = Projection()
    }

    fun ride(seconds: Int, mps: Double = 15.0, errorM: Float = 5f) = apply { repeat(seconds) { second(mps, errorM) } }

    fun stand(seconds: Int) = ride(seconds, 0.0)

    fun reading(mps: Double = 15.0, errorM: Float = 5f) =
        TripFix(clock.sinceStartMs(), lat + metres / DEGREE_M, lon, errorM, mps.toFloat(), altitudeM = 100.0, altitudeErrorM = 5f)

    /** One second more of the ride, and the reading at its end. */
    fun passing(mps: Double = 15.0, errorM: Float = 5f): TripFix {
        clock.pass(1_000)
        metres += mps
        return reading(mps, errorM)
    }

    private fun second(mps: Double, errorM: Float) {
        val reading = passing(mps, errorM)
        if (phone.gps) recorder.take(reading)
        if (++seconds % 10 == 0) recorder.tick()
    }

    companion object {
        private const val DEGREE_M = 111_195.0

        /** Ligar was pressed, and there is no panel yet. */
        val SEARCHING = Projection(phase = Phase.RUNNING, dash = DashLink.CONNECTING)
        val DASH = Projection(phase = Phase.RUNNING, dash = DashLink.READY, dashWasReady = true)
        val DASH_LOST = Projection(phase = Phase.RUNNING, dash = DashLink.DROPPED, dashWasReady = true)
        val POD_SEARCHING = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.CONNECTING)
        val POD = Projection(phase = Phase.RUNNING, podMode = true, pod = PodLink.READY, podWasReady = true)
        val POD_ON_CLOCK = POD.copy(podLostAtMs = 1)
        val POD_LOST = POD.copy(pod = PodLink.DROPPED, podLostAtMs = 1)
    }
}
