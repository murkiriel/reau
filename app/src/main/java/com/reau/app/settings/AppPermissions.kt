package com.reau.app.settings

import androidx.annotation.StringRes
import com.reau.app.R
import com.reau.app.pod.PodPermissions
import com.reau.app.ui.AlertRoute

/**
 * The permissions page: every permission REau asks for, what it is for, and whether it
 * is granted now. The special access comes first, because the rider switches it by hand and REau depends on it: the
 * battery optimization exemption. Then the ones that depend on the rider, the ones Android grants at install, and
 * last any the build adds that REau does not know (a library's), with the library text.
 */
object AppPermissions {
    enum class Kind { SPECIAL, ASKED, INSTALL, LIBRARY }

    data class Explained(val permission: String, val kind: Kind, @param:StringRes val title: Int, @param:StringRes val why: Int)

    /** [setAside]: the rider answered "Entendi" to the notice about it (the headset's, [HeadsetPermission]): still there to be allowed, as optional. */
    data class Row(val explained: Explained, val granted: Boolean, val setAside: Boolean = false)

    const val BATTERY = "special:battery"

    private const val P = "android.permission."

    /**
     * In the order the page shows them: inside each kind, by how much REau's work depends on the permission, what
     * stops the projection first and what only serves an optional switch last. Two names may share one explanation
     * (each still gets its own row).
     */
    private val catalog: List<Explained> = listOf(
        Explained(BATTERY, Kind.SPECIAL, R.string.perm_battery_title, R.string.perm_battery_why),
        Explained(P + "ACCESS_FINE_LOCATION", Kind.ASKED, R.string.perm_location_title, R.string.perm_location_why),
        Explained(P + "ACCESS_COARSE_LOCATION", Kind.ASKED, R.string.perm_location_title, R.string.perm_location_why),
        Explained(P + "POST_NOTIFICATIONS", Kind.ASKED, R.string.perm_notifications_title, R.string.perm_notifications_why),
        Explained(P + "ANSWER_PHONE_CALLS", Kind.ASKED, R.string.perm_answer_calls_title, R.string.perm_answer_calls_why),
        Explained(P + "READ_PHONE_STATE", Kind.ASKED, R.string.perm_phone_state_title, R.string.perm_phone_state_why),
        Explained(P + "RECORD_AUDIO", Kind.ASKED, R.string.perm_microphone_title, R.string.perm_microphone_why),
        Explained(PodPermissions.SCAN, Kind.ASKED, R.string.perm_nearby_title, R.string.perm_nearby_why),
        Explained(PodPermissions.CONNECT, Kind.ASKED, R.string.perm_nearby_title, R.string.perm_nearby_why),
        Explained(P + "INTERNET", Kind.INSTALL, R.string.perm_internet_title, R.string.perm_internet_why),
        Explained(P + "FOREGROUND_SERVICE", Kind.INSTALL, R.string.perm_foreground_title, R.string.perm_foreground_why),
        Explained(P + "FOREGROUND_SERVICE_CONNECTED_DEVICE", Kind.INSTALL, R.string.perm_foreground_device_title, R.string.perm_foreground_device_why),
        Explained(P + "CHANGE_NETWORK_STATE", Kind.INSTALL, R.string.perm_change_network_title, R.string.perm_change_network_why),
        Explained(P + "ACCESS_NETWORK_STATE", Kind.INSTALL, R.string.perm_network_state_title, R.string.perm_network_state_why),
        Explained(P + "ACCESS_WIFI_STATE", Kind.INSTALL, R.string.perm_wifi_state_title, R.string.perm_wifi_state_why),
        Explained(P + "CHANGE_WIFI_STATE", Kind.INSTALL, R.string.perm_change_wifi_title, R.string.perm_change_wifi_why),
        Explained(P + "WAKE_LOCK", Kind.INSTALL, R.string.perm_wake_lock_title, R.string.perm_wake_lock_why),
        Explained(P + "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", Kind.INSTALL, R.string.perm_battery_request_title, R.string.perm_battery_request_why),
        Explained(P + "FOREGROUND_SERVICE_LOCATION", Kind.INSTALL, R.string.perm_foreground_location_title, R.string.perm_foreground_location_why),
        Explained(P + "FOREGROUND_SERVICE_MICROPHONE", Kind.INSTALL, R.string.perm_foreground_mic_title, R.string.perm_foreground_mic_why),
        Explained(P + "MODIFY_AUDIO_SETTINGS", Kind.INSTALL, R.string.perm_audio_settings_title, R.string.perm_audio_settings_why),
        Explained(PodPermissions.LEGACY, Kind.INSTALL, R.string.perm_bluetooth_title, R.string.perm_bluetooth_why),
        Explained(PodPermissions.LEGACY_ADMIN, Kind.INSTALL, R.string.perm_bluetooth_title, R.string.perm_bluetooth_why),
    )
    private val byName = catalog.associateBy { it.permission }

