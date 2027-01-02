package com.reau.app.pod

import java.util.UUID

/** Which way an answer of the pod reached the phone: a notification of the characteristic (the phone as the client), or a write to the phone's own local server. */
enum class PodRxPath { NOTIFY, SERVER }

/** How a frame is written: without an answer from the pod (the stack's callback only says it was sent) or with one. */
enum class PodWriteKind { NO_RESPONSE, WITH_RESPONSE }

/**
 * The decisions of the Bluetooth link to the pod that need no Bluetooth to be taken: the identifiers, the kind of write a characteristic takes, how a
 * disconnection is read, which descriptors to write to hear the pod, when the link is ready for [PodSession], and the permissions of an Android version.
 * [AndroidPodTransport] only does what these say, so each of them is tested on the JVM.
 */
@Suppress("TooManyFunctions") // one small decision per function, each tested alone; splitting them would only scatter the same link
object PodGatt {
    /** The service the pod advertises and offers; the scan is filtered by it. */
    val SERVICE_UUID: UUID = UUID.fromString("01FF0100-BA5E-F4EE-5CA1-EB1E5E4B1CE0")

    /** The one characteristic: the phone writes frames to it, and the pod answers on it (a notification) or on the phone's own copy of it (a write to the local server). */
    val CHARACTERISTIC_UUID: UUID = UUID.fromString("01FF0101-BA5E-F4EE-5CA1-EB1E5E4B1CE0")

    /** The standard descriptor that turns notifications on. */
    val CLIENT_CONFIG_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    /** Calm between the end of the discovery of the services and the first frame: a pod ends the link when it is written to sooner. */
    const val SETTLE_MS = 200L

    /** The longest the link waits for the descriptors before it is ready anyway (a descriptor whose answer never comes holds nothing). */
    const val DESCRIPTOR_WAIT_MS = 600L

    /** The longest the phone waits for its own server to say the pod's service was added, before it gives up without connecting. */
    const val SERVER_WAIT_MS = 3_000L

    /** How long a device found by a scan can be connected to: the pod advertises for about 30 s after the ignition, and a direct connection by address was seen to fail and to eat that window. */
    const val FOUND_VALID_MS = 30_000L

    // The characteristic properties, as Android's BluetoothGattCharacteristic names them (bit values of the Bluetooth specification).
    const val PROPERTY_READ = 0x02
    const val PROPERTY_WRITE_NO_RESPONSE = 0x04
    const val PROPERTY_WRITE = 0x08
    const val PROPERTY_NOTIFY = 0x10
    const val PROPERTY_INDICATE = 0x20

    /** What the phone's local copy of the characteristic says it takes: both kinds of write (so the pod can use either). */
    const val SERVER_PROPERTIES = PROPERTY_WRITE or PROPERTY_WRITE_NO_RESPONSE

    /** The statuses of a disconnection the pod's side or the phone's side ends (the Bluetooth stack's own numbers). */
    private const val STATUS_PEER_TERMINATED = 19
    private const val STATUS_LOCAL_TERMINATED = 22

    /** The kind of write for a characteristic with these [properties]: without an answer when it takes that, else with one; null when it takes neither. */
    fun writeKind(properties: Int): PodWriteKind? = when {
        properties and PROPERTY_WRITE_NO_RESPONSE != 0 -> PodWriteKind.NO_RESPONSE
        properties and PROPERTY_WRITE != 0 -> PodWriteKind.WITH_RESPONSE
        else -> null
    }

    /**
     * Why a link ended, from the stack's [status] and whether the phone had asked for the end ([phoneAsked]). The phone's own request wins whatever the number says;
     * a pod that ends it (status 19) advertises again at once, so it is tried again soon; anything else is a lost link or a connection that did not come up.
     */
    fun dropCause(status: Int, phoneAsked: Boolean): PodDropCause = when {
        phoneAsked || status == STATUS_LOCAL_TERMINATED -> PodDropCause.LOCAL
        status == STATUS_PEER_TERMINATED -> PodDropCause.POD
        else -> PodDropCause.OTHER
    }

    /** What the stack's [status] for the strength of a link says of it: with anything but a success there is none to measure. */
    fun signal(status: Int): PodSignal = if (status == 0) PodSignal.HEARD else PodSignal.NONE

    /**
     * The descriptors to write to hear the pod through notifications: the standard one, when the characteristic has it ([present]), written once. A pod seen on the bench has none (nor any
     * other): then nothing is turned on and nothing is waited for, since its answers come to the phone's local server.
     */
    fun descriptorsToEnable(present: Collection<UUID>): List<UUID> = listOf(CLIENT_CONFIG_UUID).filter { it in present }

