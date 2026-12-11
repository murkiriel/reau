package com.reau.app.aa

/**
 * Tells a frame that held only TLS control records (a NewSessionTicket, a KeyUpdate: TLS 1.3, after the handshake) from one that
 * failed to decrypt. Both leave no message, but only the failures count towards ending the session ([DecryptFailures]); a
 * control-only frame is skipped, and the first of a session says so in the log.
 */
internal class ControlOnlyFrames {
    private var seen = false
    private var logged = false

    /** The frame just decrypted had no application data. */
    fun mark() {
        seen = true
    }

    /** True when the frame just read was control-only (and so is not a failure); asks again for the next frame. */
    fun take(): Boolean {
        if (!seen) return false
        seen = false
        if (!logged) {
            logged = true
            AaLog.i("AapRead: a frame with only TLS control records was skipped (not a failure; later ones are not logged)")
        }
        return true
    }
}
