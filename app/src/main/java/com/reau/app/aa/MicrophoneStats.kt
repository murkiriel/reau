package com.reau.app.aa

import kotlin.math.abs

/**
 * What one listening of the assistant's microphone heard, for the ride log only (the pod's measuring stage, 14/12/2026): how many 20 ms chunks came, how many of them were
 * silent, how long after the request the first one with sound came (the headset link's opening, or Android handing a service in the background nothing but silence) and
 * how loud the loudest one was. Never the samples, nothing that names a device. A chunk is silent when no sample goes beyond [SILENT_PEAK]: what Android hands a recorder it does
 * not let hear is exact zeros, and a headset link that is not up yet gives the same; a room's own noise is well above it. One is made for each request to open and used on the
 * pump's thread only (the line is read after the pump ended). [nowMs] is any clock in milliseconds.
 */
internal class MicrophoneStats(private val nowMs: () -> Long) {
    private val startedMs = nowMs()
    private var openedAfterMs = NONE
    private var firstSoundAfterMs = NONE
    private var chunks = 0
    private var silent = 0
    private var loudest = 0

    /** The voice opened: how long the request waited for it (the headset link comes up in there). */
    fun opened() {
        openedAfterMs = nowMs() - startedMs
    }

    /** One chunk of the first [count] samples of [samples]. */
    fun add(samples: ShortArray, count: Int) {
        var peak = 0
        for (i in 0 until count) peak = maxOf(peak, abs(samples[i].toInt()))
        chunks++
        if (peak <= SILENT_PEAK) {
            silent++
        } else if (firstSoundAfterMs == NONE) {
            firstSoundAfterMs = nowMs() - startedMs
        }
        loudest = maxOf(loudest, peak)
    }

    /** The one line of the listening, said when it ends. */
    fun line(): String {
        val total = nowMs() - startedMs
        if (chunks == 0) return "microphone: heard no chunk in $total ms (opened after ${ms(openedAfterMs)})"
        val sound = if (firstSoundAfterMs == NONE) "no sound at all" else "first sound after ${ms(firstSoundAfterMs)}"
        val all = if (silent == chunks && chunks >= MIN_CHUNKS_FOR_HINT) " - all chunks were silent: check the microphone and its permission" else ""
        return "microphone: heard $chunks chunks, $silent silent, $sound (opened after ${ms(openedAfterMs)}), loudest peak $loudest, listened $total ms$all"
    }

    private fun ms(value: Long) = if (value == NONE) "?" else "$value ms"

    companion object {
        /** The most a sample may be, in absolute value, for a chunk to be silent. */
        const val SILENT_PEAK = 3

        /** The fewest chunks (half a second) a listening of silence needs for the line to hint at the microphone: a short one is only a request that ended at once. */
        const val MIN_CHUNKS_FOR_HINT = 25
        private const val NONE = -1L
    }
}
