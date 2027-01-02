package com.reau.app.service

import com.reau.app.aa.AaLinkState
import com.reau.app.dash.DashState
import com.reau.app.pod.PodFailure
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.map

/** The dash side as the machine sees it. */
enum class DashLink { OFF, CONNECTING, READY, DROPPED, TAKEN, NAME_NEEDED }

/** The Tripper Pod side as the machine sees it: the Bluetooth link to the round pod, in the place the dash has in the other mode. */
enum class PodLink {
    OFF, SCANNING, CONNECTING, PIN_NEEDED, READY, DROPPED,

    /**
     * The session stopped trying (a PIN not typed in 2 minutes, three PINs refused, or 30 minutes without finding the pod) and nothing tries again: the rider switches REau off and on.
     * No automatic restart is a choice of this phase; whether there should be one is for the bench of E5 to say.
     */
    GAVE_UP,

    /** The phone's Bluetooth is off: the session waits for it and goes on searching when it is on again; the rider's to act on (the card and the line say so). */
    BLUETOOTH_OFF,
}

/** Off, getting the service ready (foreground, locks), or running with both sides started. */
enum class Phase { STOPPED, PREPARING, RUNNING }

/** The one thing to tell the rider about the projection, for the notification and the screen. */
enum class Headline {
    STOPPED,

    /** The rider switched it off and the stop is still being carried out (it may take seconds): not yet "stopped". */
    STOPPING,
    PROBLEM,
    PREPARING,
    CONNECTING,
    ANDROID_AUTO_SERVER_OFF,
    ANDROID_AUTO_UNRESPONSIVE,

    /**
     * Android Auto's server stays mute after a change of the phone's USB (two negotiations in a row, [Projection.aaRepair]): the rider is asked to stop and start
     * its head unit server by hand, which is what cured it every time, and the tap opens Android Auto's settings.
     */
    ANDROID_AUTO_REPAIR,

    /** Android Auto does not answer right after REau's own stop: it is still closing the previous session (up to ~1 min). */
    ANDROID_AUTO_CLOSING_PREVIOUS,

    /** Android Auto 17.3 or older was asked to call REau and never did. */
    ANDROID_AUTO_NOT_CALLING,

    /** Android Auto's session is open and sends no picture: the dash shows black. */
    ANDROID_AUTO_NO_VIDEO,

    /** Streaming, but Android Auto sends no new picture while the bike moves: the dash repeats the last one, which looks alive. */
    ANDROID_AUTO_IMAGE_STALE,
    DASH_LOST,

    /** The dash has not been ready once in this session, and its Wi-Fi is still being tried: nothing was lost yet. */
    DASH_SEARCHING,

    /**
     * As [DASH_SEARCHING], but the dash's Wi-Fi was never joined from this app: Android is about to ask the rider, in its own
     * dialog, whether REau may connect to it, and the request waits long enough for the tap (DashJoin).
     */
    DASH_JOIN_ASK,

    /** As [DASH_SEARCHING], but the one time Android was to be asked for this start is gone and nothing asks again: the rider switches REau off and on. */
    DASH_ASK_SPENT,

    /**
     * The dash's Wi-Fi was never approved, its whole name is not known and there is no Wi-Fi list to see it in (location not allowed, or off on the phone): nothing is
     * asked of Android until the rider types the name, or the list comes.
     */
    DASH_UNSEEN,
    STREAMING,

    /** Android Auto's session is open and the dash shows its analog screen: the video is held on purpose ([AnalogHold]) and comes back with the digital screen. The rider's own choice, no fault. */
    DASH_ANALOG,
    CARD,
    DASH_TAKEN,
    DASH_NAME_NEEDED,

    /** The network server is on: Android Auto goes to a browser on the network and the dash is not looked for. */
    NETWORK_SERVER,

    /** The phone's Wi-Fi radio is off, so the dash's network cannot be joined: the rider has to switch it on (Android does not let an app do it). */
    WIFI_OFF,

    /** The Tripper Pod mode (a debug build's experiment): the pod is being looked for or connected, with no pairing to ask for. */
    POD_SEARCHING,

    /** The pod mode with the phone's Bluetooth off: the rider's to act on, before Android Auto's own wait. */
    POD_BLUETOOTH_OFF,

    /** The Tripper Pod mode: the pod shows a PIN and waits for the rider to type it in. */
    POD_PIN_NEEDED,

    /** The Tripper Pod mode: the link to the pod is up and Android Auto's session is open, so the arrows go to it. */
    POD_READY,

    /** The Tripper Pod mode: a link that had been up is gone and is being made again. */
    POD_LOST,

    /** The Tripper Pod mode: the session gave up ([PodLink.GAVE_UP]) and nothing tries again; the rider switches REau off and on. */
    POD_GAVE_UP,
}

/**
 * Where the projection stands: its [phase], and each of the two sides
 * on its own. [problem] is why the last start failed. With [card] the "Android Auto side" is the card mode's still
 * picture, which is up as soon as it is drawn; everything else runs the same.
 */
