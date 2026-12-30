package com.reau.app.service

import android.content.Intent
import com.reau.app.aa.AaReceiver
import com.reau.app.aa.WakeAround
import com.reau.app.util.MonotonicClock

/**
 * REau asking to be back in front after the wake of Android Auto, in the Tripper Pod's mode. The wake opens Android Auto's settings screen ([com.reau.app.aa.AaWake]); in the pod's mode they
 * would stay in front of the full screen until the rider tapped back. The wake calls [before] just before it opens them, and [after] when its wait is over and they did open:
 * - [before] looks whether REau is in front ([inFront]). If it was not (the rider is in another app on purpose, or the activity is gone), [after] asks nothing and says so: REau does not go over
 *   another app, and does not start a new activity from nothing.
 * - [after] asks REau's own activity to the front, from the process that has just launched Android Auto's screen (Android lets a process that launched an activity a few seconds ago start another
 *   from the background: the grace period of about 10 s), and [CHECK_MS] later the ride log says whether it is in front or Android kept it behind, so the phone test shows if the way works.
 *   [cancel] drops that line when the run ends first, and a wake that is still in its wait then asks nothing ([after] after [cancel] does nothing, until the next [before]).
 *
 * Not a way that is known to work: Android 10 and later refuse an activity started from the service in the other cases ([com.reau.app.ui.PodAutoOpen]). If the test shows the return is refused,
 * [WAKE_BY_SCREEN] is turned to false: the pod then does not open the settings at all ([com.reau.app.aa.AaWake.NOT_WAKING_FOR_POD]), and the dash mode is not touched by either.
 *
 * [association] (none: nothing is said) tells whether REau has the companion association with the Pod ([com.reau.app.pod.PodBack]: the thing that lets Android start REau's screen from the background), null when it could not be read;
 * [before] writes it in the ride log, so the phone test shows the cause when the return is refused.
 *
 * [ask] starts the activity, [inFront] says whether it is RESUMED, [later] runs a step after a time and gives back what drops it, and [say] writes the ride log; each is a function so the tests
 * need no phone. [before] and [after] come from the receiver's thread, [cancel] from the handler's.
 */
internal class PodComeBack(
    private val ask: () -> Unit,
    private val inFront: () -> Boolean,
    private val later: (Long, () -> Unit) -> () -> Unit,
    private val say: (String) -> Unit,
    private val association: (() -> Boolean?)? = null,
) : WakeAround {
    private var wasInFront = false
    private var dropCheck: (() -> Unit)? = null
    private var ended = false

    /** Just before the settings are opened: where REau is. A line still waiting from an earlier wake is dropped, and a run that ended before is over no more: this wake belongs to the run that begins. */
    @Synchronized
    override fun before() {
        cancel()
        ended = false
        wasInFront = inFront()
        if (association != null) say(companionLine(association.invoke()))
    }

    private fun companionLine(has: Boolean?) = when (has) {
        true -> COMPANION_YES
        false -> COMPANION_NO
        null -> COMPANION_UNKNOWN
    }

    /** The wake is done, its wait is over and the settings opened: asks REau to the front (if it was there) and, [CHECK_MS] later, says where it is. Nothing here may stop the dial that follows. */
    @Synchronized
    override fun after() {
        // The run ended while the receiver was in the wait of this wake ([cancel]): nothing is asked of a screen nobody is looking at, and no line is scheduled.
        if (ended) return
        if (!wasInFront) return say(NOT_IN_FRONT)
        say(ASKED)
        val refused = runCatching { ask() }.exceptionOrNull()
        if (refused != null) return say("$REFUSED (${refused.javaClass.simpleName})")
        dropCheck = later(CHECK_MS) { say(if (inFront()) IN_FRONT else BEHIND) }
    }

    /** The run is over: the line that was to say where REau is is not written, and a wake whose wait is still going on ([after] to come) asks and schedules nothing. The next [before] begins anew. */
    @Synchronized
    fun cancel() {
        ended = true
        dropCheck?.invoke()
        dropCheck = null
    }

    companion object {
        /**
         * Whether the pod's wake opens Android Auto's settings (and asks REau back). The way to turn it off if the phone shows that Android refuses the return: false, and the pod
         * does not wake by screen. An internal switch, not in the settings.
         */
        const val WAKE_BY_SCREEN = true

        /** The receiver's options for the pod: the wake by screen as [WAKE_BY_SCREEN] says, and [back] around it. */
        fun optionsOf(base: AaReceiver.Options, back: PodComeBack): AaReceiver.Options = base.copy(wakeByScreen = WAKE_BY_SCREEN, wakeAround = back)

        /** The activity asked back: its task is brought to the front, no new one is made. */
        const val FLAGS = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT

        /** How long after the ask the ride log says where REau is: the transition is over by then. */
        const val CHECK_MS = 1_500L

        const val ASKED = "pod: REau asked back in front after the wake"
        const val IN_FRONT = "pod: REau asked back in front after the wake: it is in front"
        const val BEHIND = "pod: REau asked back in front after the wake: Android kept it behind"
        const val REFUSED = "pod: REau asked back in front after the wake: Android refused the ask"
        const val COMPANION_YES = "pod: REau has a companion association: yes"
        const val COMPANION_NO = "pod: REau has a companion association: no"
        const val COMPANION_UNKNOWN = "pod: REau has a companion association: could not be read"
        const val NOT_IN_FRONT = "pod: REau was not in front before the wake, not asking it back"
    }
}