    /** Whether to ask Android for notifications of the characteristic at all: only when it has the descriptor that turns them on. Never something the link depends on. */
    fun shouldEnableNotifications(present: Collection<UUID>): Boolean = CLIENT_CONFIG_UUID in present

    /** The value that turns on what the characteristic [properties] offer: indications when it offers only those, else notifications. */
    fun enableValue(properties: Int): ByteArray =
        if (properties and PROPERTY_INDICATE != 0 && properties and PROPERTY_NOTIFY == 0) byteArrayOf(2, 0) else byteArrayOf(1, 0)

    /** Whether a name in an advertisement is a pod's own: "RE_DISP", in any case, followed by anything. */
    fun isPreferredName(name: String?): Boolean = name != null && name.startsWith(PREFERRED_NAME, ignoreCase = true)

    /** How long the other devices that offer the pod's service wait for a pod named as one: after this, with no such pod seen in the window, the first of them is taken. */
    const val OTHERS_GRACE_MS = 3_000L

    private const val PREFERRED_NAME = "RE_DISP"

    /**
     * How long a device the rider left at its PIN screen gives way: one not named as a pod is not taken at all, so the two first scan windows of the next search are for any other; one named as a
     * pod only loses its turn, since it may well be the rider's own, switched off to read something.
     */
    const val LEFT_HOLD_MS = 45_000L

    /** The devices the rider left at their PIN screen, by key, with the time: in memory only, and longer than one search, since the next Ligar is what looks for another one. */
    class LeftDevices {
        private val leftAt = HashMap<String, Long>()

        fun add(key: String, nowMs: Long) {
            leftAt[key] = nowMs
        }

        /** Whether [key] was left too recently at [nowMs] to have its turn back. */
        fun held(key: String, nowMs: Long): Boolean = leftAt[key]?.let { nowMs - it < LEFT_HOLD_MS } == true

        companion object {
            /** The ones of this process. */
            val shared = LeftDevices()
        }
    }

    /** Whether a characteristic is a pod's: it takes a write without an answer. */
    fun isPodCharacteristic(properties: Int): Boolean = properties and PROPERTY_WRITE_NO_RESPONSE != 0

    /**
     * Chooses the device of one scan window among those that offer the pod's service (the scan's filter already did that): nothing is thrown away because of its name. One named as a pod is
     * ("RE_DISP", any case) is taken at once; the others only when none of those showed within [OTHERS_GRACE_MS] of the first of them ([chosen] says). A device [reject]ed (it
     * turned out not to be a pod) is never taken again. One that [failed] before it proved to be the pod waits those seconds too, whatever its name, and goes behind: first the ones whose PIN did not
     * fail, among them the ones named as a pod, among them the ones that dropped fewer links, then the first seen. After a PIN that failed, that device is not taken at all until another one is being
     * tried ([trying]). For [LEFT_HOLD_MS] after the rider [left] a device: named as a pod, it waits those seconds too and goes behind the others named as one, but before any that is not;
     * not named as one, it is not taken, alone or not. The name counts from the first result that brings it. [D] is the platform's device; [key] tells one device from another and is never said anywhere.
     */
    class ScanPicker<D : Any>(private val leftDevices: LeftDevices = LeftDevices()) {
        /** A device taken: its [key] and the [device]. */
        class Pick<D>(val key: String, val device: D)

        private class Seen<D>(val device: D, val named: Boolean)

        private var preferred: Pick<D>? = null

        /** What the window saw that is not taken at once: the devices not named as a pod, and those that failed. */
        private val waiting = LinkedHashMap<String, Seen<D>>()
        private val rejected = HashSet<String>()
        private var firstWaitingAtMs: Long? = null

        /** What failed in this search: the links dropped and the PINs not taken, by device. */
        private val drops = HashMap<String, Int>()
        private val pinFails = HashMap<String, Int>()
        private var passOverPinFails = false

        /** How many devices other than a pod named as one a window has seen (a count only: no name is kept). */
        val othersSeen: Int get() = waiting.values.count { !it.named }

        /** Forgets what the last window saw (not what was rejected, nor what failed). */
        fun newWindow() {
            preferred = null
            waiting.clear()
            firstWaitingAtMs = null
        }

        /** The rider started a new search: nothing has failed in it. */
        fun newSearch() {
            drops.clear()
            pinFails.clear()
            passOverPinFails = false
        }

        /** A device is never taken again. */
        fun reject(key: String) {
            rejected += key
            forgetSeen(key)
        }

        /** A device did not prove to be the pod: its PIN was refused or never typed ([atPin]), or its link did not come up or dropped before that. */
        fun failed(key: String, atPin: Boolean) {
            val counts = if (atPin) pinFails else drops
            counts[key] = (counts[key] ?: 0) + 1
            if (atPin) passOverPinFails = true
            forgetSeen(key)
        }

