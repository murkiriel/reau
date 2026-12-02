package com.reau.app.dash

import com.reau.app.util.MonotonicClock

/**
 * "Send to the dash only what changed" ([com.reau.app.settings.REauSettings.sendOnChange]), as measured on the dash: every command is a value the dash
 * HOLDS until it is replaced (or, for a visibility latch, until the latch goes off). So a command is sent the first time of a session, again when its
 * content changes, and again after anything that makes the dash forget (a new link, the dash's own exit from the navigation), and not once a second.
 *
 * The reinforcement of what is shown ([refreshMs], 1.5 s, which the 1 Hz loops turn into one send every 2 laps, about 2 s): a field that did not change goes again once that long
 * has passed since it last went. Measured in the dash's behaviour (the ride of 01/12/2026, at night): each shown field is cleared about 10 s after it was last received. With
 * the old reaffirmation of 30 s the ring, the maneuver, the route card with its title and the other fields came back at each reinforcement and went out again about 10 s later,
 * so, stopped and with no new maneuver, they blinked; moving, the values changed every 4 to 20 s and nothing blinked. So EVERY shown field is said again every 2 s, all of
 * them, changed or not: the TLVs of the 05 family (the navigation, the call and the music: the projection flag 05 56, the nav packet, the route card, the call card and the
 * music card's four packets) and of the 06 family (the status with the battery, the signal, the weather, the temperature, the GPS and the heading; the time; [DashCommands]'s
 * 06 05 latch rides in the route card and the nav packet, so it follows them). Every key the session holds here is one of these. A key that [shown] does not know, a control
 * command (the 04, 08, 0A, 0D and 0E families: the authentication, the settings, the bike's data asked), is not shown, so it stays as before: said once, and again for a change, for
 * what makes the dash forget or, at last, after [controlRefreshMs] (30 s); the session sends none of them through here today, they go straight to the socket.
 *
 * Why 1.5 s and not 2 s: the loops that ask run once a lap of about 1 s (the 4 Hz flag's, every 250 ms), and each lap's send is moved by the wait for a keyframe to pass
 * ([KeyframeQuiet], up to 150 ms, 300 ms at the worst), so two laps are 2 s plus or minus that, and a lap alone is 1 s plus or minus that, never more than about 1.3 s. A limit of 2 s
 * sat inside the first range: a lap that came 0.2 s early after a late one found 1.86 s, said no, and the field went only on the third lap, 2.9 s after the last. 1.5 s sits
 * between the two ranges, so each field goes on every second lap, always (a lap of 0.93 s, 1.86 s for two, goes too), at most about 2.3 s apart, far from the 10 s the dash waits.
 *
 * "All together": every key counts from its own last send, and the loops that ask are not one (the status and the time, the route card, the nav packet, the music and call cards, the
 * flag), so the fields do not leave in one clump but each one every 2 s, at its own beat: what the dash needs is that none of them goes 10 s unsaid, not that they arrive in the same
 * millisecond (the packets of one card, as the route card's ring, 05 0C and title, do go together, in the one packet). The 2 s are the same for all, with no key slower or faster.
 *
 * The status is covered by the same rule, and it is the keep-alive that it always was: about 10 s after the phone's last command the dash drops its Wi-Fi, with the video flowing
 * and whatever the command was (26 of the 43 losses of the Wi-Fi from 28 to 30/11 came 10.2 to 10.6 s after the last command, and no silence of 9.5 s or more was survived); the status is
 * the one command that goes on while the projection is stopped by the rider's exit too, so the link's sign of life never depends on the projection. With 1.5 s, three statuses lost in
 * a row leave the dash a silence of 4 laps, 8 s to about 9.2 s, under the 9.5 s that was never survived, though with little to spare; four lost do not fit.
 *
 * The rider's "Exit navigation" ([RouteHold]) is the one thing that holds a shown field back: the loops of the flag, the route card and the nav packet ask through
 * [RouteHold.sendUnlessHeld], so the reinforcement of 05 56 = 0x55 (or of 06 05 = 0x55) never goes while the projection is stopped; what goes on is the status, the time and the
 * music and call cards, which do not bring the dash back to the navigation. A reinforcement is only an ask that [offer] answers yes to: it cannot go where the loop does not ask.
 *
 * Pure bookkeeping, one object per [DashSession]. Each command has a [key] and a [content] (the bytes that say what the dash would show: the packet
 * itself, or only the part of it that matters, as the time's hour and minute without the seconds, or a call's state and name without the random
 * IV of its encryption). Two threads may ask at once (the loops, the joystick's answers, a volume step), so every step is under one lock.
 *
 * Off ([enabled] false), [offer] always says yes and nothing is kept: the session sends exactly what it sent before this existed.
 */
