package com.reau.app.bikes

import com.reau.app.dash.DashName
import com.reau.app.dash.DashPairing
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.settings.PanelType

/**
 * The pairings of the motorcycles, one step at a time whoever asks ([step]): the book's thread, the service's worker at each Ligar ([ligar]), the screen's search for the dash. With each motorcycle's pairing off (no build of today)
 * no step is taken and nothing is opened, unless one was left to be undone.
 */
internal class BikeTurns(private val phone: Phone, val asked: LigarAsked = LigarAsked()) {
    /** What is asked of the phone. */
    class Phone(
        /** The switch: on in every build. */
        val on: () -> Boolean,
        /** What is kept, if it ever was. */
        val made: () -> BikeLinkStore?,
        val projection: () -> Projection,
        /** The process began with a projection that the system cut, and that may go on by itself, with the same kind of panel. */
        val comesBack: () -> Boolean,
        /** The pairings; it is given whether nothing is on. */
        val swap: (idle: () -> Boolean) -> BikeSwap,
    )

    /** Between a Ligar that looked at the pairings and the projection that says it is on. */
    @Volatile var starting = false
        private set

    /** Between an "Esquecer" and the motorcycle forgotten. */
    @Volatile private var forgetting = false

    /** What a search passes over, as the last step left it; null before the first. */
    @Volatile private var passed: Map<PanelType, Set<String>>? = null

    private fun idle(): Boolean = !starting && !forgetting && phone.projection().let { it.phase == Phase.STOPPED && !it.stopping }

    /** Whether a step would be taken. */
    val open: Boolean get() = phone.on() || phone.made()?.open == true

    /** Does [step], which hears whether the switch is on; null when it was not done. [evenOff]: also with the switch off, once it was on. */
    @Synchronized
    fun <T> step(evenOff: Boolean = false, step: BikeSwap.(on: Boolean) -> T): T? {
        val on = phone.on()
        if (!on && phone.made()?.let { evenOff || it.open } != true) return null.also { passed = emptyMap() }
        val swap = phone.swap(::idle)
        return swap.step(on).also { passed = swap.passedOver }
    }

    /** The app began: what waited is done, but for what [holds]. */
    fun begin() {
        step { on ->
            if (on && !kept.takenOn && !phone.comesBack()) takeOn()
            begin(on, holds(on))
        }
    }

    /** A choice waits for a projection that the system cut and may bring back: that one goes on with the motorcycle that it was with. */
    private fun BikeSwap.holds(on: Boolean): Boolean = on && kept.wanted != null && phone.comesBack()

    /**
     * Carries out [start]. When it [begins] a projection, what waited is done before it reads any pairing, and then nothing changes until that projection stops: once [start] is done, it is the projection that says so. One that
     * [goesOn] after the system cut it is not the rider's Ligar, and a choice waits for its end too ([holds]).
     */
    fun ligar(begins: Boolean, goesOn: Boolean = false, start: () -> Unit) {
        if (begins) looked(goesOn)
        try {
            start()
        } finally {
            starting = false
            if (begins) asked.over()
        }
    }

    @Synchronized
    private fun looked(goesOn: Boolean) {
        runCatching { step { on -> if (!goesOn || !holds(on)) settle(on) } }
        starting = true
    }

    /** The rider forgets the panel in use, and the projection may have to stop first: no other motorcycle's goes in its place until [forgotten], or it would be that one's that was forgotten. */
    fun holdForForget() {
        forgetting = true
    }

    /** The motorcycle [number] was forgotten, and its pairing kept goes too; null: none was, or none that the book has. */
    fun forgotten(number: Int?) {
        forgetting = false
        step(evenOff = true) { on ->
            number?.let(kept::forget)
            settle(on)
        }
    }

    /** The screen's search, which began with no name known, found the dash's whole [name]: it does not go over the one of a motorcycle chosen meanwhile. */
    @Synchronized
    fun learned(pairing: DashPairing, name: String) {
        if (!phone.on() || !DashName.isDashName(pairing.ssid)) pairing.ssid = name
    }

    /** What a search with no name passes over: the motorcycles already paired, while one is being added. Nothing is opened for it after the first time; when that fails the search goes on without it. */
    fun passedOver(type: PanelType): Set<String> {
        if (passed == null) runCatching { step { } }
        return passed?.get(type).orEmpty()
    }
}

/**
 * From the rider's tap on Ligar, when the panel is read, until the service's worker takes it up ([BikeTurns.ligar]): no motorcycle is deleted meanwhile. It holds neither the Ligar nor the pairings, and ends by itself
 * ([MOST_MS]), since a Ligar may never get to the worker. [nowMs]: time that only goes on.
 */
internal class LigarAsked(private val nowMs: () -> Long = { System.nanoTime() / NANOS_IN_MS }) {
    @Volatile private var sinceMs: Long? = null

    val on: Boolean get() = sinceMs?.let { nowMs() - it < MOST_MS } == true

    fun begin() {
        sinceMs = nowMs()
    }

    fun over() {
        sinceMs = null
    }

    companion object {
        /** The stop before it, and what that one is waited for ([com.reau.app.service.ProjectionService.RELEASE_WAIT_MS]), take less. */
        const val MOST_MS = 15_000L
        private const val NANOS_IN_MS = 1_000_000L
    }
}
