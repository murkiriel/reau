package com.reau.app.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.reau.app.video.PodOrientation

/**
 * Keeps the activity's orientation across the pod's full screen: what it had on the way in ([PodOrientation.Saved]) is given back when the screen closes, by whatever way it closes (the composition is disposed
 * on the arrow, the question, Desligar, the end of the session and a destroyed activity alike). The display is brought back to the rotation it had too: the request alone, when it is unspecified, leaves a display that
 * the lock turned on its side where it is until the phone is turned ([PodOrientation.restorePlan]), so the activity is held at the fixed orientation of its old rotation for a moment first.
 */
internal object PodOrientationRestorer {
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var pendingSaved: PodOrientation.Saved? = null

    /** What to give back when the screen closes: read now, or the one of a restore still going on when the screen is opened again at once (the hold's own lock is not what the activity asked). */
    fun open(activity: Activity?): PodOrientation.Saved? {
        activity ?: return null
        val inFlight = pendingSaved
        cancel()
        return inFlight ?: PodOrientation.saved(activity.requestedOrientation, readRotation(activity.window.decorView))
    }

    /** Gives the activity's orientation back ([PodOrientation.restorePlan]), holding it at the old rotation first when that is needed. */
    fun close(activity: Activity?, saved: PodOrientation.Saved?) {
        activity ?: return
        cancel()
        val plan = PodOrientation.restorePlan(saved ?: PodOrientation.Saved(PodOrientation.RESTORED, null), readRotation(activity.window.decorView))
        if (saved == null || plan.hold == null) {
            activity.requestedOrientation = plan.finally
            return
        }
        activity.requestedOrientation = plan.hold
        val start = SystemClock.elapsedRealtime()
        val step = object : Runnable {
            override fun run() {
                if (pending !== this) return
                val over = activity.isFinishing || activity.isDestroyed ||
                    PodOrientation.holdOver(saved, readRotation(activity.window.decorView), SystemClock.elapsedRealtime() - start)
                if (over) {
                    pending = null
                    pendingSaved = null
                    activity.requestedOrientation = plan.finally
                } else {
                    handler.postDelayed(this, POLL_MS)
                }
            }
        }
        pending = step
        pendingSaved = saved
        handler.postDelayed(step, POLL_MS)
    }

    private fun cancel() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        pendingSaved = null
    }

    private const val POLL_MS = 100L
}
