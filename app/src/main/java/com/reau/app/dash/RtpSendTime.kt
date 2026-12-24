package com.reau.app.dash

import java.util.concurrent.atomic.AtomicLong

/**
 * The longest `rtpSocket.send` of the video since it was last asked, in ns (the pacer's wait is not in it: only the call into the kernel). A send stuck for seconds was the suspect of the hole of 14/12/2026
 * (the picture stopped for 24 s with the dash alive); the video loop reads it at every poll for the `send_max=` of the window's line. Lock-free: one compare-and-set per packet that is longer than the longest so far.
 * Only measures: nothing it holds changes what is sent.
 */
internal object RtpSendTime {
    private val maxNs = AtomicLong()

    /** A send that took [ns] just ended. */
    fun note(ns: Long) {
        var seen = maxNs.get()
        while (ns > seen && !maxNs.compareAndSet(seen, ns)) seen = maxNs.get()
    }

    /** The longest send since the previous call, in ns (0: none); then starts again. */
    fun takeMaxNs(): Long = maxNs.getAndSet(0L)
}
