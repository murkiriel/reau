package com.reau.app.trips

import com.reau.app.dash.DashSession
import com.reau.app.dash.video.KeyframeCap
import com.reau.app.data.LogFiles

/** The signs of [trip], each told once, with the offset from UTC that the trip's file ([reading]) has for its time. */
internal class TripSignBook(private val trip: TripEntry, private val reading: TripReading) {
    /** What is written this long after the trip's last point is of it too: REau ended by the phone, the dash lost. */
    val time = trip.id..trip.endMs + AFTER_MS
    val signs = ArrayList<TripSign>()

    /** Takes in a sign of the trip's time; one of the same kind this close to another is the same. */
    fun add(trouble: TripTrouble, atMs: Long, spot: LogFiles.Spot) {
        if (atMs !in time || signs.any { it.trouble == trouble && it.atMs - atMs in -SAME_MS..SAME_MS }) return
        val tMs = atMs - trip.id
        signs += TripSign(trouble, atMs, reading.offsetAt(tMs) ?: trip.startOffsetMin, spot, reading.points.getOrNull(reading.indexAt(tMs)))
    }

    /** Whether there is one of [trouble] at [atMs] or later. */
    fun hasSince(trouble: TripTrouble, atMs: Long): Boolean = signs.any { it.trouble == trouble && it.atMs >= atMs - SAME_MS }

    companion object {
        private const val AFTER_MS = 120_000L
        const val SAME_MS = 15_000L
    }
}

/**
 * Looks for what may call attention ([TripTrouble]) in the lines of the ride log, taken in one by one ([take]), one projection after the other ([endProjection]), and puts it in the [book]. [rodeOn] says whether the
 * bike rode on at a moment, for the lines that a bike being switched off brings about too.
 *
 * The words it looks for are the ones REau writes: TripSignsTest makes the lines with the code that writes them. The limits were chosen on the logs of real rides, so that a good one has no sign.
 */
internal class TripSigns(private val book: TripSignBook, private val rodeOn: (Long) -> Boolean) {
    private class Moment(val atMs: Long, val spot: LogFiles.Spot)

    private lateinit var now: Moment

    /** The last time the dash was lost, and whether it is still gone. */
    private var loss: Moment? = null
    private var gone = false

    /** Android Auto's session ended with nobody asking: why, the next lines may tell. */
    private var closed: Moment? = null

    /** Since when the signal is weak, and since when the picture has less quality; and when the last word of the signal was. */
    private var weak: Moment? = null
    private var weakSeenMs = 0L
    private var poor: Moment? = null

    private val rules: List<Pair<String, (String) -> Unit>> = listOf(
        "[wifi] W: link lost" to { lost(ago(it, "last dash packet ")) },
        "[error] E: RX watchdog: dash silent " to { lost(ago(it, "dash silent ")) },
        "[error] E: RTP watchdog: every video send failed " to { lost(ago(it, "last dash packet ")) },
        "[session] nav-mode kick sent — READY" to { gone = false },
        "[session] image back: " to ::imageBack,
        "[wifi] W: dash visible and refusing for " to { goneSince(loss?.atMs ?: now.atMs) },
        "[pod] state READY -> RETRY_WAIT" to { if (rodeOn(now.atMs)) tell(TripTrouble.POD_GONE) },
        "[session] dash spoke again after the video was held " to { tell(TripTrouble.DASH_MUTE, ago(it, "was held ")) },
        "[aa] [AA] AaReceiver: session ended (clean=false, userExit=false)" to { closed = now },
        "[aa] [AA] AaReceiver: the Android Auto session ended " to { closedByUsb() },
        "[aa] [AA] W: AaReceiver: Android Auto accepts the connection and does not answer" to { tell(TripTrouble.AUTO_NO_PICTURE) },
        "[aa] [AA] W: AaReceiver: the session is open and Android Auto has sent no picture" to { tell(TripTrouble.AUTO_NO_PICTURE) },
        "[aa] [AA] W: Decoder stall detected" to { tell(TripTrouble.PICTURE_STILL) },
        "[stream] W: output stalled " to { tell(TripTrouble.PICTURE_STILL, ago(it, "output stalled ")) },
        "[stream] keyframe cap: " to { poor = if (number(it, "idrcap=") < POOR_CAP) poor ?: now else null },
        "[stream] stream restart: " to { poor = null },
        "[stream] video loop stop " to { poor = null },
        "[stream] video fps " to ::signal,
        "[stream] thermal " to { if (number(it, "ceiling ") < number(it, " of ")) tell(TripTrouble.PHONE_HOT) },
        "[heat] W: battery at " to { tell(TripTrouble.PHONE_HOT) },
        "[error] E: the app crashed: " to { tell(TripTrouble.CRASHED) },
    )

