package com.reau.app.service

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The rules of the "Bloquear a tela" button (the 0.3.93 test build), with no Android in it. The button opens REau's own dark screen in front, with the window keeping the
 * screen on at the minimum brightness, so the phone maker's task killer finds nothing to kill and Android never locks. It is not the system's lock: no PIN is asked or
 * switched off, no device administrator, no accessibility. The rider leaves it by dragging the round thumb to the right; the app leaving the
 * front, the screen going off (the display's state, since during a projection the SCREEN_OFF broadcast does not come) and the projection stopping end it too.
 * [com.reau.app.ui.ScreenLockMode] does the Android parts. The ride log lines are under the tag [TAG] (`[lock]`).
 */
@Suppress("TooManyFunctions") // one small rule per case of the lock (the seal and the hint added two); splitting them would only scatter the same thing
internal object ScreenLock {
    const val TAG = "lock"

    /**
     * How the mode began: the rider pressed the button, the screen was about to go off by itself and [IdleLock] took it in (the 0.3.97 test build), or the screen went off for real
     * with the projection on, was lit again by [ScreenKeeper] and REau came up over the phone's own lock screen ([KEEP], 0.4.1: the same screen, no other one is drawn there).
     */
    enum class Entry(val logName: String) { BUTTON("button"), IDLE("idle"), KEEP("keep") }

    /**
     * Whether REau's lock screen goes in over the phone's own when the activity resumes (0.4.1): the screen-keep has the activity armed (the function is on and the projection
     * runs) and the phone's lock screen is up. With the phone unlocked there is nothing over which to go in ([ScreenKeepPolicy.NO_KEYGUARD_LINE]).
     */
    fun overTheLockScreen(armed: Boolean, keyguardLocked: Boolean): Boolean = armed && keyguardLocked

    /**
     * Whether the thumb that went to the end has to ask the phone's lock screen to go as well (0.4.1): only a mode that went in over it ([overTheLock]) and has the host that can
     * ask ([hasHost]). The button's and the idle count's go out by the swipe alone, as they always did.
     */
    fun swipeAsksThePhone(overTheLock: Boolean, hasHost: Boolean): Boolean = overTheLock && hasHost

    /**
     * Whether the mode leaves after the phone's own lock screen could not be asked to go (the request failed, or there was nobody to ask): only if the phone is unlocked now
     * ([keyguardLocked] false). With the lock screen still up, leaving would show the main screen of REau over it with no PIN: the mode stays and the thumb goes back, as for a cancelled prompt.
     */
    fun leavesAfterDismissFailed(keyguardLocked: Boolean): Boolean = !keyguardLocked

    /** What the host does after a mode that began over the phone's own lock screen ended ([afterExit]). */
    enum class AfterExit { NOTHING, ENTER_AGAIN, HIDE }

    /**
     * What has to happen when the mode ends, so that the activity (showWhenLocked while the screen-keep is armed) never shows its main screen over the phone's lock screen with no PIN.
     * Nothing for a mode that did not begin over it ([wasOverTheLock]), for the exits that mean the lock screen is gone or being let go (swipe, unlocked, keep-off), when the
     * screen-keep no longer holds the phone locked and armed ([overTheLockScreen]) and when the activity is not in front ([front]: its next onResume decides, [LockOverHost]).
     * Otherwise the end of the projection hides the activity from the lock screen (the mode cannot begin without a projection; the arming ends with it), and any other (the screen going off
     * with no pause of the activity to follow) takes the mode in again at once: the same screen over the lock screen, as the next resume would.
     */
    @Suppress("LongParameterList") // the reason and the four facts that decide it, all plain
    fun afterExit(reason: Exit, wasOverTheLock: Boolean, armed: Boolean, keyguardLocked: Boolean, front: Boolean): AfterExit = when {
        !wasOverTheLock || reason == Exit.SWIPE || reason == Exit.UNLOCKED || reason == Exit.KEEP_OFF -> AfterExit.NOTHING
        !overTheLockScreen(armed, keyguardLocked) || !front -> AfterExit.NOTHING
        reason == Exit.PROJECTION -> AfterExit.HIDE
        else -> AfterExit.ENTER_AGAIN
    }

    /**
     * Whether the host has to take REau's lock screen in now (0.4.1, defence in depth): the activity is resumed, armed (so showWhenLocked is on) and the phone's lock screen is up, with
     * no mode over it ([overTheLock]). [afterExit] only guards the mode that began over the lock screen; a button or idle mode, or no mode at all, would leave the main screen over the
     * lock screen with no PIN if the keyguard came up with no pause and resume of the activity. Asked when the window gets the focus and when the display lights.
     */
    fun needsGuard(resumed: Boolean, armed: Boolean, keyguardLocked: Boolean, overTheLock: Boolean): Boolean =
        resumed && overTheLockScreen(armed, keyguardLocked) && !overTheLock

    /**
     * The third moment to look ([needsGuard]): the phone's lock screen locking with the activity already in front and the screen already lit (a trust agent, such as Smart Lock, loses
     * its trust: no pause, no focus change, no display change). The host looks every [KEYGUARD_POLL_MS] while [keepsPolling]. (Android 13's own listener of the keyguard needs a permission
     * of its own, which the app does not ask for.)
     */
    const val KEYGUARD_POLL_MS = 1_000L

    /** Whether the host keeps looking at the keyguard by a timer: only while the activity is resumed and armed, and no longer. */
    fun keepsPolling(resumed: Boolean, armed: Boolean): Boolean = resumed && armed

    /** Follows the phone's lock screen as the timer sees it: says true once, when it went from not locked to locked ([offer]), and nothing while the state stays the same. */
    class KeyguardWatch(initial: Boolean = false) {
        private var last = initial

        fun offer(locked: Boolean): Boolean {
            val becameLocked = locked && !last
            last = locked
            return becameLocked
        }
    }

    /**
     * Runs [action] (the host's work over the phone's lock screen) failing CLOSED: whatever it throws is passed to [report], and [close] (the activity no longer shown over the lock screen)
     * runs, so a failure half way never leaves showWhenLocked on with no mode in front of it. A failure of [close] is reported too, and never goes on.
     */
    fun failClosed(close: () -> Unit, report: (Throwable) -> Unit, action: () -> Unit) {
        runCatching(action).onFailure {
            runCatching { report(it) }
            runCatching(close).onFailure { closeFailure -> runCatching { report(closeFailure) } }
        }
    }

    /**
     * The brake of the mode going in again over the lock screen ([AfterExit.ENTER_AGAIN]): at most [limit] times in [windowMs] (by default [REENTRY_LIMIT] in [REENTRY_WINDOW_MS]); past
     * that, [allows] says no, and the host hides the activity from the lock screen instead of going round again and again.
     */
    class ReentryBrake(private val limit: Int = REENTRY_LIMIT, private val windowMs: Long = REENTRY_WINDOW_MS) {
        private val times = ArrayDeque<Long>()

        /** Whether the mode may go in again at [nowMs] (the clock of [android.os.SystemClock.elapsedRealtime]); a yes is counted. */
        fun allows(nowMs: Long): Boolean {
            while (times.isNotEmpty() && nowMs - times.first() >= windowMs) times.removeFirst()
            if (times.size >= limit) return false
            times.addLast(nowMs)
            return true
        }
    }

    const val REENTRY_LIMIT = 4
    const val REENTRY_WINDOW_MS = 10_000L

    /** The line when the mode begins, and how. */
    fun onLine(entry: Entry) = "manual on reason=${entry.logName}"

    /** The mode's own hold of the screen let go for the dash away ([dashGone]) or taken again. */
    fun holdLine(dashGone: Boolean) = if (dashGone) "screen let go (dash away)" else "screen kept on again"

    /** The line when Back is pressed in the mode: it does nothing. The first is said at once, the next ones grouped with a count ([ScreenLockLog.backLine]). */
    const val BACK_LINE = "back ignored"

    /** The thumb past this share of the track, when let go, leaves the mode; short of it, the thumb goes back to the start. */
    const val UNLOCK_AT = 0.9f

    /**
     * Why the mode ended, for `manual off reason=...`. The last two are of a mode that began by [Entry.KEEP] over the phone's lock screen: the phone was unlocked another way
     * (the fingerprint, the PIN of the system: [UNLOCKED]) and the screen-keep let the screen go (the rider's pause, the switch off: [KEEP_OFF]).
     */
    enum class Exit(val logName: String) {
        SWIPE("swipe"), LEFT("left"), SCREENOFF("screenoff"), PROJECTION("projection"), UNLOCKED("unlocked"), KEEP_OFF("keep-off"),
    }

    /** The line when the mode ends: the reason and the seconds it lasted. */
    fun offLine(reason: Exit, afterSeconds: Long) = "manual off reason=${reason.logName} after=${afterSeconds}s"

    /** The mode can begin, with the projection on (the button's own click checks it). */
    fun available(projectionOn: Boolean): Boolean = projectionOn

    /**
     * Whether the main screen shows the button: the switch "Modo de bloqueio do REau (teste)" is on, the projection runs and the dash's side of the bridge card says
     * "Pronto" ([DashLink.READY], which the card shows only once the projection is past its preparation). At "Conectando", "Preparando", stopped or an error the dash
     * is not receiving, and the button is not there. "Transmitindo" is the headline of the same moment (the dash ready and Android Auto's picture going to it), so it is covered.
     */
    fun buttonShown(switchOn: Boolean, phase: Phase, dash: DashLink): Boolean = switchOn && phase == Phase.RUNNING && dash == DashLink.READY

    /** How far the thumb is along the track, 0 to 1: [dragPx] pixels of a [travelPx] long way (no way, no progress). */
    fun progress(dragPx: Float, travelPx: Float): Float = if (travelPx <= 0f) 0f else (dragPx / travelPx).coerceIn(0f, 1f)

    /** Whether letting go at [progress] leaves the mode: at [UNLOCK_AT] or past it. */
    fun unlocked(progress: Float): Boolean = progress >= UNLOCK_AT

    /** Whether a touch at ([x], [y]) is on the thumb, a circle of [radiusPx] around ([centerX], [centerY]) with [slopPx] to spare: only then does the touch drag it. */
    @Suppress("LongParameterList") // the touch, the circle's centre and radius, and the slop: six plain numbers of one geometry
    fun hitsThumb(x: Float, y: Float, centerX: Float, centerY: Float, radiusPx: Float, slopPx: Float = 0f): Boolean =
        hypot(x - centerX, y - centerY) <= radiusPx + slopPx

    /**
     * How much wider than the thumb's own circle the touch that takes it may land, as a share of its radius (0.4.1): a rider with a glove, in the sun, missed the thumb
     * and dragged beside it. Half a radius more all around; the rule that only the track answers a touch is as it was (the thumb is on it).
     */
    const val THUMB_SLOP = 0.5f

    /**
     * How long after the screen was lit the lock screen goes absolute black (0.4.1, the owner's decision of 01/12/2026), and how long after the screen is faded a touch anywhere
     * still lights it again. The fade itself is at [com.reau.app.ui.ScreenLockMode.DIM_AFTER_MS].
     */
    const val BLACKOUT_AFTER_MS = 30_000L
    const val FREE_TOUCH_MS = 5_000L

    /**
     * What the lock screen looks like: as the phone has it, [FADED] (the name stayed from when the texts only dimmed: since the owner's decision of 01/12/2026 it is black but for the
     * track and the thumb, which are as strong as ever, with the window's brightness the phone's own) or [BLACK] (nothing at all drawn, and the window's brightness at the minimum).
     */
    enum class Look { NORMAL, FADED, BLACK }

    /**
     * The look and the brightness of the lock screen (0.4.1), by the time since the screen was last lit. Times are of one clock, in ms, handed in.
     *
     *  - from the lock (and from each light) to [dimAfterMs] (5 s): [Look.NORMAL], the phone's own brightness and the texts in their normal colours;
     *  - from [dimAfterMs]: [Look.FADED], the screen black but for the track and the thumb (the header, the card and the texts are not drawn), the window's brightness still the
     *    phone's own, and the track and the thumb in their full colour (the rider's way out is never dimmed before the screen goes out). For the first [freeTouchMs] (5 to 10 s) a touch ANYWHERE lights the screen again
     *    ([touchAnywhere]); after that only a touch on the track does ([touch]);
     *  - from [blackoutAfterMs] (30 s): [Look.BLACK], nothing drawn, not even the track, and only now the window's brightness at the minimum (1 %, [dimmed]); the touch on the
     *    track's strip (where it is, though it cannot be seen) lights it, and so does the drag of the thumb, which unlocks as always.
     *
     * Each light begins all the times again: the lock itself, a touch that counts, a move of the thumb ([move]), and the screen lit out of a pocket ([lit]). While the notice of the guided
     * repair of Android Auto is up ([notice]) the screen never goes dark and the brightness stays the phone's own: it is the one line the rider has to read; the notice going up
     * lights the screen at once and the notice going out begins all the times again from zero. In a pocket
     * ([screenDark]: the proximity turned the display off, or the plan B made it black) there is nothing lit to put out, and what the sensors say stands: the look is [Look.NORMAL]
     * and no touch is "free" (the plan B takes the touches itself).
     */
    class BrightnessRule(
        private val dimAfterMs: Long,
        startMs: Long,
        private val blackoutAfterMs: Long = BLACKOUT_AFTER_MS,
        private val freeTouchMs: Long = FREE_TOUCH_MS,
    ) {
        companion object {
            /** A move of the thumb refreshes the brightness at most this often. */
            const val MOVE_REFRESH_MS = 1_000L
        }

        private var brightSince = startMs
        private var noticeUp = false

        /**
         * The notice of the guided repair of Android Auto went up or out ([up]) at [nowMs] (0.4.1, 01/12/2026): while it is up the texts stay normal, the brightness stays the phone's own
         * and the screen does not go black, however long it stays. True when that is a change: the screen is lit now (the notice going up, even from a black or faded screen) or the times
         * begin again from zero (the notice going out). The same state again changes nothing.
         */
        fun notice(up: Boolean, nowMs: Long): Boolean {
            if (up == noticeUp) return false
            noticeUp = up
            brightSince = nowMs
            return true
        }

        /** A touch on the track at [nowMs] (the only touch that lights the screen in every phase; the screen asks only for those): the brightness comes back now and the count to the minimum begins again. */
        fun touch(nowMs: Long) {
            brightSince = nowMs
        }

        /**
         * A touch anywhere at [nowMs] (the track's own is [touch]): true when it lights the screen again, which is only within [freeTouchMs] of the fade (5 to 10 s
         * after the light) and with the phone out of a pocket. Before the fade the screen is lit and there is nothing to bring back; after it, only the track does.
         */
        fun touchAnywhere(nowMs: Long, screenDark: Boolean): Boolean {
            if (!freeTouch(nowMs, screenDark)) return false
            brightSince = nowMs
            return true
        }

        /** Whether a touch anywhere would light the screen at [nowMs] (see [touchAnywhere]). */
        fun freeTouch(nowMs: Long, screenDark: Boolean): Boolean = look(nowMs, screenDark) == Look.FADED && nowMs - brightSince < dimAfterMs + freeTouchMs

        /**
         * The thumb moved at [nowMs] with the finger down: the times begin again, so a drag that lasts longer than [dimAfterMs] is made with the texts in their normal look
         * and the normal brightness. True when the brightness is to be refreshed now: at most once in [MOVE_REFRESH_MS] (a move comes every frame, and each refresh is a pass over the window).
         */
        fun move(nowMs: Long): Boolean {
            if (nowMs - brightSince < MOVE_REFRESH_MS) return false
            brightSince = nowMs
            return true
        }

        /**
         * The screen was lit again at [nowMs] out of a pocket (the proximity sensor uncovered, or the light back), or REau came back to the front: the phone's own brightness,
         * and the times begin again, each time.
         */
        fun lit(nowMs: Long) {
            brightSince = nowMs
        }

        /** Whether the window's brightness is at the minimum at [nowMs]: only with the black, [blackoutAfterMs] after the light (the fade at [dimAfterMs] leaves it alone), and never while the [notice] is up. */
        fun dimmed(nowMs: Long): Boolean = !noticeUp && nowMs - brightSince >= blackoutAfterMs

        /**
         * Whether the screen is down to the track and the thumb at [nowMs] (the texts and the card are not drawn): [dimAfterMs] after the light and for as long as the screen stays lit
         * (the black is a step further, [look]); the brightness is not touched ([dimmed]). Not with [screenDark], and not while the [notice] is up.
         */
        fun faded(nowMs: Long, screenDark: Boolean): Boolean = !noticeUp && nowMs - brightSince >= dimAfterMs && !screenDark

        /** Whether the screen is black at [nowMs]: [blackoutAfterMs] after the light (with the minimum brightness, [dimmed]), with the phone out of a pocket. */
        fun black(nowMs: Long, screenDark: Boolean): Boolean = dimmed(nowMs) && !screenDark

        /** The look at [nowMs]. */
        fun look(nowMs: Long, screenDark: Boolean): Look = when {
            screenDark -> Look.NORMAL
            black(nowMs, screenDark) -> Look.BLACK
            faded(nowMs, screenDark) -> Look.FADED
            else -> Look.NORMAL
        }

        /** How long until the fade of the texts, from [nowMs]; 0 when it is there already. */
        fun msUntilFade(nowMs: Long): Long = (dimAfterMs - (nowMs - brightSince)).coerceAtLeast(0L)

        /** How long until the black (and the minimum brightness with it), from [nowMs]; 0 when it is there already. */
        fun msUntilBlack(nowMs: Long): Long = (blackoutAfterMs - (nowMs - brightSince)).coerceAtLeast(0L)
    }

    /**
     * Where the track and the thumb sit on the screen, against burn-in of the OLED (0.4.1, the owner's decision of 01/12/2026): [SLOTS] heights one above the other at the bottom, none
     * over another, the first the lowest (where it always was). Each time the screen is lit ([lit]: the lock going in, the black of the 30 s or of the 5 s left by a touch, the phone out of a
     * pocket, REau back in front) it takes the next one, 0, 1, 2, 0 ...; with the screen lit it never moves. A light that comes from a finger ON the track takes it when the finger leaves ([litOnRelease], [released]). The first light of a rotation gives slot 0.
     */
    class TrackRotation {
        /** The slot the track is in now, 0 (the lowest) to [SLOTS] - 1; it is the last one before the first light, so that the first light gives 0. */
        var slot: Int = SLOTS - 1
            private set

        /** Whether a light is waiting for the finger to leave the track ([litOnRelease]). */
        var pending: Boolean = false
            private set

        /** The screen was lit: the next slot, which is returned. A light that was waiting for the finger ([litOnRelease]) is this one: it is not paid twice. */
        fun lit(): Int {
            pending = false
            slot = (slot + 1) % SLOTS
            return slot
        }

        /**
         * The screen was lit by a finger on the track (the 5 s "only the track" look, or the black of the 30 s): the slot does NOT change now, for the thumb would jump from under that
         * very finger (the pilot's, 01/12/2026). The change waits for [released], when the finger is up or the gesture was cancelled. Said twice before the finger leaves, it is one wait.
         */
        fun litOnRelease() {
            pending = true
        }

        /** The finger left the track (up or cancel) without unlocking: the slot a [litOnRelease] was waiting to give, which is returned, or null when nothing was waiting. */
        fun released(): Int? = if (pending) lit() else null

        /** The gesture unlocked, or the mode ended: the wait is dropped and the slot stays (the screen is going away, there is no use in moving the track). */
        fun cancelled() {
            pending = false
        }

        companion object {
            const val SLOTS = 3

            /** The thumb's diameter and the padding of the track around it, in dp (what the screen draws), the track's height they make together, and the space between two slots. */
            const val THUMB_DP = 56f
            const val PAD_DP = 4f
            const val HEIGHT_DP = THUMB_DP + 2 * PAD_DP
            const val GAP_DP = 8f

            /** How far above the lowest slot the [slot] sits, in dp: one height and one gap for each slot below it. */
            fun riseDp(slot: Int): Float = slot * (HEIGHT_DP + GAP_DP)

            /** The height of the strip the [SLOTS] slots take together, in dp, the gaps between them included (the room the texts leave at the bottom, over the bottom margin). */
            fun stripDp(): Float = SLOTS * HEIGHT_DP + (SLOTS - 1) * GAP_DP
        }
    }

    /**
     * Counts the lights of the screen out of a pocket ONCE (01/12/2026, the review): one pass out of a pocket is heard twice, by the proximity sensor going far
     * ([PocketDark.Change.Uncovered]) and by the display coming back on, and each light moves the track a height, so two would move it two. The rule: a light counts unless another was
     * COUNTED less than [windowMs] before it ([LIGHT_WINDOW_MS], 500 ms: the two sounds of one pass are tens of ms apart, two real passes out of a pocket never are). The window runs
     * from the last light counted, not from the last one heard, so a stream of signals cannot hold the count off for good. Times are of one clock, in ms, handed in.
     */
    class LightDedup(private val windowMs: Long = LIGHT_WINDOW_MS) {
        private var countedMs: Long? = null

        /** Whether a light heard at [nowMs] counts (the first, or [windowMs] or more after the last one that did). */
        fun counts(nowMs: Long): Boolean {
            val last = countedMs
            if (last != null && nowMs - last in 0 until windowMs) return false
            countedMs = nowMs
            return true
        }

        /** The mode went in: what was counted before it is no concern of this lock. */
        fun reset() {
            countedMs = null
        }
    }

    /** The window of [LightDedup]: two signals of the screen lit again less than this apart are one light. */
    const val LIGHT_WINDOW_MS = 500L

    /**
     * The spaces of the lock screen's texts, in dp: the margin above the first row, the gap in the header, the gap in the card's column, and whether the blank line before the two small
     * paragraphs stays. [ROOMY] is the screen as it was drawn; [TIGHT] gives the spaces up, never the text, when the texts do not fit the room they have ([overflows]).
     */
    class TextGaps(val topDp: Float, val headerDp: Float, val cardDp: Float, val blankLine: Boolean) {
        companion object {
            val ROOMY = TextGaps(topDp = 40f, headerDp = 10f, cardDp = 16f, blankLine = true)
            val TIGHT = TextGaps(topDp = 12f, headerDp = 4f, cardDp = 6f, blankLine = false)

            /** Whether texts that came out [contentPx] tall do not fit a room of [roomPx] (the same unit): the screen then asks for [TIGHT]. The room itself is never more than they take, so equal fits. */
            fun overflows(contentPx: Int, roomPx: Int): Boolean = contentPx > roomPx
        }
    }

    /** The lock screen's hint ("Não use o botão de bloqueio..."): its size, the size it never goes under, the step of each shrink and the most lines it takes. */
    const val HINT_SP = 12f
    const val HINT_MIN_SP = 8f
    const val HINT_STEP_SP = 1f
    const val HINT_LINES = 2

    /**
     * The words on the track ("Arraste para desbloquear"): their size, the size they never go under, the step of each shrink and the most lines they take. They sit in the room
     * to the right of the thumb at rest ([slideStartDp] from the track's start, [slideEndDp] from its end) and are centred in it: with the system's text at its largest the
     * words were once under the rider's thumb ("raste para desbloquear", 0.4.1 on a 1080 by 2400 phone with the font scale at 2.0).
     */
    const val SLIDE_SP = 14f
    const val SLIDE_MIN_SP = 9f
    const val SLIDE_STEP_SP = 1f
    const val SLIDE_LINES = 2

    /** The gap between the thumb at rest and the words. */
    private const val SLIDE_GAP_DP = 8f

    /** Where the room of the words begins, from the track's start: the thumb's pad, the thumb and a gap. */
    const val SLIDE_START_DP = TrackRotation.PAD_DP + TrackRotation.THUMB_DP + SLIDE_GAP_DP

    /** Where it ends, from the track's end: half a thumb, which keeps the words out of the track's round end. */
    const val SLIDE_END_DP = TrackRotation.THUMB_DP / 2

    /** The tallest the words may be: the track's height less its pad on both sides. */
    const val SLIDE_ROOM_DP = TrackRotation.HEIGHT_DP - 2 * TrackRotation.PAD_DP

    /** The next size of the words that still overflow at [sp]: one step down, held at [SLIDE_MIN_SP] (there they stay and, if need be, are clipped). */
    fun smallerSlide(sp: Float): Float = (sp - SLIDE_STEP_SP).coerceAtLeast(SLIDE_MIN_SP)

    /** Whether the words of the track do not fit: they need more lines than [SLIDE_LINES] ([linesOverflow]) or come out [textPx] tall in a room of [roomPx] (the same unit). */
    fun slideOverflows(linesOverflow: Boolean, textPx: Int, roomPx: Int): Boolean = linesOverflow || textPx > roomPx

    /** The next size of a hint that still overflows at [sp]: one step down, held at [HINT_MIN_SP] (there it stays and, if need be, is clipped). */
    fun smallerHint(sp: Float): Float = (sp - HINT_STEP_SP).coerceAtLeast(HINT_MIN_SP)

    /** The seal under the date: the dash is receiving, the dash is being looked for or tried again, or neither is true and the seal says nothing. */
    enum class Seal { PROJECTING, RECONNECTING, NONE }

    /**
     * The seal of the lock screen (and of the screen over Android's lock screen) from the same [Projection] the card's "Painel" line reads, so the two never
     * contradict each other: "Projetando no painel" only with the dash ready (the card says "Pronto"); at "Caiu, tentando de novo", "Procurando" or "Conectando" it is
     * "Reconectando ao painel". With the dash taken by another app or its Wi-Fi name missing, nothing is being tried again, and with the network server on the dash is not
     * looked for: no seal says what is not true there.
     */
    fun seal(p: Projection): Seal = when {
        p.networkServer || p.podMode || p.dash == DashLink.TAKEN || p.dash == DashLink.NAME_NEEDED -> Seal.NONE
        p.dash == DashLink.READY -> Seal.PROJECTING
        else -> Seal.RECONNECTING
    }

    /** The card's battery line: `64 % · 37 °C`; a part that is not known is `-` (and `-` alone when neither is). */
    fun batteryText(percent: Int?, tempC: Float?): String =
        if (percent == null && tempC == null) "-" else "${percent?.let { "$it %" } ?: "-"} · ${tempC?.let { "${it.roundToInt()} °C" } ?: "-"}"

    /** `Display.STATE_ON`: any other state of the default display (off, doze, suspended) is the screen gone off. */
    const val DISPLAY_ON = 2

    /** The name of a `Display.STATE_*` value for the log; a number this does not know is `state<N>`. */
    fun displayName(state: Int): String = when (state) {
        0 -> "UNKNOWN"
        1 -> "OFF"
        DISPLAY_ON -> "ON"
        3 -> "DOZE"
        4 -> "DOZE_SUSPEND"
        5 -> "VR"
        6 -> "ON_SUSPEND"
        else -> "state$state"
    }

    /** A change of the display's state: whether the screen is no longer on (the line of the change is [LockLog.displayLine], written by [ScreenWatch]). */
    class DisplayChange(val off: Boolean)

    /** Follows the default display's state: says a change once, and nothing while the state stays the same. */
    class DisplayWatch(initial: Int = DISPLAY_ON) {
        private var last = initial

        fun offer(state: Int): DisplayChange? {
            if (state == last) return null
            last = state
            return DisplayChange(off = state != DISPLAY_ON)
        }
    }

    /** The line of the proximity lock (0.3.99) taken or let go, and why: `proximity lock on (enter)`, `proximity lock off (swipe)`. */
    fun proximityLine(on: Boolean, reason: String) = "proximity lock ${if (on) "on" else "off"} ($reason)"

    /** Said once when the phone has no proximity wake lock: the mode goes on exactly as it did before 0.3.99. */
    const val PROXIMITY_UNSUPPORTED_LINE = "proximity lock not supported"

    /** The reasons the lock is taken: the mode went in, or the app came back to the front with the mode still on. */
    const val PROXIMITY_ENTER = "enter"
    const val PROXIMITY_RESUME = "resume"

    /** The reasons the lock is let go besides the mode's own [Exit]s: the app left the front without the mode ending (onPause), or the activity was destroyed. */
    const val PROXIMITY_PAUSE = "paused"
    const val PROXIMITY_DESTROY = "destroyed"

    /** The reason the lock is let go at once after taking it: no sensor could be heard (none, or its listener would not register), so a covered display could never be told. */
    const val PROXIMITY_NO_SENSOR = "no-sensor"

    /**
     * Says the display going off and coming back because of the proximity lock, once per change (the same off is heard by the listener and the check after it).
     * [off] is given what [com.reau.app.service.ScreenKeepPolicy.proximityCovers] said for a display that is not on.
     */
    class ProximityEdge {
        private var byProximity = false

        /** The display went off, [covered] says by the lock, with the sensor reading [sensor]; the line, or null when it is not the lock's or was already said. */
        fun off(covered: Boolean, sensor: String): String? {
            if (!covered || byProximity) return null
            byProximity = true
            return "display off by proximity sensor=$sensor"
        }

        /** The display came back on: the line when it had gone off by the lock, else null. */
        fun on(): String? {
            if (!byProximity) return null
            byProximity = false
            return "display on again (proximity uncovered)"
        }
    }

    /** The mode's state: in or out, since when, and how many times Back was pressed (said grouped, [ScreenLockLog.Grouper]). */
    class State {
        var active = false
            private set
        private var sinceMs = 0L
        private var backs = ScreenLockLog.Grouper()

        /** How many times Back was pressed in this mode. */
        val backCount: Long get() = backs.total

        /** Goes in at [nowMs], by [entry]; the line to log, or null when it was already in. */
        fun enter(nowMs: Long, entry: Entry = Entry.BUTTON): String? {
            if (active) return null
            active = true
            sinceMs = nowMs
            backs = ScreenLockLog.Grouper()
            return onLine(entry)
        }

        /** Goes out at [nowMs] for [reason]; the line to log, or null when it was not in. */
        fun exit(reason: Exit, nowMs: Long): String? {
            if (!active) return null
            active = false
            return offLine(reason, ((nowMs - sinceMs).coerceAtLeast(0L)) / MS_PER_S)
        }

        /** Back was pressed at [nowMs]: [BACK_LINE] the first time in this mode, then a line with the count at most once in [ScreenLockLog.GROUP_MS], else null (and null when the mode is not on). */
        fun backIgnored(nowMs: Long): String? {
            if (!active) return null
            return backs.hit(nowMs)?.let(ScreenLockLog::backLine)
        }

        private companion object {
            const val MS_PER_S = 1_000L
        }
    }
}
