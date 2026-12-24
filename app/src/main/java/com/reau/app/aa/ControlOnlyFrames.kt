package com.reau.app.aa

/**
 * Tells a frame that held only TLS control records (a NewSessionTicket, a KeyUpdate: TLS 1.3, after the handshake) from one that
 * failed to decrypt. Both leave no message, but only the failures count towards ending the session ([DecryptFailures]); a
 * control-only frame is skipped, and the first of a session says so in the log.
 *
 * Control-only frames are skipped only up to [LIMIT] - 1 in a row: a peer that sends nothing else is not a session that works, so
 * from the [LIMIT]th with no frame of data between them every one counts as a failure, as it did before this note existed. A
 * frame with data ([dataCame]) starts the count over.
 */
internal class ControlOnlyFrames {
    private var seen = false
    private var logged = false
    private var inARow = 0

    /** The frame just decrypted had no application data. */
    fun mark() {
        seen = true
    }

    /** A frame with data came: the control-only frames before it do not count any more. */
    fun dataCame() {
        inARow = 0
    }

    /**
     * True when the frame just read was control-only and is to be skipped; false when it was not, or when it is the [LIMIT]th
     * or later in a row (the reader then counts it as a failure). Asks again for the next frame.
     */
    fun take(): Boolean {
        if (!seen) return false
        seen = false
        if (++inARow >= LIMIT) return false
        if (!logged) {
            logged = true
            AaLog.i("AapRead: a frame with only TLS control records was skipped (not a failure; later ones are not logged)")
        }
        return true
    }

    companion object {
        /** The control-only frame that counts as a failure, when no frame of data came since the first. */
        const val LIMIT = 16
    }
}
