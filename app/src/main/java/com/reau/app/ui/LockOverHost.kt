package com.reau.app.ui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.LockLog
import com.reau.app.service.ScreenKeepFront
import com.reau.app.service.ScreenKeepPolicy
import com.reau.app.service.ScreenLock
import com.reau.app.service.ScreenWatch
import kotlinx.coroutines.launch

/**
 * The app's own activity's side of "Mostrar o REau sobre o bloqueio" (the 0.3.90 test build): nothing is started from the service. While [ScreenKeepFront.armed] the activity
 * has showWhenLocked and turnScreenOn on (so it stays in front of the lock screen and lights the screen when it resumes), and when it is resumed with the phone locked it takes
 * REau's lock screen in over it: [ScreenLockMode.enter] by [ScreenLock.Entry.KEEP]. Since 0.4.1 that is THE lock screen ([ScreenLockScreen]: the same texts, the same times, the
 * same track of three heights) and no other one is drawn here: this class only holds what is of the phone's own lock screen and of nobody else, the keyguard (the dismiss the
 * thumb asks for, [unlock]), the unlock by another way and the rider's pause. If the rider was in another app when the phone locked, this activity is not in front and nothing
 * shows (the service's log says `lockui not-front`). The lines are under the screen-keep's tag (`[screen-keep]`), the mode's own under `[lock]`. Every call is on the main thread.
 */
internal class LockOverHost(private val activity: ComponentActivity) {
    private var mode: ScreenLockMode? = null

    private val unlocked = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // The phone was unlocked by another way: the lock screen over its own has nothing left to say (the state lines take it as the cause of the lock screen going away).
            if (mode?.overTheLock == true) mode?.exit(ScreenLock.Exit.UNLOCKED)
            ScreenWatch.screenEvent(intent.action)
        }
    }

    /**
     * From the activity's onPostCreate: follows [ScreenKeepFront.armed] for as long as the activity lives, and hears the unlock by any other way. The screen itself is the
     * lock mode's ([lockMode], its layer is added by [ScreenLockMode.attach]).
     */
    fun attach(lockMode: ScreenLockMode) {
        mode = lockMode
        activity.lifecycleScope.launch { ScreenKeepFront.armed.collect { apply(it) } }
        runCatching { ContextCompat.registerReceiver(activity, unlocked, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { log(LockLog.warnLine("listening to the unlock", it)) }
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                runCatching { activity.unregisterReceiver(unlocked) }.onFailure { log(LockLog.warnLine("stop listening to the unlock", it)) }
                ScreenKeepFront.resumed = false
            }
        })
    }

    private fun apply(armed: Boolean) {
        activity.setShowWhenLocked(armed)
        activity.setTurnScreenOn(armed)
        if (armed) log(ScreenKeepPolicy.ARMED_LINE) else mode?.takeIf { it.overTheLock }?.exit(ScreenLock.Exit.KEEP_OFF)
    }

    /** The activity is resumed: it says so to the service, and over the lock screen REau's own lock screen goes in ([ScreenLock.Entry.KEEP]). */
    fun resumed() {
        ScreenKeepFront.resumed = true
        // Back in front: the lock screen's own is what the arming says (a hide after the projection's end is over).
        activity.setShowWhenLocked(ScreenKeepFront.armed.value)
        if (!ScreenLock.overTheLockScreen(ScreenKeepFront.armed.value, locked())) return
        mode?.enter(ScreenLock.Entry.KEEP)
        if (mode?.overTheLock == true) log(ScreenKeepPolicy.SHOWN_LINE)
    }

    /**
     * The mode ended ([reason]; [wasOverTheLock]: it began over the phone's own lock screen), with the activity [front] or not ([ScreenLock.afterExit]): the activity is showWhenLocked while armed
     * and a mode that ends with the phone still locked, with no pause and resume of the activity to follow, would leave its main screen over the lock screen with no PIN. The mode goes in
     * again (the screen went off), or the activity is hidden from the lock screen until its next resume (the projection ended). Called by the mode after it is out.
     */
    fun exited(reason: ScreenLock.Exit, wasOverTheLock: Boolean, front: Boolean) {
        when (ScreenLock.afterExit(reason, wasOverTheLock, ScreenKeepFront.armed.value, locked(), front)) {
            ScreenLock.AfterExit.NOTHING -> Unit
            ScreenLock.AfterExit.ENTER_AGAIN -> {
                log(ScreenKeepPolicy.AGAIN_LINE)
                mode?.enter(ScreenLock.Entry.KEEP)
            }
            ScreenLock.AfterExit.HIDE -> {
                log(ScreenKeepPolicy.HIDDEN_LINE)
                activity.setShowWhenLocked(false)
            }
        }
    }

    fun paused() {
        ScreenKeepFront.resumed = false
    }

    /** "Apagar a tela nesta viagem": the screen is not lit again until the next projection; the saved setting stays. The lock screen over the phone's own goes and the phone's timeout takes over. */
    fun pauseByRider() {
        log(ScreenKeepPolicy.PAUSED_LINE)
        ScreenKeepFront.pauseByRider()
    }

    private fun locked() = activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun log(line: String) = RideDiagnostics.log(ScreenKeepPolicy.TAG, line)

    /**
     * The thumb unlocked REau's lock screen over the phone's own: Android is asked to dismiss the phone's lock screen (its own PIN or pattern prompt, if there is one). The ask and each way
     * the answer can come (succeeded, cancelled, error) are in the log; a failure to ask at all is a warning. [onDismissed] is called when the phone's lock screen is gone (or there was none,
     * or it could not be asked and the phone is no longer locked); [onRefused] when the rider cancelled the prompt or Android could not be asked while the phone is still locked ([failed]), so the lock screen of REau stays for a new drag.
     */
    fun unlock(onDismissed: () -> Unit, onRefused: () -> Unit) {
        // The phone was unlocked in the meantime (the broadcast may be on its way): nothing to ask.
        if (!locked()) return onDismissed()
        val keyguard = activity.getSystemService(KeyguardManager::class.java)
        if (keyguard == null) {
            log(LockLog.unavailableLine("keyguard manager"))
            return failed(onDismissed, onRefused)
        }
        log(LockLog.dismissLine(LockLog.DISMISS_ASKED))
        runCatching {
            keyguard.requestDismissKeyguard(
                activity,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        log(LockLog.dismissLine(LockLog.DISMISS_SUCCEEDED))
                        ScreenWatch.dismissed()
                        onDismissed()
                    }

                    override fun onDismissCancelled() {
                        // The rider cancelled the PIN prompt: the lock screen of REau stays, to be dragged again.
                        log(LockLog.dismissLine(LockLog.DISMISS_CANCELLED))
                        onRefused()
                    }

                    override fun onDismissError() {
                        log(LockLog.dismissLine(LockLog.DISMISS_ERROR))
                        failed(onDismissed, onRefused)
                    }
                },
            )
        }.onFailure {
            log(LockLog.warnLine("dismiss of the lock screen", it))
            failed(onDismissed, onRefused)
        }
    }

    /** The phone's lock screen could not be asked to go: the mode leaves only if the phone is unlocked now, else it stays (as for a cancelled prompt) and no main screen shows over the lock screen ([ScreenLock.leavesAfterDismissFailed]). */
    private fun failed(onDismissed: () -> Unit, onRefused: () -> Unit) {
        if (ScreenLock.leavesAfterDismissFailed(locked())) onDismissed() else onRefused()
    }
}
