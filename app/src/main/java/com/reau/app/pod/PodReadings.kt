package com.reau.app.pod

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * What the screen "Dados da moto" knows of the Tripper Pod: the version it said ([version], `07.05.01`), its serial number ([serial]) and whether a pod is kept ([saved]).
 * The serial identifies the pod, so it is for the rider's screen, and for the book of the motorcycles, which keeps it encrypted
 * ([com.reau.app.bikes.BikeBook]): [toString] hides it, and it is never written to a log, a file in the clear or a shared record.
 */
data class PodFacts(val version: String? = null, val serial: String? = null, val saved: Boolean = false) {
    /** The pod said something in this run (its version or its serial). */
    val answered: Boolean get() = version != null || serial != null

    /** The shortcut "Dados da moto" of the pod mode is on: the pod answered, or one is kept (then it can be forgotten even while it is silent). */
    val active: Boolean get() = answered || saved

    override fun toString(): String = "PodFacts(version=$version, serial=${if (serial == null) "none" else "hidden"}, saved=$saved)"
}

/**
 * Where the pod's answers wait for the screen, in memory only (it is read by the main screen and written by the pod mode's sides, as the [PodPinDesk] is): the version and the serial
 * the session heard, and whether a pod is kept. A new run starts with no answers ([clearAnswers]): they are the next link's to say. Forgetting the pod clears them too.
 * Written from several threads (the session's, the store's, the screen's forgetting): each change is one atomic [update], never a read and a write apart.
 * The internal constructor lets a test hand in the flow it watches, to cut in between a read and a write on purpose; the app uses the one without arguments.
 */
class PodReadings internal constructor(private val facts: MutableStateFlow<PodFacts>) {
    constructor() : this(MutableStateFlow(PodFacts()))

    /** What is known now. */
    val state: StateFlow<PodFacts> = facts

    /** The pod said its version. */
    fun setVersion(text: String) {
        val clean = text.trim()
        if (clean.isNotEmpty()) facts.update { it.copy(version = clean) }
    }

    /** The pod said its serial; only printable ASCII is kept, and a serial with nothing readable is none. */
    fun setSerial(text: String) {
        val clean = text.filter { it in PRINTABLE }.trim()
        if (clean.isNotEmpty()) facts.update { it.copy(serial = clean) }
    }

    /** A pod is kept or not. */
    fun setSaved(saved: Boolean) {
        facts.update { it.copy(saved = saved) }
    }

    /** What the pod said is let go (a new run, or the pod forgotten); whether one is kept stays as it is. */
    fun clearAnswers() {
        facts.update { PodFacts(saved = it.saved) }
    }

    companion object {
        private val PRINTABLE = ' '..'~'

        /** The readings of this process: the main screen and the pod mode's sides meet here. */
        val shared = PodReadings()
    }
}
