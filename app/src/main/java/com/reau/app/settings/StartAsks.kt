package com.reau.app.settings

/**
 * What Ligar asks Android for before the projection starts; it starts whatever the answers. Android 13+ asks before the
 * projection's notification may show; and, while the dash's whole Wi-Fi name is not known (a clean install forgets it),
 * the location, which alone gives REau the Wi-Fi list (REau reads no position for it). In the pod mode, with the assistant's voice on, the microphone too (the owner's decision of
 * 14/12/2026: without it the voice fails with no word to the rider); the dash mode's Ligar asks exactly what it always asked.
 */
object StartAsks {
    private const val TIRAMISU = 33
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val MICROPHONE = "android.permission.RECORD_AUDIO"

    /** Asked together: Android 12+ wants the coarse one asked with the fine one. */
    val LOCATION = listOf(FINE_LOCATION, "android.permission.ACCESS_COARSE_LOCATION")

    /**
     * [podVoice]: the Tripper Pod is the panel in use and the assistant's voice switch is on (the dash mode passes false, the default: its Ligar never asks for the microphone, the
     * joystick's switch does when it is turned on). [microphoneGranted] is the permission as it stands.
     */
    @Suppress("LongParameterList") // the Android level, the three permissions' states, the card and the pod's voice: one question to Android, read in one place
    fun permissions(
        sdk: Int, card: Boolean, notificationsGranted: Boolean, locationGranted: Boolean, dashNameKnown: Boolean,
        podVoice: Boolean = false, microphoneGranted: Boolean = true,
    ): List<String> =
        listOfNotNull(NOTIFICATIONS.takeIf { sdk >= TIRAMISU && !notificationsGranted }) +
            (if (!card && !dashNameKnown && !locationGranted) LOCATION else emptyList()) +
            listOfNotNull(MICROPHONE.takeIf { !card && podVoice && !microphoneGranted })

    /**
     * What of [asks] can be asked now: Android's window needs REau on screen ([onScreen]); started from an activity that has just left (Home during the read that
     * comes before the start), the questions are left out and the projection starts without them, as it does after a refusal.
     */
    fun askable(asks: List<String>, onScreen: Boolean): List<String> = if (onScreen) asks else emptyList()

    /**
     * After Ligar's window for [answers]: the app's page in Android opens when [AppPermissions.openAppPageAfter] says Android refused with no
     * window, and Ligar has not opened it before ([openedBefore]): a rider who refused on purpose (the location is optional) is not sent there at
     * every Ligar.
     */
    fun openAppPageAfter(answers: Map<String, Boolean>, elapsedMs: Long, openedBefore: Boolean): Boolean =
        !openedBefore && AppPermissions.openAppPageAfter(answers, elapsedMs)
}