data class Projection(
    val phase: Phase = Phase.STOPPED,
    val androidAuto: AaLinkState = AaLinkState.IDLE,
    val dash: DashLink = DashLink.OFF,
    val dashRetries: Int = 0,
    /** When the dash went, while it is being tried again: the pace of the tries counts from here. */
    val dashGoneAtMs: Long? = null,
    /** The times the dash's Wi-Fi came back in this absence with no dash up after it, and, apart, the times the phone's own radio did ([DashReturns]). */
    val dashReturns: ReturnCount = ReturnCount(),
    val radioReturns: ReturnCount = ReturnCount(),
    /** The dash was ready at least once since this start: only then does a failed link mean it was lost. */
    val dashWasReady: Boolean = false,
    /** The dash's Wi-Fi being asked for has not been approved by the rider yet: Android's dialog is expected (DashJoin). */
    val dashFirstJoin: Boolean = false,
    val problem: String? = null,
    val card: Boolean = false,
    /**
     * The network server ("Ver no navegador") is on: REau does not look for the dash, since the
     * point is to run Android Auto on something that is not the dash.
     */
    val networkServer: Boolean = false,
    /** Android Auto's session is open and has sent no picture for a while ([com.reau.app.aa.VideoSilence]). */
    val aaNoVideo: Boolean = false,
    /** The bike moves and Android Auto has sent no new picture for a while ([com.reau.app.aa.StaleImage]). */
    val aaImageStale: Boolean = false,
    /** The dash said it shows its analog screen, so the video to it is held ([AnalogHold.holding]); only a running projection with a dash keeps it. */
    val dashAnalog: Boolean = false,
    /**
     * The rider's Desligar was taken and its effects (video, Android Auto, dash, release) are still being carried out. The
     * [phase] is already [Phase.STOPPED]; a start is not taken until [ProjectionEvent.StopDone] clears this.
     */
    val stopping: Boolean = false,
    /**
     * Android Auto's start is being held back: the dash's Wi-Fi may never have been approved, and Android's window for it must not be covered by Android Auto's
     * ([AndroidAutoHold]). Android Auto has not been started while this is true.
     */
    val aaHeld: Boolean = false,
    /** While [aaHeld]: the last try asked Android for nothing and the window is still to come, so its failure does not end the wait. */
    val aaWindowLater: Boolean = false,
    /** The window for a dash never approved was asked for once with no Wi-Fi list to see the dash in, and is not asked for again until REau is switched on anew. */
    val dashAskSpent: Boolean = false,
    /** There is no name of the dash to ask Android for and no Wi-Fi list to find one in, as the last try found it ([Headline.DASH_UNSEEN]). */
    val dashNameUnseen: Boolean = false,
    /** Android's "Connect to device" window may be waiting for the rider, also for a dash joined before (Android 10 to 12): the screen says to tap it. */
    val dashWindowUp: Boolean = false,
    /** The dash's masked name while its Wi-Fi, which had worked, is not in the scan (Android 10 to 12): the screen says it went away. */
    val dashAwayName: String? = null,
    /** The phone's Wi-Fi radio is off (as the Wi-Fi link or Android's broadcast said last); only a running projection keeps it. */
    val wifiOff: Boolean = false,
    /** The radio has stayed off for [ProjectionMachine.WIFI_OFF_WAIT_MS]: only then is the rider told ([wifiOffAlarm]). Never true with [wifiOff] false. */
    val wifiOffLasted: Boolean = false,
    /**
     * When the bike's Wi-Fi was said to be up while the dash was ready (a network that came under a live session: the session is lost a moment later,
     * as it was bound to the one that went), or null. Read by the drop that follows ([ProjectionMachine.NETWORK_REPLACED_MS]).
     */
    val bikeNetworkAtMs: Long? = null,
    /** Two negotiations in a row went unanswered after a USB change: the rider is asked to repair Android Auto by hand ([com.reau.app.aa.GuidedRepair]). */
    val aaRepair: Boolean = false,
    /**
     * The Tripper Pod mode (the debug build's switch, read only when a start is made): the pod takes the dash's place. Android Auto runs
     * all the same (it needs its head unit alive), but nothing of the dash is looked for, started or said, and no picture is made. Set by the start, for the whole run.
     */
    val podMode: Boolean = false,
    /** The pod's link, in [podMode] only. */
    val pod: PodLink = PodLink.OFF,
    /** When the pod mode went [Phase.RUNNING]: what the absence of a Pod never linked counts from, for the turn off by itself. */
    val podRunAtMs: Long = 0L,
    /**
     * When the Pod's link was last lost, in [podMode] only: null while it is linked, and before it ever was. A Pod that ended the link to go back to its clock is lost too, though [pod] stays
     * [PodLink.READY] ([ProjectionEvent.PodChanged.onClock]). The tries to get it back keep the first instant.
     */
    val podLostAtMs: Long? = null,
    /**
     * Since when the Pod has no link at all, in [podMode] only: null with one up, the quiet one of a Pod on its clock too ([ProjectionEvent.PodChanged.quietLink]), and before there ever was one. The turn off by
     * itself counts from it ([PodAway.unlinkedMs]). The tries to get a link back keep the first instant.
     */
    val podUnlinkedAtMs: Long? = null,
    /**
     * The Pod is looked for with nothing to show on it ([ProjectionEvent.PodChanged.goneAtRest]): it was on its clock when it went, what it was to show when it was lost is over since, or the phone's Bluetooth went
     * off with nothing on its link.
     */
    val podGoneAtRest: Boolean = false,
    /** Of [podGoneAtRest], the first: it was on its clock when it went. */
    val podGoneFromClock: Boolean = false,
    /** The pod was ready at least once since this start: only then does a link that fell mean it was lost. */
    val podWasReady: Boolean = false,
    /** Why the pod's session gave up, while [pod] is [PodLink.GAVE_UP] (the line under the headline says it); null otherwise. */
    val podFailure: PodFailure? = null,
    /** The pod's picture is looked at: the full screen "Tela do Android Auto" is open or the network server is on ([ProjectionEvent.PodWatched]); in [podMode] only. */
    val podWatched: Boolean = false,
    /** The pod's picture has been looked at while Android Auto's session was silent: kept, so the card stays when the rider leaves the black screen. Cleared with the silence. */
    val podBlackSeen: Boolean = false,
    /** The silence is no passing thing: the plan B is in force, or the session has been silent for long ([ProjectionEvent.PodVideoSure]); cleared with the silence. */
    val podVideoSure: Boolean = false,
) {
    /** A running pod mode with a link to the Pod that is up: ready, and not ended for the Pod's clock. */
    val podLinked: Boolean get() = phase == Phase.RUNNING && podMode && pod == PodLink.READY && podLostAtMs == null

    /** The Pod ended its link to go back to its clock: the one [PodLink.READY] with no link to count on (one may be up again, with nothing sent on it). */
    val podOnClock: Boolean get() = podMode && pod == PodLink.READY && podLostAtMs != null

    /** The Pod is there: linked ([podLinked]), or on its clock with the quiet link up. The projection never turns itself off with it. */
    val podConnected: Boolean get() = phase == Phase.RUNNING && podMode && pod == PodLink.READY && podUnlinkedAtMs == null

    /** The Pod is on its clock, or went from there: a ride with no route, or what is left of one. The long limits of [PodAway] are this one's. */
    val podAtRest: Boolean get() = podOnClock || podGoneFromClock

    /**
     * Nothing is to be shown on the Pod: it is at rest ([podAtRest]), or was lost with something to show that is over since. That one is looked for all the same, for a bike switched on again, so the projection stays on
     * for it as long as for the other ([PodAway.stopLimitMs]); but the rider who ends a route on the phone has most likely left the bike, and everything else is as with a Pod that is lost.
     */
    val podIdle: Boolean get() = podOnClock || podGoneAtRest

    /** Both sides up: Android Auto's picture goes to the dash. */
    val streaming: Boolean get() = phase == Phase.RUNNING && androidAuto == AaLinkState.ACTIVE && dash == DashLink.READY

    /**
     * Android Auto's session is open and sends no picture, and something is there to miss it: the dash is ready (it is black),
     * or the network server is on (the browser gets nothing). With no dash Android Auto has nobody to draw for and sends nothing
     * by itself, so force-stopping it would be advice for nothing: the dash side's own headline (searching) is what stands.
     */
    val noVideoAlarm: Boolean get() = !card && !podMode && androidAuto == AaLinkState.ACTIVE && aaNoVideo && (dash == DashLink.READY || networkServer)

    /**
     * The pod's own "Android Auto has no picture", a card and never a headline (the pod may be navigating well by its arrows with no picture, and [Headline.POD_READY] stays): Android Auto's session is
     * silent ([aaNoVideo]), REau has nothing left to try or has waited long enough ([podVideoSure]), and someone looked at the picture while it was black ([podBlackSeen]).
     */
    val podNoVideoAlarm: Boolean get() = phase == Phase.RUNNING && podMode && androidAuto == AaLinkState.ACTIVE && aaNoVideo && podVideoSure && podBlackSeen

    /**
     * The radio is off and the dash side has nothing to join with: the rider's to switch it on. Not while the dash is ready (the radio going off
     * then shows at the drop that follows), and not with the network server on (the dash is not looked for at all). Not at once either: a radio that is back
     * within [ProjectionMachine.WIFI_OFF_WAIT_MS] is told to nobody ([wifiOffLasted]).
     */
    val wifiOffAlarm: Boolean get() = phase == Phase.RUNNING && wifiOffLasted && dash != DashLink.READY && !networkServer && !podMode

    /** The rider is asked to stop and start Android Auto's head unit server: it asked for it ([aaRepair]) and still has no session. Said on the notification, the screen and the lock screen. */
    val repairAlarm: Boolean get() = phase == Phase.RUNNING && aaRepair && androidAuto != AaLinkState.ACTIVE && !card

    val headline: Headline get() = when {
        phase == Phase.STOPPED && stopping -> Headline.STOPPING
        phase == Phase.STOPPED -> if (problem == null) Headline.STOPPED else Headline.PROBLEM
        phase == Phase.PREPARING -> Headline.PREPARING
        // The rider's to act on: the dash is black because Android Auto sends nothing.
        noVideoAlarm -> Headline.ANDROID_AUTO_NO_VIDEO
        // The video is held on purpose: before the stuck picture, which nobody sees. The card mode has no map to come back and keeps its own words.
        streaming && !card && dashAnalog -> Headline.DASH_ANALOG
        streaming && !card && aaImageStale -> Headline.ANDROID_AUTO_IMAGE_STALE
        streaming -> if (card) Headline.CARD else Headline.STREAMING
        // The rider's to act on, and before the "not responding" that comes a negotiation later: the exact steps to stop and start the server.
        repairAlarm -> Headline.ANDROID_AUTO_REPAIR
        // What the rider can act on first: the server is switched on by hand, on the phone.
        androidAuto == AaLinkState.SERVER_OFF -> Headline.ANDROID_AUTO_SERVER_OFF
        // Also the rider's to act on, by force-stopping Android Auto.
        androidAuto == AaLinkState.UNRESPONSIVE -> Headline.ANDROID_AUTO_UNRESPONSIVE
        // Not the rider's to act on: it clears by itself and the receiver keeps dialling.
        androidAuto == AaLinkState.CLOSING_PREVIOUS -> Headline.ANDROID_AUTO_CLOSING_PREVIOUS
        // The rider's to act on too: opening Android Auto and finishing what it asks.
        androidAuto == AaLinkState.NOT_CALLING -> Headline.ANDROID_AUTO_NOT_CALLING
        // The pod mode has no dash to wait for: the pod's PIN is the rider's to type, then Android Auto's session, then the pod itself.
        podMode -> when {
            // The Bluetooth is the rider's to switch on, and nothing of the pod or of Android Auto's wait is worth saying before it.
            pod == PodLink.BLUETOOTH_OFF -> Headline.POD_BLUETOOTH_OFF
            pod == PodLink.PIN_NEEDED -> Headline.POD_PIN_NEEDED
            pod == PodLink.GAVE_UP -> Headline.POD_GAVE_UP
            androidAuto != AaLinkState.ACTIVE -> Headline.CONNECTING
            pod == PodLink.READY -> Headline.POD_READY
            // A link that was ready and is not now is lost, whether it waits to try again, searches or connects again, until it is ready again.
            podWasReady -> Headline.POD_LOST
            else -> Headline.POD_SEARCHING
        }
        networkServer -> Headline.NETWORK_SERVER
        // The rider's to act on: the dash's network cannot be joined with the phone's Wi-Fi off.
        wifiOffAlarm -> Headline.WIFI_OFF
        // Also the rider's to act on: switching the other app's stream off.
        dash == DashLink.TAKEN -> Headline.DASH_TAKEN
        // The rider's to fix too: typing the dash's whole Wi-Fi name.
        dash == DashLink.NAME_NEEDED -> Headline.DASH_NAME_NEEDED
        // The Wi-Fi never joined from here: Android's own question is what the rider may be waiting to answer.
        dashFirstJoin && !dashWasReady && (dash == DashLink.CONNECTING || dash == DashLink.DROPPED) -> Headline.DASH_JOIN_ASK
        // The same window for a dash joined before, on Android 10 to 12: also in the middle of a ride.
        dashWindowUp && (dash == DashLink.CONNECTING || dash == DashLink.DROPPED) -> Headline.DASH_JOIN_ASK
        // "Lost" only after a connection that really existed; before it, the Wi-Fi is being looked for.
        dash == DashLink.DROPPED -> when {
            dashWasReady -> Headline.DASH_LOST
            dashAskSpent -> Headline.DASH_ASK_SPENT
            dashNameUnseen -> Headline.DASH_UNSEEN
            else -> Headline.DASH_SEARCHING
        }
        else -> Headline.CONNECTING
    }
}

