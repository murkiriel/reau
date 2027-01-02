package com.reau.app.service

import com.reau.app.data.RideDiagnostics
import com.reau.app.util.MonotonicClock

/**
 * Carries out what [ProjectionMachine] decides. Events may come from any thread (the screen, Android Auto's
 * receiver, the dash session, a timer); they are taken one at a time, in the order they came, and each effect goes
 * to its port. The thread that finds the queue idle runs it until it is empty; an event sent meanwhile, even from
 * inside a port, waits its turn. So no two ports ever run at once, and a port may report back without deadlock.
 *
 * A port that throws costs its own effect and a line in [log], never the rest of the step: the dash side starts
 * even if Android Auto's receiver could not. A [Ports.prepare] that throws counts as one that said no.
 */
// Seven parameters: the ports and six optional hooks with defaults (the log, the state, the clock, the two stops, the quiet dash's wait); a holder class would only move them.
@Suppress("LongParameterList")
class ProjectionController(
    private val ports: Ports,
    private val log: (String) -> Unit = {},
    private val onChange: (Projection) -> Unit = {},
    private val clock: () -> Long = MonotonicClock::nowMs,
    /** The projection is stopping by itself after the dash stayed gone for too long: tell the rider, with the minutes it waited. */
    private val onNoDashStop: (minutes: Int) -> Unit = {},
    /** The same for the Tripper Pod mode, with the Pod gone that long. */
    private val onNoPodStop: (minutes: Int) -> Unit = {},
    /** How long a gone dash is waited for, in milliseconds, read when a retry falls due (the rider's setting); 0 is as long as it takes. */
    private val noDashStopMs: () -> Long = { ProjectionMachine.NO_DASH_STOP_MS },
    /** How long the app still stays out of a quiet dash's way ([com.reau.app.dash.QuietGrace], a test build's): no connection before it is over; 0: none. */
    private val quietGraceMs: () -> Long = { 0L },
    /** The last sign of the rider ([PodRiderSigns]), read at each look at a Pod that is gone. */
    private val riderSignMs: () -> Long? = { null },
) {
    /** What the effects do. The service implements them; a test records them. */
    @Suppress("TooManyFunctions") // one per effect, and the pod mode's two have empty defaults
    interface Ports {
        /** Foreground, locks: null when done, or why not. */
        fun prepare(): String?
        fun release()
        fun startAndroidAuto()
        fun stopAndroidAuto()
        fun startDash()
        fun stopDash()
        fun startVideo()
        fun stopVideo()

        /** The Tripper Pod mode: the link to the pod begins and ends. Nothing in the other modes, which never ask for it. */
        fun startPod() = Unit
        fun stopPod() = Unit

        /** Runs [action] once, [delayMs] from now, on any thread. Returns what calls it off (a no-op once it has run). */
        fun schedule(delayMs: Long, action: () -> Unit): () -> Unit

        /** The last try found the dash's Wi-Fi in the scan and was refused (stuck or busy): it is there. */
        fun dashVisible(): Boolean = false

        /** Android asks the rider now, on a phone in use, for the Wi-Fi of a dash that is there (Android 10 to 12): that dash is gone no more, and only his tap is missing. */
        fun dashTapPending(): Boolean = false

        /** Whether the start about to be made may have Android ask the rider about the dash's Wi-Fi ([AndroidAutoHold]). */
        fun dashMayAsk(): Boolean = false
    }

    @Volatile var state = Projection()
        private set

    private val lock = Any()
    private val queue = ArrayDeque<ProjectionEvent>()
    private var draining = false

    // The retry now waiting (only the drain loop touches it): what calls it off, and which one it is, so that a
    // wait called off that runs all the same (it was already on its way) finds it is not the current one.
    private var calledOff: (() -> Unit)? = null
    @Volatile private var retryNumber = 0

    // The same for the wait before the rider is told that the radio is off, apart from the retry: the two wait at once.
    private var wifiWaitCalledOff: (() -> Unit)? = null
    @Volatile private var wifiWaitNumber = 0

    // And for the most Android Auto is held back for Android's window ([AndroidAutoHold]).
    private val aaHold = CalledOffWait({ delayMs, action -> ports.schedule(delayMs, action) }) { submit(ProjectionEvent.AndroidAutoHoldOver) }

    // The periodic look at a Pod that is gone, in the pod mode only: what calls it off, and which chain it is, so that an old one finds it is not the current one.
    private var podLookCalledOff: (() -> Unit)? = null
    @Volatile private var podLookNumber = 0

    fun submit(event: ProjectionEvent) {
        synchronized(lock) {
            queue.addLast(event)
            if (draining) return
            draining = true
        }
        var emptied = false
        try {
            while (true) {
                val next = synchronized(lock) {
                    queue.removeFirstOrNull().also { if (it == null) { draining = false; emptied = true } }
                } ?: return
                val before = state
                val step = ProjectionMachine.step(before, next, clock(), limitFor(next))
                state = step.state
                if (step.state != before) guarded("reporting the state") { onChange(step.state) }
                DashReturns.line(before, step.state)?.let(log)
                step.effects.forEach(::carryOut)
            }
        } finally {
            // Anything that gets out of the loop other than by finding the queue empty (an Error no port is asked to contain)
            // must not leave `draining` set: no event, not even the rider's Desligar, would ever be taken again (audit of
            // 20/10/2026). What is still queued waits for the next submit.
            if (!emptied) synchronized(lock) { draining = false }
        }
    }

    /**
     * The retry [mine] after [wait]. While a quiet dash is being given time to restart itself the wait is taken in steps of at most [QUIET_POLL_MS]: at each one the wait is looked at
     * again, so that one that ends early (the ignition, the rider's end, the switch) is noticed within a step, and the retry falls due when it is over, not before.
     */
    private fun scheduleRetry(mine: Int, wait: Long) {
        calledOff = ports.schedule(wait) {
            if (mine == retryNumber) {
                val grace = quietGraceMs()
                if (grace > 0L) scheduleRetry(mine, minOf(grace, QUIET_POLL_MS)) else submit(ProjectionEvent.DashRetryDue)
            }
        }
    }

    private fun lookAtThePodLater(mine: Int) {
        podLookCalledOff = ports.schedule(POD_LOOK_MS) {
            if (mine == podLookNumber) {
                submit(ProjectionEvent.PodAwayDue(runCatching(riderSignMs).getOrNull()))
                if (mine == podLookNumber) lookAtThePodLater(mine)
            }
        }
    }

    private fun startWifiOffWait(delayMs: Long) {
        dropWifiOffWait()
        val mine = wifiWaitNumber
        wifiWaitCalledOff = ports.schedule(delayMs) {
            if (mine == wifiWaitNumber) submit(ProjectionEvent.WifiOffWaitOver)
        }
    }

    private fun dropWifiOffWait() {
        wifiWaitNumber++
        wifiWaitCalledOff?.invoke()
        wifiWaitCalledOff = null
    }

    // Containing a port's failure, whatever it is, is what this class is for (see its comment).
    @Suppress("TooGenericExceptionCaught")
    private fun carryOut(effect: ProjectionEffect) {
        if (effect == ProjectionEffect.Prepare) {
            val refusal = try {
                ports.prepare()
            } catch (e: Exception) {
                log("${RideDiagnostics.ERROR}projection: preparing failed: ${com.reau.app.util.FailureText.of(e)}")
                "${e.javaClass.simpleName}: ${e.message}"
            }
            // Said before Prepared, which is what starts the sides. A look that fails holds nothing.
            val mayAsk = refusal == null && runCatching(ports::dashMayAsk).getOrDefault(false)
            if (mayAsk) submit(ProjectionEvent.FirstApprovalAhead)
            submit(if (refusal == null) ProjectionEvent.Prepared else ProjectionEvent.PrepareFailed(refusal))
            return
        }
        if (effect == ProjectionEffect.FinishStop) {
            // After the other effects of the stop, each contained on its own: the screen leaves "Desligando" even if one failed.
            submit(ProjectionEvent.StopDone)
            return
        }
        guarded(effect.toString()) {
            when (effect) {
                ProjectionEffect.Release -> ports.release()
                ProjectionEffect.StartAndroidAuto -> ports.startAndroidAuto()
                ProjectionEffect.StopAndroidAuto -> ports.stopAndroidAuto()
                ProjectionEffect.StartDash -> ports.startDash()
                ProjectionEffect.StopDash -> ports.stopDash()
                // The look is set first: a pod that fails to start is a pod that is gone all the same.
                ProjectionEffect.StartPod -> {
                    lookAtThePodLater(++podLookNumber)
                    ports.startPod()
                }
                ProjectionEffect.StopPod -> letThePodGo()
                is ProjectionEffect.NotifyNoDash -> notifyNoDash(effect)
                ProjectionEffect.StartVideo -> ports.startVideo()
                ProjectionEffect.StopVideo -> ports.stopVideo()
                is ProjectionEffect.RetryDashIn -> {
                    // A dash's Wi-Fi was once seen in the scan but refusing the join for two minutes: a dash
                    // that is there and refusing is tried again at most every VISIBLE_RETRY_MS, to catch it the moment it
                    // is back. The slow minute of the long absence (no dash in the scan) stays.
                    val paced = retryWait(effect.delayMs, ports.dashVisible())
                    // A quiet dash is given time to restart itself: no try before the wait is over, whatever pace the machine asked for.
                    val grace = quietGraceMs()
                    // Each try's wait in the ride log, to see the pace when the bike is gone.
                    val why = when {
                        grace > paced -> " (it is given time to restart itself)"
                        paced != effect.delayMs -> " (it is in the scan, refusing)"
                        else -> ""
                    }
                    log("projection: the dash is tried again in ${maxOf(paced, grace) / 1_000}s$why")
                    calledOff?.invoke()
                    val mine = ++retryNumber
                    scheduleRetry(mine, if (grace > paced) minOf(grace, QUIET_POLL_MS) else paced)
                }
                ProjectionEffect.CancelDashRetry -> {
                    retryNumber++
                    calledOff?.invoke()
                    calledOff = null
                    log("projection: the bike's Wi-Fi is back or the dash was seen: the dash is tried now, not when the wait ends")
                }
                is ProjectionEffect.StartWifiOffWait -> startWifiOffWait(effect.delayMs)
                ProjectionEffect.CancelWifiOffWait -> dropWifiOffWait()
                is ProjectionEffect.StartAndroidAutoHold -> aaHold.start(effect.delayMs).also { log(AndroidAutoHold.heldLine(effect.delayMs)) }
                ProjectionEffect.CancelAndroidAutoHold -> aaHold.drop().also { log(AndroidAutoHold.RELEASED_LINE) }
                ProjectionEffect.Prepare, ProjectionEffect.FinishStop -> Unit
            }
        }
    }

    private fun letThePodGo() {
        podLookNumber++
        podLookCalledOff?.invoke()
        podLookCalledOff = null
        ports.stopPod()
    }

    private fun notifyNoDash(effect: ProjectionEffect.NotifyNoDash) {
        val minutes = (effect.afterMs / 60_000).toInt()
        log("projection: no ${if (effect.pod) "Tripper Pod" else "dash"} for $minutes min, stopping by itself")
        if (effect.pod) onNoPodStop(minutes) else onNoDashStop(minutes)
    }

    @Suppress("TooGenericExceptionCaught") // as in carryOut
    private inline fun guarded(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log("${RideDiagnostics.ERROR}projection: $what failed: ${com.reau.app.util.FailureText.of(e)}")
        }
    }

    /**
     * The limit is looked up only for the events that use it (a retry coming due, the dash's Wi-Fi or the phone's radio back, a look at the Pod), so the settings are not read at every
     * event. There is none for a dash that waits for the rider's tap alone ([Ports.dashTapPending]).
     */
    private fun limitFor(event: ProjectionEvent): Long = when (event) {
        ProjectionEvent.DashRetryDue, ProjectionEvent.BikeNetworkAvailable, is ProjectionEvent.WifiRadio, is ProjectionEvent.PodAwayDue -> {
            val tap = event !is ProjectionEvent.PodAwayDue && runCatching(ports::dashTapPending).getOrDefault(false)
            if (tap) 0L else runCatching(noDashStopMs).getOrDefault(ProjectionMachine.NO_DASH_STOP_MS)
        }
        else -> ProjectionMachine.NO_DASH_STOP_MS
    }

    companion object {
        /** The longest wait between tries while the dash's Wi-Fi is in the scan and refusing the join. */
        const val VISIBLE_RETRY_MS = 10_000L

        /** The machine's slow minute is for a dash that is gone; only its doubling waits (up to 30 s) are cut. */
        private const val SLOW_RETRY_MS = 60_000L

        /** The steps in which the wait for a quiet dash is looked at again ([com.reau.app.dash.QuietGrace.POLL_MS]). */
        private const val QUIET_POLL_MS = com.reau.app.dash.QuietGrace.POLL_MS

        /** How often the pod mode looks at whether the Pod has been gone too long: the turn off comes at most this much after the rider's time. */
        const val POD_LOOK_MS = 30_000L

        /** [delayMs] as the machine asked, cut to [VISIBLE_RETRY_MS] when the dash is in the scan and refusing. */
        fun retryWait(delayMs: Long, dashVisible: Boolean): Long =
            if (dashVisible && delayMs < SLOW_RETRY_MS) minOf(delayMs, VISIBLE_RETRY_MS) else delayMs
    }
}
