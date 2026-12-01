package com.reau.app.ui

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.IdleLock
import com.reau.app.service.LockCountdown
import com.reau.app.service.LockLog
import com.reau.app.service.ProjectionService
import com.reau.app.service.ScreenLock
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The Android side of the idle lock (0.3.97 test build, rules in [IdleLock]): while the switch is on, the dash is ready and REau is in front, the window keeps the screen on
 * ([KeepScreenOn]) and a count of the phone's own screen timeout (`SCREEN_OFF_TIMEOUT`, between 15 s and 10 min) runs from the last touch ([onUserInteraction][touched]);
 * when it runs out REau's lock takes the screen ([ScreenLockMode.enter] by [ScreenLock.Entry.IDLE]) instead of Android turning it off. Anything that stops the conditions
 * (the dash out of "Pronto", the projection off, the switch off, REau out of the front, the lock already on) stops the count and gives the flag back. Main thread.
 *
 * Since 0.4.1 it also runs the countdown of the "Bloquear a tela" button ([LockCountdown], whose kdoc has the rules and the owner's reading of "5 s with no touch"): [countdownUi]
 * is what the button draws, a touch that is not on the button cancels the count (the activity says where the finger went down, [downAt]) and, once cancelled, the idle count is
 * [LockCountdown.QUIET_MS] with no touch instead of the phone's own screen timeout, until REau's lock takes the screen or the dash leaves "Pronto".
 */
@Suppress("TooManyFunctions") // one small entry per thing the activity tells it (switch, front, touch, notice) and one per step of the count
internal class IdleLockWatch(private val activity: ComponentActivity, private val mode: ScreenLockMode, private val keep: KeepScreenOn) {
    private val main = Handler(Looper.getMainLooper())
    private var switchOn = false
    private var resumed = false
    private var noticeUp = false
    private var count: IdleLock.Count? = null
    private var expiry: Runnable? = null

    /** The button's countdown (0.4.1): its state, the screen that draws it, and the handler that ends it. */
    val countdownUi = LockCountdownUi()
    private val countdown = LockCountdown.Run { RideDiagnostics.log(ScreenLock.TAG, it) }
    private var countdownEnd: Runnable? = null

    /** Whether the running idle count was made quiet ([LockCountdown.QUIET_MS]) or is the phone's own timeout. */
    private var countQuiet = false
    private var downX = Float.NaN
    private var downY = Float.NaN

    /** From the activity's onPostCreate: reads the switch, follows the lock mode and the projection's phase and dash. */
    fun attach() {
        switchOn = runCatching { SettingsStore.open(activity).load().lockMode }
            .onFailure { RideDiagnostics.log(ScreenLock.TAG, LockLog.warnLine("reading the lock mode switch", it)) }.getOrDefault(false)
        mode.onChange = ::evaluate
        countdownUi.onVisible = { visible ->
            countdown.buttonVisible(visible, SystemClock.elapsedRealtime())
            if (!visible) countdownUi.bounds = null
            syncCountdown()
        }
        activity.lifecycleScope.launch {
            ProjectionService.projection.map { it.phase to it.dash }.distinctUntilChanged().collect { evaluate() }
        }
    }

    /** The rider changed the switch. */
    fun setSwitch(on: Boolean) {
        switchOn = on
        evaluate()
    }

    /** REau came to the front, or left it. */
    fun resumed(front: Boolean) {
        resumed = front
        evaluate()
    }

    /**
     * A notice of REau opened over the screen, or was answered (the lock mode's dialog): while it is up the count does not run out (the lock would take the screen under it);
     * when it goes the count begins again from that moment.
     */
    fun noticeUp(up: Boolean) {
        if (noticeUp == up) return
        noticeUp = up
        followCountdown()
        quietChanged()
        val running = count ?: return
        if (up) {
            running.hold()
            expiry?.let { main.removeCallbacks(it) }
            expiry = null
        } else {
            running.release(SystemClock.elapsedRealtime())
            schedule()
        }
    }

    /**
     * The activity says where a finger went down, for the [touched] that follows inside the same dispatch ([clearDown] when it is over): a touch on the countdown's button
     * is the button's own and does not cancel the count.
     */
    fun downAt(x: Float, y: Float) {
        downX = x
        downY = y
    }

    /** The dispatch of the finger that went down is over. */
    fun clearDown() {
        downX = Float.NaN
        downY = Float.NaN
    }

    /** The rider touched the countdown's button: the count ends here and the caller takes the lock at once. */
    fun lockTapped() {
        countdown.tapped(SystemClock.elapsedRealtime())
        syncCountdown()
    }

    private fun onTheButton(): Boolean {
        val box = countdownUi.bounds ?: return false
        return !downX.isNaN() && LockCountdown.onButton(downX, downY, box.left, box.top, box.right, box.bottom)
    }

    /**
     * Any touch of the rider on the window (the activity's onUserInteraction): the count begins again. One that is not on the countdown's button also cancels the countdown, and
     * the count begins again as the quiet one.
     */
    fun touched() {
        if (!onTheButton()) {
            countdown.touched(SystemClock.elapsedRealtime())
            syncCountdown()
            quietChanged()
        }
        val running = count ?: return
        running.touch(SystemClock.elapsedRealtime())
        if (!running.held) schedule()
    }

    private fun evaluate() {
        followCountdown()
        val p = ProjectionService.projection.value
        val reason = IdleLock.offReason(switchOn, p.phase, p.dash, resumed, mode.active)
        if (reason == null) start() else stop(reason)
        quietChanged()
    }

    /** Tells the countdown what the screen and the projection say now. */
    private fun followCountdown() {
        val p = ProjectionService.projection.value
        countdown.follow(ScreenLock.buttonShown(switchOn, p.phase, p.dash), resumed, mode.active, noticeUp, SystemClock.elapsedRealtime())
        syncCountdown()
    }

    /** The button draws what the countdown says, and the end of the count is asked for at its time. */
    private fun syncCountdown() {
        countdownUi.sinceMs = countdown.since
        countdownEnd?.let { main.removeCallbacks(it) }
        countdownEnd = null
        val since = countdown.since ?: return
        val end = Runnable { endCountdown() }
        countdownEnd = end
        main.postDelayed(end, (LockCountdown.COUNT_MS - (SystemClock.elapsedRealtime() - since)).coerceAtLeast(0L))
    }

    /** The count ran out: REau's lock takes the screen ([ScreenLock.Entry.COUNTDOWN]). Not yet, if the count was moved. */
    private fun endCountdown() {
        countdownEnd = null
        val now = SystemClock.elapsedRealtime()
        if (!countdown.due(now)) return syncCountdown()
        countdown.finish(now)
        syncCountdown()
        mode.enter(ScreenLock.Entry.COUNTDOWN)
    }

    /** The countdown was cancelled (or its quiet time ended) under a running idle count: the count is made again with the length that is right now. */
    private fun quietChanged() {
        if (count == null || countQuiet == countdown.quiet) return
        count = null
        start()
    }

    private fun start() {
        if (count != null) return
        val read = runCatching { systemTimeout() }
            .onFailure { RideDiagnostics.log(ScreenLock.TAG, LockLog.warnLine("reading the screen timeout", it)) }
        countQuiet = countdown.quiet
        val timeout = LockCountdown.idleTimeoutMs(countQuiet, read.getOrDefault(IdleLock.DEFAULT_SYSTEM_MS))
        count = IdleLock.Count(timeout, SystemClock.elapsedRealtime()).also { if (noticeUp) it.hold() }
        keep.want(SOURCE)
        RideDiagnostics.log(ScreenLock.TAG, IdleLock.onLine(timeout, countQuiet))
        schedule()
    }

    private fun stop(reason: String) {
        expiry?.let { main.removeCallbacks(it) }
        expiry = null
        if (count == null) return
        count = null
        keep.release(SOURCE)
        RideDiagnostics.log(ScreenLock.TAG, IdleLock.offLine(reason))
    }

    /** The phone's own screen timeout, in ms (`Settings.System.SCREEN_OFF_TIMEOUT`), [IdleLock.DEFAULT_SYSTEM_MS] when the phone says nothing. */
    private fun systemTimeout(): Int =
        Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, IdleLock.DEFAULT_SYSTEM_MS)

    private fun schedule() {
        expiry?.let { main.removeCallbacks(it) }
        val running = count ?: return
        if (running.held) return
        val next = Runnable { fire() }
        expiry = next
        main.postDelayed(next, running.msUntilExpiry(SystemClock.elapsedRealtime()))
    }

    /** The count ran out: REau's lock takes the screen (which stops the count, as `locked`). Not yet, if a touch moved it. */
    private fun fire() {
        expiry = null
        val running = count ?: return
        if (running.expired(SystemClock.elapsedRealtime())) mode.enter(ScreenLock.Entry.IDLE) else schedule()
    }

    private companion object {
        const val SOURCE = "idle"
    }
}
