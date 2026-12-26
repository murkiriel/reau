package com.reau.app.card

import com.reau.app.card.motion.MotionLimits
import com.reau.app.card.motion.MotionProbe
import com.reau.app.dash.DashConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlin.math.roundToInt

/** What a choice being taken says and hears while a moving picture is converted ([WallpaperStore.import]). A still photo asks nothing of it. */
interface ImportWatch {
    /** The rider gave the choice up, or made another: the conversion stops at its next step. */
    val cancelled: Boolean get() = false

    /** What was chosen may be a moving picture: it has more time, and its progress is worth showing. */
    fun moving() = Unit

    /** How far the conversion is, 0 to 100. */
    fun progress(percent: Int) = Unit

    companion object {
        val NONE: ImportWatch = object : ImportWatch {}
    }
}

/**
 * The one conversion of a moving picture the screen shows: how far it is ([percent], null when none) and the way to give it up ([cancel]). A new choice gives up the one before. Kept here and not
 * in the screen, so a screen made again shows it.
 */
object WallpaperConversion {
    private val lock = Any()
    private var latest: Ticket? = null
    private val shown = MutableStateFlow<Int?>(null)

    val percent: StateFlow<Int?> get() = shown

    class Ticket : ImportWatch {
        @Volatile override var cancelled = false
            internal set

        /** Whether what this choice took may move: only then does giving it up throw it away. */
        @Volatile var moved = false
            private set

        override fun moving() {
            moved = true
            show(this, 0)
        }

        override fun progress(percent: Int) = show(this, percent)

        /** The choice ended, by whatever way. */
        fun end() = over(this)
    }

    fun begin(): Ticket = synchronized(lock) {
        latest?.cancelled = true
        shown.value = null
        Ticket().also { latest = it }
    }

    fun cancel() = synchronized(lock) {
        latest?.cancelled = true
        shown.value = null
    }

    private fun show(ticket: Ticket, percent: Int) = synchronized(lock) {
        if (latest === ticket && !ticket.cancelled) shown.value = percent.coerceIn(0, FULL)
    }

    private fun over(ticket: Ticket) = synchronized(lock) {
        if (latest === ticket) shown.value = null
    }

    private const val FULL = 100
}

/** A moving picture of the gallery's folder [id] that waits for the rider to choose its piece and framing ([WallpaperStore.stagedFile]). */
data class PendingCut(val id: String, val probe: MotionProbe)

/**
 * The one moving picture waiting for its cut: the wallpaper's screen shows the cut while there is one. Kept here and not in the screen, so a turned screen or an app left for a while finds it;
 * a process that dies loses it, and its folder goes with the gallery's next sweep.
 */
object WallpaperCutting {
    private val shown = MutableStateFlow<PendingCut?>(null)

    val pending: StateFlow<PendingCut?> get() = shown

    /** [next] waits now; the one that waited before, whose folder the caller discards, or null. */
    fun offer(next: PendingCut): PendingCut? = shown.getAndUpdate { next }

    /** [cut] waits no more; false when it already did not (given up, or another in its place). */
    fun close(cut: PendingCut): Boolean = shown.compareAndSet(cut, null)

    /** Nothing waits from here on; what did, or null. */
    fun take(): PendingCut? = shown.getAndUpdate { null }
}

/** Whether what begins with [head] may be a moving picture, by its content alone: the formats that are only ever one still picture go the photo's way, untouched. */
object MotionSniff {
    /** The bytes looked at. */
    const val HEAD = 4096

    private val STILL_BRANDS = setOf("heic", "heix", "heim", "heis", "mif1", "miaf", "avif", "MiHE", "MiHB")

    // WebP says in its extended header whether it moves.
    private const val WEBP_FLAGS_AT = 20
    private const val WEBP_ANIMATION = 0x02

    fun mayMove(head: ByteArray): Boolean {
        fun at(offset: Int, mark: String) = head.size >= offset + mark.length && mark.indices.all { head[offset + it] == mark[it].code.toByte() }
        return when {
            head.size < 4 -> false
            // JPEG, BMP and TIFF (the camera's raw files among them).
            at(0, "\u00FF\u00D8\u00FF") || at(0, "BM") || at(0, "II*\u0000") || at(0, "MM\u0000*") -> false
            // A PNG moves only with an animation control chunk.
            at(0, "\u0089PNG") -> "acTL" in String(head, Charsets.ISO_8859_1)
            at(0, "RIFF") && at(8, "WEBP") -> at(12, "VP8X") && head.size > WEBP_FLAGS_AT && head[WEBP_FLAGS_AT].toInt() and WEBP_ANIMATION != 0
            at(4, "ftyp") -> head.size < 12 || String(head, 8, 4, Charsets.ISO_8859_1) !in STILL_BRANDS
            // GIF, Matroska, AVI and everything else: the reader says whether it moves.
            else -> true
        }
    }
}

/** The pace a moving wallpaper asks of the video to the dash, from the time between its pictures. */
object MotionPace {
    /** The pictures a second of a pack [frameMs] apart, as a pace of the stream (even, not under its floor) and never over [MotionLimits.FPS]. */
    fun of(frameMs: Int): Int {
        val rate = (MS_PER_SECOND / frameMs.coerceAtLeast(1)).roundToInt()
        return DashConfig.snapStreamFps(rate + rate % DashConfig.STREAM_FPS_STEP).coerceAtMost(MotionLimits.FPS)
    }

    private const val MS_PER_SECOND = 1000.0
}
