package com.reau.app

/**
 * Which kind of device a test is running on, and whether a test may change the system of that device. Pure (strings in, answer out), so the JVM tests hold it;
 * `TestDevice` (androidTest) feeds it with `Build` and the run's arguments.
 *
 * The tests that change what belongs to the whole phone (the Wi-Fi, the system's location, `dumpsys battery`, doze, battery saver, the screen, the battery
 * exemption) run on an emulator, or on a phone only when the run says so with `-e allowDeviceChanges true`. On 04/12/2026 they ran on a real phone by mistake
 * and left it with a simulated battery, forced doze and no exemption.
 */
object DeviceKind {
    /** The name of the instrumentation argument that lets the tests change a real phone's system. */
    const val ALLOW_ARGUMENT = "allowDeviceChanges"

    /** The `Build.HARDWARE` of the emulators (the Android Studio and managed-device images, the old ones, VirtualBox-based ones). */
    private val EMULATOR_HARDWARE = setOf("ranchu", "goldfish", "vbox86", "vbox86p")

    private val EMULATOR_PRODUCT = Regex("sdk_gphone|sdk_google|sdk_phone|sdk_atd|google_sdk|emulator|simulator|vbox")
    private val EMULATOR_FINGERPRINT = Regex("^generic|/sdk_gphone|/sdk_google|/sdk_phone|/emulator|/vbox")
    private val EMULATOR_MODEL = Regex("emulator|android sdk built for|sdk_gphone")

    /**
     * True when the strings are an emulator's. A plain "generic" inside the fingerprint is NOT enough (a generic system image on a real phone has it, and
     * must be treated as a phone): the emulators are told by their hardware (ranchu, goldfish), their product or model, or a fingerprint that starts with "generic".
     */
    fun looksLikeEmulator(fingerprint: String?, hardware: String?, product: String?, model: String?, manufacturer: String? = null): Boolean {
        val hw = hardware.orEmpty().lowercase()
        val pr = product.orEmpty().lowercase()
        val fp = fingerprint.orEmpty().lowercase()
        val md = model.orEmpty().lowercase()
        return hw in EMULATOR_HARDWARE ||
            EMULATOR_PRODUCT.containsMatchIn(pr) ||
            EMULATOR_FINGERPRINT.containsMatchIn(fp) ||
            EMULATOR_MODEL.containsMatchIn(md) ||
            manufacturer.orEmpty().equals("Genymotion", ignoreCase = true)
    }

    /** A test that changes the system may run on an emulator, or anywhere when the run was started with `-e allowDeviceChanges true`. */
    fun mayChangeTheSystem(emulator: Boolean, allowArgument: String?): Boolean = emulator || allowArgument?.trim().equals("true", ignoreCase = true)
}
