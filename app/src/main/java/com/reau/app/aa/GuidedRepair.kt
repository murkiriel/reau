package com.reau.app.aa

/**
 * When the rider is asked to repair Android Auto by hand. After a change of the USB its head unit server can accept the connection and answer nothing
 * until it is stopped and started in its own menu (28/11/2026: four times in one ride, cured four times by the rider tapping "Stop head unit server" and
 * "Start head unit server"; opening Android Auto's settings by itself cured none of two). REau has no way to do that for him (no root, no accessibility),
 * so after [threshold] negotiations in a row that Android Auto never answered and that follow a USB change ([UsbOrigin]) it says exactly that, on the
 * notification and on the screens, and the tap opens Android Auto's settings.
 *
 * Each call says the new state when it changed ([needed]) and null when it did not. An answered handshake, a refused port (the server is off: a
 * different notice) or the end of the projection take it back. Only the dialling thread uses it.
 */
internal class GuidedRepair(private val threshold: Int = THRESHOLD) {
    var needed = false
        private set
    private var mutes = 0

    /** A negotiation got no answer at all, [fromUsb] being whether a USB change explains it. */
    fun mute(fromUsb: Boolean): Boolean? {
        mutes = if (fromUsb) mutes + 1 else 0
        return set(mutes >= threshold)
    }

    /** Android Auto answered a handshake, or the port refused the dial: nothing to repair. */
    fun clear(): Boolean? {
        mutes = 0
        return set(false)
    }

    private fun set(value: Boolean): Boolean? {
        if (value == needed) return null
        needed = value
        return value
    }

    companion object {
        /** Negotiations in a row that Android Auto did not answer, after a USB change, before the rider is asked. */
        const val THRESHOLD = 2
    }
}
