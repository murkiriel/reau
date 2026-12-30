package com.reau.app.aa

/** What a mode does around the wake that opens Android Auto's settings: [before] they are opened, and [after] the wait, when they were opened. The dash mode does nothing ([None]). */
internal interface WakeAround {
    fun before() = Unit

    fun after() = Unit

    object None : WakeAround
}

/**
 * Waking Android Auto before dialling it. Always on (a switch until 20/11/2026): the first negotiation of a projection failed in 10 of 62
 * projections without it and in none of 48 with it (ride logs of 11 to 20/11/2026).
 *
 * With its battery use restricted, Android freezes Android Auto's projection process about 10 s after each session and keeps it frozen for
 * 1 to 44 minutes (measured in the logs of 04 to 14/11/2026). In that time the phone's kernel still accepts the connection to the head unit
 * server and nobody answers it; when Android Auto thaws, it calls its frozen car process and falls over. A dial made inside that window is
 * the one that finds Android Auto frozen, and REau was the trigger of the fall in 2 of 23 starts that had a log. Opening Android Auto's own
 * settings (what the app already does when the server is off) brings its process out of the freeze; the dial then waits [WAIT_MS] for it.
 *
 * Past the window the freezes seen were over, and a wake made before every dial would open a screen for nothing: so the first negotiation is dialled as it is, and only if Android Auto has
 * still answered nothing [EARLY_WAKE_MS] into it is the wake made, with the connection left open ([negotiating]). It is the one wake of the mute negotiation below, made sooner: it used to
 * come only after the 10 s of the handshake's budget. An answer nearly always comes in under 1 s (19 of 1,518 took over 1.4 s, 10 over 2 s); one that is only slow costs a settings screen opened for nothing.
 * Not on Android 10 to 12 ([earlyOn]): there the phone may be asking the rider to let REau join the dash's Wi-Fi just then, and the settings would cover the question. No end known (a new process with none kept) counts as past the window here.
 *
 * [due] is the window: a session that ended more than [SETTLE_MS] ago (before that Android has not frozen it, and REau's own second before a
 * dial, [AaRestartGap.GAP_MS], is the only wait) and less than [WINDOW_MS] ago (past that, the freezes seen were over). The wake is made at most
 * twice in a projection: once before the first dial, if [due], and once, whatever the clock says, for a negotiation that got no answer at all
 * ([muteNegotiation], or [negotiating] while it is still open); the first two come right before a dial ([dialing]), which then follows at once.
 *
 * Not for a USB end (0.4.1): when [usbExplains] says a change of the phone's USB is behind the end or the mute, no wake is made. Android Auto closes its
 * session at each USB change and, with the version of 28/11/2026, its server can then stay mute; the settings opened by the wake cured none of the two
 * mutes it was tried on (the rider's stop and start of the head unit server cured four of four), so for those the receiver waits for the USB to settle
 * ([UsbSessionEnd]) and asks the rider for that repair ([GuidedRepair]). The wake stays for what no USB change explains: the freeze by Android above.
 *
 * The Tripper Pod (14/12/2026): opening Android Auto's settings puts them in front of the rider's own full screen, and the rider had to tap back. [around] is what the pod does there: it looks
 * whether REau is in front ([WakeAround.before]) and, after the wait and only if [wake] really opened the settings (it returns whether it did), asks REau's activity back to the front
 * ([WakeAround.after], [com.reau.app.service.PodComeBack]); the dial follows at once. The dash mode passes [WakeAround.None] and nothing of its wake changes (the phone is in a pocket). [byScreen] false is the pod's other way, kept
 * as a switch inside the app: the wake that is due is not made, [NOT_WAKING_FOR_POD] says so in the ride log (once for each reason, as the other lines), and the dial goes on at once.
 *
 * [enabled] is read at each decision (a call-in Android Auto, 17.3 and older, is not dialled, so it is not woken). [wake] opens Android Auto's settings and says whether it did, [pause] waits [waitMs] and [say] writes the ride log.
 */