sealed interface ProjectionEvent {
    /** The rider switched it on. */
    data object Start : ProjectionEvent

    /** The rider switched on the card mode: a still picture to the dash, no Android Auto. */
    data object StartCard : ProjectionEvent

    /** The rider switched on while the Tripper Pod mode is in force: Android Auto and the pod, with no dash and no picture. */
    data object StartPodMode : ProjectionEvent

    /** The service is in the foreground with its locks. */
    data object Prepared : ProjectionEvent

    data class PrepareFailed(val reason: String) : ProjectionEvent

    /** The rider switched it off. */
    data object Stop : ProjectionEvent

    /**
     * The card mode could not put any picture on the dash (not even the default one): it stops as a Stop does and the screen says [reason], the way a start that failed does.
     * Nothing for a projection that is not a running card.
     */
    data class CardFailed(val reason: String) : ProjectionEvent

    /** Every effect of a [Stop] has been carried out (or failed): the projection is stopped for good. */
    data object StopDone : ProjectionEvent

    data class AndroidAutoChanged(val state: AaLinkState) : ProjectionEvent

    data class DashChanged(val link: DashLink) : ProjectionEvent

    /** The wait asked for by [ProjectionEffect.RetryDashIn] is over. */
    data object DashRetryDue : ProjectionEvent