        /** The rider left the device [key] at its PIN screen. */
        fun left(key: String, nowMs: Long) = leftDevices.add(key, nowMs)

        /** The device [key] is being tried: when it is another one than those whose PIN failed, these are in the line again. */
        fun trying(key: String) {
            if (key !in pinFails) passOverPinFails = false
        }

        private fun forgetSeen(key: String) {
            if (preferred?.key == key) preferred = null
            waiting.remove(key)
        }

        /** A result of the scan. True when it is the first device of the window that is not taken at once (the moment the wait for one that is begins). */
        fun offer(key: String, name: String?, device: D, nowMs: Long): Boolean {
            if (key in rejected || leftDevices.held(key, nowMs) && !isPreferredName(name)) return false
            val named = isPreferredName(name)
            val behind = leftDevices.held(key, nowMs) || key in drops || key in pinFails
            if (named && !behind) {
                if (preferred == null) preferred = Pick(key, device)
                return false
            }
            val first = firstWaitingAtMs == null
            if (first) firstWaitingAtMs = nowMs
            waiting.getOrPut(key) { Seen(device, named) }
            return first
        }

        /** The device taken at [nowMs]: the one named as a pod, else the first in line once [OTHERS_GRACE_MS] has passed since the first of them; null while there is none to take. */
        fun chosen(nowMs: Long): Pick<D>? {
            val first = firstWaitingAtMs
            val waited = first != null && nowMs - first >= OTHERS_GRACE_MS
            return preferred ?: if (waited) firstInLine(nowMs) else null
        }

        private fun firstInLine(nowMs: Long): Pick<D>? = waiting.entries
            .filterNot { passOverPinFails && it.key in pinFails }
            .minWithOrNull(compareBy({ pinFails[it.key] ?: 0 }, { !it.value.named }, { leftDevices.held(it.key, nowMs) }, { drops[it.key] ?: 0 }))
            ?.let { Pick(it.key, it.value.device) }
    }

    /** Whether a write that reached the phone's local server is answered with success: to the pod's characteristic, whole (not prepared, from the start of the value). Ready or not. */
    fun serverAnswerIsSuccess(rightCharacteristic: Boolean, prepared: Boolean, offset: Int): Boolean = rightCharacteristic && !prepared && offset == 0

    /**
     * Whether a write to the local server, from the device [writer], is of another device than the [pod] that the link is with (or is being made with): then it is answered and goes nowhere. Some phones may name one device by
     * two addresses, so another address alone does not say it: the pod must already have written by its own in this link ([podWrote]). With no pod at all there is no link and nothing reaches the session.
     */
    fun fromAnother(writer: String?, pod: String?, podWrote: Boolean): Boolean =
        pod != null && writer != null && !writer.equals(pod, ignoreCase = true) && podWrote

    /** Whether what the pod wrote to the local server goes on to the session: only while the link is ready, and only if it is not empty. The lab's observer sees it either way. */
    fun reachesSession(linkReady: Boolean, size: Int): Boolean = linkReady && size > 0

    /** The steps of a connection, in the order that is obligatory: the pod is a client of the phone as well, and ends the link within half a second if the phone has no server with the service. */
    enum class ConnectStep { OPEN_SERVER, ADD_SERVICE, AWAIT_SERVICE_ADDED, CONNECT }

    /** The steps of a connection, in order. The connection to the pod is the last one, and comes only after the server said the service was added. */
    fun connectSteps(): List<ConnectStep> = listOf(ConnectStep.OPEN_SERVER, ConnectStep.ADD_SERVICE, ConnectStep.AWAIT_SERVICE_ADDED, ConnectStep.CONNECT)

    /** Whether the server's answer to adding the pod's service says it is there: a success status, for the pod's service. */
    fun serviceAdded(status: Int, service: UUID?): Boolean = status == 0 && service == SERVICE_UUID

    /** Why a scan cannot even start: the rider has not allowed the nearby devices ([PERMISSION], the rider's to give) or the phone's Bluetooth is off or the phone has none ([BLUETOOTH]). */
    enum class ScanBlock { PERMISSION, BLUETOOTH }

    /**
     * What stops a scan before it is asked of Android, or null when nothing does. The permission comes first and is told alone: with it missing the log must not say the Bluetooth is off (it
     * may well be on; [bluetoothOn] needs no permission to read, but the scanner does).
     */
    fun scanBlock(permitted: Boolean, bluetoothOn: Boolean): ScanBlock? = when {
        !permitted -> ScanBlock.PERMISSION
        !bluetoothOn -> ScanBlock.BLUETOOTH
        else -> null
    }

    /** Whether a scan that Android took can find anything on an Android of this [sdk]: on 10 and 11 one taken with the phone's Location off brings no result, and nothing else says so. */
    fun scanSees(sdk: Int, locationOn: () -> Boolean): Boolean = !PodPermissions.needsLocationSwitch(sdk) || locationOn()

