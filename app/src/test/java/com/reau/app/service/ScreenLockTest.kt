package com.reau.app.service

import com.reau.app.service.ScreenLock.Exit
import com.reau.app.ui.ScreenText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the "Bloquear a tela" button: the drag of the thumb, the reasons to leave, the display's state and the lines of the ride log. Pure, no Android. */
class ScreenLockTest {
    @Test
    fun `the button is shown only with the switch on, the projection running and the dash ready`() {
        assertTrue(ScreenLock.buttonShown(true, Phase.RUNNING, DashLink.READY))
        assertFalse("the switch off, the dash ready", ScreenLock.buttonShown(false, Phase.RUNNING, DashLink.READY))
        for (dash in DashLink.entries.filter { it != DashLink.READY }) assertFalse("the dash $dash", ScreenLock.buttonShown(true, Phase.RUNNING, dash))
        for (phase in listOf(Phase.STOPPED, Phase.PREPARING)) assertFalse("the phase $phase", ScreenLock.buttonShown(true, phase, DashLink.READY))
    }

    @Test
    fun `the mode can begin with the projection on and not otherwise`() {
        assertTrue(ScreenLock.available(projectionOn = true))
        assertFalse(ScreenLock.available(projectionOn = false))
    }

    @Test
    fun `the progress is the share of the way, held between the start and the end`() {
        assertEquals(0f, ScreenLock.progress(0f, 400f), 1e-6f)
        assertEquals(0.25f, ScreenLock.progress(100f, 400f), 1e-6f)
        assertEquals(1f, ScreenLock.progress(400f, 400f), 1e-6f)
        assertEquals("past the end", 1f, ScreenLock.progress(900f, 400f), 1e-6f)
        assertEquals("dragged to the left of the start", 0f, ScreenLock.progress(-50f, 400f), 1e-6f)
        assertEquals("a track with no way", 0f, ScreenLock.progress(100f, 0f), 1e-6f)
    }

    @Test
    fun `letting go before 90 percent sends the thumb back, at 90 percent or more leaves`() {
        assertFalse(ScreenLock.unlocked(ScreenLock.progress(0f, 400f)))
        assertFalse(ScreenLock.unlocked(ScreenLock.progress(200f, 400f)))
        assertFalse("just short", ScreenLock.unlocked(ScreenLock.progress(359f, 400f)))
        assertTrue("at 90 percent", ScreenLock.unlocked(ScreenLock.progress(360f, 400f)))
        assertTrue(ScreenLock.unlocked(ScreenLock.progress(400f, 400f)))
        assertEquals(0.9f, ScreenLock.UNLOCK_AT, 0f)
    }

    @Test
    fun `only a touch on the thumb drags it, one beside it or elsewhere drags nothing`() {
        // The thumb: a circle of 28 px around (32, 32).
        assertTrue("its centre", ScreenLock.hitsThumb(32f, 32f, 32f, 32f, 28f))
        assertTrue("its edge", ScreenLock.hitsThumb(60f, 32f, 32f, 32f, 28f))
        assertFalse("just outside", ScreenLock.hitsThumb(61f, 32f, 32f, 32f, 28f))
        assertTrue("a little slop", ScreenLock.hitsThumb(66f, 32f, 32f, 32f, 28f, slopPx = 8f))
        assertFalse("the middle of the track", ScreenLock.hitsThumb(500f, 32f, 32f, 32f, 28f, slopPx = 8f))
        assertFalse("the corner of the circle's square", ScreenLock.hitsThumb(58f, 58f, 32f, 32f, 28f))
    }

    @Test
    fun `going in says manual on once and going out says why and how long, once`() {
        val state = ScreenLock.State()
        assertFalse(state.active)
        assertNull("nothing to leave", state.exit(Exit.SWIPE, 5_000L))
        assertEquals("manual on reason=button", state.enter(10_000L))
        assertNull("already in", state.enter(11_000L))
        assertEquals("manual off reason=swipe after=62s", state.exit(Exit.SWIPE, 72_900L))
        assertNull("already out", state.exit(Exit.LEFT, 80_000L))
    }

