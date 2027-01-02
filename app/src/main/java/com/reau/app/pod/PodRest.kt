package com.reau.app.pod

/** What is known of a pod with nothing to be shown on it, beside the [PodState] its link is in ([PodSession.rest]). */
enum class PodRest {
    /** Not at rest: something is to be shown, or the link that is up was never lost with nothing to show. The [PodState] says all there is. */
    NONE,

    /** On its clock, as far as can be told: its link ended with nothing to show and it is looked for (not while the phone's Bluetooth is off), or the link is up again with nothing sent on it. */
    CLOCK,

    /** Looked for and not there (the ignition is off, or the bike is far), at rest or since it had something to show that is over. It goes on being looked for. */
    GONE,
}

/**
 * The link of a pod at rest, for [PodSession]. With nothing to show the pod ends its link and is back on its clock ([PodState.STANDBY]), and it can be found by a scan only in the 30 s or so that come after that, or after the
 * ignition. Switched off and on with nobody looking, it was lost until the next ignition and told as fine all the while. So it is looked for at rest too, and linked to again with nothing sent: it stays on its clock, the next
 * screen goes to it at once, and a pod that is not there is told so ([rest]).
 *
 * As light as can be: a scan of its own ([PodTransport.startQuietScan]), only while there is no link, in the windows of the search for a lost pod ([PodSession.SCAN_WINDOW_MS] on, [PodSession.SCAN_PAUSE_MS] off: any 30 s of
 * the pod's calls have 15 s of listening in them), as far apart as [room] says, and with no end, since an ignition can come at any time. A pod that was lost with something to show comes here from the other search once
 * that is over ([lost]).
 *
 * No clock, no lock and no thread of its own: [PodSession] calls it inside its lock, and with its own time.
 */
internal class PodRestSearch(
    private val transport: PodTransport,
    /** Told of every scan of the session, the ones of the other search too. */
    private val room: PodScanRoom,
    private val log: (String) -> Unit,
    /** [rest] is another one now. */
    private val tell: (PodRest) -> Unit,
) {
    @Volatile
    var rest: PodRest = PodRest.NONE
        private set(value) {
            if (field == value) return
            field = value
            tell(value)
        }

    /** When [tick] has something to do next: the end of the window that is open, or the start of the next one. [NEVER]: the pod is not being looked for. */
    var dueMs = NEVER
        private set

    private var scanning = false

    /** Since when there is no link, [NEVER] with one up, and the windows opened since then, with those of them in which nothing could be seen ([PodTransport.scanSees]). */
    private var downMs = NEVER
    private var windows = 0
    private var blind = 0

    /** When the last link became ready, and how many at rest, one after the other, ended within [SHORT_LINK_MS]. */
    private var upMs = NEVER
    private var shorts = 0

    /** The tries in a row that made no link of a pod that was found. */
    private var misses = 0

    val looking: Boolean get() = dueMs != NEVER

    /** The pause after a link that was ready ended: short, for the pod calls at once after one it ends, and longer with each short one in a row. */
    fun overMs(now: Long, cause: PodDropCause): Long {
        shorts = if (upMs != NEVER && now - upMs < SHORT_LINK_MS) shorts + 1 else 0
        return PodSession.retryDelayMs(cause, shorts)
    }

    /** The pause after a try that made no link, longer each time. */
    fun missedMs(cause: PodDropCause): Long = PodSession.retryDelayMs(cause, ++misses)

    /** No link and nothing to show: the next window opens at [atMs], or none does ([NEVER]: this pod is not looked for, or not before the phone's Bluetooth is on, and is told as on its clock). */
    fun wait(now: Long, atMs: Long) {
        scanning = false
        dueMs = atMs
        if (downMs == NEVER) {
            downMs = now
            windows = 0
            blind = 0
        }
        if (misses >= MAX_MISSES) gone("found and not linked to $misses times in a row") else if (rest == PodRest.NONE) rest = PodRest.CLOCK
    }

    /**
     * The pod has no link and no screen waits for one: what was to be shown is over, or there never was any. It is told as gone, unless it is at rest already, and looked for from here on ([wait]), or from when the
     * phone's Bluetooth is on.
     */
    fun lost() {
        if (rest == PodRest.NONE) gone("lost, and no screen waits for it")
    }

    fun tick(now: Long) {
        if (dueMs == NEVER || now < dueMs) return
        val left = room.leftMs(light = true)
        if (scanning) {
            val saw = transport.scanSees
            transport.stopScan()
            scanning = false
            dueMs = now + PodSession.SCAN_PAUSE_MS
            // A window in which nothing could be seen says nothing of the pod: it is told as it was.
            if (saw) {
                gone("not found in ${PodSession.SCAN_WINDOW_MS / MS_PER_S} s, switched off or far")
            } else if (++blind == 1) {
                log("pod: the light scan could not look for it (refused, or the phone's Location is off)")
            }
        } else if (left > 0L) {
            dueMs = now + left
        } else {
            scanning = true
            dueMs = now + PodSession.SCAN_WINDOW_MS
            if (++windows == 1) log("pod: nothing to show, looking for it with a light scan")
            room.taken()
            transport.startQuietScan()
        }
    }

    /** A scan found the pod; true when it was this search's, which is over then. */
    fun found(): Boolean {
        val mine = looking
        scanning = false
        dueMs = NEVER
        return mine
    }

    /** A link is ready. For a pod told as gone that is the end of the rest: the link is what there is to tell. */
    fun linked(now: Long) {
        if (rest == PodRest.GONE) {
            log("pod: back after ${(now - downMs) / MS_PER_S} s with nothing to show (light scans: $windows)")
            end()
        }
        upMs = now
        downMs = NEVER
        misses = 0
    }

    /** Ends the looking, with what is told of the pod as it is. */
    fun hold() {
        if (scanning) transport.stopScan()
        scanning = false
        dueMs = NEVER
    }

    /** Something is to be shown, or the session stopped: nothing is told of a pod at rest any more. */
    fun end() {
        hold()
        downMs = NEVER
        shorts = 0
        misses = 0
        rest = PodRest.NONE
    }

    private fun gone(why: String) {
        if (rest == PodRest.GONE) return
        log("pod: $why; still looked for, with nothing to show")
        rest = PodRest.GONE
    }

    companion object {
        const val NEVER = -1L

        /** A link at rest that ends within this is a short one: a pod that keeps doing that is linked to less and less often. */
        const val SHORT_LINK_MS = 30_000L

        /** This many tries with no link, and the pod is told as gone, though scans find it. */
        const val MAX_MISSES = 3
        private const val MS_PER_S = 1_000L
    }
}
