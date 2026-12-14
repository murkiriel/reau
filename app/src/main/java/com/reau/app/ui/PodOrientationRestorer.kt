package com.reau.app.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.reau.app.video.PodOrientation

/** What the orientation's keeping needs of the activity: its request, the display's rotation, and whether it is gone. An activity in the app, a fake in the JVM tests. */
internal interface OrientationHost {
    var requestedOrientation: Int

    /** The display's rotation as it really is (`Display.getRotation()`), null when it cannot be read. */
    fun rotation(): Int?

    /** Whether the activity is finishing or destroyed: nothing is written to it then. */
    val gone: Boolean
}

/** The activity as an [OrientationHost]. */
internal class ActivityHost(private val activity: Activity) : OrientationHost {
    override var requestedOrientation: Int
        get() = activity.requestedOrientation
        set(value) {
            activity.requestedOrientation = value
        }
    override fun rotation(): Int? = readRotation(activity.window.decorView)
    override val gone: Boolean get() = activity.isFinishing || activity.isDestroyed
}

/** What the orientation's keeping needs of time: a step later, and the clock. The main thread's handler in the app, a fake clock in the JVM tests. */
internal interface Later {
    fun postDelayed(step: Runnable, delayMs: Long)
    fun remove(step: Runnable)
    fun nowMs(): Long
}

/** [Later] on the main thread. */
internal object MainLater : Later {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    override fun postDelayed(step: Runnable, delayMs: Long) {
        handler.postDelayed(step, delayMs)
    }
    override fun remove(step: Runnable) = handler.removeCallbacks(step)
    override fun nowMs(): Long = SystemClock.elapsedRealtime()
}

/**
 * Keeps the activity's orientation across the pod's full screen: what it had on the way in ([PodOrientation.Saved]) is given back when the screen closes, by whatever way it closes (the composition is disposed
 * on the arrow, the question, Desligar, the end of the session and a destroyed activity alike). The display is brought back to the rotation it had too: the request alone, when it is unspecified, leaves a display that
 * the lock turned on its side where it is until the phone is turned ([PodOrientation.restorePlan]), so the activity is held at the fixed orientation of its old rotation for a moment first.
 */
internal class PodOrientationRestore(private val later: Later) {
    private var pending: Runnable? = null
    private var pendingSaved: PodOrientation.Saved? = null

    /** What to give back when the screen closes: read now, or the one of a restore still going on when the screen is opened again at once (the hold's own lock is not what the activity asked). */
    fun open(host: OrientationHost): PodOrientation.Saved {
        val inFlight = pendingSaved
        cancel()
        return inFlight ?: PodOrientation.saved(host.requestedOrientation, host.rotation())
    }

    /**
     * Gives the activity's orientation back ([PodOrientation.restorePlan]). With [hold] (the screen closes, REau is in front) the activity is held at the old rotation first when that is needed; without it
     * (REau went behind another screen, which is the top one and turns the display as it sees fit) the request goes back at once and nothing is held.
     */
    fun close(host: OrientationHost, saved: PodOrientation.Saved?, hold: Boolean = true) {
        cancel()
        // An activity that is finishing or gone is written to by nobody.
        if (host.gone) return
        val plan = PodOrientation.restorePlan(saved ?: PodOrientation.Saved(PodOrientation.RESTORED, null), host.rotation())
        if (saved == null || plan.hold == null || !hold) {
            host.requestedOrientation = plan.finally
            return
        }
        host.requestedOrientation = plan.hold
        val start = later.nowMs()
        val step = object : Runnable {
            override fun run() {
                if (pending !== this) return
                pending = null
                if (host.gone) {
                    pendingSaved = null
                    return
                }
                if (PodOrientation.holdOver(saved, host.rotation(), later.nowMs() - start)) {
                    pendingSaved = null
                    host.requestedOrientation = plan.finally
                } else {
                    pending = this
                    later.postDelayed(this, POLL_MS)
                }
            }
        }
        pending = step
        pendingSaved = saved
        later.postDelayed(step, POLL_MS)
    }

    /** Stops a hold that is going on (the screen is back in front, or opened again). */
    fun cancel() {
        pending?.let { later.remove(it) }
        pending = null
        pendingSaved = null
    }

    private companion object {
        const val POLL_MS = 100L
    }
}

/** The one the app uses: on the main thread. */
internal object PodOrientationRestorer {
    val engine = PodOrientationRestore(MainLater)
}

/**
 * The position's lock on the activity for one run of the pod's full screen, as the lifecycle moves it: [engage] when REau is in front, [pause] when another screen comes over it, [end] when the screen closes.
 * What the activity had on the way in (its request and the display's rotation) is read ONCE, at the first [engage], and given back from every way out: a screen that comes over REau without turning the display
 * (a permission dialog, another app) leaves it as the lock put it, and reading it again when REau is back would take that for the activity's own. [enter] and [leave] are what else the screen puts on the activity and
 * takes off with the lock. Pure but for its [host], so the JVM tests drive it with fakes.
 */
internal class PodScreenHold(
    private val host: OrientationHost,
    private val restore: PodOrientationRestore,
    private var lock: Int,
    private val enter: () -> Unit = {},
    private val leave: () -> Unit = {},
) {
    private var saved: PodOrientation.Saved? = null
    private var entered = false

    /** Whether the lock is on the activity now. */
    var held = false
        private set

    /**
     * The position changed with the screen open: the new lock is asked at once when it is on the activity, and only kept (for the next [engage]) when REau is behind another screen. What the activity had on the way in
     * is not read again.
     */
    fun relock(newLock: Int) {
        if (newLock == lock) return
        lock = newLock
        if (held) host.requestedOrientation = newLock
    }

    /** REau is in front: the lock is put (and the position the activity had is read, the first time only). */
    fun engage() {
        if (held) return
        if (!entered) {
            saved = restore.open(host)
            entered = true
        }
        enter()
        host.requestedOrientation = lock
        held = true
    }

    /** Another screen came in front of REau: the lock is let go at once and the activity's own request is back, with no hold (REau is not the top screen). */
    fun pause() {
        if (!held) return
        leave()
        restore.close(host, saved, hold = false)
        held = false
    }

    /** The screen closes: the activity goes back as it was, holding the old rotation first if the display is not there. With the activity behind another screen ([pause] was called) it is already back. */
    fun end() {
        if (!held) return
        leave()
        restore.close(host, saved, hold = true)
        held = false
    }
}