    /** The line of the ride log for a scan that cannot start, one for each cause. */
    fun scanBlockLine(block: ScanBlock): String = when (block) {
        ScanBlock.PERMISSION -> "scan: the nearby devices permission is missing, the pod will not be found until it is given"
        ScanBlock.BLUETOOTH -> "scan: Bluetooth is off or not there"
    }

    /**
     * The scans come again every 30 s with the same trouble: this says each cause once, and again only when the cause changes or after a scan that did start ([started]; the rider fixed it and it came
     * back).
     */
    class ScanBlockNote {
        private var told: ScanBlock? = null

        /** The line to write for a scan blocked by [block], or null when it was the last thing said. */
        fun line(block: ScanBlock): String? {
            if (block == told) return null
            told = block
            return scanBlockLine(block)
        }

        /** A scan started: the next block is news again. */
        fun started() {
            told = null
        }
    }

    /** Whether a device found by a scan at [foundAtMs] can still be connected to at [nowMs]. */
    fun foundIsFresh(foundAtMs: Long?, nowMs: Long): Boolean = foundAtMs != null && nowMs - foundAtMs in 0..FOUND_VALID_MS

    /** The properties as the lab shows them: `WRITE_NO_RESPONSE|NOTIFY`, or `none`. */
    fun describeProperties(properties: Int): String {
        val names = listOf(
            PROPERTY_READ to "READ", PROPERTY_WRITE_NO_RESPONSE to "WRITE_NO_RESPONSE", PROPERTY_WRITE to "WRITE",
            PROPERTY_NOTIFY to "NOTIFY", PROPERTY_INDICATE to "INDICATE",
        ).filter { properties and it.first != 0 }.map { it.second }
        return if (names.isEmpty()) "none" else names.joinToString("|")
    }

    /** The status of a Bluetooth callback in words, for the lab and the log (the number first, then what is known of it). */
    fun describeStatus(status: Int): String = when (status) {
        0 -> "0 (ok)"
        STATUS_PEER_TERMINATED -> "$status (the pod ended the link)"
        STATUS_LOCAL_TERMINATED -> "$status (the phone ended the link)"
        8 -> "$status (the link timed out)"
        133 -> "$status (generic error)"
        else -> status.toString()
    }

    /**
     * When the link is ready for [PodSession] after the services were found: [SETTLE_MS] later at the soonest, and only once the descriptors are written ([descriptorsDone]), or
     * [DESCRIPTOR_WAIT_MS] after the discovery at the latest. Pure: the transport tells it the times and posts a check for [nextCheckMs].
     */
    class StartGate(private val discoveredAtMs: Long) {
        var descriptorsDone = false

        fun ready(nowMs: Long): Boolean =
            nowMs - discoveredAtMs >= SETTLE_MS && (descriptorsDone || nowMs - discoveredAtMs >= DESCRIPTOR_WAIT_MS)

        /** When to look again: the end of the calm while the descriptors are done, else the end of the wait for them (the check is also made when a descriptor ends). */
        fun nextCheckMs(): Long = discoveredAtMs + if (descriptorsDone) SETTLE_MS else DESCRIPTOR_WAIT_MS
    }
}

/**
 * What the Bluetooth link to the pod asks of the rider on each Android: from Android 12 the two "nearby devices" permissions (the scan does not derive a place
 * from what it finds, so it is declared as such); on Android 10 and 11 the fine location, which the scan needs and the app already asks for.
 */
object PodPermissions {
    private const val P = "android.permission."
    const val SCAN = P + "BLUETOOTH_SCAN"
    const val CONNECT = P + "BLUETOOTH_CONNECT"
    const val FINE_LOCATION = P + "ACCESS_FINE_LOCATION"

    /** The two of Android 10 and 11 that the manifest declares (up to Android 11): nothing asks for them at run time, the permissions page only explains them. */
    const val LEGACY = P + "BLUETOOTH"
    const val LEGACY_ADMIN = P + "BLUETOOTH_ADMIN"
    private const val ANDROID_12 = 31

    /** The permissions to ask at run time on a phone of this [sdk]. */
    fun required(sdk: Int): List<String> = if (sdk >= ANDROID_12) listOf(SCAN, CONNECT) else listOf(FINE_LOCATION)

    /** Those of [required] not yet [granted]. */
    fun missing(sdk: Int, granted: (String) -> Boolean): List<String> = required(sdk).filterNot(granted)

    /** Whether the system's location switch also has to be on for a scan to find anything (Android 10 and 11). */
    fun needsLocationSwitch(sdk: Int): Boolean = sdk < ANDROID_12
}