    /** The connection permission as a Dash's rider with a headset is told of it ([HeadsetPermission]). */
    val HEADSET = Explained(PodPermissions.CONNECT, Kind.ASKED, R.string.perm_headset_title, R.string.perm_headset_why)

    /** How a row's permission is asked for: Android's dialog or the battery request. */
    sealed interface Ask {
        data class Runtime(val permissions: List<String>) : Ask
        data object Battery : Ask
    }

    private const val TIRAMISU = 33
    private const val MICROPHONE = P + "RECORD_AUDIO"
    private val PHONE = listOf(P + "ANSWER_PHONE_CALLS", P + "READ_PHONE_STATE")
    private const val FINE_LOCATION = P + "ACCESS_FINE_LOCATION"
    private const val COARSE_LOCATION = P + "ACCESS_COARSE_LOCATION"
    private val LOCATION = listOf(FINE_LOCATION, COARSE_LOCATION)
    private const val ANDROID_14 = 34

    /**
     * The permissions younger than the oldest Android REau runs on (10), each with the Android that brought it. An older one does not know the name, needs no such permission and
     * answers "not granted" for it: nothing asks for it there ([ask]) and the page leaves it out ([rows]), or it would show as refused something nobody can allow.
     */
    private val SINCE = mapOf(
        P + "POST_NOTIFICATIONS" to TIRAMISU,
        P + "FOREGROUND_SERVICE_CONNECTED_DEVICE" to ANDROID_14,
        P + "FOREGROUND_SERVICE_LOCATION" to ANDROID_14,
        P + "FOREGROUND_SERVICE_MICROPHONE" to ANDROID_14,
    )

    /** The Tripper Pod's Bluetooth permissions (every build declares them, and the page lists them only with the Pod chosen): the two of Android 12 are asked together as one row. */
    private const val NEARBY_SCAN = PodPermissions.SCAN
    private const val NEARBY_CONNECT = PodPermissions.CONNECT
    private val NEARBY = listOf(NEARBY_SCAN, NEARBY_CONNECT)
    private val BLUETOOTH = NEARBY + listOf(PodPermissions.LEGACY, PodPermissions.LEGACY_ADMIN)
    private const val ANDROID_12 = 31

    /**
     * How to ask for [row]'s permission, or null when there is nothing to ask (granted,
     * granted at install, a library's, not in this Android [sdk], or location while the rider has not allowed REau to
     * use it). The two phone permissions go together, and so do the two location ones.
     */
    fun ask(row: Row, sdk: Int, locationAllowed: Boolean): Ask? {
        val name = row.explained.permission
        return when {
            row.granted -> null
            name == BATTERY -> Ask.Battery
            row.explained.kind != Kind.ASKED -> null
            sdk < (SINCE[name] ?: 0) -> null
            row.explained == HEADSET -> Ask.Runtime(listOf(name))
            // Before Android 12 the scan needs the precise location instead (the Tripper Pod test's row asks for it, whatever the rider's allowance of location).
            name in NEARBY -> Ask.Runtime(if (sdk >= ANDROID_12) NEARBY else listOf(FINE_LOCATION))
            name in PHONE -> Ask.Runtime(PHONE)
            name in LOCATION -> if (locationAllowed) Ask.Runtime(LOCATION) else null
            else -> Ask.Runtime(listOf(name))
        }
    }

    /**
     * Which of the settings' functions are on. The permissions of a function that is off stay on the page but are
     * optional: they are not counted as missing and not asked in bulk (each says "only with its switch").
     * Everything on by default, so the callers that do not know the settings keep asking for all.
     */
    data class Functions(val answerCalls: Boolean = true, val gemini: Boolean = true)

    /** The functions the rider's [settings] have on. */
    fun functionsOf(settings: REauSettings) = Functions(answerCalls = settings.answerCalls, gemini = settings.gemini)