    /**
     * The try the machine asked for ([ProjectionEffect.StartDash]) was held back: the dash is being given time to restart itself ([com.reau.app.dash.QuietGrace]). It is dropped again
     * and waits for its retry, with no try counted (a held try is not one that failed, and each sighting during the wait would otherwise push the next wait up).
     */
    data object DashHeld : ProjectionEvent

    /**
     * The bike's Wi-Fi is up (again). A dash dropped and waiting out its retry is tried at once instead of at the end of
     * the wait: the wait is for a dash that is not there, and the Wi-Fi coming back says it is. With a try under way, it is
     * the tries after it that are the quick ones again, should it fail ([DashReturns]).
     */
    data object BikeNetworkAvailable : ProjectionEvent

    /**
     * The dash was found in the Wi-Fi scan, or the rider asked for it now. A dash dropped and waiting out its retry is tried at once, like [BikeNetworkAvailable]
     * but the pace of the waits goes on (the sighting does not say the dash is staying): with no retry waiting, it changes nothing.
     */
    data object DashSighted : ProjectionEvent

    /**
     * The Wi-Fi link says whether the dash's network being asked for was never approved by the rider ([on]; Android's dialog is
     * expected), or that it is joined or no longer in question (false). [later]: nothing was asked of Android this time, and the window is still to come
     * ([AndroidAutoHold]; heard only while Android Auto is held).
     */
    data class DashFirstJoin(val on: Boolean, val later: Boolean = false) : ProjectionEvent

    /** The Wi-Fi link says whether it has nothing more to ask Android for in this start ([on]): the window was asked for once, blind, and did not end in a join. */
    data class DashAskSpent(val on: Boolean) : ProjectionEvent

    /** The Wi-Fi link says whether it has neither a name to ask Android for nor a list to find one in ([on]). */
    data class DashNameUnseen(val on: Boolean) : ProjectionEvent

    /** Android's window about the dash's network may be up ([Projection.dashWindowUp]). */
    data class DashWindow(val on: Boolean) : ProjectionEvent

    /** The dash's Wi-Fi left the scan after it had worked ([name], masked), or is back (null). */
    data class DashAway(val name: String?) : ProjectionEvent

    /** Said before [Prepared] when this start may make Android ask the rider about the dash's Wi-Fi: Android Auto waits for it ([AndroidAutoHold]). */
    data object FirstApprovalAhead : ProjectionEvent

    /** The wait asked for by [ProjectionEffect.StartAndroidAutoHold] is over: Android Auto starts whatever became of the dash's Wi-Fi. */
    data object AndroidAutoHoldOver : ProjectionEvent

    /**
     * The phone's Wi-Fi radio is [on] or off, as the dash link found it at a try or Android's broadcast said. Switched on after being off, a dropped dash
     * waiting out its retry is tried at once, like [BikeNetworkAvailable]. Not heard outside a running projection (the next try looks at the radio anyway).
     */
    data class WifiRadio(val on: Boolean) : ProjectionEvent

    /** The wait asked for by [ProjectionEffect.StartWifiOffWait] is over. */
    data object WifiOffWaitOver : ProjectionEvent

    /**
     * The pod's link is now [link] (the Tripper Pod mode; heard from nothing else); [failure] is why the session gave up, with [PodLink.GAVE_UP]. [onClock]: a [PodLink.READY] with no link to count
     * on, the Pod having ended it to go back to its clock ([com.reau.app.pod.PodState.STANDBY]). [goneAtRest]: the link is missing and there is nothing to show on it ([PodLinks.change]).
     * [quietLink]: with [onClock], a link is up again all the same, and nothing is sent on it: the Pod is there.
     */
    data class PodChanged(
        val link: PodLink,
        val failure: PodFailure? = null,
        val onClock: Boolean = false,
        val goneAtRest: Boolean = false,
        val quietLink: Boolean = false,
    ) : ProjectionEvent

    /** A look at whether the Pod has been gone too long (the Tripper Pod mode); [riderSignMs]: the last sign of the rider ([PodRiderSigns]), null with none. */
    data class PodAwayDue(val riderSignMs: Long?) : ProjectionEvent

    /** The network server was switched on or off while the projection runs. */
    data class NetworkServer(val on: Boolean) : ProjectionEvent

    /** Android Auto's open session sends no picture ([silent]), or the picture came. */
    data class AndroidAutoVideo(val silent: Boolean) : ProjectionEvent

    /** The Tripper Pod mode: someone looks at the picture ([watched]: the full screen is open or the network server is on), or no one. */
    data class PodWatched(val watched: Boolean) : ProjectionEvent

    /** The Tripper Pod mode: the silence of Android Auto's session is [sure] to need the rider (the plan B is in force, or it has lasted long: [PodSilenceGrace]), or it is not. */
    data class PodVideoSure(val sure: Boolean) : ProjectionEvent

    /** Android Auto sends no new picture while the bike moves ([stale]), or the picture is alive again. */
    data class AndroidAutoImageStale(val stale: Boolean) : ProjectionEvent

    /** The rider is asked to repair Android Auto by hand ([needed]) after a USB change left its server mute, or no longer. */
    data class AndroidAutoRepair(val needed: Boolean) : ProjectionEvent

    /** The video to the dash is held because the dash shows its analog screen ([held]), or it is not any more (digital, or its connection began over). */
    data class DashAnalog(val held: Boolean) : ProjectionEvent
}

sealed interface ProjectionEffect {
    data object Prepare : ProjectionEffect
    data object Release : ProjectionEffect
    data object StartAndroidAuto : ProjectionEffect
    data object StopAndroidAuto : ProjectionEffect
    data object StartDash : ProjectionEffect
    data object StopDash : ProjectionEffect
    data object StartVideo : ProjectionEffect
    data object StopVideo : ProjectionEffect

    /** The Tripper Pod mode: the link to the pod begins. */
    data object StartPod : ProjectionEffect
    data object StopPod : ProjectionEffect

    /** The last effect of a stop: send [ProjectionEvent.StopDone], whatever the earlier ones did. */
    data object FinishStop : ProjectionEffect

    /** Send [ProjectionEvent.DashRetryDue] after [delayMs]. */
    data class RetryDashIn(val delayMs: Long) : ProjectionEffect

    /** The wait asked for by [RetryDashIn] is not wanted any more: the dash is being tried now. */
    data object CancelDashRetry : ProjectionEffect

    /** Send [ProjectionEvent.AndroidAutoHoldOver] after [delayMs]. */
    data class StartAndroidAutoHold(val delayMs: Long) : ProjectionEffect

    /** The wait asked for by [StartAndroidAutoHold] is not wanted any more: Android Auto starts now, or the projection is over. */
    data object CancelAndroidAutoHold : ProjectionEffect

    /** Send [ProjectionEvent.WifiOffWaitOver] after [delayMs]; a wait asked before is dropped. */
    data class StartWifiOffWait(val delayMs: Long) : ProjectionEffect

