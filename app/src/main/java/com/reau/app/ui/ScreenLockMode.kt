package com.reau.app.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.reau.app.data.RideDiagnostics
import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import com.reau.app.service.ProximityLock
import com.reau.app.service.ScreenKeepFront
import com.reau.app.service.ScreenKeepPolicy
import com.reau.app.service.LockLog
import com.reau.app.service.ScreenLock
import com.reau.app.service.ScreenLockLog
import com.reau.app.service.ScreenWatch
import kotlinx.coroutines.launch

/**
 * The Android side of the "Bloquear a tela" button (0.3.93 test build, rules in [ScreenLock]). While [active] the activity's window keeps the screen on
 * (FLAG_KEEP_SCREEN_ON: Android never locks), the system bars are hidden and [ScreenLockScreen] is drawn in front of everything, swallowing every touch; only the
 * thumb dragged to the end leaves. Nothing here asks Android to unlock, shows the activity over a lock screen or touches the PIN: that is [LockOverHost]'s, which lends the mode to the
 * screen-keep (0.4.1): when the screen went off for real with the projection on and [com.reau.app.service.ScreenKeeper] lit it again over the phone's own lock screen, the SAME mode and the
 * same screen go in there ([ScreenLock.Entry.KEEP]) and the thumb ([swiped]) leaves both, REau's and the phone's, by the host. It also ends when the app leaves
 * the front ([stopped]), when the screen goes off (the default display's state, with the SCREEN_OFF broadcast as a second source) and when the projection stops.
 * Back does nothing, and is logged once per mode. Every call is on the main thread.
 *
 * Since 0.3.99 it also holds the proximity wake lock ([ProximityHold]) while it is on and the activity is in front: with the sensor covered (a pocket) the display goes off and
 * the phone does not lock. That off is not "the screen went off": [lookAtTheDisplay] tells the lock's own off from any other ([ProximityLock.covers]) and only a real one ends
 * the mode. The lock is let go by every way out: [exit] (all reasons), [paused] (the app leaves the front with the mode still on: back in [resumed]) and the activity's onDestroy.
 *
 * Since 0.3.99 too it writes what happens to the mode for the ride log: the brightness going down and back ([dim]), the touches on the track, the drags let go short and the one
 * that unlocked ([slideTouched], [slideAborted], [slideDone]), Back, the focus and the activity's lifecycle ([focusChanged], [resumed], [paused], [stopped]), and a summary at
 * [exit] ([ScreenLockLog]). It tells [ScreenWatch] what it hears (the display, SCREEN_OFF) and lends it its window, so the lock screen and the minute's snapshot are written
 * ([LockLog]) while the mode is on. Every failure of a registration is a warning in the log.
 */
