package com.reau.app.service

import com.reau.app.aa.AaScreen
import com.reau.app.video.FrameFit
import com.reau.app.video.LiveZoom
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the compositor is given of the fit asked for ([remap]): the joystick's zoom over it on the map. While [held] (the automatic crop just
 * switched on again, [com.reau.app.aa.AaScreens.cropHeld]) and the picture has not said the screen, only the rider's own change of that crop ([changed]). The
 * fit that waits for Android Auto's new session is here too ([await]), so a change made meanwhile is not undone by it ([changed]).
 */
internal class ShownFit(
    private val zoom: LiveZoom,
    private val screen: () -> AaScreen,
    private val held: MutableStateFlow<AaScreen?>,
    private val place: (FrameFit.Mapping) -> Unit,
) {
    /** The fit last placed, without the zoom; null before one. */
    @Volatile var last: FrameFit.Mapping? = null
        private set

    private val awaited = AtomicReference<FrameFit.Mapping?>(null)

    /** The compositor already has [mapping] as it is (the one the sides start with). */
    fun startedWith(mapping: FrameFit.Mapping) {
        last = mapping
    }

    fun remap(mapping: FrameFit.Mapping) {
        if (waiting()) return
        held.value = null
        last = mapping
        place(zoom.applyFor(screen(), mapping))
    }

    /** The last fit placed again: the zoom stepped, or the screen was taken with no change told. */
    fun again() {
        last?.let(::remap)
    }

    /** [mapping] is for Android Auto's next session ([takeAwaited]). */
    fun await(mapping: FrameFit.Mapping) {
        awaited.set(mapping)
    }

    /**
     * The rider changed the fit, or a new session brought its own: placed now, and it is also what a session on its way gets. While the crop is held,
     * [mapping] is that crop's ([com.reau.app.aa.AaScreens.cropScreen]) and the zoom stays over it, as with the automatic crop off.
     */
    fun changed(mapping: FrameFit.Mapping) {
        awaited.updateAndGet { if (it != null) mapping else null }
        if (!waiting()) return remap(mapping)
        last = mapping
        place(zoom.applyFor(AaScreen.NAV, mapping))
    }

    /** The fit that waited for the session now up, once; null with none. */
    fun takeAwaited(): FrameFit.Mapping? = awaited.getAndSet(null)

    /** The crop on the glass is held and the picture has not said the screen yet. */
    private fun waiting() = held.value != null && screen() == AaScreen.UNKNOWN
}