    @Test
    fun `every reason has its word and the mode can go in again after each`() {
        assertEquals(listOf("swipe", "left", "screenoff", "projection", "unlocked", "keep-off"), Exit.entries.map { it.logName })
        val state = ScreenLock.State()
        for (reason in Exit.entries) {
            assertEquals("manual on reason=button", state.enter(0L))
            assertEquals("manual off reason=${reason.logName} after=3s", state.exit(reason, 3_000L))
        }
        assertEquals("a clock that went back is zero", "manual off reason=left after=0s", ScreenLock.State().also { it.enter(9_000L) }.exit(Exit.LEFT, 1_000L))
    }

    @Test
    fun `back is said at once the first time in each mode, then grouped with its count, and not outside one`() {
        val state = ScreenLock.State()
        assertNull("not in the mode", state.backIgnored(0L))
        state.enter(0L)
        assertEquals("back ignored", state.backIgnored(1_000L))
        assertNull("the next one inside the group", state.backIgnored(1_500L))
        assertEquals("the count so far, the unsaid one included", "back ignored n=3", state.backIgnored(3_000L))
        assertEquals("every press is counted", 3L, state.backCount)
        state.exit(Exit.SWIPE, 4_000L)
        assertNull("out of the mode again", state.backIgnored(4_500L))
        state.enter(5_000L)
        assertEquals("a new mode says it again from the start", "back ignored", state.backIgnored(5_500L))
        assertEquals("and counts again", 1L, state.backCount)
    }

    @Test
    fun `the display watch says a change of state once, and a state that is not on is the screen gone off`() {
        val watch = ScreenLock.DisplayWatch()
        assertNull("still on", watch.offer(2))
        val off = watch.offer(1)
        assertNotNull(off)
        assertTrue(off!!.off)
        assertNull("the same state again", watch.offer(1))
        assertTrue(watch.offer(3)!!.off)
        assertTrue(watch.offer(4)!!.off)
        val on = watch.offer(2)!!
        assertFalse(on.off)
        assertEquals("state99", ScreenLock.displayName(99))
        assertEquals(listOf("UNKNOWN", "OFF", "ON", "DOZE", "DOZE_SUSPEND", "VR", "ON_SUSPEND"), (0..6).map(ScreenLock::displayName))
    }

    @Test
    fun `the lines sit under the lock tag`() {
        assertEquals("lock", ScreenLock.TAG)
        assertEquals("manual off reason=projection after=0s", ScreenLock.offLine(Exit.PROJECTION, 0))
        assertEquals(2, ScreenLock.DISPLAY_ON)
    }

    @Test
    fun `a move of the thumb counts as a touch, once a second at most, so a drag longer than five seconds keeps the brightness`() {
        // The brightness goes to the minimum with the black (30 s in the screen); these two tests give the rule 5 s for it, to see the brightness's own mechanics in a short time.
        val rule = ScreenLock.BrightnessRule(dimAfterMs = 5_000L, startMs = 0L, blackoutAfterMs = 5_000L)
        rule.touch(0L)
        assertFalse("a move right after the touch changes nothing", rule.move(500L))
        assertTrue("a second after, it counts", rule.move(1_000L))
        assertFalse(rule.move(1_999L))
        var now = 2_000L
        while (now <= 20_000L) {
            rule.move(now)
            assertFalse("a drag of ${now / 1_000} s is bright", rule.dimmed(now))
            now += 100L
        }
        assertTrue("five seconds after the last move it goes down", rule.dimmed(25_000L))
        assertTrue("a move brings it back after that, too", rule.move(25_000L))
        assertFalse(rule.dimmed(25_000L))
    }

    @Test
    fun `a touch anywhere on the track brings the brightness back and starts the five seconds again, a touch outside it does nothing`() {
        val rule = ScreenLock.BrightnessRule(dimAfterMs = 5_000L, startMs = 1_000L, blackoutAfterMs = 5_000L)
        assertFalse("bright at the start", rule.dimmed(1_000L))
        assertEquals(5_000L, rule.msUntilBlack(1_000L))
        assertFalse(rule.dimmed(5_999L))
        assertTrue("dim five seconds after the start", rule.dimmed(6_000L))
        assertEquals(0L, rule.msUntilBlack(9_000L))
        // A touch outside the track is never told to the rule (the screen asks only for the track's own): nothing here changes it.
        assertTrue("still dim", rule.dimmed(7_000L))
        rule.touch(8_000L) // a touch on the track
        assertFalse("bright at once, with no drag", rule.dimmed(8_000L))
        assertEquals(5_000L, rule.msUntilBlack(8_000L))
        assertFalse(rule.dimmed(12_999L))
        assertTrue("and down again five seconds after the last touch on the track", rule.dimmed(13_000L))
        assertTrue("with no touch on the track it goes on dim", rule.dimmed(14_000L))
    }

