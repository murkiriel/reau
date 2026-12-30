package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.service.DashLink
import com.reau.app.service.Headline
import com.reau.app.pod.PodFailure
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.ui.components.StatusKind

/**
 * How the main screen ("Tela principal") shows the projection: each side's colour, the headline's line, the warnings
 * above the bridge and when the "Tela do Android Auto" can open. No Android in it: tested on the JVM.
 */
object MainLook {
    /** The warnings, in display order; each is shown only while its trouble lasts. */
    enum class Warning {
        WALLPAPER, REPAIR, SERVER_OFF, UNRESPONSIVE, CLOSING_PREVIOUS, NOT_CALLING, NO_VIDEO, POD_NO_VIDEO, POD_PIN, POD_PERMISSION, POD_BLUETOOTH_OFF,
        BATTERY_EXEMPTION, BATTERY_SAVER, WIFI_OFF, DASH_TAKEN, NAME_NEEDED, VPN, LOCATION_OFF, ALERTS_MUTED, ALERTS_BLOCKED,
        HEADSET_PERMISSION, SYSTEM_CLOSED, KEEP_ALIVE_ADVICE,
    }

    /** What a shortcut's tile takes from its width besides the words: its padding (12 dp on each side), the icon (36 dp) and the gap between them (10 dp); and the gap between two tiles. */
    private const val TILE_CHROME_DP = 70f
    private const val TILE_GAP_DP = 12f

    /** The room a tile's words have when two tiles share a line of [columnDp] (the width of the main screen's column): half the column, less the gap and what the tile takes besides the words. */
    fun twoColumnTextDp(columnDp: Float): Float = (columnDp - TILE_GAP_DP) / 2 - TILE_CHROME_DP

    /**
     * Whether the shortcuts go one to a line: when the longest word of their texts, measured at the real size ([longestWordPx], the text style and the system's font
     * scale in it), is wider than the room a tile's words have with two to a line ([textWidthPx]), it would be broken in the middle ("configuraç/ões", "Permissõ/es",
     * the banca of 01/12/2026, font scale 2.0 on a 1080 by 2400 phone). A word that fills the room exactly fits. Alone on a line a tile has the whole width.
     */
    fun tilesInOneColumn(longestWordPx: Int, textWidthPx: Int): Boolean = longestWordPx > textWidthPx

    fun androidAutoKind(p: Projection): StatusKind = when {
        p.phase == Phase.PREPARING -> StatusKind.CONNECTING
        p.card && p.phase == Phase.RUNNING -> StatusKind.OK
        else -> when (p.androidAuto) {
            AaLinkState.IDLE -> StatusKind.IDLE
            AaLinkState.CONNECTING, AaLinkState.DROPPED, AaLinkState.CLOSING_PREVIOUS -> StatusKind.CONNECTING
            AaLinkState.ACTIVE -> StatusKind.OK
            AaLinkState.SERVER_OFF, AaLinkState.UNRESPONSIVE, AaLinkState.NOT_CALLING -> StatusKind.ERROR
        }
    }

    fun dashKind(p: Projection): StatusKind = if (p.phase == Phase.PREPARING) {
        StatusKind.CONNECTING
    } else {
        when (p.dash) {
            DashLink.OFF -> StatusKind.IDLE
            DashLink.CONNECTING -> StatusKind.CONNECTING
            // Dropped with nothing left that REau can ask for: it waits for the rider, so no turning icon.
            DashLink.DROPPED -> if (!p.dashWasReady && (p.dashAskSpent || p.dashNameUnseen)) StatusKind.ERROR else StatusKind.CONNECTING
            DashLink.READY -> StatusKind.OK
            DashLink.TAKEN, DashLink.NAME_NEEDED -> StatusKind.ERROR
        }
    }

