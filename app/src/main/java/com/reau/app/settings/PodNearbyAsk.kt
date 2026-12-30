package com.reau.app.settings

import com.reau.app.data.RideDiagnostics
import com.reau.app.pod.PodPermissions

/**
 * The Tripper Pod mode (in every build) and the "nearby devices" permission of Android 12 and later (BLUETOOTH_SCAN and BLUETOOTH_CONNECT; before that, the fine location the scan needs). Without it the
 * scan for the Pod never starts, and until now Ligar did not ask for it: a clean install with the Pod chosen searched in silence (the owner's phone, 17/12/2026). The decisions:
 *  - Ligar asks for it with its other questions ([StartAsks.permissions]), as it does for the phone's permissions in the dash mode ([PhoneAsk]) and for the microphone in this one ([MicrophoneAsk]); the projection starts
 *    whatever the answer.
 *  - A refusal is not hidden: it is told in the ride log, and the main screen says what is missing, with a button that asks again, or opens the app's page in Android once Android will not ask any more ([afterAnswer]).
 *  - The dash mode and the card mode ask nothing of it: these questions are the Pod's alone (the permissions page asks a Dash's rider with a headset for BLUETOOTH_CONNECT, [HeadsetPermission]).
 * Pure, so the JVM tests cover it; the activity asks Android.
 */
object PodNearbyAsk {
    private const val ANDROID_12 = 31

    /** Whether Ligar asks for the Pod's permissions: the Tripper Pod is the panel in use ([REauSettings.tripperPodInUse]). */
    fun wanted(settings: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = settings.tripperPodInUse(debugBuild)

    /**
     * [wanted] for Ligar, which reads the settings ([load]) only where the Tripper Pod can be the panel ([PanelChoice.enabled]) and outside the card mode (it shows no Pod): the card mode reads nothing
     * more than it always did.
     */
    fun wantedBy(card: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, load: () -> REauSettings): Boolean =
        !card && PanelChoice.enabled(debugBuild) && wanted(load(), debugBuild)

    /** What Ligar asks for the Pod: the permissions of this [sdk] that [granted] does not say are given, when [wanted]; nothing otherwise. */
    fun toAsk(wanted: Boolean, sdk: Int, granted: (String) -> Boolean): List<String> =
        if (wanted) PodPermissions.missing(sdk, granted) else emptyList()

    /**
     * Whether the main screen's card "Libere Dispositivos por perto" is up: on Android 12 and later (where the permission is the rider's "Nearby devices"; before, the scan lives on the location, which has its card and its
     * own question), when one of the two is not given.
     */
    fun cardWanted(sdk: Int, granted: (String) -> Boolean): Boolean = sdk >= ANDROID_12 && PodPermissions.missing(sdk, granted).isNotEmpty()

    /** What the card's button asks Android for: the permissions of this [sdk], all of them (Android shows one window, and skips what is given). */
    fun cardAsks(sdk: Int): List<String> = PodPermissions.required(sdk)

    /** What follows the card's question once Android answered. */
    enum class AfterAnswer {
        /** Everything is given. */
        DONE,

        /** Refused for the first time (or the window dismissed) after a window the rider read: Android will ask again at the next tap. */
        ASK_AGAIN,

        /** Refused with no window, or refused a second time (Android asks no more): the app's page in Android is where the rider can give it. */
        OPEN_APP_PAGE,
    }

    /**
     * What follows an answer: [stillMissing] is what is not given now; [elapsedMs] the time between the question and the answer: below [com.reau.app.ui.AlertRoute.WINDOW_MIN_MS] no person read and answered a window,
     * Android refused by itself (as the permissions page and Ligar read it, [AppPermissions.openAppPageAfter]). [refusedBefore]: Android wanted a reason shown when the question was asked
     * (`shouldShowRequestPermissionRationale`), so the rider had refused once already and a refusal of this window is the second, after which Android asks no more: the app's page. A rider who refuses for the first
     * time, or who dismisses the window (Back, outside: Android keeps nothing), is asked again at the next tap, which is true.
     */
    fun afterAnswer(stillMissing: Boolean, elapsedMs: Long, refusedBefore: Boolean): AfterAnswer = when {
        !stillMissing -> AfterAnswer.DONE
        elapsedMs < com.reau.app.ui.AlertRoute.WINDOW_MIN_MS -> AfterAnswer.OPEN_APP_PAGE
        refusedBefore -> AfterAnswer.OPEN_APP_PAGE
        else -> AfterAnswer.ASK_AGAIN
    }

    /**
     * The ride log's line for the answer about the fine location: in the dash mode it is the Wi-Fi list's only; in the pod mode ([pod]) on Android 10 and 11 the same permission is the Bluetooth search's
     * too, and the line says both so it does not mislead.
     */
    fun locationLine(granted: Boolean, pod: Boolean): String =
        (if (pod) "the location (Wi-Fi list and the Pod's Bluetooth search) " else "the location for the Wi-Fi list ") + if (granted) "allowed" else "refused"

    /** The ride log's line for Ligar's question about the Pod ([answers] has them, or none of them when it was not asked): the refusal is told with what it costs; null when there is nothing to say. */
    fun startLine(answers: Map<String, Boolean>): String? {
        val asked = answers.filterKeys { it in POD_PERMISSIONS }
        if (asked.isEmpty()) return null
        return if (asked.values.all { it }) "the nearby devices permission was given at Ligar"
        else "the nearby devices permission was refused at Ligar: the pod will not be found until it is given (the main screen says it)"
    }

    /** Ligar's question was answered: its line goes to the ride log. */
    fun answeredAtStart(answers: Map<String, Boolean>) {
        startLine(answers)?.let { RideDiagnostics.log("ui", it) }
    }

    /** The two of Android 12 only: the fine location is also the dash's Wi-Fi list, whose answer is no business of the pod's line. */
    private val POD_PERMISSIONS = setOf(PodPermissions.SCAN, PodPermissions.CONNECT)
}
