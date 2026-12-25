package com.reau.app.service

import com.reau.app.aa.AaCaller
import com.reau.app.dash.CallCard
import com.reau.app.dash.CallCards
import com.reau.app.dash.CallNotice
import com.reau.app.dash.CallPhase
import com.reau.app.dash.CallWords
import com.reau.app.phone.CallState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * REau's own call card ([CallCards]) between Android Auto's word of the calls and the compositor. The [tracker] follows the call whatever the switch says, so a switch
 * turned on in the middle of a call shows the card with the time already run; [on] only decides whether the card is given to [show] (the compositor draws it) and whether
 * the phase goes to the log. The card is given again at each change of the call and, while a call goes on or has just ended, at each next change by itself
 * ([CallCards.Tracker.nextTickMs]: each whole second, the end of the grey card, 2 s after a call or 5 s after a missed one). [words] is asked at each drawing, so the language is the one of the moment; [log]
 * gets the ride log's lines (no name, no number).
 *
 * The card only offers what the joystick can do on that call. Android Auto tells of every call, a voice app's too, but the joystick's call keys act only on a call the phone
 * itself tells of ([seenCall], the very state each press reads), so [byJoystick] (the switch and the permissions) is not enough. Both are asked at each drawing, and while a
 * call rings or goes on the card is drawn again every [LOOK_MS]: the phone may tell of the call after Android Auto did, and the rider may change the switch meanwhile.
 */
@Suppress("LongParameterList") // the card's ways out and what is asked at each drawing, each a test's own
internal class CallCardFeed(
    private val scope: CoroutineScope,
    private val show: (CallNotice?) -> Unit,
    private val words: () -> CallWords,
    private val log: (String) -> Unit,
    private val tracker: CallCards.Tracker = CallCards.Tracker(),
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val seenCall: () -> CallState,
    private val byJoystick: () -> Boolean,
) {
    @Volatile var on = false
        private set
    private var tick: Job? = null

    // The last card whose call the phone told of too. It holds for that call (the phone leaves "ringing" before Android Auto says it was answered), never for another name.
    private var told: CallCard? = null

    /** Android Auto's word of the calls changed ([caller]: the one that rings or goes on, null for none; [privateName] stands for a call with no name or number). */
    fun heard(caller: AaCaller?, privateName: String) {
        val changed = if (caller == null) {
            tracker.onNoCall()
        } else {
            tracker.onCall(caller.name.ifEmpty { privateName }, caller.inCall, numberOnly = caller.numberOnly)
        }
        if (changed && on) tracker.current()?.let { log(CallCards.logLine(it)) }
        refresh()
    }

    /**
     * The rider declined the ringing call with the joystick: its end is no missed call ([CallCards.Tracker.onDeclined]). Told before the call ends, so it is not
     * given to [show] or the log.
     */
    fun declinedByRider() = tracker.onDeclined()

    /** The switch: false when it was already so; turned on in the middle of a call the card shows at once and says its phase, turned off it is taken away. */
    fun switch(wanted: Boolean): Boolean {
        if (on == wanted) return false
        on = wanted
        if (wanted) tracker.current()?.let { log(CallCards.logLine(it)) }
        refresh()
        return true
    }

    /** Gives [show] what the card says now (nothing with the switch off) and waits for the next change of it by itself. */
    @Synchronized
    private fun refresh() {
        tick?.cancel()
        tick = null
        val card = tracker.current()?.takeIf { on }
        val offered = offered(card)
        show(card?.let { CallCards.notice(it, words(), offered) })
        val next = if (card != null) tracker.nextTickMs() else null
        val wait = if (card != null && isLive(card)) minOf(next ?: LOOK_MS, LOOK_MS) else next
        if (wait != null) {
            tick = scope.launch {
                pause(wait)
                refresh()
            }
        }
    }

    /** Whether the joystick's hints go on [card]: the phone told of this call (ringing, or going on) and the joystick may act on calls now. */
    private fun offered(card: CallCard?): Boolean {
        if (card == null || !isLive(card)) {
            told = null
            return false
        }
        val same = if (card.phase == CallPhase.RINGING) CallState.RINGING else CallState.IN_CALL
        if (seenCall() == same) told = card
        // What was told of a ringing call holds once it is answered; what was told of a call going on says nothing of another one that rings.
        val holds = told?.let { it.name == card.name && (it.phase == card.phase || it.phase == CallPhase.RINGING) } == true
        return holds && byJoystick()
    }

    private fun isLive(card: CallCard): Boolean = card.phase == CallPhase.RINGING || card.phase == CallPhase.IN_CALL

    companion object {
        /** How often a ringing or going call is looked at again: what the phone tells of it, and the joystick's switch. */
        const val LOOK_MS = 500L
    }
}
