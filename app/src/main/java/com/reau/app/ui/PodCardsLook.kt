package com.reau.app.ui

import com.reau.app.R
import com.reau.app.pod.PodPermissions

/**
 * Which words the home screen's warnings use on the pod side ([PodLook.podSide]). Each says what it always said in the dash mode (the same string, as before) and, on the pod side, a
 * version with no dash in it: the pod has no Wi-Fi of the bike to find, no info ring and no dash that goes black. No Android in it: tested on the JVM.
 */
object PodCardsLook {
    /**
     * The Location card. The dash mode's tells of the Wi-Fi scan and the info ring's GPS card; the pod's tells what Location is for there (the sun's theme and the weather) and,
     * on Android 10 and 11 ([sdk]), where the Bluetooth scan for the pod finds nothing with the switch off ([PodPermissions.needsLocationSwitch]).
     */
    fun location(pod: Boolean, sdk: Int): Int = when {
        !pod -> R.string.warn_location
        PodPermissions.needsLocationSwitch(sdk) -> R.string.warn_location_pod_scan
        else -> R.string.warn_location_pod
    }

    /** The battery saver card's words: the pod's are about the pod and Android Auto dropping, and say nothing of the info ring. */
    fun batterySaver(pod: Boolean): Int = if (pod) R.string.battery_saver_on_pod else R.string.battery_saver_on

    /** The title and the words of the card for the alert channel muted ([muted]) or blocked; the pod's name no stuck dash or refused network. */
    fun alerts(pod: Boolean, muted: Boolean): Pair<Int, Int> = when {
        muted && pod -> R.string.warn_alerts_muted_title_pod to R.string.warn_alerts_muted_pod
        muted -> R.string.warn_alerts_muted_title to R.string.warn_alerts_muted
        pod -> R.string.warn_alerts_blocked_title_pod to R.string.warn_alerts_blocked_pod
        else -> R.string.warn_alerts_blocked_title to R.string.warn_alerts_blocked
    }

    /** The words of the card that the system closed REau: the pod's say it was not the pod's doing. */
    fun systemClosed(pod: Boolean): Int = if (pod) R.string.warn_system_closed_pod else R.string.warn_system_closed
}
