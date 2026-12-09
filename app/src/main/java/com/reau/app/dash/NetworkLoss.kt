package com.reau.app.dash

/**
 * Whose loss it is. Android says "lost" for a network by name, and a loss said late (the old network's, after the new one came) or twice (the one already forgotten) is
 * not the loss of the network the link holds now: it must not tell the sockets of the new link to go silent, nor start another round of reconnecting.
 */
internal object NetworkLoss {
    /** Whether [lost], the network Android says is gone, is [held], the one the link has now; with nothing held there is nothing to lose. */
    fun isCurrent(lost: Any?, held: Any?): Boolean = lost != null && held != null && lost == held

    /**
     * A loss of [lost] reached the manager that holds [held]: the sockets opened on [lost] are told first, whether it is the held network or not ([tell]; a socket bound to a
     * network that is gone sends nothing, and an old one said late, or one the manager had already let go by another way, is exactly where a socket may still be bound), and only
     * then is it asked whose loss it is. True when it is the link's ([isCurrent]): only that one touches the manager's own state. A loss of none is told to nobody.
     */
    fun <T : Any> heard(lost: T?, held: Any?, tell: (T) -> Unit): Boolean {
        if (lost == null) return false
        tell(lost)
        return isCurrent(lost, held)
    }
}
