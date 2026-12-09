package com.reau.app.dash

/**
 * Whose loss it is. Android says "lost" for a network by name, and a loss said late (the old network's, after the new one came) or twice (the one already forgotten) is
 * not the loss of the network the link holds now: it must not tell the sockets of the new link to go silent, nor start another round of reconnecting.
 */
internal object NetworkLoss {
    /** Whether [lost], the network Android says is gone, is [held], the one the link has now; with nothing held there is nothing to lose. */
    fun isCurrent(lost: Any?, held: Any?): Boolean = lost != null && held != null && lost == held

    /** What a loss asks of the manager: [tellSockets], the sockets opened on the network that went are told; [linkLost], the link itself is lost (its state, its reconnecting). */
    class Reaction(val tellSockets: Boolean, val linkLost: Boolean)

    private val NOTHING = Reaction(tellSockets = false, linkLost = false)

    /**
     * What the manager does when Android says [lost] by the callback of its request, while it holds [held]. The sockets opened on [lost] are told whether it is the held network
     * or not (a socket bound to a network that is gone sends nothing, and an old one said late, or one the manager had already let go by another way, is exactly where a socket
     * may still be bound); only the held one is the link's loss ([isCurrent]) and touches the manager's own state. The loss of none is nothing.
     */
    fun ofRequest(lost: Any?, held: Any?): Reaction =
        if (lost == null) NOTHING else Reaction(tellSockets = true, linkLost = isCurrent(lost, held))

    /**
     * The same for a watcher of one network, [watched] (the keeper of a join, the watcher of a network the phone joined by itself): a loss of any other network is none of its business
     * and is nothing. The link is lost only when it is the held one and the watcher is the one in force ([inForce]; a watcher the manager has let go of tells the sockets, no more).
     */
    fun ofWatcher(lost: Any?, watched: Any?, held: Any?, inForce: Boolean): Reaction =
        if (lost == null || lost != watched) NOTHING else Reaction(tellSockets = true, linkLost = isCurrent(lost, held) && inForce)
}

/**
 * The networks said lost that no socket has been told of yet (a loss that came before the sockets of a new link were in place), the last [limit] of them: more than one may be
 * waiting (a late loss of an old network after the loss of the new one), and none may wipe another. Immutable lists swapped by compare-and-set, so any thread may add, ask or let go.
 */
internal class LostNetworks(private val limit: Int = LIMIT) {
    private val kept = java.util.concurrent.atomic.AtomicReference<List<Any>>(emptyList())

    /** Keeps [lost]; the oldest goes when there are more than [limit]. */
    fun add(lost: Any) {
        while (true) {
            val before = kept.get()
            val after = (before - lost + lost).takeLast(limit)
            if (kept.compareAndSet(before, after)) return
        }
    }

    fun contains(network: Any): Boolean = network in kept.get()

    /** Lets go of [network] only: what else is kept stays. */
    fun remove(network: Any) {
        while (true) {
            val before = kept.get()
            if (network !in before || kept.compareAndSet(before, before - network)) return
        }
    }

    private companion object {
        const val LIMIT = 4
    }
}
