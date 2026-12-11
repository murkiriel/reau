package com.reau.app.service

import android.content.Context
import com.reau.app.settings.REauSettings

/**
 * Which sides a start builds, and the event that tells the machine: the phone's (Android Auto and the dash), the card's (a picture and the dash) or the Tripper Pod's (Android
 * Auto and the pod, no dash). With the switch off, in a release or with the card mode, the choice is the one there always was: nothing here reads a setting then.
 */
internal object SidesChoice {
    /**
     * Whether a start is in the Tripper Pod mode: not the card mode, in a debug build, with the switch on. [settings] is asked only when it can matter, so a release (and
     * the card mode) never reads the settings for this and cannot be in the mode.
     */
    fun podMode(card: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, settings: () -> REauSettings): Boolean =
        !card && debugBuild && settings().tripperPodInUse(debugBuild)

    /** The event of a rider's Ligar: the card's, the pod's or the plain one. */
    fun startEvent(card: Boolean, pod: Boolean): ProjectionEvent = when {
        card -> ProjectionEvent.StartCard
        pod -> ProjectionEvent.StartPodMode
        else -> ProjectionEvent.Start
    }

    /** The factory of the sides for this start: the card's, the pod's or the phone's, which is the one of always. */
    fun factory(
        card: Boolean,
        pod: Boolean,
        phone: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides,
        cardFactory: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides,
        podFactory: (Context, (ProjectionEvent) -> Unit) -> ProjectionSides,
    ): (Context, (ProjectionEvent) -> Unit) -> ProjectionSides = when {
        card -> cardFactory
        pod -> podFactory
        else -> phone
    }
}