@Suppress("LongParameterList") // the switch, the wake, the pause, the log, the wait, the USB's question and the pod's choice: each is a fake in the tests
internal class AaWake(
    private val enabled: () -> Boolean,
    private val wake: () -> Boolean,
    private val pause: (Long) -> Unit,
    private val say: (String) -> Unit,
    private val waitMs: Long = WAIT_MS,
    private val usbExplains: (endedAtMs: Long?) -> Boolean = { false },
    private val byScreen: Boolean = true,
    private val around: WakeAround = WakeAround.None,
    private val early: Boolean = true,
) {
    private var firstDial = true
    private var firstNegotiation = true

    // Taken on the dialling thread or on the timer's ([negotiating]), always under this object's lock.
    @Volatile private var muteLeft = true
    private var muteSeen = false

    /** A negotiation just ended with no answer from Android Auto: the next dial is preceded by one wake, the first time in a projection. */
    fun muteNegotiation() {
        if (muteLeft) muteSeen = true
    }

    /**
     * [negotiate] (the handshake of the connection just accepted) with, in the first negotiation of a projection past the window, a look [EARLY_WAKE_MS] into it: if Android Auto
     * is still [silent] then, the wake of a mute negotiation is made now, on the thread of [later], and not after the negotiation gives up. [later] runs a step after a time and
     * gives back what drops it; the step is dropped as soon as [negotiate] returns. Not where [early] is off, nor where no wake would be made: not enabled, not by screen, or a change of the USB explains
     * the silence (that is asked when the time comes).
     */
    fun <T> negotiating(
        nowMs: Long,
        endedAtMs: Long?,
        silent: () -> Boolean,
        later: (Long, () -> Unit) -> () -> Unit,
        negotiate: () -> T,
    ): T {
        val watched = early && firstNegotiation && byScreen && enabled() && pastWindow(nowMs, endedAtMs)
        firstNegotiation = false
        val drop = if (watched) later(EARLY_WAKE_MS) { wakeIfSilent(silent, endedAtMs) } else null
        return try {
            negotiate()
        } finally {
            drop?.invoke()
        }
    }

    private fun wakeIfSilent(silent: () -> Boolean, endedAtMs: Long?) {
        if (!silent() || usbExplains(endedAtMs)) return
        synchronized(this) {
            if (!muteLeft) return
            muteLeft = false
        }
        wakeFor("while the first negotiation is still unanswered after $EARLY_WAKE_MS ms (it may be frozen by Android); the connection stays open")
    }

    /**
     * One dial of the projection: the wake first, if one is due (and the wait after it), then [dial], at once. [nowMs] and [endedAtMs] are read when the dial
     * begins, in elapsed realtime ([AaRestartGap.lastEndedAtMs]).
     */
    fun <T> dialing(nowMs: () -> Long, endedAtMs: () -> Long?, dial: () -> T): T {
        beforeDial(nowMs(), endedAtMs())
        return dial()
    }

    private fun beforeDial(nowMs: Long, endedAtMs: Long?) {
        val first = firstDial
        firstDial = false
        if (!enabled()) return
        when (val why = synchronized(this) { reasonToWake(first, nowMs, endedAtMs) }) {
            null -> Unit
            USB_EXPLAINS -> say(NOT_WAKING_FOR_USB)
            else -> if (byScreen) wakeFor(why) else say("$NOT_WAKING_FOR_POD ($why)")
        }
    }

    /** Why the dial that begins now is preceded by a wake: the words for the log, [USB_EXPLAINS] when the USB explains it and no wake is made, null when none is due. */
    private fun reasonToWake(first: Boolean, nowMs: Long, endedAtMs: Long?): String? = when {
        first && due(nowMs, endedAtMs) && usbExplains(endedAtMs) -> USB_EXPLAINS
        first && due(nowMs, endedAtMs) ->
            "before the first dial of this projection: the last session ended ${ago(nowMs, endedAtMs)} ago, inside the window " +
                "in which Android has frozen Android Auto (restricted battery)"
        muteSeen && muteLeft && usbExplains(endedAtMs) -> {
            // The mute is the USB's: the wake stays for a mute that nothing explains.
            muteSeen = false
            USB_EXPLAINS
        }
        muteSeen && muteLeft -> {
            muteLeft = false
            muteSeen = false
            "after a negotiation that got no answer from Android Auto (it may be frozen by Android); last session end: ${endedAgo(nowMs, endedAtMs)}"
        }
        else -> null
    }

    private fun wakeFor(why: String) {
        say("waking Android Auto $why; its settings open and the dial waits $waitMs ms")
        lookBefore()
        val opened = openSettings()
        pause(waitMs)
        askBack(opened)
    }

    /** The pod looks where REau is before the settings open ([WakeAround.before]); nothing it does stops the wake. */
    private fun lookBefore() {
        runCatching { around.before() }.onFailure { say("what comes before the wake failed (${it.javaClass.simpleName}); the wake goes on") }
    }

    /**
     * Opens the settings: whether they opened. A wake that fails is no reason not to dial (the dial is what the projection is for) and counts as not opened, like one that says it opened nothing
     * (Android Auto is not there, or nothing took the intent).
     */
    private fun openSettings(): Boolean =
        runCatching { wake() }.onFailure { say("the wake failed (${it.javaClass.simpleName}); the dial goes on") }.getOrDefault(false)

    /** The pod asks REau back to the front here, after the wait and before the dial, and only if the settings opened (they are in front of REau only then). Nothing it does stops the dial. */
    private fun askBack(opened: Boolean) {
        if (opened) runCatching { around.after() }.onFailure { say("what follows the wake failed (${it.javaClass.simpleName}); the dial goes on") }
    }

    companion object {
        /**
         * Whether opening Android Auto's settings left one of its screens in front of the app: not when it is not installed ([installed] false, [open] is not called) and not when [open] found nothing
         * to open ([AndroidAuto.Opened.NOTHING]); the system's page of the app (the second way) is a screen in front too.
         */
        fun leftAScreen(installed: Boolean, open: () -> AndroidAuto.Opened): Boolean = installed && open() != AndroidAuto.Opened.NOTHING

        /**
         * The gate the receiver builds from its [options]: the wake the options carry (a test's; it is taken as having opened the settings) or [openSettings], the wake by screen and what the mode does
         * around it. Apart from the receiver so the tests can walk it without a phone.
         */
        @Suppress("LongParameterList") // what the receiver hands over: its options and the four things it does itself
        fun forReceiver(
            options: AaReceiver.Options,
            openSettings: () -> Boolean,
            enabled: () -> Boolean,
            pause: (Long) -> Unit,
            say: (String) -> Unit,
            usbExplains: (endedAtMs: Long?) -> Boolean,
            sdk: Int = android.os.Build.VERSION.SDK_INT,
        ): AaWake = AaWake(
            enabled = enabled, wake = options.wake?.let { custom -> { custom(); true } } ?: openSettings, pause = pause, say = say,
            waitMs = options.timing.wakeWaitMs, usbExplains = usbExplains, byScreen = options.wakeByScreen, around = options.wakeAround ?: WakeAround.None,
            early = earlyOn(sdk),
        )

        /** A session that ended no longer ago than this has not been frozen yet (Android freezes it about 10 s after). */
        const val SETTLE_MS = 8_000L

        private fun ago(nowMs: Long, endedAtMs: Long?) = "${((nowMs - (endedAtMs ?: nowMs)) / MS_PER_SECOND)} s"

        private fun endedAgo(nowMs: Long, endedAtMs: Long?) = if (endedAtMs == null) "not known" else "${ago(nowMs, endedAtMs)} ago"

        /** Whether a first negotiation is looked at early on this Android: from 13 on, where the dash's Wi-Fi is not asked of the rider at each start. */
        fun earlyOn(sdk: Int): Boolean = sdk >= android.os.Build.VERSION_CODES.TIRAMISU

        /** Well over the usual answer (under 1 s): a first negotiation still silent here is nearly always a mute one. */
        const val EARLY_WAKE_MS = 2_000L

        /** Whether a dial at [nowMs] is past the window after the end at [endedAtMs]: [WINDOW_MS] or more since it, or no end known. */
        fun pastWindow(nowMs: Long, endedAtMs: Long?): Boolean = endedAtMs == null || nowMs - endedAtMs >= WINDOW_MS

        /** The longest freeze seen was 44 minutes: past this the window is over. */
        const val WINDOW_MS = 45L * 60L * 1_000L

        /** How long the dial waits after the wake. */
        const val WAIT_MS = 700L

        private const val MS_PER_SECOND = 1_000L
        private const val USB_EXPLAINS = "usb"

        /** What the log says when the wake is held back: a change of the USB explains the end or the mute, and the wake cured none of the two of 28/11/2026. */
        const val NOT_WAKING_FOR_USB =
            "not waking Android Auto: the USB changed around the end of its session, and opening its settings has not cured a mute that follows that " +
                "(the repair is the rider's: stop and start its head unit server)"

        /** What the log says when the wake is held back in the pod's mode: its settings would cover the full screen, and REau cannot come back in front of them by itself. */
        const val NOT_WAKING_FOR_POD =
            "not waking Android Auto: the pod's full screen would be covered by its settings, and REau cannot come back in front of them"

        /**
         * Whether a dial at [nowMs] is inside the window after the end at [endedAtMs]: more than [SETTLE_MS] and less than [WINDOW_MS] since
         * (both elapsed realtime). No end known, or a clock that went backwards (the end after now), is no window.
         */
        fun due(nowMs: Long, endedAtMs: Long?): Boolean {
            if (endedAtMs == null) return false
            val since = nowMs - endedAtMs
            return since > SETTLE_MS && since < WINDOW_MS
        }
    }
}