    @Test
    fun `the texts are normal at the lock, fade after 30 s out of a pocket, and stay as they are while the screen is dark in one`() {
        val rule = ScreenLock.BrightnessRule(dimAfterMs = 30_000L, startMs = 1_000L)
        assertFalse("normal at the lock", rule.faded(1_000L, screenDark = false))
        assertFalse("normal just before 30 s", rule.faded(30_999L, screenDark = false))
        assertTrue("faded at 30 s with the phone out of a pocket", rule.faded(31_000L, screenDark = false))
        assertFalse("30 s with the phone in a pocket: the screen is off or black, nothing to fade", rule.faded(31_000L, screenDark = true))
        assertFalse("still in the pocket a minute later", rule.faded(91_000L, screenDark = true))
        // Out of the pocket (the proximity uncovered, the plan B going out by the light, the swipe or the power button): normal at once, faded 30 s later.
        rule.lit(100_000L)
        assertFalse("normal out of the pocket", rule.faded(100_000L, screenDark = false))
        assertFalse(rule.faded(129_999L, screenDark = false))
        assertTrue("faded again 30 s after", rule.faded(130_000L, screenDark = false))
        // A touch on the track brings the normal look back, and one elsewhere does not.
        assertTrue("a touch off the track is not told to the rule: still faded", rule.faded(131_000L, screenDark = false))
        rule.touch(132_000L)
        assertFalse("normal after a touch on the track", rule.faded(132_000L, screenDark = false))
        assertTrue("and faded 30 s after it", rule.faded(162_000L, screenDark = false))
    }

    @Test
    fun `the seal says projecting only with the dash ready, and reconnecting while the card says it dropped or is being looked for`() {
        fun seal(dash: DashLink, wasReady: Boolean = true, network: Boolean = false) =
            ScreenLock.seal(Projection(phase = Phase.RUNNING, dash = dash, dashWasReady = wasReady, networkServer = network))
        assertEquals(ScreenLock.Seal.PROJECTING, seal(DashLink.READY))
        assertEquals("Caiu, tentando de novo", ScreenLock.Seal.RECONNECTING, seal(DashLink.DROPPED))
        assertEquals("Procurando", ScreenLock.Seal.RECONNECTING, seal(DashLink.DROPPED, wasReady = false))
        assertEquals("Conectando", ScreenLock.Seal.RECONNECTING, seal(DashLink.CONNECTING))
        assertEquals(ScreenLock.Seal.RECONNECTING, seal(DashLink.OFF))
        assertEquals("another app has the dash: nothing is being tried again", ScreenLock.Seal.NONE, seal(DashLink.TAKEN))
        assertEquals(ScreenLock.Seal.NONE, seal(DashLink.NAME_NEEDED))
        assertEquals("the dash is not looked for with the network server on", ScreenLock.Seal.NONE, seal(DashLink.READY, network = true))
        assertEquals(ScreenLock.Seal.NONE, seal(DashLink.DROPPED, network = true))
    }

    @Test
    fun `the seal and the card's Painel line never contradict each other`() {
        for (dash in DashLink.entries) for (wasReady in listOf(true, false)) {
            val p = Projection(phase = Phase.RUNNING, dash = dash, dashWasReady = wasReady)
            val ready = ScreenText.dash(p) == com.reau.app.R.string.link_ready
            assertEquals("$dash wasReady=$wasReady: projecting exactly when the card says Pronto", ready, ScreenLock.seal(p) == ScreenLock.Seal.PROJECTING)
            if (ScreenText.dash(p) in listOf(com.reau.app.R.string.link_dropped_dash, com.reau.app.R.string.link_searching_dash)) {
                assertEquals("$dash wasReady=$wasReady: reconnecting when the card says it dropped or searches", ScreenLock.Seal.RECONNECTING, ScreenLock.seal(p))
            }
        }
    }