internal class SendOnChange(
    enabled: Boolean = false,
    /** How long a SHOWN field is held as sent before it goes again unchanged ([shown]); 0 or less: never (only a change, or what makes the dash forget, sends it again). */
    private val refreshMs: Long = REFRESH_MS,
    private val nowMs: () -> Long = MonotonicClock::nowMs,
    /** The same for a key that is not shown (a control command): the slow reaffirmation; 0 or less: never. */
    private val controlRefreshMs: Long = CONTROL_REFRESH_MS,
) {
    /** What went of a key and when ([nowMs]). */
    private class Held(val content: ByteArray, val atMs: Long)

    private val lock = Any()
    private val last = HashMap<String, Held>()

    /** Whether commands are held back when nothing changed; set at the start of each session ([begin]). */
    @Volatile var enabled: Boolean = enabled
        private set

    /** A new session (or a new link of the same one): the dash has nothing, so every command is the first again; [on] is the rider's switch as it is now. */
    fun begin(on: Boolean) = synchronized(lock) {
        enabled = on
        last.clear()
    }

    /** Everything is to be sent again at the next ask (the dash was told something here that the commands do not know, or has just started to show). */
    fun reset() = synchronized(lock) { last.clear() }

    /**
     * Whether [key] with [content] is to be sent now: never sent in this session, its content changed since the last one that went, or that one went long enough
     * ago ([refreshMs], 1.5 s, for a shown field; [controlRefreshMs] for any other). Always, when off.
     */
    fun offer(key: String, content: ByteArray): Boolean = synchronized(lock) {
        if (!enabled) return true
        val before = last[key] ?: return true
        !before.content.contentEquals(content) || due(key, before)
    }

    /** Whether [held], the last send of [key], went long enough ago to be said again unchanged. */
    private fun due(key: String, held: Held): Boolean {
        val every = if (shown(key)) refreshMs else controlRefreshMs
        return every > 0L && nowMs() - held.atMs >= every
    }

    /** [content] of [key] reached the wire: the dash has it now (and its count for the reinforcement starts now). Nothing is kept when off. */
    fun sent(key: String, content: ByteArray) = synchronized(lock) {
        if (enabled) last[key] = Held(content.copyOf(), nowMs())
    }

    /** [key] is to be sent at the next ask whatever it says (the dash lost it, or the thing it carries ended). */
    fun forget(key: String) {
        synchronized(lock) { last.remove(key) }
    }

    /** Whether [key] is held as sent (a test and the log read it). */
    fun holds(key: String): Boolean = synchronized(lock) { key in last }

    /**
     * Asks, sends and remembers in one: [send] runs when [offer] says yes and its answer says whether the packet reached the wire (a failed or held-back send is
     * not remembered, so the next ask tries again). True when [send] was asked to run, whatever it answered, so the caller counts what it attempted as before.
     */
    inline fun attempt(key: String, content: ByteArray, send: () -> Boolean): Boolean {
        if (!offer(key, content)) return false
        if (send()) sent(key, content)
        return true
    }

    /**
     * Whether the card put at the end of the batch of a button's answers ([batchSize] packets, of which [answersSize] were the answers) reached the wire: it was in
     * the batch and the whole batch went ([allWired]).
     */
    fun cardWent(batchSize: Int, answersSize: Int, allWired: Boolean): Boolean = batchSize > answersSize && allWired

    companion object {
        /**
         * The reinforcement of every shown field that did not change (01/12/2026): the dash clears a shown field about 10 s after it last received it (measured in the dash's behaviour), so each goes again every
         * 2 s, as the second lap of its 1 Hz loop. The limit is 1.5 s so that a lap that comes a little early still sends on the second lap, not the third (see the class's comment).
         * Before, 30 s (28/11/2026): the fields came back at each reinforcement and went out again 10 s later.
         */
        const val REFRESH_MS = 1_500L

        /** The slow reaffirmation of a key that is not shown (a control command), as before 01/12/2026: every 30 s. */
        const val CONTROL_REFRESH_MS = 30_000L

        /**
         * Whether [key] is a field the dash shows (and clears when it stops receiving it, measured in the dash's behaviour): the named keys of this object and the first TLV's own key of the music packets, all of the
         * 05 and 06 families ("05xx", "06xx"). Any other key, such as a control command of the 04, 08, 0A, 0D and 0E families, is held until it changes.
         */
        fun shown(key: String): Boolean =
            key in NAMED || (key.length == 4 && key[0] == '0' && (key[1] == '5' || key[1] == '6') && key.all { it.isDigit() || it in 'A'..'F' })

        /** The session's commands that are held by their key. The music card's four packets use the key of their first TLV (05 17, 05 0D, 05 58, 05 19). */
        const val PROJECTION = "0556"
        const val STATUS = "status"
        const val CLOCK = "0606"
        const val ROUTE_CARD = "route-card"
        const val NAV = "nav"
        const val CALL = "call"

        /** The key of a music packet whose first TLV cannot be read (never, for the packets [DashCommands] builds). */
        const val MUSIC = "music"

        private val NAMED = setOf(PROJECTION, STATUS, CLOCK, ROUTE_CARD, NAV, CALL, MUSIC)

        /** The music card's keys other than its visibility latch (05 17): forgotten when the card goes away, so the next song shows whole. */
        val MUSIC_BODY = listOf("050D", "0558", "0519")
    }
}
