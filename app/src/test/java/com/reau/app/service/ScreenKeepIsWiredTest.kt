package com.reau.app.service

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where "Tela acesa com o celular bloqueado" is fed from and what it asks of Android. These are of the text of the source (the places need a Context, a
 * PowerManager, a SensorManager and an Activity, as in the other "...IsWired" tests); what the function decides is held by ScreenKeepPolicyTest.
 */
class ScreenKeepIsWiredTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    @Test
    fun `the service starts it when the locks are taken, hands it the settings changes and lets it go with the projection`() {
        val service = source("service/ProjectionService.kt")
        assertTrue("screenKeeper = ScreenKeeper(" in service && "{ SettingsStore.open(this).load() }," in service)
        // The dash's absence is read from the controller's state, and the dash coming back lights a screen that went off while it was away.
        assertTrue("the absence is read from the controller's state on the projection's clock (ScreenKeepPanel.absentNowMs)", "val state = controller.state" in service && "ScreenKeepPanel.absentNowMs(state, sinceStart, " in service)
        val back = service.substringAfter("StateAlerts.Alert.DASH_BACK ->").substringBefore("StateAlerts.Alert.AA_REPAIR_SHOW")
        assertTrue(back, "screenKeeper.panelBack()" in back && "RiderVoice.speak(VoiceCue.DASH_BACK)" in back)
        assertTrue("the screen is lit before the voice speaks: a failure of the voice cannot keep it dark", back.indexOf("screenKeeper.panelBack()") < back.indexOf("RiderVoice.speak"))
        val locks = service.substringAfter("locks.acquire()").substringBefore("lookAtTheDevice()")
        assertTrue(locks, "screenKeeper.sync()" in locks)
        val refit = service.substringAfter("ACTION_REFIT -> worker.execute {").substringBefore("// A restart by the system")
        assertTrue(refit, "screenKeeper.sync()" in refit)
        val release = service.substringAfter("override fun release()").substringBefore("stopSelf(command)")
        assertTrue(release, "screenKeeper.stop()" in release)
        assertTrue("\"screen-keep\" to { screenKeeper.stop() }" in service)
    }

    @Test
    fun `a change of the one switch reaches a running projection`() {
        val main = source("MainActivity.kt")
        assertTrue("val refit = LiveTuning.reachesProjection(before, after)\n" in main)
        val off = com.reau.app.settings.REauSettings(lockMode = false)
        assertTrue(LiveTuning.reachesProjection(off, off.copy(lockMode = true)) && LiveTuning.reachesProjection(off.copy(lockMode = true), off))
    }

    @Test
    fun `the screen is lit with a bright wake lock that wakes it and keeps it on after, always with a timeout, and never with KEEP_SCREEN_ON`() {
        val keeper = source("service/ScreenKeeper.kt")
        assertTrue("PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE" in keeper)
        assertFalse("not the dim one", "SCREEN_DIM_WAKE_LOCK" in keeper.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n"))
        assertTrue("the deprecation says why", "@Suppress(\"DEPRECATION\") //" in keeper)
        assertEquals("one acquire, with its timeout", 1, Regex("""\.acquire\(""").findAll(keeper).count())
        assertTrue("held.acquire(LOCK_MS)" in keeper)
        assertTrue("LOCK_MS = 10_000L" in keeper && "TIMER" !in keeper)
        // The function of the switch never asks for it; only the lock of the button does (ScreenLockMode).
        for (file in listOf("service/ScreenKeeper.kt", "ui/LockOverHost.kt")) {
            val comment = Regex("""^\s*(\*|//|/\*)""")
            val code = source(file).lines().filterNot { comment.containsMatchIn(it) }.joinToString("\n")
            assertFalse("$file: KEEP_SCREEN_ON", "KEEP_SCREEN_ON" in code)
        }
    }

    @Test
    fun `a screen that went off with REau known not to be in front is lit after 60 s, by a timer and by the safety tick, and everything else is lit at once as before`() {
        val keeper = source("service/ScreenKeeper.kt")
        val wake = keeper.substringAfter("private fun wake(reason: String)").substringBefore("private fun putOff(")
        val left = "val left = ScreenKeepWait.remainingMs(reason, waits.confirmedNotFront(ScreenKeepFront.resumed, ScreenKeepFront.resumeCount), waits.offForMs())"
        assertTrue(wake, left in wake)
        assertTrue("the wait is the first thing of the light, before the lock is even created", wake.indexOf(left) < wake.indexOf("newWakeLock") && wake.indexOf("if (left > 0L) putOff(left) else lightTheScreen(reason)") in wake.indexOf(left)..wake.indexOf("newWakeLock"))
        // The light itself is the one of before: the same flags, the same timeout, the same one acquire.
        assertTrue("held.acquire(LOCK_MS)" in wake && "WAKE_FLAGS" in wake && "SCREEN_DIM_WAKE_LOCK" !in keeper)
        // The policy comes first: what it holds back (the proximity lock, the pause, the dash away, the gap) is never lit by the wait.
        val ask = keeper.substringAfter("private fun ask(").substringBefore("private fun holdBackForProximity(")
        assertTrue(ask, ask.indexOf("ScreenKeepPolicy.why(") < ask.indexOf("if (why == null) wake(reason) else log(ScreenKeepPolicy.nothingLine(why))"))
        assertTrue(ask, "if (why != null) waits.settled()" in ask)
        val put = keeper.substringAfter("private fun putOff(").substringBefore("A moment after lighting")
        assertTrue(put, "waits.waitedNow()?.let(log)" in put && "main.postDelayed(check, leftMs)" in put && "if (receiver != null && edge.off) ask()" in put)
        // The tick asks again for a wait, so a timer that comes late is at most a tick late; the dark retry is the tick's other branch and is never what lights a waiting screen.
        val tick = keeper.substringAfter("private fun armSafety()").substringBefore("private fun turnOff()")
        assertTrue(tick, "} else if (waits.waiting) {" in tick)
        assertTrue(tick, tick.indexOf("waits.waiting") < tick.indexOf("ScreenKeepPolicy.darkRetry("))
        // The screen off starts the clock, any screen on stops it, the look at the front feeds the next decision and the end of the function says the summary.
        assertTrue("waits.off()" in keeper.substringAfter("private fun screenOff(").substringBefore("private fun screenOn()"))
        val off = keeper.substringAfter("private fun screenOff(").substringBefore("private fun screenOn()")
        assertTrue("the switch off lets everything go before any wait", off.indexOf("if (!settings().lockMode) return turnOff()") in 0 until off.indexOf("ask(reason)"))
        val on = keeper.substringAfter("private fun screenOn()").substringBefore("fun panelBack()")
        assertTrue(on, "waits.on()" in on && "waitCheck?.let { main.removeCallbacks(it) }" in on)
        assertTrue("waits.frontSeen(ScreenKeepFront.resumed, ScreenKeepFront.resumeCount, displayOn = !displayOff())" in keeper.substringAfter("private fun checkFront()").substringBefore("private fun power()"))
        val lit = wake.substringAfter("ScreenWatch.wake()")
        assertTrue("a late light is written after the wake line and the look at the front comes after both", lit.indexOf("val late = waits.lit()") in 0..lit.indexOf("late?.let(log)") && lit.indexOf("wakeLine(") < lit.indexOf("late?.let(log)") && lit.indexOf("late?.let(log)") < lit.indexOf("checkFront()"))
        val end = keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff(")
        assertTrue(end, "waitCheck?.let { main.removeCallbacks(it) }" in end && "waits.summaryLine()?.let(log)" in end && "waits.reset()" in end)
        assertTrue("the summary is before the off line", end.indexOf("waits.summaryLine()") < end.indexOf("log(ScreenKeepPolicy.OFF_LINE)"))
        // The wake line says how long the screen really was off.
        assertTrue("log(ScreenKeepPolicy.wakeLine(ScreenKeepPolicy.secondsOff(offSinceMs, at), reason))" in wake)
        // The activity's resume is counted where it is written.
        assertTrue("ScreenKeepFront.resumed = true" in source("ui/LockOverHost.kt"))
    }

    @Test
    fun `the proximity lock, the light sensor's dark pocket and the lock screen of REau are untouched by the wait, each in its own files`() {
        val others = listOf("service/ProximityLock.kt", "ui/ProximityHold.kt", "ui/LightHold.kt", "service/PocketDark.kt", "service/PocketSwipe.kt", "service/ScreenLock.kt", "ui/ScreenLockMode.kt")
        for (file in others) {
            val code = source(file)
            for (word in listOf("ScreenKeepWait", "NOT_FRONT_RELIGHT", "resumeCount", "waits.on()", "waits.off()", "waits.lit()")) assertFalse("$file: $word", word in code)
        }
        val keeper = source("service/ScreenKeeper.kt")
        val comment = Regex("""^\s*(\*|//|/\*)""")
        val code = keeper.lines().filterNot { comment.containsMatchIn(it) }.joinToString("\n")
        for (word in listOf("LightHold", "PocketDark", "PocketSwipe", "PROXIMITY_SCREEN_OFF_WAKE_LOCK", "LightSensor", "TYPE_LIGHT")) assertFalse("ScreenKeeper: $word", word in code)
        // The keeper reads the proximity lock exactly as before.
        assertTrue("ProximityLock.held.value && ProximityLock.covers(power().isInteractive, offSinceMs, now())" in keeper)
        assertTrue("ScreenKeepPolicy.why(\n            receiver != null, lastWakeMs?.let { now() - it }, ScreenKeepFront.paused, proximityNow(), absent,\n        )" in keeper)
    }

    @Test
    fun `it listens to the screen going off and on, and lets everything go when it stops`() {
        val keeper = source("service/ScreenKeeper.kt")
        assertTrue("Intent.ACTION_SCREEN_OFF" in keeper && "Intent.ACTION_SCREEN_ON" in keeper)
        val off = keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff(")
        val steps = listOf("app.unregisterReceiver(heard)", "unregisterDisplayListener(it)", "displayListener = null", "safety = null", "release()", "ScreenKeepFront.arm(false)", "main.removeCallbacks(it)", "frontCheck = null")
        for (step in steps + "ScreenKeepPolicy.OFF_LINE") assertTrue(step, step in off)
    }

    @Test
    fun `it lights in a pocket too, so it reads no sensor of its own and the light is direct, except while REau's proximity lock holds the display off`() {
        val keeper = source("service/ScreenKeeper.kt")
        for (word in listOf("SensorManager", "Sensor.", "PROBE_MS", "ProximityRead", "probe", "generation")) assertFalse(word, word in keeper)
        val policy = source("service/ScreenKeepPolicy.kt")
        for (word in listOf("covered(", "SKIP", "NEAR_CM", "SensorManager")) assertFalse(word, word in policy)
        val ask = keeper.substringAfter("private fun ask(").substringBefore("private fun holdBackForProximity(")
        assertTrue(ask, "if (why == null) wake(reason) else log(ScreenKeepPolicy.nothingLine(why))" in ask)
        // The one exception (0.3.99) is the lock's own off, read from the shared state and nothing else (ProximityIsWiredTest holds the rest).
        assertTrue("ProximityLock.held.value && ProximityLock.covers(power().isInteractive, offSinceMs, now())" in keeper)
    }

    @Test
    fun `the service never starts an activity, it only arms the app's own, and says in the log when that one was not in front`() {
        val keeper = source("service/ScreenKeeper.kt")
        assertFalse("startActivity" in keeper || "PendingIntent" in keeper || "fullScreenIntent" in keeper || "SYSTEM_ALERT_WINDOW" in keeper)
        assertTrue("ScreenKeepFront.arm(true)" in keeper.substringAfter("private fun turnOn("))
        assertTrue("ScreenKeepFront.arm(true)" in keeper.substringAfter("private fun screenOff("))
        assertTrue("the one switch decides", "if (settings().lockMode) turnOn() else turnOff()" in keeper && "if (!settings().lockMode) return turnOff()" in keeper)
        assertTrue("ScreenKeepFront.arm(false)" in keeper.substringAfter("private fun turnOff()").substringBefore("val heard"))
        val check = keeper.substringAfter("private fun checkFront()").substringBefore("private fun power()")
        assertTrue(check, "ScreenKeepPolicy.frontLine(ScreenKeepFront.resumed, locked)?.let(log)" in check)
        assertTrue(check, "main.postDelayed(check, FRONT_CHECK_MS)" in check && "isKeyguardLocked" in check)
        assertTrue("FRONT_CHECK_MS = 1_500L" in keeper)
        assertTrue("it is asked after the wake lock is taken", "        checkFront()" in keeper.substringAfter("held.acquire("))
    }

    @Test
    fun `the app's activity is shown over the lock screen with showWhenLocked and turnScreenOn only while armed, and takes REau's own lock screen in when it resumes locked`() {
        val over = source("ui/LockOverHost.kt")
        val apply = over.substringAfter("private fun apply(armed: Boolean)").substringBefore("/** The activity is resumed")
        assertTrue(apply, "activity.setShowWhenLocked(armed)" in apply && "activity.setTurnScreenOn(armed)" in apply)
        assertTrue(apply, "log(ScreenKeepPolicy.ARMED_LINE)" in apply)
        assertTrue("it follows the arming for as long as the activity lives", "ScreenKeepFront.armed.collect { apply(it) }" in over)
        val resumed = over.substringAfter("fun resumed()").substringBefore("The mode ended (")
        assertTrue(resumed, "ScreenKeepFront.resumed = true" in resumed && "if (!ScreenLock.overTheLockScreen(ScreenKeepFront.armed.value, locked())) return" in resumed)
        assertTrue("the lock mode's own screen goes in, by the entry of the screen-keep", "mode?.enter(ScreenLock.Entry.KEEP)" in resumed)
        assertTrue(resumed, "ScreenKeepPolicy.SHOWN_LINE" in resumed && "mode?.overTheLock == true" in resumed)
        assertTrue("ScreenKeepFront.resumed = false" in over.substringAfter("fun paused()").substringBefore("/** \"Apagar a tela"))
        assertTrue("requestDismissKeyguard" in over)
        assertTrue("it goes when the phone is unlocked another way", "Intent.ACTION_USER_PRESENT" in over && "mode?.exit(ScreenLock.Exit.UNLOCKED)" in over)
        val main = source("MainActivity.kt")
        assertTrue("private val lockOver = com.reau.app.ui.LockOverHost(this)" in main && "ScreenLockMode(this, keepOn, lockOver)" in main)
        assertTrue("the host is given the mode after setContent", "override fun onPostCreate" in main && "lockOver.attach(lockMode)" in main.substringAfter("override fun onPostCreate"))
        assertTrue("lockOver.resumed()" in main.substringAfter("private fun resume()").substringBefore("resumedAtMs"))
        assertTrue("lockOver.paused()" in main.substringAfter("override fun onPause()").substringBefore("super.onPause()"))
        assertFalse("onCreate has no branch of it", "LockOverScreen" in main)
        assertTrue("the button's lock is the other entry (ScreenLockMode)", "onLockScreen = { lockMode.enter() }" in main)
    }

    @Test
    fun `there is one lock screen only, the old screen over the lock screen is gone with its texts, its brightness and its touch`() {
        val over = source("ui/LockOverHost.kt")
        val code = over.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") || it.trimStart().startsWith("/*") }.joinToString("\n")
        for (gone in listOf("LockOverScreen", "overTouch", "ComposeView", "addContentView", "@Composable", "DIM_AFTER_MS", "DimTrack", "screenBrightness", "stringResource", "var over ")) {
            assertFalse("the old screen's $gone", gone in code)
        }
        assertFalse("the old screen's file has no composable", Regex("""@Composable""").containsMatchIn(over))
        val mode = source("ui/ScreenLockMode.kt")
        assertFalse("the brightness of the window is the mode's alone", "overTheLockScreen" in mode)
        assertTrue("the dim goes on the mode's own window", "runCatching { dim(false) }.onFailure { log(LockLog.warnLine(\"brightness back\", it)) }" in mode)
        assertEquals("the one screen is drawn by the mode", 1, Regex("""ScreenLockScreen\(""").findAll(mode).count())
        assertEquals("the entry of the screen-keep", "keep", ScreenLock.Entry.KEEP.logName)
        assertTrue("the mode knows it went in over the phone's lock screen, and forgets it on the way out", "overTheLock = entry == ScreenLock.Entry.KEEP" in mode.substringAfter("fun enter(") &&
            "overTheLock = false" in mode.substringAfter("fun exit(reason: ScreenLock.Exit) {").substringBefore("trackUnlocked()"))
    }

    @Test
    fun `the thumb leaves the phone's lock screen too, through the host, and a cancelled prompt leaves the screen with the thumb back at its start`() {
        val mode = source("ui/ScreenLockMode.kt")
        val swiped = mode.substringAfter("fun swiped() {").substringBefore("/** \"Apagar a tela")
        assertTrue(swiped, "if (!active || !ScreenLock.swipeAsksThePhone(overTheLock, host != null)) return exit(ScreenLock.Exit.SWIPE)" in swiped)
        assertTrue(swiped, "host.unlock(onDismissed = { exit(ScreenLock.Exit.SWIPE) }, onRefused = {" in swiped)
        assertTrue("the thumb goes back", "unlockRefused++" in swiped && "trackReleased()" in swiped)
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue(") { mode.swiped() }" in screen && "refusedUnlocks = mode.unlockRefused" in screen)
        assertTrue("the thumb's place begins again when the prompt is refused", "var dragPx by remember(refusedUnlocks) { mutableFloatStateOf(0f) }" in screen)
        assertTrue("and the finger moves that new place: the gesture begins again with it", ".pointerInput(travel, refusedUnlocks) {" in screen)
        val over = source("ui/LockOverHost.kt")
        val unlock = over.substringAfter("fun unlock(").substringBefore("\n}\n")
        assertTrue(unlock, "if (!locked()) return onDismissed()" in unlock)
        val cancelled = unlock.substringAfter("override fun onDismissCancelled() {").substringBefore("override fun onDismissError()")
        assertTrue(cancelled, "onRefused()" in cancelled && "onDismissed()" !in cancelled)
        val error = unlock.substringAfter("override fun onDismissError() {").substringBefore("}")
        assertTrue("the error, the failure to ask and the missing manager ask the phone again before the screen goes", "failed(onDismissed, onRefused)" in error && "failed(onDismissed, onRefused)" in unlock.substringAfter("}.onFailure {") &&
            "failed(onDismissed, onRefused)" in unlock.substringAfter("if (keyguard == null) {").substringBefore("log(LockLog.dismissLine(LockLog.DISMISS_ASKED))"))
        assertFalse("none of the three goes out with no look at the phone's lock screen", "onDismissed()" in error || "onDismissed()" in unlock.substringAfter("}.onFailure {").substringBefore("private fun failed"))
        val failed = over.substringAfter("private fun failed(").substringBefore("\n}\n")
        assertTrue(failed, "if (ScreenLock.leavesAfterDismissFailed(locked())) onDismissed() else onRefused()" in failed)
    }

    @Test
    fun `a mode that ends over the phone's lock screen with the activity in front takes REau's lock screen in again or hides the activity, and the mode tells the host last`() {
        val mode = source("ui/ScreenLockMode.kt")
        val exit = mode.substringAfter("fun exit(reason: ScreenLock.Exit) {").substringBefore("The thumb went past the end")
        assertTrue("what it was is read before it is forgotten", exit.indexOf("val wasOverTheLock = overTheLock") in 0 until exit.indexOf("overTheLock = false"))
        assertTrue("the host is told after the mode is out and the change is passed on", exit.indexOf("overLock?.exited(reason, wasOverTheLock, front())") > exit.indexOf("onChange?.invoke()"))
        val over = source("ui/LockOverHost.kt")
        val exited = over.substringAfter("fun exited(").substringBefore("fun paused()")
        assertTrue(exited, "ScreenLock.afterExit(reason, wasOverTheLock, ScreenKeepFront.armed.value, locked(), front)" in exited)
        assertTrue("the screen went off: the mode goes in again, as the screen-keep's entry", "log(ScreenKeepPolicy.AGAIN_LINE)" in exited && "mode?.enter(ScreenLock.Entry.KEEP)" in exited)
        assertTrue("the projection ended: the activity leaves the lock screen", "log(ScreenKeepPolicy.HIDDEN_LINE)\n                    hide()" in exited && "activity.setShowWhenLocked(false)" in over.substringAfter("fun hide()").substringBefore("}"))
        assertTrue("back in front the lock screen's own is the arming's", "activity.setShowWhenLocked(ScreenKeepFront.armed.value)" in over.substringAfter("fun resumed()").substringBefore("fun exited("))
    }

    @Test
    fun `a failure after the mode's exit, a loop of re-entries and a keyguard that came up on its own all leave the activity hidden from the lock screen, never showing`() {
        val over = source("ui/LockOverHost.kt")
        val mode = source("ui/ScreenLockMode.kt")
        // A: fails closed.
        val exited = over.substringAfter("fun exited(").substringBefore("/** The activity is no longer shown")
        assertTrue(exited, "ScreenLock.failClosed(close = ::hide, report = { log(LockLog.warnLine(\"lock screen after the exit\", it)) }) {" in exited)
        assertTrue(over, "fun hide() {\n        activity.setShowWhenLocked(false)" in over)
        val exit = mode.substringAfter("fun exit(reason: ScreenLock.Exit) {").substringBefore("The thumb went past the end")
        assertTrue("even if the host's own catch is escaped, the mode hides the activity", "overLock?.hide()" in exit.substringAfter("overLock?.exited("))
        // D: the brake.
        assertTrue("the re-entry is counted before the mode goes in again", "if (again.allows(SystemClock.elapsedRealtime())) {" in exited && "private val again = ScreenLock.ReentryBrake()" in over)
        assertTrue("past the limit it is logged and the activity hidden", "log(ScreenKeepPolicy.BRAKE_LINE)" in exited.substringAfter("} else {").substringBefore("ScreenLock.AfterExit.HIDE") && "hide()" in exited.substringAfter("} else {").substringBefore("ScreenLock.AfterExit.HIDE"))
        // C: the guard, asked when the window gets the focus and when the display lights.
        val guard = over.substringAfter("fun guard(why: String) {").substringBefore("/** The window of the activity got or lost")
        assertTrue("a mode that is not on never counts as over the lock (a stale flag)", "ScreenLock.needsGuard(ScreenKeepFront.resumed, ScreenKeepFront.armed.value, locked(), lockMode.active && lockMode.overTheLock)" in guard)
        assertTrue(guard, "lockMode.enter(ScreenLock.Entry.KEEP)" in guard && "if (!lockMode.overTheLock) hide()" in guard && "ScreenLock.failClosed(close = ::hide" in guard)
        assertTrue("the host's listener is registered", "manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))" in over.substringAfter("private fun watchTheDisplay()"))
        assertTrue("the focus", "if (hasFocus) guard(ScreenKeepPolicy.GUARD_FOCUS)" in over)
        assertTrue("the display lighting, as the host's own listener hears it for as long as the activity lives", "if (!change.off) guard(ScreenKeepPolicy.GUARD_DISPLAY)" in over && "watchTheDisplay()" in over.substringAfter("fun attach(").substringBefore("private fun apply") &&
            "unregisterDisplayListener" in over.substringAfter("override fun onDestroy"))
        assertTrue("the activity passes the focus to the host", "lockOver.focusChanged(hasFocus)" in source("MainActivity.kt").substringAfter("override fun onWindowFocusChanged"))
    }

    @Test
    fun `the keyguard locking with the activity in front and the screen lit is looked at by a timer every second while resumed and armed, and it is not left behind`() {
        val over = source("ui/LockOverHost.kt")
        // The timer, every second, while resumed and armed, guarding when the phone went to locked.
        val look = over.substringAfter("private val keyguardLook = object : Runnable {").substringBefore("private val unlocked")
        assertTrue("it stops when it is not resumed and armed", "if (!polling()) return" in look)
        assertTrue("it guards only on the change to locked", "if (keyguardWatch.offer(locked())) guard(ScreenKeepPolicy.GUARD_KEYGUARD)" in look)
        assertTrue("and goes again every second only while it is still wanted", "if (polling()) main.postDelayed(this, ScreenLock.KEYGUARD_POLL_MS)" in look)
        assertTrue("the timer goes when the activity is destroyed", "main.removeCallbacks(keyguardLook)" in over.substringAfter("override fun onDestroy").substringBefore("private fun apply"))
        assertFalse("no listener of the keyguard (it needs a permission the app does not ask for)", "addKeyguardLockedStateListener" in over)
        assertTrue("the rule is the pure one", "ScreenLock.keepsPolling(ScreenKeepFront.resumed, ScreenKeepFront.armed.value)" in over)
        assertTrue("begun when resumed", "pollTheKeyguard()" in over.substringAfter("fun resumed()").substringBefore("fun exited("))
        assertTrue("re-decided when the arming changes", "pollTheKeyguard()" in over.substringAfter("private fun apply(").substringBefore("fun resumed()"))
        assertTrue("stopped when paused", "main.removeCallbacks(keyguardLook)" in over.substringAfter("fun paused()").substringBefore("private fun polling()"))
        assertEquals("the line says which way it was found", "lockui guard (keyguard)", ScreenKeepPolicy.guardLine(ScreenKeepPolicy.GUARD_KEYGUARD))
    }

    @Test
    fun `an entry that fails half way never leaves the mode over the lock screen with it off`() {
        val enter = source("ui/ScreenLockMode.kt").substringAfter("fun enter(entry: ScreenLock.Entry = ScreenLock.Entry.BUTTON, learnt: Boolean = true) {").substringBefore("/** REau is in front again")
        assertTrue("set next to the flag, after what can throw", "overTheLock = entry == ScreenLock.Entry.KEEP\n        active = true" in enter)
        assertEquals("and only there", 1, Regex("overTheLock = ").findAll(enter).count())
    }

    @Test
    fun `a screen that went off while the dash was away is lit when it is back, once, and only if the light was held back for that`() {
        val keeper = source("service/ScreenKeeper.kt")
        val back = keeper.substringAfter("fun panelBack()").substringBefore("/** Whether the display that is off now")
        assertTrue(back, "if (receiver != null && edge.off && panel.suspended) ask(ScreenKeepPolicy.REASON_PANEL)" in back)
        // A dash that never was ready and whose try fails: the count begins again, the rule is back to normal, and the screen held back is lit (by the state's change and by the tick).
        val changed = keeper.substringAfter("fun panelChanged()").substringBefore("private fun panelLimitMs()")
        assertTrue(changed, "if (receiver != null && edge.off && panel.released(panelLimitMs())) ask(ScreenKeepPolicy.REASON_PANEL)" in changed)
        val tick = keeper.substringAfter("private fun armSafety()").substringBefore("private fun turnOff()")
        assertTrue(tick, "if (panel.released(panelLimitMs())) {" in tick && "ask(ScreenKeepPolicy.REASON_PANEL)" in tick)
        val released = tick.indexOf("panel.released(")
        val retries = tick.indexOf("retry || proximityNoted")
        assertTrue("both are in the tick", released >= 0 && retries >= 0)
        assertTrue("the release comes before the retries of the other reasons", released < retries)
        val service = source("service/ProjectionService.kt")
        val told = service.substringAfter("private fun tellTheRider(").substringBefore("A drop of Android Auto's side")
        assertTrue(told, "before.dash != after.dash && after.dash != DashLink.READY) screenKeeper.panelChanged()" in told)
        val ask = keeper.substringAfter("private fun ask(")
        assertTrue("the decision is told to the hold, which says the line once", "panel.decided(why, absent)?.let(log)" in ask)
        assertTrue("the absence is counted from the light's start, on the keeper's clock", "ScreenKeepPanel.Hold(now, panelAbsentMs)" in keeper)
        assertTrue("the function's start is noted when it goes on", "panel.begin()" in keeper.substringAfter("private fun turnOn()").substringBefore("val heard"))
        assertTrue("a screen that is on holds nothing back", "panel.forget()" in keeper.substringAfter("private fun screenOn()").substringBefore("fun panelBack()"))
        assertTrue("and a light that is let go neither", "panel.forget()" in keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff("))
        // The drop of the dash is stamped by the controller's clock, so the absence is read on the same one.
        assertTrue("clock: () -> Long = MonotonicClock::nowMs" in source("service/ProjectionController.kt"))
        assertTrue("MonotonicClock.nowMs()" in source("service/ScreenKeepPanel.kt"))
    }

    @Test
    fun `each entry of the mode draws its screen from nothing, whatever the turn of the main thread it went out and in`() {
        val mode = source("ui/ScreenLockMode.kt")
        assertTrue("the screen is keyed by the entries' count", "if (active) key(entries) { ScreenLockScreen(this@ScreenLockMode) }" in mode)
        val enter = mode.substringAfter("fun enter(entry: ScreenLock.Entry = ScreenLock.Entry.BUTTON, learnt: Boolean = true) {").substringBefore("/** REau is in front again")
        assertTrue("counted at the entry, with the mode on, before the screen is shown", enter.indexOf("entries++") in 0 until enter.indexOf("active = true"))
        assertTrue("the guard of an entry that does not happen comes first", enter.indexOf("if (active ||") < enter.indexOf("entries++"))
    }

    @Test
    fun `the screen turning on lets the lock go at once, and the rider's pause is asked at every decision, ends with the projection and takes the lock screen out`() {
        val keeper = source("service/ScreenKeeper.kt")
        val on = keeper.substringAfter("private fun screenOn()").substringBefore("/** The decision, and the light")
        assertTrue(on, "lock?.takeIf { it.isHeld }?.release()" in on)
        val ask = keeper.substringAfter("private fun ask(")
        assertTrue("ScreenKeepPolicy.why(" in ask && "ScreenKeepFront.paused, proximityNow(), absent," in ask && "panel.absence(panelLimitMs())" in ask && "PodAway.screenLimitMs(podOnClock(), settings().noDashStopMinutes)" in keeper)
        assertTrue("ScreenKeepFront.clearPause()" in keeper.substringAfter("private fun turnOff()").substringBefore("val heard"))
        val over = source("ui/LockOverHost.kt")
        val pause = over.substringAfter("fun pauseByRider()").substringBefore("private fun locked()")
        assertTrue(pause, "log(ScreenKeepPolicy.PAUSED_LINE)" in pause && "ScreenKeepFront.pauseByRider()" in pause)
        assertTrue("the arming going off takes the lock screen over the phone's out", "else mode?.takeIf { it.overTheLock }?.exit(ScreenLock.Exit.KEEP_OFF)" in over)
        // The button is on the one screen, in the whole texts, and only over the phone's lock screen; its touch is its own.
        val screen = source("ui/ScreenLockScreen.kt")
        assertTrue("TextButton(onClick = mode::keepPause, Modifier.testTag(\"lock_keep_pause\"))" in screen && "R.string.screen_keep_lock_pause" in screen)
        assertTrue("only over the phone's lock screen", "if (mode.overTheLock) KeepPause(mode)" in screen)
        val texts = screen.substringAfter("private fun LockTexts(").substringBefore("private fun LockHint(")
        assertTrue("inside the texts, which the 5 s take out", "if (mode.overTheLock) KeepPause(mode)" in texts)
        assertTrue("the mode hands it to the host", "overLock?.pauseByRider()" in source("ui/ScreenLockMode.kt"))
    }

    @Test
    fun `there is no separate activity for it, and no permission was added`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertFalse("ScreenKeepActivity" in manifest)
        assertFalse(File("src/main/java/com/reau/app/ui/ScreenKeepActivity.kt").exists())
        assertEquals("WAKE_LOCK was already there", 1, Regex("""android\.permission\.WAKE_LOCK""").findAll(manifest).count())
        assertFalse("no permission to draw over other apps", "SYSTEM_ALERT_WINDOW" in manifest)
        assertFalse("no full-screen intent", "USE_FULL_SCREEN_INTENT" in manifest)
    }

    @Test
    fun `the log lines go under the screen-keep tag and no thread was added`() {
        val keeper = source("service/ScreenKeeper.kt")
        assertTrue("RideDiagnostics.log(ScreenKeepPolicy.TAG, it)" in keeper)
        assertFalse("Thread(" in keeper || "Executors" in keeper)
        assertTrue("Handler(Looper.getMainLooper())" in keeper)
    }

    @Test
    fun `the screen going off or on is read from the default display, with the broadcast and a safety tick as other sources, and nothing but the proximity lock's off depends on isInteractive`() {
        val keeper = source("service/ScreenKeeper.kt")
        val code = keeper.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n")
        // Only the proximity lock's own off asks it (0.3.99), in one place: a real sleep is told from the lock's off by it.
        assertEquals("one place reads isInteractive", 1, Regex("""isInteractive""").findAll(code).count())
        assertTrue("isInteractive" in code.substringAfter("private fun proximityNow()").substringBefore("/** The decision"))
        val watch = keeper.substringAfter("private fun watchTheDisplay()").substringBefore("/** Whether the default display is not on now")
        assertTrue(watch, "manager.registerDisplayListener(listener, main)" in watch && "displayId == Display.DEFAULT_DISPLAY" in watch)
        assertTrue(watch, "seen(displayOff(), ScreenKeepPolicy.Via.LISTENER)" in watch)
        assertTrue("seen(intent.action == Intent.ACTION_SCREEN_OFF, ScreenKeepPolicy.Via.BROADCAST)" in keeper)
        val safety = keeper.substringAfter("private fun armSafety()").substringBefore("private fun turnOff()")
        assertTrue(safety, "seen(displayOff(), ScreenKeepPolicy.Via.TICK)" in safety && "main.postDelayed(next, ScreenKeepPolicy.TICK_MS)" in safety)
        assertTrue(safety, "if (edge.off) {" in safety && "if (retry || proximityNoted || proximityNow()) {" in safety)
        val seen = keeper.substringAfter("private fun seen(").substringBefore("/** The safety net")
        assertTrue(seen, "val change = edge.heard(off, via, now()) ?: return" in seen && "change.line?.let(log)" in seen && "if (off) screenOff() else screenOn()" in seen)
        val turnOff = keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff(")
        assertTrue(turnOff, "unregisterDisplayListener(it)" in turnOff && "safety?.let { main.removeCallbacks(it) }" in turnOff)
        assertTrue("it begins from what the display says now", "edge.reset(displayOff())" in keeper.substringAfter("private fun turnOn("))
    }

    @Test
    fun `the function begins by lighting a screen that is already off, and the tick lights again one that stayed dark, with the reason in the log`() {
        val keeper = source("service/ScreenKeeper.kt")
        val on = keeper.substringAfter("private fun turnOn()").substringBefore("/** The default display's state is the source")
        assertTrue(on, "edge.reset(displayOff())" in on && "if (edge.off) screenOff(ScreenKeepPolicy.REASON_START)" in on)
        assertTrue("the safety tick is armed after", on.indexOf("if (edge.off) screenOff(") in 0 until on.indexOf("armSafety()"))
        val safety = keeper.substringAfter("private fun armSafety()").substringBefore("private fun turnOff()")
        assertTrue(safety, "ScreenKeepPolicy.darkRetry(true, lightAsked, lastWakeMs?.let { now() - it }, darkTries)" in safety)
        assertTrue(safety, "darkTries++" in safety && "ask(ScreenKeepPolicy.REASON_DARK)" in safety)
        val wake = keeper.substringAfter("private fun wake(reason: String)").substringBefore("private fun checkFront()")
        assertTrue(wake, "lightAsked = true" in wake && "ScreenKeepPolicy.wakeLine(ScreenKeepPolicy.secondsOff(offSinceMs, at), reason)" in wake)
        val screenOff = keeper.substringAfter("private fun screenOff(").substringBefore("private fun screenOn()")
        assertTrue(screenOff, "ask(reason)" in screenOff)
        val screenOn = keeper.substringAfter("private fun screenOn()").substringBefore("/** The decision, and the light")
        assertTrue(screenOn, "lightAsked = false" in screenOn && "darkTries = 0" in screenOn)
        val off = keeper.substringAfter("private fun turnOff()").substringBefore("private fun screenOff(")
        assertTrue(off, "lightAsked = false" in off && "darkTries = 0" in off)
    }

    @Test
    fun `a change of the switch while the projection prepares reaches the screen kept lit when it runs`() {
        val service = source("service/ProjectionService.kt")
        val change = service.substringAfter("tellTheRider(lastReported, state)").substringBefore("lastReported = state")
        assertTrue(change, "if (lastReported.phase != Phase.RUNNING && state.phase == Phase.RUNNING) screenKeeper.sync()" in change)
    }

    @Test
    fun `a decision not to light the screen says why in the log`() {
        val ask = source("service/ScreenKeeper.kt").substringAfter("private fun ask(").substringBefore("private fun wake(")
        assertTrue(ask, "ScreenKeepPolicy.why(" in ask && "log(ScreenKeepPolicy.nothingLine(why))" in ask)
        assertTrue(ask, "retry = why == ScreenKeepPolicy.WHY_GAP" in ask)
    }

    @Test
    fun `the intervals are gone, only the light at the screen going off is left`() {
        val keeper = source("service/ScreenKeeper.kt").lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n")
        for (word in listOf("armTimer", "cancelTimer", "fire()", "nextDelayMs", "ScreenKeepMode", "Trigger.TIMER", "intervalSec")) assertFalse(word, word in keeper)
        val policy = source("service/ScreenKeepPolicy.kt").lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n")
        for (word in listOf("nextDelayMs", "ScreenKeepMode", "Trigger", "Decision")) assertFalse(word, word in policy)
        assertTrue("the safety tick and the retry of the gap stay", "armSafety()" in keeper && "if (retry || proximityNoted || proximityNow()) {" in keeper.substringAfter("private fun armSafety()"))
    }
}