    /**
     * The line under the headline; null for a start that failed, whose line is its reason. On the pod side ([pod], [PodLook.podSide]) the two lines that wait for or let go of
     * "the dash" say Android Auto alone, and the Pod; the dash mode's are what they were. [podPermissionMissing] (the pod mode's nearby devices permission is not given): the search that waits or gave up
     * says what is missing instead of "switch the Pod on" ([PodLook.searchSub]).
     */
    fun sub(p: Projection, pod: Boolean = false, podPermissionMissing: Boolean = false): Int? = when (p.headline) {
        Headline.STOPPED -> R.string.sub_stopped
        Headline.STOPPING -> if (pod) R.string.sub_stopping_pod else R.string.sub_stopping
        Headline.PROBLEM -> null
        Headline.PREPARING -> R.string.sub_preparing
        // The wallpaper mode (the card) has no Android Auto to wait for: only the dash.
        Headline.CONNECTING -> if (p.card) R.string.sub_connecting_wallpaper else if (pod) R.string.sub_connecting_pod else R.string.sub_connecting
        Headline.STREAMING -> R.string.sub_streaming
        Headline.DASH_ANALOG -> R.string.sub_dash_analog
        Headline.NETWORK_SERVER -> R.string.sub_network_server
        Headline.CARD -> R.string.sub_card
        Headline.ANDROID_AUTO_SERVER_OFF -> R.string.sub_server_off
        Headline.ANDROID_AUTO_UNRESPONSIVE -> R.string.sub_unresponsive
        Headline.ANDROID_AUTO_REPAIR -> R.string.sub_aa_repair
        Headline.ANDROID_AUTO_CLOSING_PREVIOUS -> R.string.sub_closing_previous
        Headline.ANDROID_AUTO_NOT_CALLING -> R.string.sub_not_calling
        Headline.ANDROID_AUTO_NO_VIDEO -> R.string.sub_no_video
        Headline.ANDROID_AUTO_IMAGE_STALE -> R.string.sub_image_stale
        Headline.DASH_LOST -> R.string.sub_dash_lost
        Headline.DASH_SEARCHING -> R.string.sub_dash_searching
        Headline.DASH_JOIN_ASK -> R.string.sub_dash_join_ask
        // The card has the button the words name ([askAgainShown]).
        Headline.DASH_ASK_SPENT -> R.string.sub_dash_gave_up
        // The notification's words: no card is above it here, as there is for DASH_NAME_NEEDED.
        Headline.DASH_UNSEEN -> R.string.notif_text_dash_name_needed
        Headline.DASH_TAKEN -> R.string.sub_dash_taken
        Headline.DASH_NAME_NEEDED -> R.string.sub_name_needed
        Headline.WIFI_OFF -> R.string.sub_wifi_off
        Headline.POD_SEARCHING -> PodLook.searchSub(pod, podPermissionMissing, R.string.sub_pod_searching)
        Headline.POD_BLUETOOTH_OFF -> R.string.sub_pod_bluetooth_off
        Headline.POD_PIN_NEEDED -> R.string.sub_pod_pin_needed
        Headline.POD_READY -> R.string.sub_pod_ready
        Headline.POD_LOST -> R.string.sub_pod_lost
        Headline.POD_GAVE_UP -> when (p.podFailure) {
            PodFailure.NOT_FOUND -> PodLook.searchSub(pod, podPermissionMissing, R.string.sub_pod_not_found)
            PodFailure.PIN_REFUSED -> R.string.sub_pod_pin_refused
            PodFailure.PIN_TIMEOUT -> R.string.sub_pod_pin_timeout
            null -> R.string.sub_pod_gave_up
        }
    }

