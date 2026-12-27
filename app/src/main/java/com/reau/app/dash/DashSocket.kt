// Every control packet in and out, and every failed or held-back send, is counted in [stats]; with the detailed log
// on, each one goes to it ([DashDump], the route card's text and the key exchange left out). The control and video
// sockets carry a DSCP mark ([TOS_CONTROL], [TOS_VIDEO]) in every build (a debug build left them unmarked until 20/11/2026).
package com.reau.app.dash

import android.util.Log
import com.reau.app.dash.protocol.K1GPacket
import com.reau.app.data.RideDiagnostics
import com.reau.app.util.Dbg
import com.reau.app.util.MonotonicClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * UDP sockets for the dash, matching better-dash exactly:
 *   TX  – bound to :2000, SO_BROADCAST, sends to 192.168.1.255:2000.
 *         The dash's own address is used for the control plane only under the trial [DashTrial.DIRECT_COMMANDS], and only once it has answered ([dashAnswered]).
 *   RX  – bound to :2002. Must be open BEFORE the first TX packet, both to
 *         catch the early pubkey reply and because unanswered dash→phone
 *         packets generate ICMP port-unreachable, which confuses the dash's
 *         protocol state machine.
 *   RTP – ephemeral, sends H.264 to 192.168.1.1:5000.
 *
 * Under the trial [DashTrial.TEST_DASH], and off the bike's network only, both destinations are the address of a test phone instead ([TestDash]).
 *
 * Every control packet gets the rolling K1G seq byte patched on send.
 *
 * With a [network] the three sockets are bound to it, and a socket bound to a network that is gone may not stop sending: the control packets are broadcasts, and
 * in the ride of 05/12/2026 they went on leaving for 3.4 s, by the phone's other Wi-Fi, after the dash's network was lost (the video, to a unicast address, kept failing). So the
 * session tells the socket when that network is lost ([networkLost]) and from then on it sends nothing: every packet is dropped, none waits and none takes another way out.
 */
