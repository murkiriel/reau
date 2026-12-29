package com.reau.app.phone

/**
 * Asking Android for the headset's microphone is only asking: the link takes a moment to come up and the request may be refused or ignored. This watches which microphone the
 * recording really gets, between its reads (nothing waits and no sample is held back, so Android Auto is answered as fast as before and nothing the rider says is lost): on the
 * headset, it is said and the watch ends; not there after [waitMs], the headset is asked for once more; still not there after [waitMs] again, the recording goes on as it is.
 *
 * Pure: [Recording] is Android's side ([PhoneVoice]). Only kinds and numbers reach the log.
 */
internal class MicRouteWatch(
    private val askedType: Int,
    /** When the headset was first asked for, on [clockMs]'s clock. */
    private val askedAtMs: Long,
    private val clockMs: () -> Long,
    private val recording: Recording,
    private val log: (String) -> Unit,
    private val waitMs: Long = WAIT_MS,
) {
    interface Recording {
        /** The kind of the microphone the recording is on now; null when Android does not say. */
        fun routedType(): Int?

        /** Asks for the headset again and restarts the recording on it. */
        fun askAgain()
    }

    private var sinceMs = askedAtMs
    private var twice = false
    private var done = false

    /** One look; cheap, and nothing at all once the answer is known. */
    fun check() {
        if (done) return
        val routed = runCatching { recording.routedType() }.getOrNull()
        val now = clockMs()
        if (routed != null && HelmetMic.present(listOf(routed))) {
            done = true
            log("microphone: listening on a Bluetooth headset (${name(routed)}) after ${now - askedAtMs} ms, asked ${times()}")
        } else if (now - sinceMs >= waitMs) {
            if (twice) {
                done = true
                log("microphone: the headset did not take after ${now - askedAtMs} ms and two requests, listening on ${name(routed)}")
            } else {
                twice = true
                log("microphone: still on ${name(routed)} after ${now - askedAtMs} ms, asking for ${name(askedType)} once more")
                runCatching { recording.askAgain() }.onFailure { log("microphone: the headset could not be asked for again (${it.javaClass.simpleName})") }
                sinceMs = clockMs()
            }
        }
    }

    /** The listening ended; said only if it ended before the answer was known. */
    fun closed() {
        if (done) return
        done = true
        log("microphone: closed after ${clockMs() - askedAtMs} ms, before the headset took, asked ${times()}")
    }

    private fun name(type: Int?): String = CallAudioRoute.deviceName(type)

    private fun times(): String = if (twice) "twice" else "once"

    companion object {
        /**
         * How long one request is given. A headset link usually comes up within about a second; 1.5 s leaves room for a slow one, and two of them (3 s) still fit inside one
         * question to the assistant. It costs no delay: the recording goes on meanwhile.
         */
        const val WAIT_MS = 1_500L

        /**
         * The input to point the recorder at, among [inputs] (kind to address): the one with the headset's kind and address; else the only Bluetooth headset microphone there is
         * (the two sides of one headset need not carry the same address, or any). With none, or several and no match, null: Android chooses. Returns the index.
         */
        fun pickInput(inputs: List<Pair<Int, String>>, type: Int, address: String?): Int? {
            val exact = inputs.indexOfFirst { it.first == type && it.second == address }
            if (exact >= 0) return exact
            return inputs.indices.filter { HelmetMic.present(listOf(inputs[it].first)) }.singleOrNull()
        }
    }
}