    @Test
    fun `the hint goes down a step at a time when it still overflows, and stays at its floor`() {
        assertEquals(12f, ScreenLock.HINT_SP, 0f)
        assertEquals(2, ScreenLock.HINT_LINES)
        assertEquals(11f, ScreenLock.smallerHint(12f), 0f)
        assertEquals(8.5f, ScreenLock.smallerHint(9.5f), 0f)
        assertEquals("never under the floor", 8f, ScreenLock.smallerHint(8.5f), 0f)
        assertEquals("at the floor it stays", 8f, ScreenLock.smallerHint(8f), 0f)
    }

    @Test
    fun `the words of the track begin after the thumb at rest, go down a step when they overflow in lines or in height, and stay at their floor`() {
        val thumbEnd = ScreenLock.TrackRotation.PAD_DP + ScreenLock.TrackRotation.THUMB_DP
        assertTrue("never under the thumb at rest", ScreenLock.SLIDE_START_DP > thumbEnd)
        assertEquals("the room is the track's height less its pad on both sides", 56f, ScreenLock.SLIDE_ROOM_DP, 0f)
        assertEquals(2, ScreenLock.SLIDE_LINES)
        assertEquals(13f, ScreenLock.smallerSlide(14f), 0f)
        assertEquals("never under the floor", ScreenLock.SLIDE_MIN_SP, ScreenLock.smallerSlide(9.5f), 0f)
        assertEquals("at the floor it stays", ScreenLock.SLIDE_MIN_SP, ScreenLock.smallerSlide(ScreenLock.SLIDE_MIN_SP), 0f)
        assertFalse(ScreenLock.slideOverflows(linesOverflow = false, textPx = 100, roomPx = 100))
        assertTrue("more lines than two", ScreenLock.slideOverflows(linesOverflow = true, textPx = 10, roomPx = 100))
        assertTrue("two lines too tall for the track", ScreenLock.slideOverflows(linesOverflow = false, textPx = 101, roomPx = 100))
    }

    @Test
    fun `the battery line of the card says the percent and the temperature, and a dash for what is not known`() {
        assertEquals("64 % · 37 °C", ScreenLock.batteryText(64, 37.2f))
        assertEquals("64 % · 38 °C", ScreenLock.batteryText(64, 37.5f))
        assertEquals("100 % · -", ScreenLock.batteryText(100, null))
        assertEquals("- · 41 °C", ScreenLock.batteryText(null, 40.6f))
        assertEquals("-", ScreenLock.batteryText(null, null))
    }

    @Test
    fun `REau's lock screen goes in over the phone's own only with the screen-keep armed and the phone locked`() {
        assertTrue(ScreenLock.overTheLockScreen(armed = true, keyguardLocked = true))
        assertFalse("the phone is unlocked: nothing to go in over", ScreenLock.overTheLockScreen(armed = true, keyguardLocked = false))
        assertFalse("not armed: the activity is not shown over the phone's lock screen", ScreenLock.overTheLockScreen(armed = false, keyguardLocked = true))
        assertFalse(ScreenLock.overTheLockScreen(armed = false, keyguardLocked = false))
    }

    @Test
    fun `a failed request to the phone's lock screen lets the mode go only if the phone is unlocked now`() {
        assertFalse("still locked: the screen of REau stays and the thumb goes back", ScreenLock.leavesAfterDismissFailed(keyguardLocked = true))
        assertTrue(ScreenLock.leavesAfterDismissFailed(keyguardLocked = false))
    }

