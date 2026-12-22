package com.reau.app.video

import java.util.Locale

/**
 * The ride log's line of a look where the bar ([BarLook]) changed the net's answer, to measure the two in real use: what each said and the colour read.
 * No more than one a [gapMs] and [perMinute] a minute, [maxLines] in all. Not thread-safe: the compositor's thread drives it.
 */
internal class BarAudit(private val gapMs: Long = GAP_MS, private val perMinute: Int = PER_MINUTE, private val maxLines: Int = MAX_LINES) {
    private var lines = 0
    private var skipped = 0
    private var lastAtMs = Long.MIN_VALUE / 2
    private var minuteStartMs = Long.MIN_VALUE / 2
    private var inMinute = 0

    /** The line for a look, or null when the two agree ([joined] is the net's own [net]) or the pace holds it back. */
    fun line(bar: BarLook.Result, net: PictureLook.Kind, best: PictureLook.Kind?, joined: PictureLook.Kind, nowMs: Long): String? {
        if (joined == net || lines >= maxLines) return null
        if (nowMs - minuteStartMs >= MINUTE_MS) {
            minuteStartMs = nowMs
            inMinute = 0
        }
        if (nowMs - lastAtMs < gapMs || inMinute >= perMinute) {
            skipped++
            return null
        }
        lastAtMs = nowMs
        inMinute++
        lines++
        val held = if (skipped > 0) "; $skipped not written" else ""
        skipped = 0
        return String.format(
            Locale.US, "bar look: bar %s (%s, %d,%d,%d), net %s (best %s), taken %s%s",
            bar.answer, if (bar.atRight) "right" else "left", bar.red, bar.green, bar.blue, net, best ?: "none", joined, held,
        )
    }

    companion object {
        const val GAP_MS = 1_000L
        const val PER_MINUTE = 20
        const val MAX_LINES = 500
        private const val MINUTE_MS = 60_000L
    }
}