/**
 * Which activity of REau is RESUMED, from what the application's lifecycle callbacks say ([FrontCallbacks]): [resumed] is true between an activity's resume and its pause or destruction. [isReau] says which
 * activities count (REau's main one). The one that is resumed is kept, so a second instance resuming before the first pauses, and the first pausing after, does not read as REau gone.
 */
internal class FrontWatch(private val nowMs: () -> Long = MonotonicClock::nowMs, private val isReau: (Any) -> Boolean) {
    @Volatile private var current: Any? = null
    @Volatile private var sinceMs = 0L

    /** How many times one of them came to the front since the process began. */
    @Volatile var resumes = 0
        private set

    val resumed: Boolean get() = current != null

    /** For how long one of them has been in front; 0 with none. */
    val frontMs: Long get() = if (resumed) nowMs() - sinceMs else 0L

    /** REau is in front and got there after [since], a count of [resumes]: what was over it then has been closed or left. */
    fun cameBack(since: Int): Boolean = resumed && resumes != since

    fun resumed(activity: Any) {
        if (!isReau(activity)) return
        resumes++
        if (current == null) sinceMs = nowMs()
        current = activity
    }

    fun paused(activity: Any) {
        if (isReau(activity) && current === activity) current = null
    }

    fun destroyed(activity: Any) = paused(activity)
}

/** The application's callbacks handing each activity's resume, pause and destruction to [watch]; the rest is nothing. */
internal class FrontCallbacks(private val watch: FrontWatch) : android.app.Application.ActivityLifecycleCallbacks {
    override fun onActivityResumed(activity: android.app.Activity) = watch.resumed(activity)
    override fun onActivityPaused(activity: android.app.Activity) = watch.paused(activity)
    override fun onActivityDestroyed(activity: android.app.Activity) = watch.destroyed(activity)
    override fun onActivityCreated(activity: android.app.Activity, savedInstanceState: android.os.Bundle?) = Unit
    override fun onActivityStarted(activity: android.app.Activity) = Unit
    override fun onActivityStopped(activity: android.app.Activity) = Unit
    override fun onActivitySaveInstanceState(activity: android.app.Activity, outState: android.os.Bundle) = Unit
}

/**
 * Whether REau's main activity is RESUMED, what [PodComeBack] asks before and after the wake, and the dash's Wi-Fi after Android's window ([com.reau.app.dash.DashWifiManager]). The watch starts
 * with the process (REauApp.onCreate), so it knows from the first activity on whether REau is in front; it only observes, in every mode. Read from any thread.
 */
internal object FrontNow {
    private val watch = FrontWatch { isReau(it.javaClass) }

    /** Whether an activity of this class is REau's main one (or a kind of it). */
    fun isReau(type: Class<*>): Boolean = com.reau.app.MainActivity::class.java.isAssignableFrom(type)

    val resumed: Boolean get() = watch.resumed

    /** [FrontWatch.resumes], kept by who wants to know later whether REau [cameBack]. */
    val resumes: Int get() = watch.resumes

    /** [FrontWatch.frontMs]. */
    val frontMs: Long get() = watch.frontMs

    fun cameBack(since: Int): Boolean = watch.cameBack(since)

    @Volatile private var started = false

    /** Starts watching, once for the process. */
    @Synchronized
    fun start(app: android.app.Application) {
        if (started) return
        started = true
        app.registerActivityLifecycleCallbacks(FrontCallbacks(watch))
    }
}