    /** The wait asked for by [StartWifiOffWait] is not wanted any more: the radio is on again, or the projection is over. */
    data object CancelWifiOffWait : ProjectionEffect

    /** The projection is stopping by itself because the dash has been gone for [afterMs] (the rider's limit): say so to the rider. */
    data class NotifyNoDash(val afterMs: Long, val pod: Boolean = false) : ProjectionEffect
}

data class Step(val state: Projection, val effects: List<ProjectionEffect>)

/**
 * The rules of the projection's life, and nothing else: no thread, no clock, no Android. Given where things stand
 * and what happened, [step] says where they stand now and what is to be done.
 *
 * - Switched on, the service is prepared first; once it is, Android Auto and the dash are started together (0.4.1: the dash no longer waits for
 *   Android Auto's session, since a mute Android Auto left the dash joined and empty for 140 s with nothing on it, 28/11/2026). The dash shows
 *   black and, after 5 s with no Android Auto, its "waiting for Android Auto" notice ([com.reau.app.aa.WaitingForAndroidAuto]), and Android Auto's
 *   picture takes its place when it comes, in the same session of the dash and the same frame. The card mode, with no Android Auto, starts both at once.
 * - The two sides fall each on its own. Android Auto's receiver dials again by itself, and the dash keeps getting
 *   video meanwhile (the compositor repeats the last picture). The dash is connected again here, after a wait that
 *   doubles each time up to [MAX_DASH_RETRY_MS]; its video stops while it is away.
 * - The video to the dash runs while the dash is ready, whether Android Auto is there or not.
 * - The phone's Wi-Fi radio going off is acted on at once ([Projection.wifiOff]), but the rider is told only if it stays off for [WIFI_OFF_WAIT_MS], counted
 *   again from zero each time it goes off.
 * - A dash gone for the rider's limit ([NO_DASH_STOP_MS] unless the settings say otherwise; none, if they say so) stops the
 *   projection by itself, as the rider's Desligar would, and the rider is told. Its Wi-Fi coming back starts that time and the pace of
 *   the tries over, within a measure ([DashReturns]).
 * - Reconnecting happens only while the rider has the projection on: nothing starts by itself.
 * - With the network server on, the dash is not looked for at all: switched on, the dash is let
 *   go and nothing about it is heard; switched off, it is looked for again.
 */
@Suppress("TooManyFunctions") // one small function per case; splitting them would only scatter the same thing
object ProjectionMachine {
    private const val FIRST_DASH_RETRY_MS = 2_000L
    private const val MAX_DASH_RETRY_MS = 30_000L

    // Five minutes trying at most every half minute, then once a minute until the rider's limit (NO_DASH_STOP_MS by default).
    private const val SLOW_AFTER_MS = 5 * 60_000L
    private const val SLOW_DASH_RETRY_MS = 60_000L

    /**
     * How long a dash may stay gone, by default, before the projection stops by itself (the settings offer 5, 10 and 20 minutes
     * or no limit: [step] takes the rider's choice, 0 being none). Observed in the ride logs: the bike was switched
     * off and the phone kept Android Auto, the decoder and the locks for minutes until the rider tapped Desligar; a dash
     * that came back after a stop of the bike did so within six minutes. It is checked when a retry is due (at most a minute apart) and at whatever cuts that wait.
     */
    const val NO_DASH_STOP_MS = 20 * 60_000L

    /**
     * How long the phone's Wi-Fi radio stays off before the rider is told. The system itself switched it off and on again in 3.3 s (ride log of
     * 27/11/2026), and 5 of the 7 other short cycles in the logs took under 5 s; a radio that is off for good is only told 5 s later.
     */
    const val WIFI_OFF_WAIT_MS = 5_000L

    fun step(state: Projection, event: ProjectionEvent, nowMs: Long = 0L, noDashStopMs: Long = NO_DASH_STOP_MS): Step =
        withWifiOffWait(state, AndroidAutoHold.after(decide(state, event, nowMs, noDashStopMs), event))

    /**
     * The wait before the rider is told of the radio, read from the flag itself so that every way of raising or clearing [Projection.wifiOff] (the radio's
     * broadcast, a ready dash, a stop) starts or drops it. The pod mode never tells, so it never waits.
     */
    private fun withWifiOffWait(before: Projection, step: Step): Step = when {
        before.podMode || before.wifiOff == step.state.wifiOff -> step
        step.state.wifiOff -> Step(step.state, step.effects + ProjectionEffect.StartWifiOffWait(WIFI_OFF_WAIT_MS))
        // First among the effects: the last one of a stop stays FinishStop.
        else -> Step(step.state.copy(wifiOffLasted = false), listOf(ProjectionEffect.CancelWifiOffWait) + step.effects)
    }

