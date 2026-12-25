package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * The route card and the nav packet held back after the rider confirmed "Exit navigation?" on the dash itself (its 0x12): both carry the
 * projection flag 06 05 = 0x55, which puts the dash back in its navigation, so while it is held none of them goes (ride of 26/11/2026: the card
 * resent 5 ms after the answer kept the dash in the navigation). The rest of what goes to the dash (the status, the music and the call cards,
 * the video) is not touched.
 *
 * It belongs to ONE link (the owner's decision of 29/11/2026, after the hold outlived 15 links and the dash's power cycle and kept the picture away for 17 minutes): the
 * end of the link calls [reset], so the next link starts with nothing held. On the link it ends when a NEW guidance starts, or when the rider presses the debug build's
 * recovery button ([release]).
 *
 * The guidance rule: it ends when a NEW guidance starts. If the exit came with Android Auto's guidance active, that guidance goes on after the dash's own exit (REau tells
 * it nothing), so a guidance that never went inactive is the old one: the hold ends when it was inactive for at least [newGuidanceAfterMs] and then is
 * active again. A recalculation reaches REau as an inactive status for 1 to 7 s between two active ones ([com.reau.app.aa.NavGuidance.INACTIVE_BY_STATUS]),
 * which is no new guidance: [newGuidanceAfterMs] is longer than that. If the exit came with NO guidance active, there is no old guidance to tell from a
 * new one: the FIRST active guidance after it ends the hold (a clock from the exit would be spent by a guidance that came sooner, and the card would stay held
 * for the whole ride).
 *
 * The hold keeps its own view of whether the guidance is active, moved by [active] and [inactive] even with nothing held, and [hold] reads it under
 * the same lock: no other thread's view of the guidance can be stale when the hold starts.
 *
 * Every send of the card or the packet goes through [sendUnlessHeld], and the hold starts through [hold], one at a time ([sendLock]), so a card made a moment
 * before the exit never reaches the wire after the "navigation off".
 *
 * Two locks, so that nobody waits for a send but another send (ride of 05/12/2026: a slow send held the only lock for 427 ms and the video thread, which asks
 * [isHeld] at every packet, stood still behind it): [sendLock] orders the sends and the decisions that go with them (a send is decided and made in it, and the hold
 * flips in it), and [lock] guards the fields, in short steps with no I/O, no callback and no wait. The readers and the changes of state that send nothing ([isHeld],
 * [inactive], [active], [release], [reset]...) take only [lock]. The order is always [sendLock] then [lock], never the other way.
 */
class RouteHold(private val newGuidanceAfterMs: Long = NEW_GUIDANCE_AFTER_MS) {
    // Guards the fields below; held for a few lines only (never while a send runs).
    private val lock = Any()

    // Orders the sends of the card and the packet and the flips that decide them: taken before [lock], held while a send runs, taken by nothing that sends nothing.
    private val sendLock = Any()
    private var held = false

    // When the hold started (monotonic ms), for the dash's own 0x0B that comes by itself a moment after the exit ([releaseAfterQuiet]); meaningful only while held.
    private var heldAtMs = 0L

    // Android Auto's guidance is active now (the last of active/inactive), held or not.
    private var guiding = false

    // The exit came with no guidance active: the first active one ends the hold, with no clock.
    private var endsOnActive = false
    private var inactiveSinceMs: Long? = null

    // The dash's picture is being recovered (a debug build's tool, [PanelRecovery]): for the seconds between "projection off" and "projection on" nothing that would bring the
    // dash back goes, as with a hold, but it is not the rider's exit: it ends by itself ([recoveryEnd]) and Android Auto's guidance has no say in it.
    private var recovering = false

    /** Whether the card and the packet are held now. */
    val isHeld: Boolean get() = synchronized(lock) { held }

    /** Whether the dash is out of the projection now, by the rider's exit or by the recovery: nothing that would bring it back goes, neither video nor card. */
    val isProjectionOff: Boolean get() = synchronized(lock) { recovering || held }

    /**
     * Starts the hold and runs [send] (the "navigation off" to the dash) in the same step; true when [send] says it went (the hold is on either way). Whether the
     * guidance is active is what the hold itself knows ([active] and [inactive]).
     */
    fun hold(nowMs: Long = MonotonicClock.nowMs(), send: () -> Boolean): Boolean = synchronized(sendLock) {
        synchronized(lock) {
            held = true
            heldAtMs = nowMs
            endsOnActive = !guiding
            inactiveSinceMs = null
        }
        send()
    }

    /** Runs [send] unless the hold is on, or the picture is being recovered; true when it ran. */
    fun sendUnlessHeld(send: () -> Unit): Boolean = synchronized(sendLock) {
        if (synchronized(lock) { held || recovering }) return@synchronized false
        send()
        true
    }

