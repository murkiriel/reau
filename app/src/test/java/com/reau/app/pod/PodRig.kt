package com.reau.app.pod

import java.time.LocalTime

/** What the session told its listener, in order. */
class PodRecorder(private val now: () -> Long = { 0L }) : PodSession.Events {
    val states = ArrayList<PodState>()

    /** The same states with the virtual time each came at. */
    val stateTimes = ArrayList<Pair<PodState, Long>>()
    val pinAsks = ArrayList<Int>()
    var paired = 0

    /** The `confirmed` of each [onPaired]. */
    val pairedConfirmed = ArrayList<Boolean>()
    val versions = ArrayList<String>()
    val rests = ArrayList<PodRest>()

    /** The state and the rest as known together, after each word of either. */
    val both = ArrayList<Pair<PodState, PodRest>>()

    override fun onRest(rest: PodRest) {
        rests += rest
        both += (states.lastOrNull() ?: PodState.IDLE) to rest
    }

    override fun onState(state: PodState) {
        states += state
        stateTimes += state to now()
        both += state to (rests.lastOrNull() ?: PodRest.NONE)
    }

    override fun onPinNeeded(triesLeft: Int) {
        pinAsks += triesLeft
    }

    override fun onPaired(confirmed: Boolean) {
        paired++
        pairedConfirmed += confirmed
    }

    override fun onVersion(text: String) {
        versions += text
    }
}

/** A session, a fake pod and a virtual clock, stepped together in slices of [SLICE_MS]. */
class PodRig(paired: Boolean = false, format: PodClockFormat = PodClockFormat.H24, wall: LocalTime = LocalTime.of(14, 5)) {
    /** The format the session reads each time it sets the pod's clock (the phone's setting, which a test may change). */
    var format: PodClockFormat = format
    val clock = VirtualClock()
    val pod = FakePodTransport(clock)
    val log = ArrayList<String>()
    val recorder = PodRecorder(clock::read)
    val session = PodSession(pod, clock::read, { wall }, paired, { this.format }, { log += "${clock.nowMs}: $it" })

    init {
        session.events = recorder
        pod.pairedWith = paired
        pod.hasKnownPod = paired
    }

    /** Lets [ms] of virtual time pass, calling the pod and the session at every slice (and at the time the session asks for). */
    fun run(ms: Long) {
        val end = clock.nowMs + ms
        while (clock.nowMs < end) {
            clock.nowMs = minOf(end, clock.nowMs + SLICE_MS)
            pod.step()
            session.tick()
            pod.step()
        }
    }

    /** Runs until [done] is true or [limitMs] has passed; true when it was. */
    fun runUntil(limitMs: Long = 60_000L, done: () -> Boolean): Boolean {
        val end = clock.nowMs + limitMs
        while (clock.nowMs < end) {
            if (done()) return true
            run(SLICE_MS)
        }
        return done()
    }

    fun ready(): Boolean = session.state == PodState.READY

    /** Starts the session and runs until READY (a paired pod, or one that is given its PIN). */
    fun connect(pin: String? = null): Boolean {
        session.start()
        if (pin != null) {
            check(runUntil { session.state == PodState.PIN_NEEDED })
            check(session.submitPin(pin))
        }
        return runUntil { ready() }
    }

    /** What the pod got, as hex lines, from [fromMs]. */
    fun received(fromMs: Long = 0L): List<PodRx> = pod.received.filter { it.atMs >= fromMs }

    companion object {
        const val SLICE_MS = 10L
    }
}
