package com.reau.app.ui

import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodRoute
import com.reau.app.service.DashLink
import com.reau.app.service.Headline
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.video.FrameFit

/** What the main screen says for each state, as string resources. */
object ScreenText {
    fun headline(headline: Headline): Int = when (headline) {
        Headline.STOPPED -> R.string.status_stopped
        Headline.STOPPING -> R.string.headline_stopping
        Headline.PROBLEM -> R.string.headline_problem
        Headline.PREPARING -> R.string.headline_preparing
        Headline.CONNECTING -> R.string.headline_connecting
        Headline.ANDROID_AUTO_SERVER_OFF -> R.string.headline_server_off
        Headline.ANDROID_AUTO_UNRESPONSIVE -> R.string.headline_android_auto_unresponsive
        Headline.ANDROID_AUTO_REPAIR -> R.string.headline_android_auto_repair
        Headline.ANDROID_AUTO_CLOSING_PREVIOUS -> R.string.headline_android_auto_closing_previous
        Headline.ANDROID_AUTO_NOT_CALLING -> R.string.headline_android_auto_not_calling
        Headline.ANDROID_AUTO_NO_VIDEO -> R.string.headline_android_auto_no_video
        Headline.ANDROID_AUTO_IMAGE_STALE -> R.string.headline_android_auto_image_stale
        Headline.DASH_LOST -> R.string.headline_dash_lost
        Headline.DASH_SEARCHING, Headline.DASH_JOIN_ASK -> R.string.headline_dash_searching
        Headline.DASH_ASK_SPENT -> R.string.headline_dash_gave_up
        Headline.DASH_UNSEEN -> R.string.headline_dash_name_needed
        Headline.STREAMING -> R.string.headline_streaming
        Headline.DASH_ANALOG -> R.string.headline_dash_analog
        Headline.NETWORK_SERVER -> R.string.headline_network_server
        Headline.CARD -> R.string.headline_card
        Headline.DASH_TAKEN -> R.string.headline_dash_taken
        Headline.DASH_NAME_NEEDED -> R.string.headline_dash_name_needed
        Headline.WIFI_OFF -> R.string.headline_wifi_off
        Headline.POD_SEARCHING -> R.string.headline_pod_searching
        Headline.POD_BLUETOOTH_OFF -> R.string.headline_pod_bluetooth_off
        Headline.POD_PIN_NEEDED -> R.string.headline_pod_pin_needed
        Headline.POD_READY -> R.string.headline_pod_ready
        Headline.POD_LOST -> R.string.headline_pod_lost
        Headline.POD_GAVE_UP -> R.string.headline_pod_gave_up
    }

    /** The headline on the screen: with the Pod ready it says what the route is doing ([PodRoute]) in place of "arrows going" when none are. */
    fun headline(headline: Headline, route: PodRoute): Int = if (headline != Headline.POD_READY) {
        headline(headline)
    } else {
        when (route) {
            PodRoute.NONE -> R.string.headline_pod_idle
            PodRoute.WAITING_DISTANCE -> R.string.headline_pod_waiting
            PodRoute.ARROWS -> R.string.headline_pod_ready
        }
    }

    /** Android Auto's side of the bridge. Held for Android's window about the dash ([Projection.aaHeld]) it has not been started: it waits for the dash, it is not connecting. */
    fun androidAutoSide(p: Projection): Int = when {
        p.aaHeld -> R.string.sub_connecting_wallpaper
        p.phase == Phase.PREPARING -> R.string.link_connecting
        else -> androidAuto(p.androidAuto)
    }

    fun androidAuto(state: AaLinkState): Int = when (state) {
        AaLinkState.IDLE -> R.string.link_off
        AaLinkState.SERVER_OFF -> R.string.link_server_off
        AaLinkState.CONNECTING -> R.string.link_connecting
        AaLinkState.ACTIVE -> R.string.link_active
        AaLinkState.DROPPED -> R.string.link_dropped_android_auto
        AaLinkState.UNRESPONSIVE -> R.string.link_unresponsive
        AaLinkState.CLOSING_PREVIOUS -> R.string.link_closing_previous
        AaLinkState.NOT_CALLING -> R.string.link_not_calling
    }

    fun problem(problem: FrameFit.Problem): Int = when (problem) {
        FrameFit.Problem.SOURCE_OUTSIDE_FRAME -> R.string.problem_source_outside
        FrameFit.Problem.DEST_OUTSIDE_FRAME -> R.string.problem_dest_outside
        FrameFit.Problem.TOO_SMALL -> R.string.problem_too_small
        FrameFit.Problem.DISTORTED -> R.string.problem_distorted
        FrameFit.Problem.NOT_VISIBLE -> R.string.problem_not_visible
    }

    /**
     * The dash side of the bridge: a link that failed before any connection existed says "looking", not "dropped". In the pod mode the side is the pod's
     * ([pod]), whose words are said in its place.
     */
    fun dash(p: Projection): Int = when {
        p.podMode -> pod(p)
        p.dash == DashLink.DROPPED && !p.dashWasReady -> when {
            p.dashAskSpent -> R.string.link_pod_gave_up
            p.dashNameUnseen -> R.string.link_name_needed
            else -> R.string.link_searching_dash
        }
        else -> dash(p.dash)
    }

    /**
     * The pod side of the bridge: a link that fell before it was ever ready says "looking", not "dropped"; one that had been ready and is searched for or connected again says
     * "dropped, trying again", as the headline says "Pod lost".
     */
    fun pod(p: Projection): Int = when (p.pod) {
        PodLink.OFF -> R.string.link_off
        PodLink.SCANNING -> if (p.podWasReady) R.string.link_dropped_dash else R.string.link_searching_dash
        PodLink.CONNECTING -> if (p.podWasReady) R.string.link_dropped_dash else R.string.link_connecting
        PodLink.PIN_NEEDED -> R.string.link_pod_pin_needed
        PodLink.READY -> R.string.link_ready
        PodLink.GAVE_UP -> R.string.link_pod_gave_up
        PodLink.BLUETOOTH_OFF -> R.string.link_pod_bluetooth_off
        PodLink.DROPPED -> if (p.podWasReady) R.string.link_dropped_dash else R.string.link_searching_dash
    }

    fun dash(link: DashLink): Int = when (link) {
        DashLink.OFF -> R.string.link_off
        DashLink.CONNECTING -> R.string.link_connecting
        DashLink.READY -> R.string.link_ready
        DashLink.DROPPED -> R.string.link_dropped_dash
        DashLink.TAKEN -> R.string.link_taken
        DashLink.NAME_NEEDED -> R.string.link_name_needed
    }
}