    private fun decide(state: Projection, event: ProjectionEvent, nowMs: Long, noDashStopMs: Long): Step = when (event) {
        ProjectionEvent.Start -> start(state, card = false)
        ProjectionEvent.StartCard -> start(state, card = true)
        ProjectionEvent.StartPodMode -> start(state, card = false, podMode = true)
        ProjectionEvent.Prepared -> prepared(state, nowMs)
        ProjectionEvent.FirstApprovalAhead -> Step(AndroidAutoHold.ahead(state), emptyList())
        ProjectionEvent.AndroidAutoHoldOver -> Step(state, emptyList())
        is ProjectionEvent.PrepareFailed -> prepareFailed(state, event.reason)
        ProjectionEvent.Stop -> stop(state)
        is ProjectionEvent.CardFailed -> cardFailed(state, event.reason)
        // The reason a stop was made for (a card that could not be drawn) stays on the screen once it is done; a stop of the rider's has none.
        ProjectionEvent.StopDone -> if (state.stopping) Step(Projection(problem = state.problem), emptyList()) else Step(state, emptyList())
        // Android Auto's state; its session up with the dash not started yet (OFF: the network server was just switched off) starts the dash.
        // A session that goes away takes its stale picture with it.
        // A session that is up has nothing to repair.
        is ProjectionEvent.AndroidAutoChanged -> ProjectionNetworkRule.androidAutoChanged(state, event.state).let { next ->
            if (event.state != AaLinkState.ACTIVE) {
                next.copy(state = next.state.copy(aaImageStale = false))
            } else {
                next.copy(state = next.state.copy(aaRepair = false))
            }
        }
        is ProjectionEvent.DashChanged -> dashChanged(state, event.link, nowMs)
        ProjectionEvent.DashRetryDue -> dashRetryDue(state, nowMs, noDashStopMs)
        ProjectionEvent.DashHeld -> dashHeld(state, nowMs)
        ProjectionEvent.BikeNetworkAvailable -> bikeNetworkAvailable(state, nowMs, noDashStopMs)
        ProjectionEvent.DashSighted -> dashSighted(state, nowMs, noDashStopMs)
        is ProjectionEvent.DashFirstJoin -> dashFirstJoin(state, event)
        is ProjectionEvent.DashAskSpent -> Step(state.copy(dashAskSpent = event.on && state.phase == Phase.RUNNING), emptyList())
        is ProjectionEvent.DashNameUnseen -> Step(state.copy(dashNameUnseen = event.on && state.phase == Phase.RUNNING), emptyList())
        is ProjectionEvent.DashWindow -> Step(state.copy(dashWindowUp = event.on && state.phase == Phase.RUNNING), emptyList())
        is ProjectionEvent.DashAway -> Step(state.copy(dashAwayName = event.name.takeIf { state.phase == Phase.RUNNING }), emptyList())
        is ProjectionEvent.WifiRadio -> wifiRadio(state, event.on, nowMs, noDashStopMs)
        ProjectionEvent.WifiOffWaitOver -> Step(state.copy(wifiOffLasted = state.wifiOff), emptyList())
        is ProjectionEvent.PodChanged -> podChanged(state, event, nowMs)
        is ProjectionEvent.PodAwayDue -> podAwayDue(state, event.riderSignMs, nowMs, noDashStopMs)
        is ProjectionEvent.NetworkServer -> ProjectionNetworkRule.switched(state, event.on)
        is ProjectionEvent.AndroidAutoVideo -> androidAutoVideo(state, event.silent)
        is ProjectionEvent.PodWatched -> podWatched(state, event.watched)
        is ProjectionEvent.PodVideoSure -> Step(state.copy(podVideoSure = event.sure && state.podMode && state.aaNoVideo), emptyList())
        is ProjectionEvent.AndroidAutoImageStale -> Step(state.copy(aaImageStale = event.stale && state.phase == Phase.RUNNING), emptyList())
        is ProjectionEvent.AndroidAutoRepair -> Step(state.copy(aaRepair = event.needed && state.phase == Phase.RUNNING), emptyList())
        is ProjectionEvent.DashAnalog -> Step(state.copy(dashAnalog = event.held && state.phase == Phase.RUNNING && !state.podMode), emptyList())
    }

    /** What the Wi-Fi link says of the window about the dash; that it is still to come is only kept while Android Auto is held for it. */
    private fun dashFirstJoin(state: Projection, event: ProjectionEvent.DashFirstJoin): Step {
        val running = state.phase == Phase.RUNNING
        // A window that only comes now gets the whole wait: what is left of the one begun at the switch-on could end with it up, and Android Auto's screens cover it.
        val anew = ProjectionEffect.StartAndroidAutoHold(AndroidAutoHold.LIMIT_MS).takeIf { event.on && running && state.aaHeld && !state.dashFirstJoin }
        return Step(state.copy(dashFirstJoin = event.on && running, aaWindowLater = event.later && state.aaHeld && running), listOfNotNull(anew))
    }

    /**
     * The silence of Android Auto's session began or ended. Its end (the picture, the end of the session) takes with it what the pod's card keeps of it; the beginning keeps the glance of
     * someone already looking. The dash mode never has a [Projection.podWatched], so its state is what it was.
     */
    private fun androidAutoVideo(state: Projection, silent: Boolean): Step {
        val now = silent && state.phase == Phase.RUNNING
        return Step(
            state.copy(
                aaNoVideo = now,
                podBlackSeen = now && (state.podBlackSeen && state.aaNoVideo || state.podWatched),
                podVideoSure = now && state.podVideoSure && state.aaNoVideo,
            ),
            emptyList(),
        )
    }

    /** Someone looks at the pod's picture, or no one: looking while the session is silent is what the card asks for, and is kept ([Projection.podBlackSeen]). */
    private fun podWatched(state: Projection, watched: Boolean): Step =
        if (!state.podMode || state.phase == Phase.STOPPED) {
            Step(state, emptyList())
        } else {
            Step(state.copy(podWatched = watched, podBlackSeen = state.podBlackSeen || watched && state.aaNoVideo), emptyList())
        }

    /**
     * The wait before the [attempt]th try to get a dropped dash back (1 is the first), the dash gone for [goneMs]:
     * doubling from 2 s up to half a minute in the first five minutes, then once a minute.
     */
    fun dashRetryDelayMs(attempt: Int, goneMs: Long = 0L): Long {
        if (goneMs >= SLOW_AFTER_MS) return SLOW_DASH_RETRY_MS
        val doublings = (attempt - 1).coerceIn(0, MAX_DOUBLINGS)
        return (FIRST_DASH_RETRY_MS shl doublings).coerceAtMost(MAX_DASH_RETRY_MS)
    }

    /** The dash session's own states, read as the four the machine knows. */
    /**
     * The dash session's states as links for the machine, without the IDLE it starts in: a state flow
     * hands its first listener its current value, and that listener starts on another thread, so the starting IDLE
     * could arrive after the machine had asked for the dash and be read as a drop (a retry that cancelled the Wi-Fi
     * request under way). An IDLE after any activity is a real drop and goes through.
     */
    fun dashLinks(states: Flow<DashState>): Flow<DashLink> = states.dropWhile { it == DashState.IDLE }.map(::linkOf)

    fun linkOf(state: DashState): DashLink = when (state) {
        DashState.IDLE -> DashLink.OFF
        DashState.CONNECTING, DashState.AUTHENTICATING -> DashLink.CONNECTING
        DashState.READY, DashState.STREAMING -> DashLink.READY
        DashState.ERROR -> DashLink.DROPPED
    }

    private fun start(state: Projection, card: Boolean, podMode: Boolean = false): Step =
        // Not while the last stop is still being carried out: the sides it is letting go would be started over.
        if (state.phase != Phase.STOPPED || state.stopping) {
            Step(state, emptyList())
        } else {
            Step(Projection(phase = Phase.PREPARING, card = card, podMode = podMode), listOf(ProjectionEffect.Prepare))
        }

