package com.reau.app.pod

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the phone says of the route while the Pod is ready: none going (or one being recalculated), one going whose distance has not come ([WAITING_DISTANCE]: the Pod stays on its clock, which looks like a
 * failure), or arrows going to the Pod. Only words on the phone: what is sent to the Pod does not depend on it.
 */
enum class PodRoute { NONE, WAITING_DISTANCE, ARROWS }

/** The running pod session's [PodRoute], for the screens: written by the pod's thread ([PodDrive]), [PodRoute.NONE] with no session. */
object PodRouteNow {
    private val state = MutableStateFlow(PodRoute.NONE)

    val route: StateFlow<PodRoute> get() = state

    fun set(route: PodRoute) {
        state.value = route
    }
}