    @Test
    fun `a mode that ends over the phone's lock screen goes in again or hides the activity only when the activity is in front and the phone locked and armed`() {
        fun after(reason: ScreenLock.Exit, over: Boolean = true, armed: Boolean = true, locked: Boolean = true, front: Boolean = true) = ScreenLock.afterExit(reason, over, armed, locked, front)
        assertEquals("the screen went off with no pause to follow", ScreenLock.AfterExit.ENTER_AGAIN, after(ScreenLock.Exit.SCREENOFF))
        assertEquals(ScreenLock.AfterExit.ENTER_AGAIN, after(ScreenLock.Exit.LEFT))
        assertEquals("the mode cannot begin without a projection", ScreenLock.AfterExit.HIDE, after(ScreenLock.Exit.PROJECTION))
        for (gone in listOf(ScreenLock.Exit.SWIPE, ScreenLock.Exit.UNLOCKED, ScreenLock.Exit.KEEP_OFF)) assertEquals(gone.name, ScreenLock.AfterExit.NOTHING, after(gone))
        for (reason in ScreenLock.Exit.entries) {
            assertEquals("a mode of the button or the idle count: nothing", ScreenLock.AfterExit.NOTHING, after(reason, over = false))
            assertEquals("not armed: the activity is not over the lock screen", ScreenLock.AfterExit.NOTHING, after(reason, armed = false))
            assertEquals("unlocked: nothing is over", ScreenLock.AfterExit.NOTHING, after(reason, locked = false))
            assertEquals("not in front: the next resume decides", ScreenLock.AfterExit.NOTHING, after(reason, front = false))
        }
    }

    @Test
    fun `the host takes the lock screen in when the activity is resumed and armed over the phone's lock screen with no mode over it`() {
        assertTrue(ScreenLock.needsGuard(resumed = true, armed = true, keyguardLocked = true, overTheLock = false))
        assertFalse("the mode is already over it", ScreenLock.needsGuard(resumed = true, armed = true, keyguardLocked = true, overTheLock = true))
        assertFalse("not resumed: the next resume decides", ScreenLock.needsGuard(resumed = false, armed = true, keyguardLocked = true, overTheLock = false))
        assertFalse("not armed: the activity is not shown over the lock screen", ScreenLock.needsGuard(resumed = true, armed = false, keyguardLocked = true, overTheLock = false))
        assertFalse("unlocked: nothing is over", ScreenLock.needsGuard(resumed = true, armed = true, keyguardLocked = false, overTheLock = false))
    }

    @Test
    fun `the keyguard watch says a lock once, and only when it went from not locked to locked`() {
        val watch = ScreenLock.KeyguardWatch()
        assertFalse("unlocked", watch.offer(false))
        assertTrue("it locked with the screen lit", watch.offer(true))
        assertFalse("still locked", watch.offer(true))
        assertFalse("unlocked", watch.offer(false))
        assertTrue("locked again", watch.offer(true))
        assertTrue("a watch begun with the phone already locked says it at the first look", ScreenLock.KeyguardWatch().offer(true))
        assertFalse("one that is told it was locked does not", ScreenLock.KeyguardWatch(initial = true).offer(true))
    }

    @Test
    fun `the keyguard is looked at by a timer every second only while the activity is resumed and armed`() {
        assertEquals(1_000L, ScreenLock.KEYGUARD_POLL_MS)
        assertTrue(ScreenLock.keepsPolling(resumed = true, armed = true))
        assertFalse("not resumed: the timer stops", ScreenLock.keepsPolling(resumed = false, armed = true))
        assertFalse("not armed: the timer stops", ScreenLock.keepsPolling(resumed = true, armed = false))
    }

    @Test
    fun `whatever fails over the phone's lock screen closes the activity, and a failure of the closing never goes on`() {
        val reported = mutableListOf<String>()
        var closed = 0
        ScreenLock.failClosed(close = { closed++ }, report = { reported += it.message.orEmpty() }) { }
        assertEquals("nothing failed: nothing closed", 0, closed)
        ScreenLock.failClosed(close = { closed++ }, report = { reported += it.message.orEmpty() }) { error("enter") }
        assertEquals("a failure hides the activity from the lock screen", 1, closed)
        assertEquals(listOf("enter"), reported)
        reported.clear()
        ScreenLock.failClosed(close = { error("close") }, report = { reported += it.message.orEmpty() }) { throw IllegalStateException("flag") }
        assertEquals("both failures are reported, none escapes", listOf("flag", "close"), reported)
        ScreenLock.failClosed(close = { closed++ }, report = { error("report") }) { error("enter") }
        assertEquals("a report that fails does not keep it from closing", 2, closed)
    }