    private fun prepared(state: Projection, nowMs: Long): Step =
        if (state.phase != Phase.PREPARING) {
            Step(state, emptyList())
        } else {
            val running = state.copy(phase = Phase.RUNNING, androidAuto = AaLinkState.CONNECTING)
            if (state.podMode) {
                // The pod takes the dash's place: Android Auto runs (it needs its head unit alive) and the link to the pod begins; no dash, no picture.
                val searching = running.copy(dash = DashLink.OFF, pod = PodLink.SCANNING, podRunAtMs = nowMs)
                Step(searching, listOf(ProjectionEffect.StartAndroidAuto, ProjectionEffect.StartPod))
            } else if (state.networkServer) {
                // The browser's server is on: Android Auto is for the browser and the dash is not looked for (switched off, it is: see ProjectionNetworkRule).
                Step(running.copy(dash = DashLink.OFF, aaHeld = false), listOf(ProjectionEffect.StartAndroidAuto))
            } else if (state.card) {
                // The card mode draws its picture in the effect itself, which may wait a moment for a slow file: the dash goes first, so its connection is not behind it.
                Step(running.copy(dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartDash, ProjectionEffect.StartAndroidAuto))
            } else if (state.aaHeld) {
                // Android may stop to ask the rider about the dash's Wi-Fi: only the dash is started, and Android Auto when that is over.
                val wait = ProjectionEffect.StartAndroidAutoHold(AndroidAutoHold.LIMIT_MS)
                Step(running.copy(dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartDash, wait))
            } else {
                // Both sides at once: the dash does not wait for Android Auto's session (a mute Android Auto left it joined and empty for 140 s on 28/11/2026).
                Step(running.copy(dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartAndroidAuto, ProjectionEffect.StartDash))
            }
        }

    private fun prepareFailed(state: Projection, reason: String): Step =
        if (state.phase != Phase.PREPARING) {
            Step(state, emptyList())
        } else {
            Step(Projection(problem = reason), listOf(ProjectionEffect.Release))
        }

    private fun cardFailed(state: Projection, reason: String): Step {
        if (state.phase != Phase.RUNNING || !state.card) return Step(state, emptyList())
        val stopped = stop(state)
        return stopped.copy(state = stopped.state.copy(problem = reason))
    }

    private fun stop(state: Projection): Step {
        val effects = when (state.phase) {
            Phase.STOPPED -> return Step(state, emptyList())
            Phase.PREPARING -> listOf(ProjectionEffect.Release)
            Phase.RUNNING -> listOfNotNull(
                ProjectionEffect.StopVideo.takeIf { state.dash == DashLink.READY },
                ProjectionEffect.StopAndroidAuto.takeIf { !state.aaHeld },
                ProjectionEffect.CancelAndroidAutoHold.takeIf { state.aaHeld },
                ProjectionEffect.StopPod.takeIf { state.podMode },
                ProjectionEffect.StopDash.takeIf { !state.podMode },
                ProjectionEffect.Release,
            )
        }
        // Stopped at once for everything that reads the phase; "stopping" says the effects are still going on.
        return Step(Projection(stopping = true), effects + ProjectionEffect.FinishStop)
    }

    private fun dashChanged(state: Projection, reported: DashLink, nowMs: Long): Step {
        if (state.phase != Phase.RUNNING || state.networkServer || state.podMode) return Step(state, emptyList())
        // Idle while running is not something this machine asked for: the session went away by itself.
        val link = if (reported == DashLink.OFF) DashLink.DROPPED else reported
        if (link == state.dash) return Step(state, emptyList())
        val stopVideo = listOfNotNull(ProjectionEffect.StopVideo.takeIf { state.dash == DashLink.READY })
        return when (link) {
            DashLink.READY -> Step(
                // A ready dash is proof the radio is on, whatever the broadcast said or missed.
                DashReturns.over(state).copy(dash = link, dashRetries = 0, dashGoneAtMs = null, dashWasReady = true, dashFirstJoin = false, wifiOff = false),
                listOf(ProjectionEffect.StartVideo),
            )
            // Taken by another app: tried again on the same timer, so it comes up by itself once the other lets go.
            DashLink.DROPPED, DashLink.TAKEN -> {
                val attempt = state.dashRetries + 1
                val goneAt = state.dashGoneAtMs ?: nowMs
                val wait = dashRetryDelayMs(attempt, goneMs = DashReturns.paceGoneMs(state, goneAt, nowMs))
                if (link == DashLink.DROPPED && networkReplaced(state, nowMs)) {
                    // The dash's Wi-Fi is already up again, as another network, and the session was only bound to the one that went: it is tried now, not
                    // after the wait (ride log of 28/11/2026: the network was back 8 ms before the session failed and the wait of 2 s followed). The
                    // count of tries is not advanced, so that if this one fails too the wait is the first one as before.
                    val now = tryDash(state.copy(dash = link, dashGoneAtMs = goneAt, bikeNetworkAtMs = null))
                    Step(now.state, stopVideo + now.effects)
                } else {
                    Step(state.copy(dash = link, dashRetries = attempt, dashGoneAtMs = goneAt), stopVideo + ProjectionEffect.RetryDashIn(wait))
                }
            }
            // No full name: not tried again by itself, since each try by the prefix opens Android's network picker.
            else -> Step(state.copy(dash = link), stopVideo)
        }
    }

    /** The pod's link changed; only a running pod mode hears it. A link that is ready counts as having been (a later drop is a loss, not a search). */
    private fun podChanged(state: Projection, event: ProjectionEvent.PodChanged, nowMs: Long): Step {
        if (state.phase != Phase.RUNNING || !state.podMode) return Step(state, emptyList())
        val link = event.link
        val up = link == PodLink.READY && !event.onClock
        val seen = state.podWasReady || link == PodLink.READY
        val now = state.copy(
            pod = link,
            podWasReady = seen,
            podFailure = event.failure.takeIf { link == PodLink.GAVE_UP },
            podLostAtMs = if (up) null else state.podLostAtMs ?: nowMs.takeIf { seen },
            podUnlinkedAtMs = if (up || event.quietLink) null else state.podUnlinkedAtMs ?: nowMs.takeIf { seen },
            podGoneAtRest = event.goneAtRest,
            podGoneFromClock = event.goneAtRest && (state.podOnClock || state.podGoneFromClock),
        )
        return Step(now, emptyList())
    }

    /**
     * The Pod's turn off by itself: a Pod with no link, and no sign of the rider, for the rider's [settingMs] ([PodAway.unlinkedMs]; 0 or less is never; longer for a Pod with nothing to show,
     * [PodAway.stopLimitMs]) stops the projection by the same way, and with the same notice, as a dash gone that long ([dashRetryDue]). A Pod on its way back ([PodAway.comingBack]) is
     * left to the next look, for [PodAway.COMING_BACK_MS] past the limit at most, so a search stuck there does not hold the projection for ever.
     */
    private fun podAwayDue(state: Projection, riderSignMs: Long?, nowMs: Long, settingMs: Long): Step {
        val limitMs = PodAway.stopLimitMs(state.podIdle, settingMs)
        val gone = PodAway.unlinkedMs(state, nowMs, originMs = state.podRunAtMs, riderSignMs = riderSignMs)
        if (gone == null || limitMs <= 0 || gone < limitMs) return Step(state, emptyList())
        return if (PodAway.comingBack(state.pod) && gone < limitMs + PodAway.COMING_BACK_MS) {
            Step(state, emptyList())
        } else {
            val stopped = stop(state)
            Step(stopped.state, listOf(ProjectionEffect.NotifyNoDash(limitMs, pod = true)) + stopped.effects)
        }
    }

