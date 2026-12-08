package com.reau.app.dash

/**
 * Whose loss it is. Android says "lost" for a network by name, and a loss said late (the old network's, after the new one came) or twice (the one already forgotten) is
 * not the loss of the network the link holds now: it must not tell the sockets of the new link to go silent, nor start another round of reconnecting.
 */
internal object NetworkLoss {
    /** Whether [lost], the network Android says is gone, is [held], the one the link has now; with nothing held there is nothing to lose. */
    fun isCurrent(lost: Any?, held: Any?): Boolean = lost != null && held != null && lost == held
}