    @Test
    fun `the mode goes in again over the lock screen at most a few times in a short while`() {
        val brake = ScreenLock.ReentryBrake(limit = 3, windowMs = 10_000L)
        assertTrue(brake.allows(1_000L))
        assertTrue(brake.allows(2_000L))
        assertTrue(brake.allows(3_000L))
        assertFalse("the fourth in 10 s is cut", brake.allows(4_000L))
        assertFalse("a no is not a count and does not move the window", brake.allows(10_900L))
        assertTrue("the first left the window", brake.allows(11_000L))
        assertFalse(brake.allows(11_500L))
        val calm = ScreenLock.ReentryBrake()
        for (i in 0 until 20) assertTrue("one every 10 s is never cut", calm.allows(i * ScreenLock.REENTRY_WINDOW_MS))
        val loop = ScreenLock.ReentryBrake()
        assertEquals("the default lets the limit through and then cuts", ScreenLock.REENTRY_LIMIT, (0 until 100).count { loop.allows(it * 10L) })
    }

    @Test
    fun `the thumb asks the phone's lock screen too only in a mode that went in over it and has the host that asks`() {
        assertTrue(ScreenLock.swipeAsksThePhone(overTheLock = true, hasHost = true))
        assertFalse("the button's and the idle count's mode leaves by the swipe alone", ScreenLock.swipeAsksThePhone(overTheLock = false, hasHost = true))
        assertFalse("no host, nobody to ask (the screen's own tests)", ScreenLock.swipeAsksThePhone(overTheLock = true, hasHost = false))
        assertFalse(ScreenLock.swipeAsksThePhone(overTheLock = false, hasHost = false))
    }

    @Test
    fun `the mode says how it began, by the button, by the idle count or by the screen-keep over the phone's lock screen`() {
        assertEquals("manual on reason=button", ScreenLock.onLine(ScreenLock.Entry.BUTTON))
        assertEquals("manual on reason=idle", ScreenLock.onLine(ScreenLock.Entry.IDLE))
        assertEquals("manual on reason=keep", ScreenLock.onLine(ScreenLock.Entry.KEEP))
        assertEquals(listOf("button", "idle", "keep"), ScreenLock.Entry.entries.map { it.logName })
        val state = ScreenLock.State()
        assertEquals("manual on reason=idle", state.enter(1_000L, ScreenLock.Entry.IDLE))
        assertEquals("manual off reason=swipe after=2s", state.exit(Exit.SWIPE, 3_000L))
        // Over the phone's own lock screen the way out may also be the phone unlocked another way, or the screen-keep letting the screen go.
        assertEquals("manual on reason=keep", state.enter(5_000L, ScreenLock.Entry.KEEP))
        assertEquals("manual off reason=unlocked after=1s", state.exit(Exit.UNLOCKED, 6_000L))
        assertEquals("manual on reason=keep", state.enter(7_000L, ScreenLock.Entry.KEEP))
        assertEquals("manual off reason=keep-off after=2s", state.exit(Exit.KEEP_OFF, 9_000L))
    }

    @Test
    fun `the proximity lock lines are short, and the display's proximity off and on are said once per change`() {
        assertEquals("proximity lock on (enter)", ScreenLock.proximityLine(true, ScreenLock.PROXIMITY_ENTER))
        assertEquals("proximity lock on (resume)", ScreenLock.proximityLine(true, ScreenLock.PROXIMITY_RESUME))
        assertEquals("proximity lock off (swipe)", ScreenLock.proximityLine(false, Exit.SWIPE.logName))
        assertEquals("proximity lock off (paused)", ScreenLock.proximityLine(false, ScreenLock.PROXIMITY_PAUSE))
        assertEquals("proximity lock off (destroyed)", ScreenLock.proximityLine(false, ScreenLock.PROXIMITY_DESTROY))
        assertEquals("proximity lock not supported", ScreenLock.PROXIMITY_UNSUPPORTED_LINE)
        val edge = ScreenLock.ProximityEdge()
        assertNull("an off that is not the lock's says nothing here", edge.off(covered = false, sensor = "far"))
        assertNull("and neither does a display coming on that never went off by it", edge.on())
        assertEquals("display off by proximity sensor=near", edge.off(covered = true, sensor = "near"))
        assertNull("the same off is said once", edge.off(covered = true, sensor = "near"))
        assertEquals("display on again (proximity uncovered)", edge.on())
        assertNull(edge.on())
        assertEquals("again, the next time", "display off by proximity sensor=unknown", edge.off(covered = true, sensor = "unknown"))
    }
}
