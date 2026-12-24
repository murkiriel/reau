package com.reau.app.pod

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Where the pod's PIN is asked for and answered: the session (through the pod mode's sides) opens the desk when the pod shows a PIN, and the main screen, which watches
 * [asking], shows the field and hands what the rider types to [submit]. The desk holds no PIN: it only passes it on, to the one answer the session gave at [open], and forgets the answer
 * with [close]. The precedent is the dash's Wi-Fi name that is asked for in the settings (`NAME_NEEDED`).
 */
class PodPinDesk {
    private val ask = MutableStateFlow<Int?>(null)

    @Volatile private var answer: ((String) -> Boolean)? = null

    /** How many refusals remain before the session gives up, while the pod waits for a PIN; null when it is not asking. */
    val asking: StateFlow<Int?> = ask

    /** The pod waits for a PIN and the session takes it through [submit] (true when it took it). Opened again, it is for the new answer and the new number of tries. */
    fun open(triesLeft: Int, submit: (String) -> Boolean) {
        answer = submit
        ask.value = triesLeft
    }

    /** The pod does not wait for a PIN (it was taken, the link ended or the mode stopped). */
    fun close() {
        answer = null
        ask.value = null
    }

    /** The PIN the rider typed; false when nothing is asking for one or the session did not take it (not 1 to 6 digits, or one is already sent). */
    fun submit(pin: String): Boolean = answer?.invoke(pin) ?: false

    companion object {
        /** The desk of this process: the main screen and the service meet here. */
        val shared = PodPinDesk()
    }
}