    /** A try held back ([ProjectionEvent.DashHeld]): connecting becomes dropped again, the retry is asked for with the wait of the tries so far, and no try is added. */
    private fun dashHeld(state: Projection, nowMs: Long): Step {
        if (state.phase != Phase.RUNNING || state.dash != DashLink.CONNECTING) return Step(state, emptyList())
        val goneAt = state.dashGoneAtMs ?: nowMs
        val wait = dashRetryDelayMs(state.dashRetries.coerceAtLeast(1), goneMs = DashReturns.paceGoneMs(state, goneAt, nowMs))
        return Step(state.copy(dash = DashLink.DROPPED, dashGoneAtMs = goneAt), listOf(ProjectionEffect.RetryDashIn(wait)))
    }

    private fun dashRetryDue(state: Projection, nowMs: Long, noDashStopMs: Long): Step {
        if (goneForTooLong(state, nowMs, noDashStopMs)) {
            val stopped = stop(state)
            return Step(stopped.state, listOf(ProjectionEffect.NotifyNoDash(noDashStopMs)) + stopped.effects)
        }
        return tryDash(state)
    }

    /**
     * The dash dropped and has not been back for [limitMs] (one taken by another app is not gone); a limit of 0 or less is none. The bike is off
     * whether Android Auto is up or not.
     */
    private fun goneForTooLong(state: Projection, nowMs: Long, limitMs: Long): Boolean {
        val goneAt = state.dashGoneAtMs ?: return false
        return limitMs > 0 && state.phase == Phase.RUNNING && state.dash == DashLink.DROPPED && nowMs - goneAt >= limitMs
    }

    /**
     * A dropped dash is tried again whether Android Auto is up or not (0.4.1). It used to wait for Android Auto's session: on 28/11/2026 the dash's Wi-Fi was back at
     * 19:01:57 and the dash was not connected until 19:04:17, when the rider's repair of Android Auto came, 140 s of an empty dash. Now it joins and authenticates
     * as soon as its network is up, shows black and the notice "waiting for Android Auto" meanwhile, and Android Auto's picture enters the same session when it comes.
     * The clock of its absence keeps going as before, so the "no dash for twenty minutes" stop comes all the same.
     */
    private fun tryDash(state: Projection): Step = when {
        // Only a running projection has a dropped dash: stopping clears the state, and the dash is not heard before.
        state.dash != DashLink.DROPPED && state.dash != DashLink.TAKEN -> Step(state, emptyList())
        else -> Step(state.copy(dash = DashLink.CONNECTING), listOf(ProjectionEffect.StartDash))
    }

    /**
     * The bike's Wi-Fi is back while a dropped dash waits for its retry: the wait is cut and the dash is tried now,
     * and the pace of the waits starts over (the next failure waits 2 s again, not the minute of a long absence),
     * within the measure of [DashReturns]. A dash being connected in the middle of an absence has the pace start over too: the
     * Wi-Fi is up before the dash answers, so the try under way may fail, and it was the one after it that waited the minute.
     * A dash being connected for the first time, ready, taken by another app (the Wi-Fi is not what it waits for) or not running at
     * all is none of this event's business.
     */
    private fun bikeNetworkAvailable(state: Projection, nowMs: Long, noDashStopMs: Long, radio: Boolean = false): Step {
        // A network up under a live session: said, for the drop that follows it (the session is lost as it fails to send on the network that went).
        if (state.phase == Phase.RUNNING && state.dash == DashLink.READY) return Step(state.copy(bikeNetworkAtMs = nowMs), emptyList())
        if (state.phase != Phase.RUNNING) return Step(state, emptyList())
        return when (state.dash) {
            DashLink.CONNECTING -> Step(DashReturns.taken(state, nowMs, radio), emptyList())
            DashLink.DROPPED -> {
                // As a retry that falls due, the stop included: a Wi-Fi that keeps coming back cuts every wait, and no retry would ever fall due to look at it.
                val due = dashRetryDue(DashReturns.taken(state, nowMs, radio), nowMs, noDashStopMs)
                Step(due.state, listOf(ProjectionEffect.CancelDashRetry) + due.effects)
            }
            else -> Step(state, emptyList())
        }
    }

    /**
     * The radio went off, or came on. On after being off: the wait for the retry is cut and the dash is tried now, with the pace of the waits starting
     * over ([bikeNetworkAvailable]; counted apart from the returns of the bike's Wi-Fi); the radio was the reason the tries failed, not the dash. On when it was not known to be off, or off again: only
     * the flag.
     */
    private fun wifiRadio(state: Projection, on: Boolean, nowMs: Long, noDashStopMs: Long): Step = when {
        state.phase != Phase.RUNNING -> Step(state, emptyList())
        !on -> Step(state.copy(wifiOff = true), emptyList())
        state.wifiOff -> bikeNetworkAvailable(state.copy(wifiOff = false), nowMs, noDashStopMs, radio = true)
        else -> Step(state, emptyList())
    }

    /**
     * The ready dash drops right after the bike's Wi-Fi came up as a network ([Projection.bikeNetworkAtMs], within [NETWORK_REPLACED_MS]): the session
     * was lost because its network was replaced, and the new one is up. (A ready dash is always the first of its run of tries: READY starts the count over.)
     */
    private fun networkReplaced(state: Projection, nowMs: Long): Boolean {
        val at = state.bikeNetworkAtMs ?: return false
        return state.dash == DashLink.READY && nowMs - at in 0..NETWORK_REPLACED_MS
    }

    /**
     * The dash was seen in the scan while it waits for its retry: the wait is cut and it is tried now (the retries and the gone-since stay). Seen again and again with no link made it cuts every wait, and no retry
     * falls due to look at the rider's limit, so that is looked at here too; the longest of the waits later, which is as late as a retry may be: a bike seen at last, or a rider who asks for it, just past the
     * limit still has the try.
     */
    private fun dashSighted(state: Projection, nowMs: Long, noDashStopMs: Long): Step {
        if (state.phase != Phase.RUNNING || state.dash != DashLink.DROPPED) return Step(state, emptyList())
        val due = if (goneForTooLong(state, nowMs - SLOW_DASH_RETRY_MS, noDashStopMs)) dashRetryDue(state, nowMs, noDashStopMs) else tryDash(state)
        return Step(due.state, listOf(ProjectionEffect.CancelDashRetry) + due.effects)
    }

    // 2 s doubled four times is past the ceiling already.
    private const val MAX_DOUBLINGS = 4

    /**
     * How soon before the drop of a ready dash the bike's Wi-Fi must have come up for the drop to be the session of a network that was replaced. The
     * log had 8 ms, and a session's first video is two seconds in: a ready dash that drops after more than this had its network for long.
     */
    const val NETWORK_REPLACED_MS = 1_500L
}
