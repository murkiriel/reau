package com.reau.app.pod

/**
 * "Esquecer o Pod" of the screen "Dados da moto": the pod kept (its address and that it took the PIN, [PodStore.forget]) and what it said (its version and serial, [PodReadings.clearAnswers])
 * are let go, so the next connection looks for any pod and pairs again with a PIN. It touches nothing else: the dash's pairing is another store, and stays (the rider has two bikes and
 * the two stay saved). The projection is switched off before this runs (the caller waits for it, as it does for the dash).
 */
object PodForget {
    fun forget(store: PodStore, readings: PodReadings, log: (String) -> Unit) {
        store.forget()
        readings.clearAnswers()
        log("the rider forgot the pod")
    }
}
