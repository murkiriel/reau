package com.reau.app.service

import com.reau.app.pod.PodFailure
import com.reau.app.pod.PodPinDesk
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodRest
import com.reau.app.pod.PodSession
import com.reau.app.pod.PodState

/**
 * What the pod mode's sides do with what the [PodSession] says: the link goes to the machine ([ProjectionEvent.PodChanged]), the PIN the pod asks for goes to the
 * [PodPinDesk] (and the desk is closed when the pod is not asking), the pairing is kept only when the pod confirmed it, and the ride log gets a line for each thing worth reading. No
 * Android in it. It runs inside the session's lock, so it only posts: [report] hands the event to the service's worker, the desk is a state flow and [wake] posts to the handler.
 * The pod's address, its serial and the PIN are never in a line (the serial goes to [PodReadings], for the rider's screen).
 */
@Suppress("LongParameterList") // the machine, the desk, the store and the log, each as a function: a holder would only move them
internal class PodSideEvents(
    private val report: (ProjectionEvent) -> Unit,
    private val desk: PodPinDesk,
    /** What the rider's PIN is given to: the session's [PodSession.submitPin]. */
    private val submitPin: (String) -> Boolean,
    /** The pod took the PIN (the pod said so): it is kept as paired. */
    private val keepPaired: () -> Unit,
    /** Something happened that changes what the session waits for: the tick is asked for now. */
    private val wake: () -> Unit,
    private val log: (String) -> Unit,
    /** The monotonic clock, for the time the pod was ready. */
    private val clockMs: () -> Long = { 0L },
    /** Why the session gave up, asked when it does ([PodSession.failure]). */
    private val failure: () -> PodFailure? = { null },
    /** Where the pod's version and serial wait for the screen "Dados da moto"; no line and no file of this class has the serial. */
    private val readings: PodReadings = PodReadings(),
) : PodSession.Events {
    /** Brings the next tick forward to the end of the writer's gap ([PodSession.Events.onHeld]); set by whoever runs the tick loop. */
    var wakeWhenHeld: (Long) -> Unit = {}

    private var readyTimes = 0
    private var lostTimes = 0
    private var last = PodState.IDLE
    private var rest = PodRest.NONE

    /** The link the machine was last told: the times and the time of the [summary] are counted by it, as the rider sees the pod. */
    private var told = PodLink.OFF
    private var readySinceMs = NEVER
    private var readyMs = 0L
    private var gaveUp: PodFailure? = null

    override fun onState(state: PodState) {
        if (state == PodState.GAVE_UP) gaveUp = failure()
        log("state $last -> $state")
        last = state
        if (state != PodState.PIN_NEEDED) desk.close()
        tell()
        wake()
    }

    override fun onRest(rest: PodRest) {
        this.rest = rest
        tell()
    }

    /** What the pod is now goes to the machine. A pod on its clock is ready as far as the rider is concerned, so neither its link that ends nor the one made again counts as a time lost or ready. */
    private fun tell() {
        val change = PodLinks.change(last, failure(), rest)
        val ready = change.link == PodLink.READY
        if (ready && told != PodLink.READY) {
            readyTimes++
            readySinceMs = clockMs()
        }
        if (!ready && told == PodLink.READY) {
            readyMs += clockMs() - readySinceMs
            readySinceMs = NEVER
            // The stop of the mode is no loss.
            if (change.link != PodLink.OFF) lostTimes++
        }
        told = change.link
        report(change)
    }

    override fun onPinNeeded(triesLeft: Int) {
        log("the pod asks for a PIN ($triesLeft tries left)")
        desk.open(triesLeft, submitPin)
        wake()
    }

    override fun onPaired(confirmed: Boolean) {
        if (confirmed) {
            keepPaired()
            log("paired: the pod took the PIN")
        } else {
            log("not kept as paired: the pod did not say it took the PIN")
        }
    }

    /** The session says it once a link (and when it changes): one line each time. */
    override fun onVersion(text: String) {
        readings.setVersion(text)
        log("the pod's version is $text")
    }

    /** The serial goes to the screen's readings and to no line at all: not even that it came. */
    override fun onSerial(text: String) = readings.setSerial(text)

    override fun onHeld(delayMs: Long) = wakeWhenHeld(delayMs)

    /** A new run of the mode begins: nothing of the last one is counted in this one. */
    fun reset() {
        // What the last link's pod said is not this one's: the answers come again once the link is ready.
        readings.clearAnswers()
        readyTimes = 0
        lostTimes = 0
        last = PodState.IDLE
        rest = PodRest.NONE
        told = PodLink.OFF
        readySinceMs = NEVER
        readyMs = 0L
        gaveUp = null
    }

    /**
     * The line for the end of the run: how it went, for the reader of the log. [frames] is how many screen frames were written to the pod in the run; the time ready counts up to now
     * for a link that is still ready.
     */
    fun summary(frames: Int): String {
        val ready = readyMs + if (readySinceMs != NEVER) clockMs() - readySinceMs else 0L
        return "summary: ready $readyTimes time(s), lost $lostTimes time(s), gave up ${gaveUp ?: "none"}, frames $frames, " +
            "ready for ${ready / MS_PER_S} s, last state $last"
    }

    private companion object {
        const val NEVER = -1L
        const val MS_PER_S = 1_000L
    }
}