    /** The line at [spot], written at [atMs], which says [text]. */
    fun take(atMs: Long, text: String, spot: LogFiles.Spot) {
        now = Moment(atMs, spot)
        rules.firstOrNull { text.startsWith(it.first) }?.second?.invoke(text)
        closed?.let {
            if (atMs - it.atMs > SETTLED_MS) {
                closed = null
                tell(TripTrouble.AUTO_CLOSED, it.atMs, it.spot)
            }
        }
        poor?.let { if (atMs - it.atMs >= POOR_MS) tell(TripTrouble.PICTURE_POOR, it.atMs, it.spot) }
    }

    /** No line of the projection is left: what it leaves open says nothing of the next one. */
    fun endProjection() {
        loss = null
        gone = false
        closed = null
        weak = null
        poor = null
    }

    /** The first line of a loss counts; the ones after it are of the same. */
    private fun lost(atMs: Long) {
        weak = null
        poor = null
        if (gone) return
        gone = true
        loss = Moment(atMs, now.spot)
        if (rodeOn(atMs)) tell(TripTrouble.DASH_GONE, atMs)
    }

    /** The line that REau writes when the picture is back says whether the dash had stayed on, by the dash's own count of the time since it began. */
    private fun imageBack(text: String) {
        if ("(it stayed on)" in text) goneSince(ago(text, "image back: "))
    }

    /** The dash is known to have been on while it was gone, lost at [atMs]: a sign, unless the ride has already given one of this loss. */
    private fun goneSince(atMs: Long) {
        if (book.hasSince(TripTrouble.DASH_GONE, atMs)) return
        tell(TripTrouble.DASH_GONE, atMs, loss?.takeIf { it.atMs - atMs in -TripSignBook.SAME_MS..TripSignBook.SAME_MS }?.spot)
    }

    private fun closedByUsb() {
        closed?.let { if (rodeOn(it.atMs)) tell(TripTrouble.AUTO_USB, it.atMs, it.spot) }
        closed = null
    }

    private fun signal(text: String) {
        val dbm = number(text, "wifi=")
        if (now.atMs - weakSeenMs > SIGNAL_EVERY_MS || dbm.isNaN() || !DashSession.weakLink(dbm.toInt())) weak = null
        weakSeenMs = now.atMs
        if (dbm.isNaN() || !DashSession.weakLink(dbm.toInt())) return
        val since = weak ?: now.also { weak = it }
        if (now.atMs - since.atMs >= WEAK_MS) tell(TripTrouble.WEAK_SIGNAL, since.atMs, since.spot)
    }

    private fun tell(trouble: TripTrouble, atMs: Long = now.atMs, spot: LogFiles.Spot? = null) = book.add(trouble, atMs, spot ?: now.spot)

    /** The line's own moment, less the seconds it says after [words]. */
    private fun ago(text: String, words: String): Long = now.atMs - (number(text, words).takeIf { !it.isNaN() } ?: 0.0).times(1_000).toLong()

    /** The number that [text] has right after [words]; NaN when it has none. */
    private fun number(text: String, words: String): Double =
        text.substringAfter(words, "").takeWhile { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull() ?: Double.NaN

    companion object {
        /** Why Android Auto's session ended is known by then, REau's own switch-off too. */
        const val SETTLED_MS = 3_000L

        /** The signal is weak, or the picture has less quality, for at least this long. */
        const val WEAK_MS = 60_000L
        const val POOR_MS = 60_000L

        /**
         * A share of the bitrate under this is a picture with less quality. A phone whose keyframes are always big rests at [KeyframeCap.SUSTAINED_FLOOR], which is no trouble; the line rounds
         * it to two digits, hence the hundredth less.
         */
        const val POOR_CAP = KeyframeCap.SUSTAINED_FLOOR - 0.01

        /** The line with the signal comes every 5 s; with none for longer than this, what it was in between is not known. */
        const val SIGNAL_EVERY_MS = 12_000L
    }
}