@Suppress("TooManyFunctions") // one small function per case (the proximity lock added three); splitting them would only scatter the same thing
internal class ScreenLockMode(
    private val activity: ComponentActivity,
    private val keep: KeepScreenOn,
    /** The side that lives over the phone's own lock screen (0.4.1, [LockOverHost]): asks Android to dismiss it when the thumb unlocks, and lets the screen-keep go. The screen's own tests have none. */
    private val overLock: LockOverHost? = null,
) {
    /** Whether the mode is on now; the screen reads it. */
    var active by mutableStateOf(false)
        private set

    /**
     * Whether the mode began by [ScreenLock.Entry.KEEP]: the screen was lit again by the screen-keep and REau is over the phone's own lock screen (0.4.1). Only then the screen
     * shows the rider's pause ([keepPause]) and the thumb has to pass the phone's lock screen too ([swiped]). The screen reads it.
     */
    var overTheLock by mutableStateOf(false)
        private set

    /**
     * Counts the times the mode went in ([enter]). The screen is drawn under this key, so each entry begins its screen from nothing: an exit and an enter in the same turn of the main thread
     * (the mode going in again over the phone's lock screen, [LockOverHost.exited]) never leave the old composition, with its old brightness rule and its faded or black look, in place of the new one.
     */
    var entries by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** Counts the unlocks that Android's own prompt turned down (the PIN prompt cancelled): the thumb goes back to its start at each. The screen reads it. */
    var unlockRefused by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    private val state = ScreenLock.State()
    private var dimTrack = ScreenLockLog.DimTrack()
    private var counters = ScreenLockLog.Counters(0L, 0L, 0L)
    private val main = Handler(Looper.getMainLooper())
    private var back: OnBackPressedCallback? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var screenOff: BroadcastReceiver? = null
    private val proximity = ProximityHold(activity, main)
    private val proximityEdge = ScreenLock.ProximityEdge()

    // The pocket's plan B: the light sensor, heard only while the lock screen is in front, and the rule that reads it ([PocketDark]).
    private val light = LightHold(activity, main)
    private val pocket = com.reau.app.service.PocketDark()
    private val pocketLook = Runnable { pocketChanged(pocket.look(SystemClock.elapsedRealtime(), ProximityLock.near)) }

    /** Whether the pocket's plan B is in: the lock screen is absolute black and takes no touch ([PocketDark]). The screen reads it. */
    var pocketDark by mutableStateOf(false)
        private set

    /**
     * Whether the notice of the guided repair of Android Auto is up ([com.reau.app.service.Projection.repairAlarm]): the lock screen says it in a line, and the pocket's plan B
     * stays out while it is, for the black screen is where the rider could not read it ([PocketDark.notice]). The screen reads it.
     */
    var repairNotice by mutableStateOf(false)
        private set

    private fun repairNoticeChanged(up: Boolean) {
        if (up == repairNotice) return
        repairNotice = up
        pocketChanged(pocket.notice(up, SystemClock.elapsedRealtime()))
    }

    /** For the screen's own test: the track in a given slot, with no light. Main thread. */
    @androidx.annotation.VisibleForTesting
    internal fun testOnlyTrackSlot(slot: Int) {
        trackSlot = slot
    }

    /** For the screen's own test: the screen as the screen-keep puts it over the phone's lock screen (with the rider's pause), with no host. Main thread. */
    @androidx.annotation.VisibleForTesting
    internal fun testOnlyOverTheLock(on: Boolean) {
        overTheLock = on
    }

    /** For the screen's own test: the notice of the guided repair up or out, as the projection would put it. Main thread. */
    @androidx.annotation.VisibleForTesting
    internal fun testOnlyRepairNotice(up: Boolean) {
        repairNoticeChanged(up)
    }

    /** For the screen's own test: the plan B in or out, as the light sensor would put it. Main thread, like every write of this state. */
    @androidx.annotation.VisibleForTesting
    internal fun testOnlyPocketDark(on: Boolean) {
        pocketDark = on
    }

    private val rotation = ScreenLock.TrackRotation()

    /**
     * The slot the unlock track is in (0, the lowest, to [ScreenLock.TrackRotation.SLOTS] - 1), against burn-in of the OLED: each time the screen is lit it is the next one, through all the
     * locks of the activity's life. The screen reads it.
     */
    var trackSlot by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** The screen was lit ([reason] says how, as the brightness's own reasons do): the track takes the next slot, and the log says which. */
    fun trackLit(reason: String) {
        trackSlot = rotation.lit()
        pendingReason = null
        log(ScreenLockLog.trackLine(trackSlot, reason))
    }

    /** Why the track's move is waiting for the finger to leave ([trackTouched]); null when nothing waits. */
    private var pendingReason: String? = null

    /**
     * A finger went down on the track (1/12/2026, the pilot's thumb that jumped from under the finger). The touch lights the screen as it always did, but the track only moves when the
     * finger leaves ([trackReleased]), and only when the screen was dark ([dark]: black but for the track, or black): a touch on a lit screen leaves the track where it is. A drag that
     * unlocks never moves it ([trackUnlocked]).
     */
    fun trackTouched(dark: Boolean, reason: String) {
        if (!dark) return
        rotation.litOnRelease()
        pendingReason = reason
    }

    /** The finger left the track without unlocking (up, or the gesture was cancelled): the move [trackTouched] was holding is made now, and the log says which slot. */
    fun trackReleased() {
        val slot = rotation.released() ?: return
        trackSlot = slot
        log(ScreenLockLog.trackLine(slot, pendingReason ?: ScreenLockLog.BRIGHT_TOUCH))
        pendingReason = null
    }

    /** The drag unlocked: the track stays where it is, nothing is held. */
    fun trackUnlocked() {
        rotation.cancelled()
        pendingReason = null
    }

    /** Counts the times the screen was lit again out of a pocket (the proximity uncovered, the light back): the screen gives the phone's own brightness back at each. Never zeroed by [enter]: the screen reads only what it counts after its own start. Only [screenLit] counts. */
    var litCount by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    private val lights = ScreenLock.LightDedup()

    /**
     * The one place where "the screen was lit again" is counted: the proximity uncovered ([PocketDark.Change.Uncovered]) and the display coming back on after it was off are two signals of
     * ONE pass out of a pocket, and the track moves a height at each light, so signals less than [ScreenLock.LIGHT_WINDOW_MS] (500 ms) apart count as one ([ScreenLock.LightDedup]).
     */
    private fun screenLit() {
        if (lights.counts(SystemClock.elapsedRealtime())) litCount++
    }

    /**
     * Counts the times REau came back to the front with the mode still on ([resumed]: after a notification shade, a system dialog, a call): the screen gives the phone's own
     * brightness back and its texts their normal look, and the 5 s to the fade begin again (30/11/2026), as when it is lit again out of a pocket. Apart from [litCount] to tell them in the log.
     */
    var frontCount by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /**
     * Whether the screen is dark now, out of the rider's sight in a pocket: the display is off (the proximity lock's own off) or the pocket's plan B is in. The screen
     * puts out its texts and goes black, only when this is false ([ScreenLock.BrightnessRule.look]): in a pocket the sensors decide, and the way out of
     * it ([litCount]) gives the normal look back.
     */
    fun screenDark(): Boolean = pocketDark || displayOff

    /** The default display is not on now, since when (the clock of [SystemClock.elapsedRealtime]), as the display listener last saw it. */
    private var displayOff = false
    private var offSinceMs = 0L
    private val offCheck = Runnable { lookAtTheDisplay() }

    /** From the activity's onPostCreate (after its setContent): the layer of the screen goes on top of the others, and the projection stopping ends the mode. */
    fun attach() {
        activity.addContentView(
            ComposeView(activity).apply { setContent { if (active) key(entries) { ScreenLockScreen(this@ScreenLockMode) } } },
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        activity.lifecycleScope.launch { ScreenKeepFront.panelGone.collect(::holdTheScreen) }
        activity.lifecycleScope.launch {
            ProjectionService.projection.collect {
                if (it.phase == Phase.STOPPED) exit(ScreenLock.Exit.PROJECTION)
                repairNoticeChanged(it.repairAlarm)
            }
        }
        proximity.onSensorChange = {
            lookAtTheDisplay()
            // Near to far is "out of the pocket": the plan B goes out and the dark is counted again from now ([PocketDark.proximity]).
            pocketChanged(pocket.proximity(ProximityLock.near, SystemClock.elapsedRealtime()))
        }
        light.onLux = { lux -> pocketChanged(pocket.light(lux, SystemClock.elapsedRealtime(), ProximityLock.near)) }
        // The last way out: whatever happened to the mode, a destroyed activity never keeps the lock.
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                main.removeCallbacks(offCheck)
                pocketOver()
                proximity.release(ScreenLock.PROXIMITY_DESTROY)
                // A destroyed activity does not leave the state lines running with its window. Only the one whose lock is on: another may hold it.
                if (active) ScreenWatch.end(ScreenWatch.SOURCE_LOCK)
            }
        })
    }

    /**
     * The dash away past the limit ([ScreenKeepFront.panelGone]: the bike looks switched off) takes the mode's keep-on flag off, so the phone's timeout can turn the screen off;
     * the dash back puts it on again. The mode itself stays, and so does the projection.
     */
    private fun holdTheScreen(dashGone: Boolean) {
        if (!active) return
        if (dashGone) keep.release(SOURCE) else keep.want(SOURCE)
        log(ScreenLock.holdLine(dashGone))
    }

    /** Told after the mode goes in or out (the idle count follows it). */
    var onChange: (() -> Unit)? = null

    /**
     * In, only with the projection on: the button ([ScreenLock.Entry.BUTTON]) or the idle count running out ([ScreenLock.Entry.IDLE]). [learnt]: false for the count that
     * closed a forgotten notice, so the rider who did not read it is not taken to know the lock.
     */
    fun enter(entry: ScreenLock.Entry = ScreenLock.Entry.BUTTON, learnt: Boolean = true) {
        if (active || !ScreenLock.available(ProjectionService.projection.value.phase != Phase.STOPPED)) return
        state.enter(SystemClock.elapsedRealtime(), entry)?.let(::log)
        entries++
        dimTrack = ScreenLockLog.DimTrack()
        counters = ScreenLockLog.Counters(SystemClock.elapsedRealtime(), ScreenWatch.wakes, ScreenWatch.keyguardLocks)
        lights.reset()
        trackLit(ScreenLockLog.BRIGHT_ENTER)
        // Next to the flag and after all that can throw: a failure above never leaves a stale overTheLock with the mode off (exit() does not clear a mode that is not on).
        overTheLock = entry == ScreenLock.Entry.KEEP
        active = true
        // The rider knows the lock from now on: "how it works" of the notice is not shown again (kept on the phone, off the main thread).
        if (learnt) {
            activity.lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.reau.app.data.LockModeNotice.lockUsed(activity.applicationContext) }
            }
        }
        // With the dash away past the limit the screen is left to the phone's own timeout ([holdTheScreen]).
        if (!ScreenKeepFront.panelGone.value) keep.want(SOURCE)
        bars(hidden = true)
        // Added now, so it is the last one added: Back goes to it first, and it does nothing but say so once.
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                state.backIgnored(SystemClock.elapsedRealtime())?.let(::log)
            }
        }
        activity.onBackPressedDispatcher.addCallback(activity, callback)
        back = callback
        watchTheDisplay()
        val off = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                ScreenWatch.screenEvent(intent.action)
                exit(ScreenLock.Exit.SCREENOFF)
            }
        }
        screenOff = off
        runCatching { ContextCompat.registerReceiver(activity, off, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED) }
            .onFailure { log(LockLog.warnLine("listening to the screen going off", it)) }
        // Last, with the display listener already up: the first display change the lock causes is heard.
        if (front()) proximity.acquire(ScreenLock.PROXIMITY_ENTER)
        if (front()) light.start()
        // The lock screen and the minute's snapshot are written from now (the snapshot reads this window).
        ScreenWatch.window = ::windowReading
        ScreenWatch.begin(activity, ScreenWatch.SOURCE_LOCK)
        onChange?.invoke()
    }

    /** REau is in front again (the activity's onResume): the mode may have stayed on through an onPause, and the lock is taken again. */
    fun resumed() {
        lifecycleSeen(ScreenLockLog.RESUMED)
        if (active) frontCount++
        if (active) proximity.acquire(ScreenLock.PROXIMITY_RESUME)
        if (active) light.start()
    }

    /**
     * The pocket's plan B changed ([change]; null: nothing did): the screen follows [pocketDark], the brightness goes to the minimum going in and the phone's own comes
     * back with the light, and the line goes to the ride log. Whatever it was, the next look is asked for when the dark will have lasted long enough (the sensor only
     * speaks when the light changes).
     */
    private fun pocketChanged(change: com.reau.app.service.PocketDark.Change?) {
        main.removeCallbacks(pocketLook)
        if (change != null && active) {
            log(change.line)
            pocketDark = pocket.dark
            if (change is com.reau.app.service.PocketDark.Change.In) dim(true, ScreenLockLog.DIM_POCKET)
            // Every way out that lights the screen (the light, the proximity, the swipe) gives the phone's own brightness back.
            if (change.lit) screenLit()
        }
        if (active) pocket.msUntilLook(SystemClock.elapsedRealtime())?.let { main.postDelayed(pocketLook, it + POCKET_LOOK_SLACK_MS) }
    }

    /** A touch on the lock screen (anywhere): a phone that is being touched is in a hand, not in a pocket. Nothing while the plan B is in. */
    fun touched() {
        if (!active || pocketDark) return
        pocket.touch(SystemClock.elapsedRealtime())
        pocketChanged(null)
    }

    /** The long swipe on the plan B's black screen ([com.reau.app.service.PocketSwipe]): the plan B goes out and is held off, whatever the light says. */
    fun pocketSwiped() {
        if (!active || !pocketDark) return
        pocketChanged(pocket.swipe(SystemClock.elapsedRealtime()))
    }

    /** The light sensor and the plan B end with the lock screen (or with it leaving the front); the power button's hold stays. */
    private fun pocketOver() {
        main.removeCallbacks(pocketLook)
        light.stop()
        pocket.ended()
        pocketDark = false
    }

    /** The window got or lost the focus (the notification shade, a system dialog, a call); said while the mode is on, with the time it was lost when it is back. */
    fun focusChanged(hasFocus: Boolean) {
        if (active) counters.focus(hasFocus, SystemClock.elapsedRealtime())?.let(::log)
    }

    private fun lifecycleSeen(event: String) {
        if (active) log(counters.activity(event, SystemClock.elapsedRealtime()))
    }

    /**
     * REau left the front (the activity's onPause), the mode on or not: the lock goes at once with `release(0)`. Not at onStop alone: between the two the activity is still
     * visible to the system but not in front (a dialog of the system, the multi-window), and a lock held there would turn the display off under something the rider is using.
     * Mostly onStop follows and [stopped] ends the mode anyway.
     */
    fun paused() {
        lifecycleSeen(ScreenLockLog.PAUSED)
        main.removeCallbacks(offCheck)
        proximity.release(ScreenLock.PROXIMITY_PAUSE)
        // Left with the plan B in (a gesture, the recents, a call): the rider is using the phone, so it is held off, like the power button's.
        if (active) pocket.left(SystemClock.elapsedRealtime())?.let { log(it.line) }
        pocketOver()
    }

    private fun front(): Boolean = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    /** The activity left the front (Home, another app, the screen going off): the mode ends, as `screenoff` if the display is off, else as `left`. */
    fun stopped() {
        if (!active) return
        lifecycleSeen(ScreenLockLog.STOPPED)
        val off = activity.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.state?.let { it != ScreenLock.DISPLAY_ON } == true
        exit(if (off) ScreenLock.Exit.SCREENOFF else ScreenLock.Exit.LEFT)
    }

    /**
     * Out, for [reason]: the flag, the bars, Back's callback, the display listener and the receiver go, and the window's brightness comes back at once (the screen's own
     * `onDispose` does it too, when the composition is let go, which may wait for the activity to be back).
     */
    fun exit(reason: ScreenLock.Exit) {
        if (!active) return
        val wasOverTheLock = overTheLock
        active = false
        overTheLock = false
        trackUnlocked()
        // First of all, so nothing below can leave it held. Leaving by the end of the projection (maybe in a pocket) waits for the sensor to be uncovered; the others light the display.
        main.removeCallbacks(offCheck)
        proximity.release(reason.logName, waitForFar = reason == ScreenLock.Exit.PROJECTION)
        // The power button (the one way the screen goes off for real with the lock on) always gives the screen back, and holds the pocket's plan B off for a minute.
        // Unless REau let the screen go for the dash away: then it is the phone's timeout, not the button, and the phone's lock that may follow is not the rider's ([ScreenKeepFront.letGo]).
        if (reason == ScreenLock.Exit.SCREENOFF) {
            if (ScreenKeepFront.panelGone.value) ScreenKeepFront.letGo = true else log(pocket.powerButton(SystemClock.elapsedRealtime()).line)
        }
        pocketOver()
        proximityEdge.on()
        counters.proximityOn(SystemClock.elapsedRealtime())
        displayOff = false
        state.exit(reason, SystemClock.elapsedRealtime())?.let(::log)
        // Each step is guarded alone (a warning in the log), so one that throws never leaves the next ones undone: the receiver and the display listener registered, the state lines running.
        runCatching { keep.release(SOURCE) }.onFailure { log(LockLog.warnLine("keep screen on release", it)) }
        runCatching { bars(hidden = false) }.onFailure { log(LockLog.warnLine("system bars show", it)) }
        runCatching { back?.remove() }.onFailure { log(LockLog.warnLine("back callback remove", it)) }
        back = null
        runCatching { displayListener?.let { activity.getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(it) } }
            .onFailure { log(LockLog.warnLine("stop listening to the display", it)) }
        displayListener = null
        runCatching { screenOff?.let { activity.unregisterReceiver(it) } }.onFailure { log(LockLog.warnLine("stop listening to the screen going off", it)) }
        screenOff = null
        runCatching { blackout(false) }.onFailure { log(LockLog.warnLine("blackout end", it)) }
        runCatching { dim(false) }.onFailure { log(LockLog.warnLine("brightness back", it)) }
        // The way out says what the mode did, right after `manual off`; the state lines stop with it (the keeper's own go on).
        runCatching {
            val at = SystemClock.elapsedRealtime()
            log(counters.summary(at, dimTrack.dimMs(at), state.backCount, ScreenWatch.wakes, ScreenWatch.keyguardLocks).line())
        }.onFailure { log(LockLog.warnLine("summary", it)) }
        runCatching { ScreenWatch.end(ScreenWatch.SOURCE_LOCK) }.onFailure { log(LockLog.warnLine("state lines stop", it)) }
        onChange?.invoke()
        // Last: a mode that ended over the phone's lock screen with the phone still locked never leaves the main screen of the activity there ([LockOverHost.exited]).
        // The host fails closed itself; if even that escapes, the activity is hidden from the lock screen here.
        runCatching { overLock?.exited(reason, wasOverTheLock, front()) }.onFailure {
            log(LockLog.warnLine("lock screen after the exit", it))
            runCatching { overLock?.hide() }.onFailure { hideFailure -> log(LockLog.warnLine("hide from the lock screen", hideFailure)) }
        }
    }

    /**
     * The thumb went past the end ([ScreenLock.UNLOCK_AT]) and was let go. The mode ends by swipe; but a mode that began over the phone's own lock screen ([overTheLock]) leaves it
     * only when Android has dismissed that lock screen too ([LockOverHost.unlock]: nothing, a swipe or its PIN prompt): if the rider cancels the prompt the mode stays and the thumb
     * goes back ([unlockRefused]), as the old screen over the lock screen stayed for the next touch.
     */
    fun swiped() {
        val host = overLock
        if (!active || !ScreenLock.swipeAsksThePhone(overTheLock, host != null)) return exit(ScreenLock.Exit.SWIPE)
        host ?: return
        host.unlock(onDismissed = { exit(ScreenLock.Exit.SWIPE) }, onRefused = {
            if (active) {
                unlockRefused++
                trackReleased()
            }
        })
    }

    /** "Apagar a tela nesta viagem" on the screen over the phone's lock screen: the screen-keep lets the screen go for this ride, and the mode with it ([LockOverHost.pauseByRider]). */
    fun keepPause() {
        overLock?.pauseByRider()
    }

    /** The window's brightness: the minimum when [on], the phone's own otherwise; a change is written with [reason] (null: `idle` going dim, `exit` coming back; the screen says `enter`, `touch` or `drag`). */
    fun dim(on: Boolean, reason: String? = null) {
        val window = activity.window
        window.attributes = window.attributes.also { it.screenBrightness = if (on) DIMMEST else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        dimTrack.set(on, reason, SystemClock.elapsedRealtime())?.let(::log)
    }

    /** The lock screen goes absolute black ([on]) or is lit again, for [reason] (null: `idle` going black, `exit` coming back); a change is written. */
    fun blackout(on: Boolean, reason: String? = null) {
        dimTrack.blackout(on, reason, SystemClock.elapsedRealtime())?.let(::log)
    }

    /** The window as the snapshot reads it: its brightness and whether the keep-on flag is set. */
    private fun windowReading(): LockLog.WindowReading {
        val attributes = activity.window.attributes
        return LockLog.WindowReading(attributes.screenBrightness, keep.isSet())
    }

    /** A finger went down on the unlock track: counted, and said at most once in [ScreenLockLog.GROUP_MS] with the count so far. */
    fun slideTouched() {
        if (!active) return
        counters.touches.hit(SystemClock.elapsedRealtime())?.let { log(ScreenLockLog.touchLine(it)) }
    }

    /** A drag of the thumb was let go short of the end, at [progress] of the way at its farthest. */
    fun slideAborted(progress: Float) {
        if (!active) return
        counters.abort()
        log(ScreenLockLog.abortLine(ScreenLockLog.percent(progress)))
    }

    /** The drag that unlocks was let go at the end, [dragMs] after the finger went down (said before the mode's own `manual off`). */
    fun slideDone(dragMs: Long) {
        if (active) log(ScreenLockLog.doneLine(dragMs))
    }

    /**
     * The default display's state decides "the screen went off": during a projection of Android Auto the phone stays "interactive" and no SCREEN_OFF broadcast comes
     * (found in the 0.3.92 test), but the display does change its state. Each change is written, and one that is not ON ends the mode.
     */
    private fun watchTheDisplay() {
        val manager = activity.getSystemService(DisplayManager::class.java)
        if (manager == null) {
            log(LockLog.unavailableLine("display manager"))
            return
        }
        val watch = ScreenLock.DisplayWatch(manager.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: ScreenLock.DISPLAY_ON)
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val change = manager.getDisplay(displayId)?.state?.let(watch::offer) ?: return
                // The change is written by the state lines ([ScreenWatch]: one line for it, whoever heard it first, with the phone's interactive state of the same moment).
                ScreenWatch.displayChanged()
                if (change.off) {
                    if (!displayOff) offSinceMs = SystemClock.elapsedRealtime()
                    displayOff = true
                    lookAtTheDisplay()
                } else {
                    // Lit again out of the pocket (the proximity uncovered): the phone's own brightness, and the times (5 s to the fade, 30 s to the black) begin again.
                    if (displayOff) screenLit()
                    displayOff = false
                    main.removeCallbacks(offCheck)
                    proximityEdge.on()?.let(::log)
                    counters.proximityOn(SystemClock.elapsedRealtime())
                }
            }
        }
        displayListener = listener
        runCatching { manager.registerDisplayListener(listener, main) }.onFailure { log(LockLog.warnLine("display listener", it)) }
    }

    /**
     * The display is not on: if it is the proximity lock's own off (held, interactive, the sensor covered or the other road still to come, which a sensor with no reading gets only for the grace: [ProximityLock.covers]) the mode
     * stays, said once; any other off (the power button, a timeout) ends it as `screenoff`, as before 0.3.99. Looked at again when the sensor changes and, while the sensor reads
     * uncovered or has said nothing, after the grace the sensor's event is given to arrive. The hypothesis, to be confirmed on the phone: a proximity off leaves `isInteractive` true and sends no
     * SCREEN_OFF; a real one during a projection of Android Auto may leave it true too, so the sensor is asked as well.
     */
    private fun lookAtTheDisplay() {
        main.removeCallbacks(offCheck)
        if (!active || !displayOff) return
        val interactive = activity.getSystemService(PowerManager::class.java)?.isInteractive == true
        val covered = ProximityLock.covers(interactive, offSinceMs, SystemClock.elapsedRealtime())
        proximityEdge.off(covered, ScreenKeepPolicy.proximityNearText(ProximityLock.near))?.let(::log)
        if (covered) counters.proximityOff(SystemClock.elapsedRealtime())
        if (!covered) {
            exit(ScreenLock.Exit.SCREENOFF)
        } else if (ProximityLock.near != true) {
            main.postDelayed(offCheck, ScreenKeepPolicy.PROXIMITY_GRACE_MS + OFF_CHECK_SLACK_MS)
        }
    }

    private fun bars(hidden: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun log(line: String) = RideDiagnostics.log(ScreenLock.TAG, line)

    companion object {
        /**
         * How long the lock screen stays whole before it goes black but for the track and the thumb (0.4.1; the owner's decision of 01/12/2026, which took the 30 s of 28 to 30/11 back
         * to 5 s): 5 s from the lock, and 5 s again each time the screen is lit (out of a pocket, back in front, a touch on the track, a touch anywhere in the 5 s after the fade).
         * The window's brightness does NOT fall then: it stays the phone's own until the black screen, [ScreenLock.BLACKOUT_AFTER_MS] (30 s) after the light, when it goes to the
         * minimum, 1 %. A touch anywhere lights the screen again only for [ScreenLock.FREE_TOUCH_MS] (5 s) after the fade ([ScreenLock.BrightnessRule]). Not in a pocket
         * ([screenDark]): there the sensors decide.
         */
        const val DIM_AFTER_MS = 5_000L

        /** Added to the wait for the pocket's next look, so it is surely past the moment. */
        private const val POCKET_LOOK_SLACK_MS = 50L
        private const val DIMMEST = 0.01f
        private const val SOURCE = "lock"

        /** Added to the sensor's grace for the second look at an off display, so it is surely past it. */
        private const val OFF_CHECK_SLACK_MS = 100L
    }
}
