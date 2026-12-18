package com.reau.app.settings

/**
 * What Ligar asks Android for before the projection starts; it starts whatever the answers. Android 13+ asks before the
 * projection's notification may show; and, while the dash's whole Wi-Fi name is not known (a clean install forgets it),
 * the location, which alone gives REau the Wi-Fi list (REau reads no position for it). In the pod mode, with the assistant's voice on, the microphone too (the owner's decision of
 * 14/12/2026: without it the voice fails with no word to the rider). In the dash mode, with "Atender ligação pelo joystick" on, the two phone permissions (see [PhoneAsk]); the rest of the
 * dash mode's Ligar asks exactly what it always asked.
 */
object StartAsks {
    private const val TIRAMISU = 33
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val FINE_LOCATION = "android.permission.ACCESS_FINE_LOCATION"
    const val MICROPHONE = "android.permission.RECORD_AUDIO"

    /** Asked together, as the switch's own question does ([com.reau.app.phone.PhoneCalls.PERMISSIONS], the same two): both are needed to know a call is ringing and to answer or end it. */
    val PHONE = listOf("android.permission.ANSWER_PHONE_CALLS", "android.permission.READ_PHONE_STATE")

    /** Asked together: Android 12+ wants the coarse one asked with the fine one. */
    val LOCATION = listOf(FINE_LOCATION, "android.permission.ACCESS_COARSE_LOCATION")

    /**
     * [podVoice]: the Tripper Pod is the panel in use and the assistant's voice switch is on (the dash mode passes false, the default: its Ligar never asks for the microphone, the
     * joystick's switch does when it is turned on). [microphoneGranted] is the permission as it stands.
     * [phoneCalls]: the dash mode is the panel in use and the joystick's switch for answering calls is on ([PhoneAsk.wantedBy]; false, the default, asks nothing). [phoneGranted] is "both
     * phone permissions granted". The card mode never asks for the voice nor the phone: it shows no Android Auto.
     * [podNearby]: what the Tripper Pod mode still lacks to find the Pod ([PodNearbyAsk.toAsk]: the nearby devices permissions of Android 12 and later, the fine location before; empty with the dash mode
     * or the card mode, which never ask for it).
     */
    @Suppress("LongParameterList") // the Android level, the permissions' states, the card, the pod's voice and the dash's calls: one question to Android
    fun permissions(
        sdk: Int, card: Boolean, notificationsGranted: Boolean, locationGranted: Boolean, dashNameKnown: Boolean,
        podVoice: Boolean = false, microphoneGranted: Boolean = true, phoneCalls: Boolean = false, phoneGranted: Boolean = true,
        podNearby: List<String> = emptyList(),
    ): List<String> = (
        listOfNotNull(NOTIFICATIONS.takeIf { sdk >= TIRAMISU && !notificationsGranted }) +
            (if (!card && !dashNameKnown && !locationGranted) LOCATION else emptyList()) +
            listOfNotNull(MICROPHONE.takeIf { !card && podVoice && !microphoneGranted }) +
            (if (!card && phoneCalls && !phoneGranted) PHONE else emptyList()) +
            (if (!card) podNearby else emptyList())
    ).distinct()

    /**
     * What of [asks] can be asked now: Android's window needs REau on screen ([onScreen]); started from an activity that has just left (Home during the read that
     * comes before the start), the questions are left out and the projection starts without them, as it does after a refusal.
     */
    fun askable(asks: List<String>, onScreen: Boolean): List<String> = if (onScreen) asks else emptyList()

    /**
     * After Ligar's window for [answers]: the app's page in Android opens when [AppPermissions.openAppPageAfter] says Android refused with no
     * window, and Ligar has not opened it before ([openedBefore]): a rider who refused on purpose (the location is optional) is not sent there at
     * every Ligar. The phone permissions ([PHONE]) do not count: a refusal of them switches the joystick's answering back off ([PhoneAsk.afterStartAnswer]), so there is nothing the app's
     * page could still fix for what the rider declined, and it must not open on account of an optional switch.
     */
    fun openAppPageAfter(answers: Map<String, Boolean>, elapsedMs: Long, openedBefore: Boolean): Boolean =
        !openedBefore && AppPermissions.openAppPageAfter(answers.filterKeys { it !in PHONE }, elapsedMs)

    /**
     * [openAppPageAfter] with the store's mark: true when the app's page is to open now (the mark is set, once, and the ride log says so); the caller opens the page. [elapsedMs] is the time since Ligar's window
     * was launched.
     */
    fun appPageOpened(store: SettingsStore, answers: Map<String, Boolean>, elapsedMs: Long): Boolean {
        if (!openAppPageAfter(answers, elapsedMs, store.startAppPageOpened())) return false
        store.startAppPageOpenedNow()
        val refused = "${answers.count { !it.value }}/${answers.size}"
        com.reau.app.data.RideDiagnostics.log("ui", "Ligar asked, Android refused with no window ($refused): the app's page opened, once")
        return true
    }
}
