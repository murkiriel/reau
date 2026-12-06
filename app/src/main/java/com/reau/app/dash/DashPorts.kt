package com.reau.app.dash

import com.reau.app.util.MonotonicClock
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketException

/**
 * Whether another app holds the dash's port.
 *
 * Another dash app may open UDP 2002 with address reuse on, like [DashSocket] does, so both could bind it at once
 * and the dash's packets would go to one or the other. A bind WITHOUT reuse fails while any socket holds the
 * port, whatever its options: that is the check. It holds the port only for the instant of the bind.
 */
object DashPorts {
    /** Where the dash answers the phone ([DashSocket.RX_PORT]). */
    const val DASH_RX_PORT = DashSocket.RX_PORT

    fun isFree(port: Int): Boolean = bindFailure(port) == null

    /**
     * Why a bind of [port] without address reuse fails: the exception's class and message (Android's message carries the errno, such as
     * `EADDRINUSE`), or null when it binds. The words are the system's own and name no one; they are for the ride log.
     */
    fun bindFailure(port: Int): String? = try {
        DatagramSocket(null).use {
            it.reuseAddress = false
            it.bind(InetSocketAddress(port))
        }
        null
    } catch (e: SocketException) {
        // A BindException (EADDRINUSE) is one; any other is a socket the dash session could not open either.
        "${e.javaClass.simpleName}: ${e.message}"
    }

    /** Who holds the dash's receive port, as far as REau can tell. */
    enum class PortState {
        /** Nobody: the dash can be tried. */
        FREE,

        /** Somebody holds it and REau's own link cannot be the one: another app. */
        TAKEN,

        /** Held, and REau's own link may be what holds it (open, or closed a moment ago and not let go yet): not "another app". */
        OWN,
    }

    /**
     * [isFree] of the dash's receive port, which decides, with the failure told through [say] (a line for the ride log) and the dash's send port
     * checked as well, for the log only: the answer is the receive port's alone. Told only when something fails, so a free port adds nothing.
     */
    fun receivePortFree(say: (String) -> Unit): Boolean = receivePortState(say) == PortState.FREE

    /**
     * The state of the dash's receive port. A port held while REau's own link may hold it ([ownMayHold]: a link open, or closed a moment ago and its socket not let
     * go of yet: a Ligar 0.1 to 0.2 s after a Desligar found it so, five times in the report of 02/12/2026) is waited for, up to [waitMs]: free within that is
     * [PortState.FREE] (the line says how long it took), still held is [PortState.OWN], never "another app". A port held when REau's own link cannot be the holder is
     * [PortState.TAKEN] at once, with the line it always had ([bind], [nowMs] and [sleep] are given in by the tests).
     */
    @Suppress("LongParameterList") // the bind, the clock and the sleep are the test's hands on this
    fun receivePortState(
        say: (String) -> Unit,
        ownMayHold: () -> Boolean = { DashSocket.ownMayHoldPort() },
        waitMs: Long = OWN_RELEASE_WAIT_MS,
        bind: (Int) -> String? = ::bindFailure,
        nowMs: () -> Long = MonotonicClock::nowMs,
        sleep: (Long) -> Unit = { Thread.sleep(it) },
        ownNote: () -> String = { DashSocket.ownHoldNote() },
    ): PortState {
        val rx = bind(DASH_RX_PORT) ?: return PortState.FREE
        val own = if (ownMayHold()) waitForOwnLink(rx, say, ownMayHold, waitMs, bind, nowMs, sleep, ownNote) else null
        return own ?: PortState.TAKEN.also {
            val tx = bind(DashSocket.CTRL_PORT)
            say("could not bind UDP $DASH_RX_PORT ($rx); UDP ${DashSocket.CTRL_PORT} " + (tx?.let { "fails too ($it)" } ?: "binds"))
        }
    }

    /**
     * The wait of [receivePortState]: [PortState.FREE] when the port frees up within [waitMs], [PortState.OWN] when it does not and REau's own link
     * may still hold it, else null.
     */
    @Suppress("LongParameterList") // the same hands as the caller's
    private fun waitForOwnLink(
        rx: String, say: (String) -> Unit, ownMayHold: () -> Boolean, waitMs: Long, bind: (Int) -> String?, nowMs: () -> Long, sleep: (Long) -> Unit,
        ownNote: () -> String,
    ): PortState? {
        val begun = nowMs()
        var freedAfter = -1L
        while (freedAfter < 0 && nowMs() - begun < waitMs) {
            sleep(OWN_RELEASE_STEP_MS)
            if (bind(DASH_RX_PORT) == null) freedAfter = nowMs() - begun
        }
        return when {
            freedAfter >= 0 -> PortState.FREE.also { say("UDP $DASH_RX_PORT was still held by REau's own last link: free after $freedAfter ms (${ownNote()})") }
            ownMayHold() -> PortState.OWN.also {
                say("UDP $DASH_RX_PORT ($rx) is still held after ${nowMs() - begun} ms, and REau's own link may be what holds it (${ownNote()})")
            }
            else -> null
        }
    }

    /** How long, at most, a port that REau's own link may hold is waited for, and how often it is looked at. */
    const val OWN_RELEASE_WAIT_MS = 2_000L
    private const val OWN_RELEASE_STEP_MS = 50L
}