    /**
     * The recovery of the dash's picture begins: the card and the packet are held back and [send] (the "projection off") runs in the same step, under the lock, so a card made a
     * moment before never reaches the wire after it. True when [send] says it went (the hold is on either way). Not when the rider's exit holds the projection already: false, and
     * [send] does not run (there is nothing to recover from a projection that is off).
     */
    fun recoveryBegin(send: () -> Boolean): Boolean = synchronized(sendLock) {
        val begun = synchronized(lock) {
            if (!held) recovering = true
            !held
        }
        begun && send()
    }

    /**
     * Runs [send] unless the rider's exit holds the projection (the recovery's own hold does not count), under the lock, so an exit that comes a moment before is seen; true when
     * [send] ran and says it went. The recovery's sends after its first use it: nothing of it brings the dash back to a projection the rider left.
     */
    fun sendUnlessExitHeld(send: () -> Boolean): Boolean = synchronized(sendLock) {
        if (synchronized(lock) { held }) return@synchronized false
        send()
    }

    /** The recovery's hold ends (at the "projection on", or when the recovery ends any way): the card and the packet go again. Safe to call with none on. */
    fun recoveryEnd() = synchronized(lock) { recovering = false }

    /** Whether the picture is being recovered now. */
    val isRecovering: Boolean get() = synchronized(lock) { recovering }

    /** Android Auto's guidance is inactive at [nowMs] (a status "inactive", a stop, the end of the session): the time without one starts counting while held. */
    fun inactive(nowMs: Long) = synchronized(lock) {
        guiding = false
        if (held && inactiveSinceMs == null) inactiveSinceMs = nowMs
    }

    /**
     * Android Auto's guidance is active at [nowMs]. True when it is a new one and ended the hold: the first one after an exit with no guidance, or one after
     * an inactive spell of [newGuidanceAfterMs] or more; a short gap (a recalculation) is forgotten and the hold stays.
     */
    fun active(nowMs: Long): Boolean = synchronized(lock) {
        guiding = true
        if (!held) return@synchronized false
        val since = inactiveSinceMs
        inactiveSinceMs = null
        val fresh = endsOnActive || (since != null && nowMs - since >= newGuidanceAfterMs)
        if (fresh) {
            held = false
            endsOnActive = false
        }
        fresh
    }

    /**
     * The dash's own 0x0B asks to open the navigation at [nowMs] (measured in the dash's behaviour: it sends it by itself about 1.8 s after the exit, with a constant delay, as a clock of
     * its own and not a finger). Within [quietMs] of the exit (3 s: the delay and its jitter) it is that automatic one and the hold stays ([Release.TooSoon], with how long after the exit it came);
     * later it is a press and ends the hold as [release] does ([Release.Released]); with nothing held there is nothing to end ([Release.NotHeld]).
     */
    fun releaseAfterQuiet(nowMs: Long, quietMs: Long): Release = synchronized(lock) {
        if (!held) return@synchronized Release.NotHeld
        val since = (nowMs - heldAtMs).coerceAtLeast(0L)
        if (since <= quietMs) return@synchronized Release.TooSoon(since)
        held = false
        endsOnActive = false
        inactiveSinceMs = null
        Release.Released
    }

    /** What [releaseAfterQuiet] did. */
    sealed interface Release {
        /** Nothing was held. */
        data object NotHeld : Release

        /** The hold is younger than the quiet time: it stays, and the press came [sinceMs] after the exit. */
        data class TooSoon(val sinceMs: Long) : Release

        /** The hold ended. */
        data object Released : Release
    }

    /** Ends the hold now (the recovery button's, [PanelRecovery]); true when one was on. What the hold knows of the guidance stays. */
    fun release(): Boolean = synchronized(lock) {
        val was = held
        held = false
        endsOnActive = false
        inactiveSinceMs = null
        was
    }

    /** The end of the link: the next one starts with nothing held (what Android Auto's guidance is stays as it is: [inactive] says it ended). */
    fun reset() = synchronized(lock) {
        held = false
        recovering = false
        endsOnActive = false
        inactiveSinceMs = null
    }

    companion object {
        /** Longer than the longest recalculation seen (7 s, [com.reau.app.aa.NavGuidance.INACTIVE_BY_STATUS]): an inactive guidance that lasts this long was ended, not recalculated. */
        const val NEW_GUIDANCE_AFTER_MS = 10_000L

        /** The dash's own 0x0B that comes by itself about 1.8 s after the exit is ignored up to this long after it (a press of the rider comes later, or is not alone). */
        const val DASH_OWN_OPEN_QUIET_MS = 3_000L
    }
}