@Suppress("TooManyFunctions") // the three sockets of the dash: sends, receive, close and the tests' views
class DashSocket(
    private val network: android.net.Network? = null,
    // WHERE control packets/RTP are sent, injectable for a
    // test to point at a fake dash instead of the real K1G broadcast/unicast addresses — the bind
    // ports below (CTRL_PORT for TX, RX_PORT for RX) are NEVER injected, they stay the real,
    // fixed protocol ports the dash expects the phone to use, on loopback exactly like on the real
    // subnet. Defaults reproduce today's exact hardcoded destinations — every real caller (nobody
    // passes these two) is byte-for-byte unaffected; see DashSocketTest's golden checks.
    private val ctrlDest: InetSocketAddress = InetSocketAddress(InetAddress.getByName(BROADCAST), CTRL_PORT),
    private val rtpDest: InetSocketAddress = InetSocketAddress(InetAddress.getByName(DASH_IP), RTP_PORT),
    // The phone's own address on the dash's network, for the one try REau makes when Android refuses to bind a socket to that network
    // ([LocalAddressRetry]): the control and video sockets are bound to it, not to the network (the receive socket stays on every address). Null (every other caller): the sockets are exactly what they were.
    private val localAddress: InetAddress? = null,
    // The pacer ([SendPacer], 25/11/2026): no two packets to the dash (RTP and commands together) leave less than 2 ms apart, in every build and for every caller. A test gives one
    // with a clock and a wait of its own.
    internal val pacer: SendPacer = SendPacer(),
    // Where the control packets go under [DashTrial.DIRECT_COMMANDS]: the dash's own address, the one the video already goes to, on the control port.
    private val directDest: InetSocketAddress = InetSocketAddress(rtpDest.address, ctrlDest.port),
) : AutoCloseable {
    companion object {
        const val DASH_IP    = "192.168.1.1"
        const val BROADCAST  = "192.168.1.255"
        const val CTRL_PORT  = 2000
        const val RX_PORT    = 2002
        const val RTP_PORT   = 5000

        /** How many of these sockets are open in this process, and when the last one was closed: [ownMayHoldPort]'s knowledge of REau's own link. */
        private val openNow = AtomicInteger()
        @Volatile private var lastClosedMs = 0L

        /** How long after the last close REau's own link may still hold the dash's port: the thread that was reading from it leaves its receive a moment later. */
        const val OWN_GRACE_MS = 3_000L

        /**
         * Whether the dash's port may be held by REau itself: a link of ours is open, or was closed a moment ago ([graceMs]) and its socket may not be let go of yet (a
         * thread blocked in the receive keeps it until it leaves: 0.1 to 0.2 s after a Desligar, in the report of 02/12/2026). What [DashPorts] asks before it says
         * "another app".
         */
        fun ownMayHoldPort(
            open: Int = openNow.get(), lastClosed: Long = lastClosedMs, now: Long = MonotonicClock.nowMs(), graceMs: Long = OWN_GRACE_MS,
        ): Boolean = open > 0 || (lastClosed != 0L && now - lastClosed < graceMs)

        /**
         * What the log says of REau's own sockets when it tells that its own link may hold the port: how many are open now and how long ago the last one closed, so
         * a count that never goes back to zero (a socket opened and never closed) shows in the log.
         */
        fun ownHoldNote(open: Int = openNow.get(), lastClosed: Long = lastClosedMs, now: Long = MonotonicClock.nowMs()): String =
            "dash sockets open now: $open, " + if (lastClosed == 0L) "none closed yet" else "last closed ${now - lastClosed} ms ago"
        private const val BUF             = 65535
        private const val RECV_TIMEOUT_MS = 500
        private const val TAG             = "DashSocket"
        private const val NS_PER_MS       = 1_000_000L
        // While the Wi-Fi is down every send fails (ENETUNREACH), and a ride's outage is tens of thousands
        // of them. Once a channel has failed this many sends in a row, most calls no longer hit the socket
        // (nor write the hex log): one in every [PROBE_EVERY] still does, and the first that succeeds ends
        // the suppression. The socket does this on its own; DashWifiManager and DashSession are not told.
        private const val SUPPRESS_AFTER_STREAK = 5
        private const val PROBE_EVERY = 20

        // The IP header's DSCP (DSCP/WMM), which the
        // Wi-Fi driver turns into a WMM queue. Control packets (button acks, heartbeats) as CS6 (48, the voice
        // queue), the video as AF41 (34, the video queue), so a button ack never waits behind a keyframe. Not EF
        // (46): Linux's older mapping takes the top three bits as the user priority, so EF lands on 5, the video
        // queue like AF41; CS6 lands on 6, the voice queue, under both that and RFC 8325. A radio that ignores the
        // mark sends everything as before.
        internal const val TOS_CONTROL = 48 shl 2
        internal const val TOS_VIDEO = 34 shl 2

        /**
         * The socket of a session on [network], the dash's own. With no network there is nothing to bind to and a socket opened anyway would send through the phone's
         * default network (the phone's cell, or the Wi-Fi of a home), so there is none: the session fails and tries again. What every real caller opens its sockets with.
         */
        internal fun onNetwork(network: android.net.Network?, routes: (android.net.Network?) -> TestDash.Routes?): DashSocket {
            requireNotNull(network) { "no network of the dash to bind the sockets to" }
            return open(network, network, null, routes)
        }

        /** The sockets on the phone's own address [local] on [network], not bound to it ([LocalAddressRetry]). */
        internal fun onLocalAddress(local: InetAddress, network: android.net.Network?, routes: (android.net.Network?) -> TestDash.Routes?): DashSocket =
            open(null, network, local, routes)

        /** The destinations are chosen here, once per link: a change of the trial counts from the next one. Off, Android is not asked anything. */
        private fun open(
            bindTo: android.net.Network?, of: android.net.Network?, local: InetAddress?, routes: (android.net.Network?) -> TestDash.Routes?,
        ): DashSocket {
            val on = DashTrials.on(DashTrial.TEST_DASH)
            val read = if (on) routes(of) else null
            val choice = TestDash.choose(on, read, local)
            val socket = when (choice) {
                is TestDash.Choice.Usual -> DashSocket(bindTo, localAddress = local)
                is TestDash.Choice.Phone -> DashSocket(
                    bindTo, ctrlDest = InetSocketAddress(choice.dash, CTRL_PORT), rtpDest = InetSocketAddress(choice.dash, RTP_PORT), localAddress = local,
                )
            }
            // Told once the sockets are open: a link whose bind is refused says nothing, the one that takes its place does.
            TestDash.line(choice)?.let { RideDiagnostics.log("dash", it) }
            return socket
        }

        /** Marks [socket] with [tos]; false (and the socket as it was) where the system refuses. */
        internal fun mark(socket: DatagramSocket, tos: Int): Boolean =
            runCatching { socket.trafficClass = tos }.isSuccess

        /** Lines about a send made on the main thread, per socket: a caller's bug repeats at every send, and one warning says it. */
        private const val MAIN_THREAD_WARNINGS = 3

        /**
         * True for the exception Android throws when a socket is used on the main thread. By class name, as the log writes it
         * ([NetworkBlock.describe]); it says nothing about the link, so [sendFailed] keeps it out of the streak that suppresses sends.
         */
        internal fun isMainThreadViolation(e: Throwable): Boolean = e.javaClass.simpleName == "NetworkOnMainThreadException"
    }

    private val txSocket:  DatagramSocket
    private val rxSocket:  DatagramSocket
    private val rtpSocket: DatagramSocket

    private val seq = AtomicInteger(0)

    /**
     * The network the sockets were opened on (the one a loss is compared with, [boundTo]); the session sets it again for a socket made through the phone's own address,
     * which is not bound to the network but is of it. Any object that is a network's name: a test gives a number.
     */
    @Volatile internal var openedOn: Any? = network

    /** Whether this link was opened on [lost]: only then does that network's loss silence it. Never for a link with no network, never for another network. */
    fun boundTo(lost: Any?): Boolean = lost != null && openedOn == lost

    /** The network the sockets are bound to is gone ([networkLost]): nothing is sent from then on. */
    @Volatile private var networkGone = false

    /** What was dropped for it, control packets and video packets, for the line at the close. */
    private val droppedControl = AtomicInteger()
    private val droppedVideo = AtomicInteger()

    /** Taken from the number of a command to the end of its send ([wire]): the numbers leave in the order they were taken. Nothing else is done under it. */
    private val sendLock = Any()

    /** Whether the trial [DashTrial.DIRECT_COMMANDS] was on when this link was opened: a change of it counts from the next link. */
    private val directAsked = DashTrials.on(DashTrial.DIRECT_COMMANDS)

    /** Whether the commands go to [directDest] now; written under [sendLock] once the link sends, so the packet and its destination go together. */
    @Volatile private var direct = false

    /** A direct send failed on this link: the commands go as always until it ends. */
    @Volatile private var directFailed = false
    private val sentDirect = AtomicInteger()

    /**
     * The dash has answered on this link (it confirmed the session's key): with the trial on, the commands go to its own address from here on. The greeting and the
     * key, before it, always go as ever, so the trial never keeps a dash from answering.
     */
    fun dashAnswered() {
        if (!directAsked || directFailed || direct) return
        direct = true
        val to = directDest.address.hostAddress
        RideDiagnostics.log("dash", "direct commands: from now on they go to the dash's own address $to, not to the whole network")
    }

    /** Test-only: called right after a command takes its number and before it is sent, under [sendLock] (null in the app), to hold a send there. */
    @Volatile internal var testOnlyAfterSeq: (() -> Unit)? = null

    /** Where every control packet in and out is counted; null counts nothing. */
    @Volatile var stats: DashStats? = null
    // Send failures logged only at streak start/recovery (not per-packet -- these run at up to
    // 4 Hz, logging every one would spam a ride log into uselessness). A sustained streak here is
    // the direct explanation for "video froze/disappeared mid-ride" that the RX watchdog only
    // catches indirectly (once the dash stops acking, after its own timeout).
    // The control channel is sent on from several threads (the session, the heartbeat, the joystick's answers): its bookkeeping is
    // changed under [txLock] (short sections, no I/O and no log inside), and its flag is volatile for the cheap read before it.
    private val txLock = Any()
    private var txFailStreak = 0
    private var rtpFailStreak = 0
    @Volatile private var txSuppressed = false
    private var txProbeCounter = 0
    private val mainThreadWarnings = AtomicInteger()
    private var txSuppressedTotal = 0
    private var rtpSuppressed = false
    private var rtpProbeCounter = 0
    private var rtpSuppressedTotal = 0

    /** Whether [close] has been called: [ownMayHoldPort] counts a close once. */
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    /** How long the video has been failing at every send ([RtpStall]); the session's 1 Hz watch reads it. */
    internal val rtpStall = RtpStall()

    init {
        var tx:  DatagramSocket? = null
        var rx:  DatagramSocket? = null
        var rtp: DatagramSocket? = null
        @Suppress("TooGenericExceptionCaught") // closes what was opened, then rethrows
        try {
            // Each socket is in its variable before it is set up: a bind Android refuses is then closed below, not left open to the garbage collector at every try (23/12/2026).
            tx = DatagramSocket(null)
            tx.let {
                it.reuseAddress = true
                it.broadcast = true
                it.bind(localAddress?.let { ip -> InetSocketAddress(ip, CTRL_PORT) } ?: InetSocketAddress(CTRL_PORT))
                network?.bindSocket(it)
            }
            rx = DatagramSocket(null)
            rx.let {
                it.reuseAddress = true
                it.soTimeout = RECV_TIMEOUT_MS
                // On every address, with the local address too (25/11/2026): a socket bound to the phone's unicast address does not receive a datagram sent to the
                // broadcast address, and the dash's replies may come that way (its own control packets go to the broadcast address). Control and video stay on the local address.
                it.bind(InetSocketAddress(RX_PORT))
                network?.bindSocket(it)
            }
            rtp = (localAddress?.let { ip -> DatagramSocket(InetSocketAddress(ip, 0)) } ?: DatagramSocket())
            network?.bindSocket(rtp)
            val marked = "control CS6=${mark(tx, TOS_CONTROL)} video AF41=${mark(rtp, TOS_VIDEO)}"
            Log.i(TAG, "Sockets open — TX :$CTRL_PORT→${ctrlDest.address.hostAddress}:${ctrlDest.port}, " +
                "RX :$RX_PORT, RTP→${rtpDest.address.hostAddress}:${rtpDest.port}, DSCP $marked")
            com.reau.app.data.RideDiagnostics.log("dash", "sockets marked for Wi-Fi priority: $marked")
            com.reau.app.data.RideDiagnostics.log("dash", pacingLine())
            txSocket  = tx
            rxSocket  = rx
            rtpSocket = rtp
            openNow.incrementAndGet()
        } catch (e: Exception) {
            tx?.close(); rx?.close(); rtp?.close()
            throw e
        }
    }

    /** Send a K1G control packet (seq patched here, like K1GTx in the reference); true when it reached the wire (false: suppressed, or the send failed and was counted and logged). */
    fun send(data: ByteArray): Boolean {
        val pkt = wire(data) ?: return false
        afterWire(pkt)
        return true
    }

    /**
     * Sends [packets] one after another with nothing between them but the wire: the statistics and the logs of all of them come after the
     * last. For the answer to a button, where every millisecond before the ring changes is seen by the rider (the log's lock is shared with
     * the video and Android Auto threads, which write all the time). True when every one of them reached the wire.
     */
    fun sendBatch(packets: List<ByteArray>): Boolean {
        val wired = packets.mapNotNull(::wire)
        wired.forEach(::afterWire)
        return wired.size == packets.size
    }

    /** What the session's first lines say about the pacing of the packets: the gap. */
    private fun pacingLine() = "packet pacing on: at least ${SendPacer.GAP_NS / NS_PER_MS} ms between any two packets (video and commands)"

    /** The packet on the wire, or null when it was not sent (the link is suppressed, or the send failed: counted and logged here). */
    // A failed send is counted and logged (the link may be down); each way out of a send that did not go has its own line.
    @Suppress("TooGenericExceptionCaught", "ReturnCount")
    private fun wire(data: ByteArray): ByteArray? {
        if (networkGone) return droppedForNetwork()
        if (txSuppressed && heldBack()) {
            stats?.sendFailed()
            return null
        }
        // Every PROBE_EVERY-th call of a suppressed link falls through and actually hits the socket, so a
        // recovered link is detected on its own instead of staying suppressed forever.
        // Before the send and in no lock: the pacer's timeline is shared with the video, and each caller waits alone for its own slot (25/11/2026). The black box
        // note comes after the send ([wire]'s end), so what it notes is the moment of the send, after this wait. The rolling seq is taken AFTER the wait, so the
        // packets leave in the order of their seq (taken before, a command that waited its 2 ms let a later one, with the next seq, leave first).
        pacer.pace()
        // The number and the datagram go together, under [sendLock] (01/12/2026): measured in the dash's behaviour, a command that comes out of the order of its number is dropped, so two threads must not take
        // n and n+1 and then leave in the other order (a thread descheduled, or a slow send, between the two lines; with the pacing off nothing else keeps them apart). The lock holds
        // only these lines: no wait of the pacer, no log, no statistics (those stay outside, as before), and the video is another socket and takes none of it.
        // UDP fire-and-forget: a dropped/unreachable link (ENETUNREACH, EBADF) must never crash the app — the session will fail and reconnect.
        var failure: Exception? = null
        val pkt = synchronized(sendLock) {
            val numbered = K1GPacket.patchSeq(data, seq.getAndIncrement())
            testOnlyAfterSeq?.invoke()
            // Once more, as near the send as it goes: a loss that came while the packet waited for its turn.
            if (networkGone) return droppedForNetwork()
            try {
                if (direct) sendDirect(numbered) else sendTo(numbered, ctrlDest)
            } catch (e: Exception) {
                failure = e
            }
            numbered
        }
        if (directFailed) tellDirectFailed()
        failure?.let {
            sendFailed(it)
            return null
        }
        stats?.blackBox?.command(pkt) // the flight recorder, after the send and outside its try: a note must never be taken for a failed send
        return pkt
    }

    private fun sendTo(packet: ByteArray, dest: InetSocketAddress) = txSocket.send(DatagramPacket(packet, packet.size, dest.address, dest.port))

    /**
     * One command to the dash's own address. A send that fails there ends the trial for this link and the same packet goes as always, so nothing is lost to it; what
     * the usual way also fails at is thrown, and counted as ever.
     */
    @Suppress("TooGenericExceptionCaught") // whatever the direct send throws, the usual way is tried
    private fun sendDirect(packet: ByteArray) {
        try {
            sendTo(packet, directDest)
            sentDirect.incrementAndGet()
        } catch (e: Exception) {
            if (isMainThreadViolation(e)) throw e
            direct = false
            directFailed = true
            directFailure.set(NetworkBlock.describe(e))
            sendTo(packet, ctrlDest)
        }
    }

    /** The failure that ended the direct commands of this link, until it is told. */
    private val directFailure = java.util.concurrent.atomic.AtomicReference<String?>()

    /** The line of the log for a direct send that failed, once, out of [sendLock]. */
    private fun tellDirectFailed() {
        val why = directFailure.getAndSet(null) ?: return
        RideDiagnostics.warn("dash", "direct commands failed ($why): the commands go to the whole network again until this link ends")
    }

    /**
     * The network the sockets were bound to is gone (the Wi-Fi manager lost it): this socket sends nothing more, control or video, and a probe of the suppression is no
     * exception, because a probe that works is exactly the packet that left by another network. The session is lost with it and the next one opens new sockets. Any thread;
     * said once in the ride log.
     */
    fun networkLost() {
        if (networkGone) return
        networkGone = true
        com.reau.app.data.RideDiagnostics.warn(
            "dash",
            "the network of the dash's Wi-Fi is gone: this link sends nothing more (neither commands nor video); the next one opens on the new network",
        )
    }

    /** A control packet dropped because the network is gone: counted as a send that did not go; always null, the answer of [wire]. */
    private fun droppedForNetwork(): ByteArray? {
        droppedControl.incrementAndGet()
        stats?.sendFailed()
        return null
    }

    /** True when this call of a suppressed link is not the probe and is not sent; the counters move together, under the lock. */
    private fun heldBack(): Boolean = synchronized(txLock) {
        if (!txSuppressed) return@synchronized false
        txProbeCounter++
        val held = txProbeCounter % PROBE_EVERY != 0
        if (held) txSuppressedTotal++
        held
    }

    private fun sendFailed(e: Exception) {
        if (isMainThreadViolation(e)) {
            mainThreadViolation(e)
            return
        }
        Log.w(TAG, "TX send failed (link down?): ${e.message}")
        stats?.sendFailed()
        val first: Boolean
        val crossed: Int?
        synchronized(txLock) {
            first = txFailStreak == 0
            txFailStreak++
            crossed = txFailStreak.takeIf { !txSuppressed && it >= SUPPRESS_AFTER_STREAK }?.also { txSuppressed = true }
        }
        if (first) {
            // Class name, not just message: some socket exceptions (seen in use) carry a null message, logging an unhelpful bare
            // "null" with no clue which OS error actually fired.
            com.reau.app.data.RideDiagnostics.warn("dash", "TX send failing (link down?): ${NetworkBlock.describe(e)}")
        }
        if (crossed != null) {
            RideDiagnostics.warn("dash", "TX link appears down after $crossed failures — suppressing sends, probing every $PROBE_EVERY")
        }
    }

    /**
     * A send made on the main thread is the caller's bug, not a dead link: counted as a failed send, but left out of [txFailStreak] (five
     * of them would silence the control channel with the Wi-Fi fine) and accused in the log, a few times only.
     */
    private fun mainThreadViolation(e: Exception) {
        Log.e(TAG, "TX send on the main thread (programming bug, not the link): ${e.message}")
        stats?.sendFailed()
        if (mainThreadWarnings.incrementAndGet() <= MAIN_THREAD_WARNINGS) {
            RideDiagnostics.warn(
                "dash",
                "TX send refused: ${NetworkBlock.describe(e)} (the caller was the main thread, a programming bug, not the link); " +
                    "nothing was sent, not counted toward suppression",
            )
        }
    }

    /** What follows a packet that went out: the statistics, the detailed log (no packet bytes to logcat: in hex they would carry the song and the caller) and the recovery lines. */
    private fun afterWire(pkt: ByteArray) {
        stats?.sent(pkt)
        com.reau.app.data.DetailedLog.offer("dash") { "tx " + DashDump.outgoing(pkt) }
        val failures: Int
        val resumedAfter: Int?
        synchronized(txLock) {
            failures = txFailStreak
            txFailStreak = 0
            resumedAfter = txSuppressedTotal.takeIf { txSuppressed }
            if (txSuppressed) {
                txSuppressed = false
                txProbeCounter = 0
                txSuppressedTotal = 0
            }
        }
        if (failures > 0) {
            Dbg.i(TAG) { "TX send recovered after $failures failures" }
            com.reau.app.data.RideDiagnostics.log("dash", "TX send recovered after $failures failures")
        }
        if (resumedAfter != null) {
            Dbg.i(TAG) { "TX link recovered — resuming normal sends (suppressed $resumedAfter in between)" }
            com.reau.app.data.RideDiagnostics.log("dash", "TX link recovered — resumed after suppressing $resumedAfter sends")
        }
    }

    fun sendRtp(data: ByteArray) = sendRtp(data, 0L)

    /**
     * A packet of the video; [extraGapNs] is the wait a packet of a big frame has on top of the pacer's gap ([com.reau.app.dash.video.BigFrames]): it goes into the pacer's slot, so the
     * gap to the packet before really is the sum. Nothing extra with the network gone or the video suppressed (those packets are not sent, or only a probe is), and 0 is exactly the send of always.
     */
    @Suppress("TooGenericExceptionCaught") // a failed send is counted and logged; the link may be down
    fun sendRtp(data: ByteArray, extraGapNs: Long) {
        if (networkGone) {
            droppedVideo.incrementAndGet()
            return
        }
        if (rtpSuppressed) {
            rtpProbeCounter++
            if (rtpProbeCounter % PROBE_EVERY != 0) { rtpSuppressedTotal++; return }
        }
        try {
            // The same timeline as the commands' ([wire]): the two sockets leave through one radio, so 2 ms between any two packets (25/11/2026). Before the black box's clock
            // is read, so the wait is not counted as the send call's duration and the time noted is the send's.
            pacer.pace(if (rtpSuppressed) 0L else extraGapNs)
            // Once more, after the wait for the slot: a loss that came while the packet waited for its turn.
            if (networkGone) {
                droppedVideo.incrementAndGet()
                return
            }
            val box = stats?.blackBox
            val startUs = box?.nowUs() ?: 0L
            val sendStartNs = System.nanoTime()
            try {
                rtpSocket.send(DatagramPacket(data, data.size, rtpDest.address, rtpDest.port))
            } finally {
                RtpSendTime.note(System.nanoTime() - sendStartNs)
            }
            box?.rtp(data, startUs)
            stats?.sendTail?.rtp(data.size)
            rtpStall.sent()
            if (rtpFailStreak > 0) {
                com.reau.app.data.RideDiagnostics.log("dash", "RTP send recovered after $rtpFailStreak failures")
                rtpFailStreak = 0
            }
            if (rtpSuppressed) {
                com.reau.app.data.RideDiagnostics.log("dash", "RTP link recovered — resumed after suppressing $rtpSuppressedTotal sends")
                rtpSuppressed = false; rtpProbeCounter = 0; rtpSuppressedTotal = 0
            }
        } catch (e: Exception) {
            rtpSendFailed(e, MonotonicClock.nowMs())
        }
    }

    /** A video send failed at [nowMs]: logged at the start of the run, suppressed after [SUPPRESS_AFTER_STREAK] in a row, and told to [rtpStall]. */
    private fun rtpSendFailed(e: Exception, nowMs: Long) {
        Log.d(TAG, "RTP send failed (link down?): ${e.message}")
        if (rtpFailStreak == 0) {
            com.reau.app.data.RideDiagnostics.warn("dash", "RTP send failing (link down?): ${NetworkBlock.describe(e)}")
        }
        rtpFailStreak++
        if (!rtpSuppressed && rtpFailStreak >= SUPPRESS_AFTER_STREAK) {
            rtpSuppressed = true
            RideDiagnostics.warn("dash", "RTP link appears down after $rtpFailStreak failures — suppressing sends, probing every $PROBE_EVERY")
        }
        rtpStall.failed(nowMs, rtpSuppressed)
    }

    /** When the last packet came off the socket ([System.nanoTime]), before anything is logged: what the answer to a button is timed from. */
    @Volatile var arrivedNs: Long = 0L
        private set

    // One 64 KB buffer for every receive (it was one per call, and the loop calls at every packet or every
    // RECV_TIMEOUT_MS of silence: 130 to 400 KB/s of garbage). Only the receive loop may call [receiveBlocking].
    private val rxBuffer = ByteArray(BUF)
    private val rxPacket = DatagramPacket(rxBuffer, BUF)

    // Packets from an address other than the dash's (where RTP goes): taken as ever, only noted in the ride log, once, and counted at the close.
    internal val dashAddress: InetAddress = rtpDest.address
    private val strays = StraySources(dashAddress.hostAddress.orEmpty())

    /**
     * Blocks up to RECV_TIMEOUT_MS; returns null on timeout. Throws on a genuine socket
     * error (closed/unreachable) — the caller's receive loop catches it and ends the
     * session instead of letting the exception crash the whole app. One caller at a time: the buffer is shared; what
     * comes back is the packet's own copy.
     */
    fun receiveBlocking(): ByteArray? {
        // A receive sets the packet's length to what arrived, and the DatagramSocket contract lets the next one cut a
        // message to that length: given back whole. (JDK 21 and Android's sockets keep the buffer's own length apart and
        // do not cut — DashSocketReceiveDeviceTest — but the contract does not promise it.)
        rxPacket.setData(rxBuffer, 0, BUF)
        return try {
            rxSocket.receive(rxPacket)
            arrivedNs = System.nanoTime()
            val from = rxPacket.address
            if (from != null && from != dashAddress) {
                strays.heard(from.hostAddress.orEmpty())?.let { com.reau.app.data.RideDiagnostics.log("dash", it) }
            }
            val bytes = rxBuffer.copyOf(rxPacket.length)
            com.reau.app.data.DetailedLog.offer("dash") { "rx " + DashDump.incoming(bytes) }
            bytes
        } catch (_: java.net.SocketTimeoutException) {
            null
        }
    }

    /** [receiveBlocking] off the caller's thread, for tests; the session's loop, already on IO, calls it directly. */
    suspend fun receive(): ByteArray? = withContext(Dispatchers.IO) { receiveBlocking() }

    /** Whether [networkLost] was told: this socket sends nothing and never will again. Any thread. */
    fun isSilenced(): Boolean = networkGone

    /** Test-only: whether [networkLost] was told. */
    internal fun testOnlyNetworkGone(): Boolean = isSilenced()

    /** Test-only: the buffer receives go into. */
    internal fun testOnlyRxBuffer(): ByteArray = rxPacket.data

    /** Test-only visibility into the link-suppression state — see [SUPPRESS_AFTER_STREAK]/[PROBE_EVERY]. */
    internal fun testOnlyTxSuppressed(): Boolean = txSuppressed
    internal fun testOnlyRtpSuppressed(): Boolean = rtpSuppressed
    /** Test-only: a send that failed with [e], as the socket's own failure would be handled by [wire]. */
    internal fun testOnlySendFailed(e: Exception) = sendFailed(e)
    internal fun testOnlyMainThreadWarnings(): Int = mainThreadWarnings.get()
    internal fun testOnlyTxFailStreak(): Int = synchronized(txLock) { txFailStreak }
    internal fun testOnlyTxSuppressedTotal(): Int = synchronized(txLock) { txSuppressedTotal }
    internal fun testOnlyTxProbeCounter(): Int = synchronized(txLock) { txProbeCounter }
    /** Test-only: runs [block] holding the control channel's bookkeeping lock, to see which paths wait for it. */
    internal fun <T> testOnlyUnderTxLock(block: () -> T): T = synchronized(txLock) { block() }
    internal fun testOnlyRtpSuppressedTotal(): Int = rtpSuppressedTotal

    /** Test-only: the RTP channel as after [SUPPRESS_AFTER_STREAK] failures, on a socket that can send (to see it come back). */
    internal fun testOnlySuppressRtp() {
        rtpFailStreak = SUPPRESS_AFTER_STREAK
        rtpSuppressed = true
    }
    /** Test-only: a video send that failed with [e] at [nowMs], as the socket's own failure is handled by [sendRtp]. */
    internal fun testOnlyRtpSendFailed(e: Exception, nowMs: Long = MonotonicClock.nowMs()) = rtpSendFailed(e, nowMs)
    internal fun testOnlyCtrlDest(): InetSocketAddress = ctrlDest
    internal fun testOnlyBoundTo(): List<InetAddress> = listOf(txSocket, rxSocket, rtpSocket).map { it.localAddress }
    internal fun testOnlyRtpDest(): InetSocketAddress = rtpDest
    internal fun testOnlyDirectDest(): InetSocketAddress = directDest

    override fun close() {
        Log.d(TAG, "Sockets closed")
        // Counted once, whoever closes it and however many times.
        if (closed.compareAndSet(false, true)) {
            openNow.decrementAndGet()
            lastClosedMs = MonotonicClock.nowMs()
            if (networkGone) {
                com.reau.app.data.RideDiagnostics.log(
                    "dash",
                    "after the dash's network was gone: ${droppedControl.get()} commands and ${droppedVideo.get()} video packets dropped, none sent",
                )
            }
            if (directAsked) {
                val end = if (directFailed) "failed and went back to the whole network" else "did not fail"
                RideDiagnostics.log("dash", "direct commands: ${sentDirect.get()} sent to the dash's own address on this link, the direct send $end")
            }
        }
        strays.summary()?.let { com.reau.app.data.RideDiagnostics.log("dash", it) }
        runCatching { txSocket.close() }
        runCatching { rxSocket.close() }
        runCatching { rtpSocket.close() }
    }
}

