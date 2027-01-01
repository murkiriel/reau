package com.reau.app.pod

/**
 * The Pods that a search passes over, as if they had not answered: the ones already paired, while another motorcycle is being added with the debug build's switch ([com.reau.app.bikes.BikeTurns.passedOver]). Without it
 * there is none. Nothing of it goes to a log.
 */
internal object PodPassOver {
    /** What says their addresses, set once at the app's start. */
    @Volatile var addresses: () -> Set<String> = { emptySet() }
}
