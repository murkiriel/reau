package com.reau.app.dash

import java.util.Locale

/**
 * How long the dash went without the picture after the image stopped, written on one line when it is back (08/11/2026: the analysis of the
 * rides of 05 to 07/11 worked the time without image of each drop out by hand, 20.4 s to 86.7 s with the dash on and up to 6 min 21 s in all, the
 * rest being the bike switched off). Two numbers: in all, from the last dash packet before the loss to the stream starting again, and with the
 * dash on, from the moment it came on (its heartbeat age at the first packet, [DashReadiness.ageLine]) or from the loss, whichever is later. Only
 * a log line: nothing reads it. A drop with the Wi-Fi firm and the dash on all along says so ("it stayed on").
 *
 * The heartbeat counter wraps at 256 s, so over a gap of that length the dash's time is a lower bound ("at least").
 *
 * The first number of every gap is also summed ([totalMs]) for the projection's `resumo` line (`no image=`), a gap still open counted up to now.
 */
internal class ImageGapClock {
    private var everStreamed = false
    private var lostAtMs = 0L
    private var dashOnAtMs: Long? = null
    private var closedMs = 0L

    /** The time without the picture in this projection so far: the gaps that ended, and the one going on (if any) up to [nowMs]. */
    @Synchronized
    fun totalMs(nowMs: Long): Long = closedMs + if (lostAtMs != 0L) (nowMs - lostAtMs).coerceAtLeast(0) else 0L

    /** The image stopped: the Wi-Fi was lost or the session failed at [nowMs], the dash last heard [heardAgoMs] before (null: not known). The first of a gap counts. */
    @Synchronized
    fun lost(nowMs: Long, heardAgoMs: Long?) {
        if (!everStreamed || lostAtMs != 0L || stoppedOnPurpose) return
        lostAtMs = (nowMs - (heardAgoMs ?: 0L)).coerceAtLeast(1L)
    }

    /** The dash's first packet of a session, at [nowMs], said it had been on for [ageSeconds]; the last one before the stream is the one kept. */
    @Synchronized
    fun dashAge(nowMs: Long, ageSeconds: Int) {
        if (lostAtMs != 0L) dashOnAtMs = nowMs - ageSeconds * MS_PER_S
    }

    /** The stream starts at [nowMs]: the line for the gap it ends, or null for the first stream of a projection or one that was never interrupted. */
    @Synchronized
    fun streaming(nowMs: Long): String? {
        val lostAt = lostAtMs
        val onAt = dashOnAtMs
        everStreamed = true
        lostAtMs = 0L
        dashOnAtMs = null
        if (lostAt == 0L) return null
        val total = (nowMs - lostAt).coerceAtLeast(0)
        closedMs += total
        val wraps = total >= WRAP_MS
        val withDash = when {
            onAt == null -> "unknown"
            onAt <= lostAt -> "${seconds(total)} (it stayed on)"
            else -> "${if (wraps) "at least " else ""}${seconds(nowMs - onAt)} (it came on ${seconds(onAt - lostAt)} into the loss)"
        }
        return "image back: ${seconds(total)} without it since the last dash packet before the loss; with the dash on: $withDash"
    }

    // The rider stopped the projection himself (his yes to the dash's "Exit navigation?"): there is no picture to lose until a new guidance opens it again.
    private var paused = false

    /**
     * The projection was stopped by the rider's exit from the navigation ([on]) or opened again by a new guidance: while it is stopped the dash shows its own screen
     * because the rider asked, so a link lost meanwhile opens no gap, and the stopped time is never "no image". A gap that was already open when he stopped it goes on
     * to be counted until the stream is back, as before.
     */
    @Synchronized
    fun pausedByRider(on: Boolean) {
        paused = on
    }

    // The projection is stopped on purpose, by the rider's exit from the navigation or by the dash's analog screen: no loss of the link opens a gap.
    private val stoppedOnPurpose: Boolean get() = paused || analog

    // The dash shows its analog screen and REau does not make the video ([com.reau.app.service.AnalogHold], a debug build's tool): the same as a stop the rider asked for.
    private var analog = false

    /** The dash's analog screen holds the video ([on]) or lets it go again: while it holds, a link lost opens no gap, and the stopped time is never "no image". */
    @Synchronized
    fun analogHold(on: Boolean) {
        analog = on
    }

    /** A new projection starts over. */
    @Synchronized
    fun forget() {
        paused = false
        analog = false
        closedMs = 0L
        everStreamed = false
        lostAtMs = 0L
        dashOnAtMs = null
    }

    private fun seconds(ms: Long) = String.format(Locale.US, "%.1f s", ms / MS_PER_S.toDouble())

    private companion object {
        const val MS_PER_S = 1_000L
        const val WRAP_MS = 256_000L
    }
}

/** The one clock of the process (one projection at a time; [DashHeard] is the same). */
internal object ImageGap {
    val clock = ImageGapClock()
}