    /**
     * Whether [row] belongs to a function that is off: the phone ones to "Atender ligação pelo joystick", the microphone
     * and the headset's to "Gemini pelo joystick", the location ones to the rider's allowance of location ([locationAllowed]). A row set aside ([Row.setAside]) is optional too.
     */
    fun optional(row: Row, functions: Functions, locationAllowed: Boolean): Boolean = when (row.explained.permission) {
        in PHONE -> !functions.answerCalls
        MICROPHONE -> !functions.gemini
        NEARBY_CONNECT -> row.explained == HEADSET && (row.setAside || !functions.gemini)
        in LOCATION -> !locationAllowed
        else -> false
    }

    /**
     * "Faltam N" of the main screen: the rows that are not granted, that can be asked now ([ask]) and whose function is on.
     * The battery exemption counts too (it has its own button, so [askCount] leaves it out).
     */
    fun missing(rows: List<Row>, sdk: Int, locationAllowed: Boolean, functions: Functions = Functions()): Int =
        rows.count { !optional(it, functions, locationAllowed) && ask(it, sdk, locationAllowed) != null }

    /**
     * The N of "Pedir as que faltam (N)": the missing rows the button asks for, as the rider counts them on the page. Not the
     * permissions of [askAll], where one row may stand for two (location, nearby devices) or bring its granted pair along (phone).
     */
    fun askCount(rows: List<Row>, sdk: Int, locationAllowed: Boolean, functions: Functions = Functions()): Int =
        rows.count { !optional(it, functions, locationAllowed) && ask(it, sdk, locationAllowed) is Ask.Runtime }

    /** "Pedir as que faltam": every runtime permission still missing and not optional, in one dialog, each once. */
    fun askAll(rows: List<Row>, sdk: Int, locationAllowed: Boolean, functions: Functions = Functions()): List<String> =
        rows.filterNot { optional(it, functions, locationAllowed) }
            .mapNotNull { ask(it, sdk, locationAllowed) as? Ask.Runtime }.flatMap { it.permissions }.distinct()

    /** What [permission] is for; one REau does not know is a library's (AndroidX adds its internal receiver one). */
    fun explain(permission: String): Explained =
        byName[permission] ?: Explained(permission, Kind.LIBRARY, R.string.perm_library_title, R.string.perm_library_why)

    /**
     * The page's rows: the special access, then every permission in [requested] (what Android says the installed
     * app asks for), known ones in the catalog's order and the rest after them, each once. The two location
     * permissions are asked together and told with one text, so they make one row, the precise one: REau needs it for
     * the Wi-Fi list, so the row is granted only when it is (the approximate one alone does not open the list). A permission
     * this Android ([sdk]) does not have yet makes no row ([SINCE]).
     */
    fun rows(requested: List<String>, granted: (String) -> Boolean, batteryExempt: Boolean, podOn: Boolean = false, sdk: Int = ANDROID_14): List<Row> {
        val special = listOf(Row(explain(BATTERY), batteryExempt))
        val order = catalog.withIndex().associate { (i, e) -> e.permission to i }
        // The Bluetooth permissions are the Tripper Pod's: with the Dash chosen the page does not list them ([HeadsetPermission] may add one).
        val names = requested.distinct().filter { podOn || it !in BLUETOOTH }.filter { sdk >= (SINCE[it] ?: 0) }
        val merged = if (FINE_LOCATION in names && COARSE_LOCATION in names) names - COARSE_LOCATION else names
        val bluetooth = if (NEARBY_SCAN in merged && NEARBY_CONNECT in merged) merged - NEARBY_CONNECT else merged
        val asked = bluetooth.sortedBy { order[it] ?: Int.MAX_VALUE }
            .map { Row(explain(it), if (it == NEARBY_SCAN) nearbyGranted(sdk, granted) else granted(it)) }
        return special + asked
    }

    /** Whether the Tripper Pod's "nearby devices" row is granted: both permissions of Android 12 and later, the precise location before. */
    private fun nearbyGranted(sdk: Int, granted: (String) -> Boolean): Boolean = if (sdk >= ANDROID_12) NEARBY.all(granted) else granted(FINE_LOCATION)

    /**
     * After Android's window for [answers] (permission to whether it was granted): the app's page in Android's settings
     * opens when something asked is still refused and the answer came back sooner than a person can read and answer a
     * window ([elapsedMs] below [AlertRoute.WINDOW_MIN_MS]). Android answers "denied" by itself, with no window, once the
     * rider has refused twice; the button would then do nothing the rider can see. A window closed with no answer
     * (an empty [answers]) has nothing refused.
     */
    fun openAppPageAfter(answers: Map<String, Boolean>, elapsedMs: Long): Boolean =
        answers.values.any { !it } && elapsedMs < AlertRoute.WINDOW_MIN_MS
}