    /**
     * [vpn]: REau's own traffic goes into a VPN, which keeps it off the bike's Wi-Fi. [locationOff]: Android's Location switch is off although REau has the permission ([LocationSwitch]).
     * [wifiRadioOff]: the phone's Wi-Fi radio is off; it shows with the projection stopped or preparing, and running too unless the dash is ready or the network server is on ([Projection.wifiOffAlarm] decides the rest).
     */
    @Suppress("LongParameterList") // the state, and the five things around it that the screen reads when it asks
    fun warnings(
        p: Projection,
        battery: BatteryUi,
        vpn: Boolean = false,
        locationOff: Boolean = false,
        wifiRadioOff: Boolean = false,
        podInUse: Boolean = false,
    ): List<Warning> = listOfNotNull(
        // First: the guided repair says the exact steps, and the "not responding" card of the negotiation after it would say the same twice.
        Warning.REPAIR.takeIf { p.repairAlarm },
        Warning.SERVER_OFF.takeIf { p.androidAuto == AaLinkState.SERVER_OFF },
        Warning.UNRESPONSIVE.takeIf { p.androidAuto == AaLinkState.UNRESPONSIVE && !p.repairAlarm },
        Warning.CLOSING_PREVIOUS.takeIf { p.androidAuto == AaLinkState.CLOSING_PREVIOUS },
        Warning.NOT_CALLING.takeIf { p.androidAuto == AaLinkState.NOT_CALLING },
        Warning.NO_VIDEO.takeIf { p.headline == Headline.ANDROID_AUTO_NO_VIDEO },
        // The pod's own, a card and no headline: the Pod may be navigating well with no picture.
        Warning.POD_NO_VIDEO.takeIf { p.podNoVideoAlarm },
        Warning.POD_PIN.takeIf { p.podMode && p.pod == PodLink.PIN_NEEDED },
        Warning.BATTERY_EXEMPTION.takeIf { BatteryNotice.NOT_EXEMPT in battery.notices },
        Warning.BATTERY_SAVER.takeIf { BatteryNotice.SAVER_ON in battery.notices },
        // The projection's own alarm (the dash not reached with the radio off), or the radio itself: the rider is told before tapping Turn on and while the projection prepares
        // (the alarm lights only a moment later, and when is not guaranteed). Not with the network server on (it has no use for the dash's Wi-Fi), and not with the dash ready:
        // a ready dash proves the radio is on, whatever the flow missed (a broadcast that came late to a frozen app).
        // The pod mode joins no Wi-Fi of the bike: the radio is of no use to it, running or about to run.
        Warning.WIFI_OFF.takeIf {
            p.wifiOffAlarm || wifiRadioOff && p.dash != DashLink.READY && !(p.phase == Phase.RUNNING && p.networkServer) && !PodLook.podSide(p, podInUse)
        },
        Warning.DASH_TAKEN.takeIf { p.dash == DashLink.TAKEN },
        Warning.NAME_NEEDED.takeIf { p.dash == DashLink.NAME_NEEDED },
        // The pod mode keeps the Android Auto session on the phone itself (127.0.0.1) and talks to the pod by Bluetooth: a VPN touches neither, and the card is about the bike's Wi-Fi.
        Warning.VPN.takeIf { vpn && !PodLook.podSide(p, podInUse) },
        Warning.LOCATION_OFF.takeIf { locationOff },
    )

    /** The card for the alert channel when it would not be heard ([AlertChannelState]: muted, or blocked in Android); after the others, nothing when loud. */
    fun alertWarnings(level: com.reau.app.service.AlertChannelState.Level): List<Warning> = listOfNotNull(
        Warning.ALERTS_MUTED.takeIf { level == com.reau.app.service.AlertChannelState.Level.MUTED },
        Warning.ALERTS_BLOCKED.takeIf { level == com.reau.app.service.AlertChannelState.Level.BLOCKED },
    )

    /** The card that the system closed REau during the last ride, until the rider dismisses it ([com.reau.app.data.SystemClosedRide]); after the others, as it is about the past. */
    fun systemClosedWarnings(pending: Boolean): List<Warning> = listOfNotNull(Warning.SYSTEM_CLOSED.takeIf { pending })

    /**
     * The one notice before the first ride on a Xiaomi or realme phone ([com.reau.app.data.KeepAliveNotice]), last of all. Not while the card of the system having
     * closed REau is up (26/11/2026): that card leads to the same page, and two cards for one subject are one too many.
     */
    fun keepAliveWarnings(due: Boolean, systemClosedPending: Boolean): List<Warning> =
        listOfNotNull(Warning.KEEP_ALIVE_ADVICE.takeIf { due && !systemClosedPending })

    /**
     * Why the "Tela do Android Auto" cannot open now; null when it can: with the projection on, outside the card mode,
     * also without the dash (to fit the picture at home).
     */
    fun screenUnavailable(p: Projection): Int? = when {
        p.phase == Phase.STOPPED -> R.string.reason_stopped
        p.phase == Phase.PREPARING -> R.string.reason_waiting
        p.card -> R.string.reason_card
        else -> null
    }
}

/** Whether the main screen's card has "Try again": only while there is nothing left that REau asks Android for by itself. The Pod has no such state. */
internal fun askAgainShown(p: Projection): Boolean = p.headline == Headline.DASH_ASK_SPENT
