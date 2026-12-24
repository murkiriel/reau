package com.reau.app.devtools

import com.reau.app.service.ProjectionEvent

/** The release build's [PodFaultInjection] (the real one is in `src/debug`): never armed, answers none. PodFaultInjectionTest holds that. */
object PodFaultInjection {
    /** The same value as the debug one, which the sides read in both builds. */
    const val HOLD_MS = 45_000L

    fun take(): ProjectionEvent.PodChanged? = null

    fun reset() = Unit
}
