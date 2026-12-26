package com.reau.app.service

import com.reau.app.aa.AaScreen
import com.reau.app.video.FrameFit
import com.reau.app.video.LiveZoom
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * What the compositor is given: the fit on the glass, with the joystick's zoom over it on the map. The one asked for last wins ([remap], [changed]).
 * The fit for Android Auto's new session waits here ([await]) and goes to the glass when that session is up
 * ([takeAwaited], [arrived]); one asked for after it takes its place. No lock: the callers are on several threads, the video's among them.
 */
internal class ShownFit(
    private val zoom: LiveZoom,
    private val screen: () -> AaScreen,
    private val place: (FrameFit.Mapping) -> Unit,
) {
    /** The fits, without the zoom: on the glass, for the session asked for ([next]) and for the one taken and not yet placed ([now]). */
    private data class Fits(val glass: FrameFit.Mapping? = null, val next: FrameFit.Mapping? = null, val now: FrameFit.Mapping? = null)

    private val fits = AtomicReference(Fits())

    /** Counts the requests to place, so a placing that another one overtook is done again ([show]). */
    private val asks = AtomicInteger()

    /** The compositor already has [mapping] as it is (the one the sides start with). */
    fun startedWith(mapping: FrameFit.Mapping) {
        ask(mapping)
    }

    fun remap(mapping: FrameFit.Mapping) {
        ask(mapping)
        show()
    }

    /** The fit on the glass placed again: the zoom stepped, or the screen was taken with no change told. One that waits for a session stays waiting. */
    fun again() {
        if (fits.get().glass != null) show()
    }

    /** [mapping] is for Android Auto's next session: nothing goes to the glass until it is up, and it counts over every fit asked for before. */
    fun await(mapping: FrameFit.Mapping) {
        fits.updateAndGet { it.copy(next = mapping) }
    }

    /** The rider changed the fit: placed now. */
    fun changed(mapping: FrameFit.Mapping) = remap(mapping)

    /**
     * The session now up ([takeAwaited]) gets its fit, placed now: the one taken for it, or the one asked for since, so [mapping] arriving late
     * undoes nothing.
     */
    fun arrived(mapping: FrameFit.Mapping) {
        fits.updateAndGet { it.copy(glass = it.now ?: it.glass ?: mapping, now = null) }
        show()
    }

    /** The fit for the session now up, once; null with none waited for. */
    fun takeAwaited(): FrameFit.Mapping? = fits.getAndUpdate { if (it.next == null) it else it.copy(next = null, now = it.next) }.next

    /** [mapping] is the last asked for: on the glass, and in the place of any fit that waits for a session. */
    private fun ask(mapping: FrameFit.Mapping) {
        fits.updateAndGet { fit -> Fits(mapping, next = fit.next?.let { mapping }, now = fit.now?.let { mapping }) }
    }

    /**
     * The fit on the glass to the compositor, with the zoom of the screen shown. Whoever finds that another request came
     * while it was placing places again, so the last one asked stays on the glass whichever thread finishes last.
     */
    private fun show() {
        asks.incrementAndGet()
        do {
            val seen = asks.get()
            val mapping = fits.get().glass ?: return
            place(zoom.applyFor(screen(), mapping))
        } while (asks.get() != seen)
    }
}
