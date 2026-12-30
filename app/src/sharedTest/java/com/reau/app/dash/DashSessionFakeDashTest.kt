package com.reau.app.dash

import com.reau.app.util.MonotonicClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A real [DashSession] talking to [FakeDashPeer] (the dash's own side of
 * K1G) over real loopback UDP sockets — [DashSocket]'s destination injected via [DashSession]'s
 * `socketFactory`, its bind ports (2000/2002) untouched, exactly as on the real subnet. It lives in the
 * shared test sources, so it runs on the JVM (in the CI, the coverage report and the mutation test) and on the
 * emulator. (DashSocketTest's kdoc found loopback UDP unreliable in an old sandbox, "packets never arrive even
 * on 127.0.0.1"; on the Linux build machine and the runners it is not, and this test checks it on every run.)
 *
 * **What this proves and what it doesn't**: FakeDashPeer answers the bytes the real firmware was
 * observed to send, and these tests prove DashSession sequences and wires
 * the protocol correctly against that — they are NOT proof a real physical dash accepts any of it.
 * Only a test on the real dash can show that.
 */
class DashSessionFakeDashTest {
    @get:Rule val phonePorts = PhonePortsRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: DashSession? = null
    private var fakeDash: FakeDashPeer? = null

    @After
    fun tearDown() {
        QuietGrace.shared.clear()
        QuietGrace.shared.reactionOn = { false }
        session?.disconnect()
        scope.cancel()
        fakeDash?.close()
    }

    private fun newSession(
        phoneStatusProvider: () -> com.reau.app.dash.protocol.DashCommands.PhoneStatus? = { null },
        timing: DashSession.Timing = DashSession.Timing(),
    ): Pair<DashSession, FakeDashPeer> {
        val fake = FakeDashPeer().also { fakeDash = it }
        val s = DashSession(
            scope,
            socketFactory = { DashSocket(null, ctrlDest = fake.ctrlDest, rtpDest = fake.rtpDest) },
            phoneStatusProvider = phoneStatusProvider,
            timing = timing,
        ).also { session = it }
        return s to fake
    }

    /** Polls [state] up to [timeoutMs], returns as soon as [predicate] is true — real UDP round trips
     *  over loopback are fast but not instant, and DashSession's own nav-entry pacing adds ~2s. */
    private fun <T> waitUntil(timeoutMs: Long = 8_000, intervalMs: Long = 50, state: () -> T, predicate: (T) -> Boolean): T = runBlocking {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = state()
        while (!predicate(last) && System.currentTimeMillis() < deadline) {
            delay(intervalMs)
            last = state()
        }
        last
    }

    @Test
    fun aDashSwitchedOnSecondsAgoIsGreetedAgainUntilItsCounterSaysItIsReady() {
        val (s, fake) = newSession()
        fake.beYoung(12) // as the entry of 09:52:36 on 20/10/2026: a counter of 12, ready (26) only 14 s later
        s.connect("DashFake")

        val state = waitUntil(timeoutMs = 32_000, state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        assertEquals(DashState.READY, state)
        assertNotNull(fake.sessionKey)
    }

    @Test
    fun aDashThatIgnoresTheFirstFourGreetingsStillAuthenticatesBeforeTheDeadline() {
        // The greeting's patience shortened (3 s on the bike): the rule is the count of resends, not the seconds.
        val (s, fake) = newSession(timing = DashSession.Timing(keyPatienceMs = 600))
        fake.ignoreFirstGreetings = 4 // the 5th greeting (the 4th resend) is the first answered; the old limit stopped at 3 resends
        s.connect("DashFake")

        val state = waitUntil(timeoutMs = 10_000, state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        assertEquals(DashState.READY, state)
        assertNotNull(fake.sessionKey)
    }

    @Test
    fun theFullHandshakeReachesReadyWithARealUsableSessionKey() {
        val (s, fake) = newSession()
        s.connect("DashFake")

        val state = waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        assertEquals(DashState.READY, state)
        assertEquals("the phone's SSID must survive RSA round-trip intact", "DashFake", fake.lastSsid)
        assertNotNull("a real AES-256 key came out the other end", fake.sessionKey)
        assertEquals(32, fake.sessionKey!!.size)
    }

    @Test
    fun navEntryFollowsTheDocumentedOrderRouteCardX4ThenProjectionThenZ2ThenRouteCard() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        // _state flips to READY the instant enterNavMode()'s last send() call returns -- fire-and-
        // forget UDP, so the fake dash's receiver thread can still be a few ms behind draining its
        // socket. A short grace period avoids a false "not found yet" on the very last TLVs sent.
        runBlocking { delay(300) }

        // DashSession.enterNavMode, in order: navContext(05,2E) emptyLists(five 05,2F..05,33 TLVs,
        // not tracked here) route-card(05,01, the title TLV) x4 projectionFrame(05,56) navPlaceholder
        // (06,0A) navStart(06,80) once more route-card(05,01) -- the 5th, "confirmation" one.
        // projectionFrame shares its (type,sub) with TWO other commands that reuse the very same
        // slot with a different VALUE (found empirically: an assertion first failed against the
        // initial burst's own "projection off" announcement, sent before auth even completes) --
        // 0x55 = projectionFrame "on" (this one), 0xAA = projectionStop/the burst's off marker. A
        // plain (type,sub) match is ambiguous here, so this one specific step is tagged by value too.
        fun tag(t: com.reau.app.dash.protocol.Tlv): Any = when {
            t.type == 0x05 && t.sub == 0x56 -> Triple(t.type, t.sub, t.value.firstOrNull())
            else -> t.type to t.sub
        }
        val projectionFrameOn = Triple(0x05, 0x56, 0x55.toByte())
        val wanted = setOf(0x05 to 0x2E, 0x05 to 0x01, 0x06 to 0x0A, 0x06 to 0x80, projectionFrameOn)
        val seq = fake.receivedSinceHandshake().map { tag(it) }.filter { it in wanted }

        assertEquals("5 route cards total: 4 during entry + 1 confirmation after navStart", 5, seq.count { it == (0x05 to 0x01) })
        val firstRouteCardAt = seq.indexOfFirst { it == (0x05 to 0x01) }
        assertTrue("navContext (05 2E) must come before the first route card", seq.indexOf(0x05 to 0x2E) in 0 until firstRouteCardAt)
        val fourthRouteCardAt = seq.withIndex().filter { it.value == (0x05 to 0x01) }[3].index
        assertTrue("projectionFrame (05 56, value 0x55) comes after the 4 entry route cards -- seq=$seq", seq.indexOf(projectionFrameOn) > fourthRouteCardAt)
        assertTrue("navPlaceholder (06 0A) comes after projectionFrame", seq.indexOf(0x06 to 0x0A) > seq.indexOf(projectionFrameOn))
        assertTrue("navStart (06 80) comes after navPlaceholder", seq.indexOf(0x06 to 0x80) > seq.indexOf(0x06 to 0x0A))
        assertTrue("the confirmation route card is the very last of the 5", seq.indexOfLast { it == (0x05 to 0x01) } > seq.indexOf(0x06 to 0x80))
    }

    @Test
    fun frameDecodeAcksFromTheDashGetTheirMandatoryReplyEachTime() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()

        fake.ackIdrFrame()
        fake.ackPFrame()

        // DashSession replies to every dash ack with frameDecodedIdr()/frameDecodedP() -- both are
        // K1G TLVs the fake dash itself receives back as (06,11)/(06,12) per DashCommands' own hex.
        waitUntil(state = { fake.countOf(0x06, 0x11) to fake.countOf(0x06, 0x12) }, predicate = { (idr, p) -> idr >= 1 && p >= 1 })
        assertTrue(fake.countOf(0x06, 0x11) >= 1)
        assertTrue(fake.countOf(0x06, 0x12) >= 1)
    }

    @Test
    fun heartbeatAndRouteCardKeepAliveRepeatAtAboutOneHertzWhileStreaming() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame() // keep the RX watchdog happy while we measure cadence

        // The heartbeat's own TLV, HB_0049's "06 08 0001 05" marker. The status is said again unchanged on every second lap of the 1 Hz loop (SendOnChange.REFRESH_MS, 1.5 s), so its
        // packets come about 2 s apart. A window of a fixed length with a count in it (2 to 5 in 3.2 s, as this test was) has its second packet 0.2 s from the window's end, and a slow
        // runner (the coverage job) turned that into one packet. So it waits for the packets themselves and bounds only what a slow machine cannot change: they always come (the wait ends in
        // a failure otherwise, so the loop neither stalls nor dies), and two are never closer than the reinforcement (the loop neither free-runs nor says it at every lap), the gap read from
        // the moments the fake dash received them, not from the moment this thread looked.
        val before = fake.countOf(0x06, 0x08)
        // The dash speaks now and then, as the real one does: the RX watchdog (4 s of silence) would end the session before the third packet otherwise.
        var lastAckAtMs = MonotonicClock.nowMs()
        val heartbeats = {
            if (MonotonicClock.nowMs() - lastAckAtMs >= 500) { fake.ackPFrame(); lastAckAtMs = MonotonicClock.nowMs() }
            fake.countOf(0x06, 0x08)
        }
        val count = waitUntil(timeoutMs = 15_000, intervalMs = 20, state = heartbeats, predicate = { it >= before + 3 })
        assertTrue("${count - before} of 3 heartbeats came in 15 s (the loop stalled), state ${s.state.value}", count >= before + 3)
        // The gap of the last two, not of the first two: the first packet may be the loop's own, sent a lap before the stream began (the stream says everything again, so the next lap sends again, 1 s later and not 1.5).
        val (_, second, third) = fake.arrivalsMs(0x06, 0x08).drop(before).take(3)
        assertTrue("two heartbeats came ${third - second} ms apart: the loop sends them faster than the 1.5 s of the reinforcement", third - second >= 1_350)
    }

    // ── sendRealPhoneStatus: the fake dash sees the right bytes on the wire in both cases ──

    @Test
    fun heartbeatSendsTodaysExactPlaceholderBytesWhenNoPhoneStatusProviderIsGiven() {
        // The default (no phoneStatusProvider passed, matching every real caller today) -- what the
        // fake dash sees on the wire must be untouched by the real phone status at all.
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()

        waitUntil(state = { fake.countOf(0x06, 0x08) }, predicate = { it >= 1 })
        val battery = fake.received.last { it.type == 0x06 && it.sub == 0x04 }.value[0].toInt() and 0xFF
        val charging = fake.received.last { it.type == 0x06 && it.sub == 0x0F }.value[0].toInt() and 0xFF
        val gps = fake.received.last { it.type == 0x06 && it.sub == 0x03 }.value[0].toInt() and 0xFF
        val signalPresent = fake.received.last { it.type == 0x06 && it.sub == 0x01 }.value[0].toInt() and 0xFF
        assertEquals("today's fixed placeholder battery (62%)", 0xA2, battery)
        assertEquals("today's fixed placeholder charging (off)", 0xAA, charging)
        assertEquals("today's fixed placeholder GPS (on)", 0x55, gps)
        assertEquals("today's fixed placeholder signal presence (present)", 0x01, signalPresent)
    }

    @Test
    fun heartbeatSendsThePhoneStatusProvidersRealBytesWhenOneIsGiven() {
        // The flag-on case (the caller wires this from DashConfig.sendRealPhoneStatus) -- values
        // deliberately all different from today's placeholder bytes, so a false pass (accidentally
        // reading the old fixed bytes) cannot happen unnoticed.
        val liveStatus = com.reau.app.dash.protocol.DashCommands.PhoneStatus(
            batteryPercent = 45, charging = true, gpsOn = false, signalPresent = true,
        )
        val (s, fake) = newSession(phoneStatusProvider = { liveStatus })
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()

        waitUntil(state = { fake.countOf(0x06, 0x08) }, predicate = { it >= 1 })
        val battery = fake.received.last { it.type == 0x06 && it.sub == 0x04 }.value[0].toInt() and 0xFF
        val charging = fake.received.last { it.type == 0x06 && it.sub == 0x0F }.value[0].toInt() and 0xFF
        val gps = fake.received.last { it.type == 0x06 && it.sub == 0x03 }.value[0].toInt() and 0xFF
        val signalPresent = fake.received.last { it.type == 0x06 && it.sub == 0x01 }.value[0].toInt() and 0xFF
        assertEquals(145, battery)      // 45 + 100
        assertEquals(0x55, charging)    // charging -> 0x55
        assertEquals(0xAA, gps)         // gpsOn=false -> 0xAA
        assertEquals(0x01, signalPresent)
    }

    @Test
    fun theRxWatchdogFailsTheSessionAfterAboutSixSecondsOfDashSilence() {
        // The watchdog's times shortened (4 s and a 1 s tick on the bike; RX_WATCHDOG_MS is pinned in TimingConstantsTest's place by DashSessionTest).
        val (s, fake) = newSession(timing = DashSession.Timing(rxWatchdogMs = 1_000, watchdogTickMs = 250))
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()                                  // one real ack first -- the watchdog only arms after loggedFirstAck
        runBlocking { delay(300) }
        fake.silent = true                                  // now go quiet, as if out of range

        val state = waitUntil(timeoutMs = 4_000, state = { s.state.value }, predicate = { it == DashState.ERROR })
        assertEquals(DashState.ERROR, state)
    }

    /**
     * Starts the stream with the dash just heard, and the ack in: the ack is sent while the session is still READY and waited for (its count of the dash's packets goes up, which
     * is after the time of the last one was taken), and only then does the stream start. The old order (start, then ack) raced the session's own look: the dash's last packet
     * was then about 2 s old (the navigation's entry takes that long), the look every [DashSession.Timing.watchdogTickMs] found a silence of the 600 ms the test holds the video
     * from, and held it before the ack was taken; on a loaded machine the ack came after that look, the video was resumed, and what the test counts from the silence began with a
     * resume that was no one's of the silence.
     */
    private fun startStreamingWithTheDashJustHeard(s: DashSession, fake: FakeDashPeer) {
        val heard = s.stats.totals().rx
        fake.ackIdrFrame()
        val after = waitUntil(state = { s.stats.totals().rx }, predicate = { it > heard })
        assertTrue("the ack of the fake dash was heard before the stream starts (rx $heard, then $after)", after > heard)
        s.startStreaming()
    }

    @Test
    fun withTheReactionOnAQuietDashHoldsTheVideoButNotTheHeartbeat_AndWhenItSpeaksTheVideoGoesAgainWithNoReconnection() {
        // The ride of 04/12/2026: the dash quiet with its Wi-Fi joined. The hold of the video is the output's (RtpOutputSuspendTest); here the session's part: it says so at once, the
        // heartbeat (the status the dash drops its Wi-Fi without) goes on to the quiet dash, the session is not lost, and the dash speaking again is told.
        val timing = DashSession.Timing(watchdogTickMs = 200, silencePauseMs = 600, quietWatchdogMs = 20_000, reaffirmMs = 300)
        val (s, fake) = newSession(timing = timing)
        val held = java.util.concurrent.atomic.AtomicInteger()
        val resumed = java.util.concurrent.atomic.AtomicInteger()
        s.quietReaction = { true }
        s.onVideoHold = { held.incrementAndGet() }
        s.onVideoResume = { resumed.incrementAndGet() }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        startStreamingWithTheDashJustHeard(s, fake)

        waitUntil(timeoutMs = 6_000, state = { held.get() }, predicate = { it >= 1 })
        assertEquals("the video is held once for the silence", 1, held.get())
        val beatsAtTheHold = fake.countOf(0x06, 0x08)
        runBlocking { delay(1_500) }
        assertTrue("the heartbeat's status went on to the quiet dash", fake.countOf(0x06, 0x08) >= beatsAtTheHold + 2)
        assertEquals("the quiet dash is not lost at 1.5 s of silence", DashState.STREAMING, s.state.value)
        assertEquals(0, resumed.get())

        fake.ackIdrFrame()
        waitUntil(timeoutMs = 4_000, state = { resumed.get() }, predicate = { it >= 1 })
        assertEquals("the dash spoke: the video goes again, told once", 1, resumed.get())
        assertEquals(DashState.STREAMING, s.state.value)
    }

    @Test
    fun aDashQuietWhenTheStreamBeginsIsNotHeldForTheSilenceThatCameBeforeItButOnlyForThatOfTheStreamItself() {
        // The panel quiet at the entry: its last packet is older than the limit when the stream starts (the entry into the navigation takes about 2 s after the authentication).
        // The video is held only once the limit has passed counting from the start of the stream, never in the first lap; and the silence after the start still holds it.
        val pauseMs = 1_500L
        val timing = DashSession.Timing(watchdogTickMs = 200, silencePauseMs = pauseMs, quietWatchdogMs = 30_000, reaffirmMs = 300)
        val (s, _) = newSession(timing = timing)
        val heldAtMs = java.util.concurrent.atomic.AtomicLong(0L)
        s.quietReaction = { true }
        s.onVideoHold = { heldAtMs.compareAndSet(0L, MonotonicClock.nowMs()) }
        s.connect("DashFake")
        val ready = waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        assertEquals(DashState.READY, ready)
        runBlocking { delay(2 * pauseMs) } // the fake dash says nothing more: its last packet is now older than the limit
        assertEquals("nothing was held while the session only waited to stream", 0L, heldAtMs.get())
        val startedAtMs = MonotonicClock.nowMs()
        s.startStreaming()

        waitUntil(timeoutMs = 8_000, state = { heldAtMs.get() }, predicate = { it != 0L })
        assertTrue("the silence of the stream itself holds the video", heldAtMs.get() != 0L)
        assertTrue(
            "held ${heldAtMs.get() - startedAtMs} ms into the stream: not before the limit of $pauseMs ms, counted from its start",
            heldAtMs.get() - startedAtMs >= pauseMs,
        )
    }

    @Test
    fun aSessionTornDownWithTheVideoHeldStartsTheNextStreamWithNothingHeld() {
        val timing = DashSession.Timing(watchdogTickMs = 200, silencePauseMs = 600, quietWatchdogMs = 20_000, reaffirmMs = 300)
        val (s, fake) = newSession(timing = timing)
        val held = java.util.concurrent.atomic.AtomicInteger()
        s.quietReaction = { true }
        s.onVideoHold = { held.incrementAndGet() }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        startStreamingWithTheDashJustHeard(s, fake)
        waitUntil(timeoutMs = 6_000, state = { held.get() }, predicate = { it >= 1 })
        assertEquals("the video is held", true, s.holdingVideo)

        s.disconnect()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        assertEquals("the next stream starts with nothing held: the loop built for it is not held and the hold's state is clean", false, s.holdingVideo)
    }

    @Test
    fun withTheReactionOnTheQuietWatchdogEndsTheSessionAndTheAppStaysOutOfTheDashsWayAndTheIgnitionDispensesTheWait() {
        val timing = DashSession.Timing(watchdogTickMs = 200, silencePauseMs = 400, quietWatchdogMs = 1_500, reaffirmMs = 300)
        QuietGrace.shared.reactionOn = { true }
        for (powerOut in listOf(false, true)) {
            QuietGrace.shared.clear()
            session?.disconnect()
            fakeDash?.close()
            val (s, fake) = newSession(timing = timing)
            s.quietReaction = { true }
            s.connect("DashFake")
            waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
            s.startStreaming()
            fake.ackIdrFrame()
            if (powerOut) QuietGrace.shared.powerLost() // the USB power out around the last datagram, and not back: the ignition
            val state = waitUntil(timeoutMs = 8_000, state = { s.state.value }, predicate = { it == DashState.ERROR })
            assertEquals(DashState.ERROR, state)
            if (powerOut) {
                // The three seconds that tell the ignition from a jump of the USB have passed by now (the watchdog came 1.5 s after the last datagram: the power went out before it).
                Thread.sleep(3_100)
                assertEquals("the ignition: no wait", 0L, QuietGrace.shared.remainingMs())
            } else {
                assertTrue("a dash quiet with its Wi-Fi joined is given time to restart itself: ${QuietGrace.shared.remainingMs()}", QuietGrace.shared.remainingMs() in 60_000L..80_000L)
            }
        }
    }

    @Test
    fun aFailureOfAnotherSessionOrALateOneBeginsNoWaitAndOnlyTheFailureThatGoesThroughDoes() {
        QuietGrace.shared.reactionOn = { true }
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()
        val lastRx = com.reau.app.util.MonotonicClock.nowMs()
        // A failure of a session that connect() has since replaced is ignored: no wait, and the session is not lost.
        s.fail("an earlier session's", generation = 0, quietLastRxMs = lastRx)
        assertEquals(0L, QuietGrace.shared.remainingMs())
        assertEquals(DashState.STREAMING, s.state.value)
        // The one that goes through begins it; a second one, already ERROR, begins nothing more (the wait is the one of the first).
        s.fail("the quiet watchdog's", quietLastRxMs = lastRx)
        val first = QuietGrace.shared.remainingMs()
        assertTrue("the wait began: $first", first > 60_000L)
        Thread.sleep(200)
        s.fail("a second cause", quietLastRxMs = com.reau.app.util.MonotonicClock.nowMs())
        assertTrue("not begun again from the later time", QuietGrace.shared.remainingMs() < first)
    }

    @Test
    fun withTheReactionOffTheOldWatchdogEndsTheSessionAndNoWaitBegins() {
        val timing = DashSession.Timing(rxWatchdogMs = 1_000, watchdogTickMs = 250)
        val (s, fake) = newSession(timing = timing)
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()
        val state = waitUntil(timeoutMs = 5_000, state = { s.state.value }, predicate = { it == DashState.ERROR })
        assertEquals(DashState.ERROR, state)
        assertEquals("a release: nothing is waited for", 0L, QuietGrace.shared.remainingMs())
    }

    @Test
    fun theRiderSwitchingTheReactionOffWhileTheVideoIsHeldLetsItGoAgain() {
        val timing = DashSession.Timing(watchdogTickMs = 200, silencePauseMs = 600, quietWatchdogMs = 20_000, reaffirmMs = 300)
        val (s, fake) = newSession(timing = timing)
        val held = java.util.concurrent.atomic.AtomicInteger()
        val resumed = java.util.concurrent.atomic.AtomicInteger()
        val on = java.util.concurrent.atomic.AtomicBoolean(true)
        s.quietReaction = { on.get() }
        s.onVideoHold = { held.incrementAndGet() }
        s.onVideoResume = { resumed.incrementAndGet() }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()
        waitUntil(timeoutMs = 6_000, state = { held.get() }, predicate = { it >= 1 })
        assertEquals(0, resumed.get())

        on.set(false)
        waitUntil(timeoutMs = 3_000, state = { resumed.get() }, predicate = { it >= 1 })
        assertEquals("what was held goes again, once", 1, resumed.get())
        runBlocking { delay(800) }
        assertEquals("and it is not held again while the switch is off", 1, held.get())
    }

    @Test
    fun withTheReactionOffAQuietDashIsNotHeldAndIsLostAtTheOldLimit() {
        val timing = DashSession.Timing(rxWatchdogMs = 1_000, watchdogTickMs = 250, silencePauseMs = 300)
        val (s, fake) = newSession(timing = timing)
        val held = java.util.concurrent.atomic.AtomicInteger()
        s.onVideoHold = { held.incrementAndGet() }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        fake.ackIdrFrame()

        val state = waitUntil(timeoutMs = 5_000, state = { s.state.value }, predicate = { it == DashState.ERROR })
        assertEquals(DashState.ERROR, state)
        assertEquals("nothing was held: a release keeps the old reaction", 0, held.get())
    }

    @Test
    fun onlyTheFirstVideoLoopOfAReconnectionIsToRampItsKeyframes() {
        val (s, _) = newSession()
        // startStreaming does nothing unless the session is READY, so each wait says it plainly (and has room for a loaded machine): a late or failed
        // authentication must show as that, not as "the stream did not ramp".
        s.connect("DashFake")
        assertEquals("the first connection reaches READY", DashState.READY, waitUntil(timeoutMs = 20_000, state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR }))
        s.startStreaming()
        assertEquals("the first stream of the projection starts at the full bitrate", false, s.takeRestream())
        s.disconnect()
        s.connect("DashFake")
        assertEquals("the reconnection reaches READY", DashState.READY, waitUntil(timeoutMs = 20_000, state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR }))
        s.startStreaming()
        assertEquals("the stream after a reconnection ramps", true, s.takeRestream())
        assertEquals("the loops built again for a change of pace do not", false, s.takeRestream())
    }

    // ── what the frame loop reads to keep the rate inside what the dash takes ──

    @Test
    fun theFirstFrameCountsAsConfirmedOnlyOnceTheDashAcksIt() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        runBlocking { delay(300) }
        assertEquals("streaming, but the dash has decoded nothing yet", false, s.firstFrameConfirmed)

        fake.ackIdrFrame()
        assertEquals(true, waitUntil(state = { s.firstFrameConfirmed }, predicate = { it }))
    }

    @Test
    fun aRejectedSessionKeyMakesTheAppRetryAndTheSecondAttemptStillReachesReady() {
        val (s, fake) = newSession()
        fake.rejectFirstKey = true
        s.connect("DashFake")

        val state = waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        assertEquals("the auth-retry path (DashAuth.reset + a fresh authRequest) must recover from one rejection", DashState.READY, state)
        assertNotNull(fake.sessionKey)
    }

    @Test
    fun aRejectionAfterTheKeyWasConfirmedDoesNotStartTheExchangeOver() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        assertEquals(DashState.READY, s.state.value)
        val key = fake.sessionKey
        val greetings = fake.countOf(0x08, 0x04)
        val keys = fake.countOf(0x08, 0x00)
        fake.rejectNow()
        Thread.sleep(1_500)
        assertEquals("no new greeting asking for a key", greetings, fake.countOf(0x08, 0x04))
        assertEquals("no new session key sent", keys, fake.countOf(0x08, 0x00))
        assertArrayEquals(key, fake.sessionKey)
    }

    @Test
    fun aButtonPressFromTheDashReachesOnButtonAndGetsAckedBack() {
        val (s, fake) = newSession()
        var seen: com.reau.app.dash.protocol.DashButtonEvent? = null
        s.onButton = { seen = it }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        fake.pressButton(0x18) // JOYSTICK_IN

        waitUntil(state = { seen }, predicate = { it != null })
        assertTrue(seen is com.reau.app.dash.protocol.DashButtonEvent.JoystickIn)
        waitUntil(state = { fake.countOf(0x06, 0x80) }, predicate = { it >= 1 })
    }

    @Test
    fun theMusicCardIsSentOnlyWhileTheJoystickPageAllowsIt() {
        val (s, fake) = newSession()
        s.musicCardAllowed = false
        s.updateNowPlaying("Song", "Album", "Band")
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        Thread.sleep(2_500)
        assertEquals("no music control on the page: no card", 0, fake.countOf(0x05, 0x0D))
        s.musicCardAllowed = true
        waitUntil(state = { fake.countOf(0x05, 0x0D) }, predicate = { it >= 1 })
    }

    /** A-14: the album's picture goes out in up to 66 slices with a pause between them; a call card does not wait for the last. */
    @Test
    fun aCallCardDoesNotWaitForTheAlbumPicture() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })
        s.startStreaming()
        val jpeg = ByteArray(60_000) { (it % 251).toByte() }
        val slices = com.reau.app.dash.protocol.DashCommands.albumArtChunks(jpeg).size
        s.updateNowPlaying("Song", "Album", "Band", coverJpeg = jpeg)
        val firstSlices = waitUntil(state = { fake.countOf(0x05, 0x40) }, predicate = { it >= 1 })
        assertTrue("the picture's first slice went out (else the test proves nothing): $firstSlices of $slices", firstSlices >= 1)
        // The call card's own packet (05 4D, sent only with the card): the 1 Hz heartbeat also carries a 05 21, out of the monitor, so counting that
        // would see a "call" while the picture still held the card back.
        val callsBefore = fake.countOf(0x05, 0x4D)

        s.showCaller("Ana")

        waitUntil(state = { fake.countOf(0x05, 0x4D) }, predicate = { it > callsBefore })
        assertTrue("the call card came before the picture's last slice", fake.countOf(0x05, 0x40) < slices)
    }

    @Test
    fun aMediaButtonThatHidesTheManeuverRingIsToldToTheDebugText() {
        val (s, fake) = newSession()
        s.maneuverCircleEnabled = false
        val notes = java.util.concurrent.CopyOnWriteArrayList<String>()
        s.onRingChange = { notes += it }
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        fake.pressButton(0x13) // a map mode press shows the ring
        waitUntil(state = { notes.size }, predicate = { it >= 1 })
        fake.pressButton(0x05) // a media mode press hides it
        waitUntil(state = { notes.size }, predicate = { it >= 2 })

        assertEquals(listOf("maneuver ring shown: joystick 0x13", "maneuver ring hidden: joystick 0x05"), notes.toList())
    }

    @Test
    fun disconnectSendsTheDocumentedTeardownSequence() {
        val (s, fake) = newSession()
        s.connect("DashFake")
        waitUntil(state = { s.state.value }, predicate = { it == DashState.READY || it == DashState.ERROR })

        s.disconnect()
        runBlocking { delay(300) } // teardown sends are fire-and-forget UDP; give them a moment to land

        // projectionStop(05,56) projectionOff(06,05) exitBack(06,80) exitProjectionIdle(06,05)x4 exitSessionBoundary(05,17)x2
        assertTrue("projectionStop", fake.countOf(0x05, 0x56) >= 1)
        assertTrue("exitSessionBoundary sent twice", fake.countOf(0x05, 0x17) >= 2)
        assertEquals(DashState.IDLE, s.state.value)
    }
}
