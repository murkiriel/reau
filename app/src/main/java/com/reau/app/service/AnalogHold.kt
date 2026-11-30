package com.reau.app.service

import com.reau.app.dash.PanelScreen

/**
 * The video to the dash while it shows its analog screen, a debug build's tool (the owner's decision of 29/11/2026; nothing of it acts in a release, which only writes the
 * line of the change). The dash's `09 07` says which screen it shows ([PanelScreen]): with the instruments alone ([PanelScreen.ANALOG], measured in the dash's behaviour) it does not
 * show the video, so REau stopped making it. Ride of 14/11/2026: 13 minutes of analog with the encoder running and the video going out for nothing.
 *
 * While the dash is analog ([holding]): the video loop is STOPPED (its encoder let go, nothing goes out; a stopped loop spends no encoder), and Android Auto's video focus is taken
 * away, so Android Auto stops drawing. The dash's session, its telemetry, the commands, the ring and the cards go on as always, and nothing that watches the picture counts the
 * pause as a fault (the callers: [com.reau.app.aa.StaleImage], [com.reau.app.aa.AaNudge], [com.reau.app.aa.VideoSilence], the first-ack watch, the gap of the picture). When the dash
 * is digital again ([PanelScreen.DIGITAL]), or its connection begins over, or the switch goes off, the focus is given back and a NEW loop is started: a new stream, which opens with SPS, PPS
 * and a keyframe before any other frame, at the same size and format as ever (the dash freezes when the size changes live) and at no more than the pace of the profiles (6 fps).
 * Without a `09 07` at all (a dash that does not send it) nothing is ever held.
 *
 * [onScreen] and [settingChanged] only decide and say it ([changed] is told); what they decide is done by [reconcile], called from one place at a time, which compares what is wanted with what
 * is: a quick 55, AA, 55 ends where the last word says, and a loop built while the dash went analog again is stopped at the next look. Pure ([Actuator] is the phone), so the JVM tests run it.
 */
internal class AnalogHold(
    /** Whether this is a debug build: in a release nothing is ever held. */
    private val debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    /** The switch of the debug settings, read at each decision. */
    private val switchOn: () -> Boolean,
    private val log: (String) -> Unit,
    /** Something changed: [reconcile] is to run (soon, from the one place that runs it). */
    private val changed: () -> Unit,
) {
    /** What the hold does to the phone. */
    interface Actuator {
        /** Android Auto's video focus: taken away ([held] true) or given back. */
        fun setFocusHeld(held: Boolean)

        /** A video loop is running now. */
        fun videoRunning(): Boolean

        /** A loop may be started now: a compositor, the dash streaming, the rider's exit from the navigation not holding the projection. */
        fun videoMayStart(): Boolean

        /** Stops the loop (its encoder is let go). */
        fun stopLoop()

        /** Starts a new loop: a new stream, SPS, PPS and a keyframe first. */
        fun startLoop()
    }

    @Volatile private var screen: PanelScreen? = null

    /**
     * The dash shows its analog screen now, whatever the switch and the build say (in a release too, where the video goes on): for the watches that are told apart by it
     * ([com.reau.app.aa.WaitingForAndroidAuto]). False without a `09 07`.
     */
    val analogScreen: Boolean get() = screen == PanelScreen.ANALOG

    /** Whether the video to the dash is held now (the dash is analog and the tool is on). */
    @Volatile var holding = false
        private set

    // Read and written by [reconcile] only (one place at a time).
    private var focusApplied = false
    private var stoppedByUs = false

    /** The tool's switch of this moment, in a debug build. */
    private fun active() = debugBuild && switchOn()

    /** The dash's screen: [screen] (null: its connection began over, nothing is known of it). */
    @Synchronized
    fun onScreen(screen: PanelScreen?) {
        this.screen = screen
        decide(if (screen == null) "the dash's connection began over" else "the dash is ${screen.line}")
    }

    /** The switch of the debug settings changed. */
    @Synchronized
    fun settingChanged() = decide("the switch changed")

    private fun decide(why: String) {
        val want = active() && screen == PanelScreen.ANALOG
        if (want == holding) return
        holding = want
        log(
            if (want) {
                "analog screen ($why): the video to the dash is stopped and Android Auto's video focus taken away (debug build)"
            } else {
                "video back ($why): Android Auto's video focus given back and a new stream started, SPS, PPS and a keyframe first (debug build)"
            },
        )
        changed()
    }

    /** Whether a link that starts to stream gets a loop: not while the dash is analog. */
    fun videoWanted(): Boolean = !holding

    /**
     * Makes what is match what is wanted: the focus, then the loop. Called after [changed], by one caller at a time. A loop started while the dash went analog again is stopped
     * at once (the last word decides), and a loop that this hold stopped, or that never started because the dash was analog, is started when the hold ends and a loop may start.
     */
    fun reconcile(actuator: Actuator) {
        val hold = holding
        if (hold != focusApplied) {
            focusApplied = hold
            actuator.setFocusHeld(hold)
        }
        if (hold) {
            stoppedByUs = true
            if (actuator.videoRunning()) actuator.stopLoop()
            return
        }
        if (!stoppedByUs) return
        if (actuator.videoRunning()) {
            stoppedByUs = false
        } else if (actuator.videoMayStart()) {
            stoppedByUs = false
            actuator.startLoop()
            // The dash went analog again while the stream was being built: the new stream is stopped, and the next look starts another.
            if (holding) reconcile(actuator)
        }
    }
}
