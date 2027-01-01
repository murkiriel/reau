package com.reau.app.bikes

import com.reau.app.dash.DashPairing
import com.reau.app.pod.PodStore
import com.reau.app.settings.PanelType

/**
 * The pairing of one motorcycle, whole: all that the connection reads of it. [id] is the dash's Wi-Fi name or the Pod's Bluetooth address. Kept encrypted ([BikeLinkStore]) while another motorcycle's is in use; nothing of
 * it goes to a log or to a file that is shared, and its text says nothing of it.
 */
internal data class BikeLink(
    val id: String,
    /** The dash's Wi-Fi password, as it was typed; a Pod has none. */
    val password: String = "",
    /** The phone joined this dash's Wi-Fi from REau, or the Pod took the PIN: it did connect. */
    val proven: Boolean = false,
    /** The dash's access points that Android lets REau join ([DashPairing.joinedPoints]). */
    val points: List<Int> = emptyList(),
) {
    override fun toString(): String = "BikeLink"

    /** One field to a line, the password last: nothing of it is changed. */
    fun record(): String = listOf(id, if (proven) "1" else "0", points.joinToString(" "), password).joinToString("\n")

    companion object {
        private const val FIELDS = 4

        fun of(record: String): BikeLink? {
            val fields = record.split("\n", limit = FIELDS)
            if (fields.size != FIELDS || fields[0].isEmpty()) return null
            return BikeLink(fields[0], fields[3], fields[1] == "1", fields[2].split(' ').mapNotNull { it.toIntOrNull() })
        }
    }
}

/** Where the connection reads the pairing in use of one kind of panel: one at a time, in the file where it always was. */
internal interface LinkSlot {
    /** Something is there and cannot be read now, or not all of it (the Keystore): not the same as none. */
    val unreadable: Boolean

    /** The pairing in use; null with none. */
    fun read(): BikeLink?

    /** Puts [link] in the place of what is there, whole; null leaves none, as "Esquecer" does. False when it did not go to the disk. */
    fun write(link: BikeLink?): Boolean

    /** Android already let REau join the dash [id]: it is among the last ones joined. */
    fun joined(id: String): Boolean = false
}

internal class DashSlot(private val pairing: DashPairing) : LinkSlot {
    // The password alone too: it reads as the factory's, which would be kept over the rider's own.
    override val unreadable: Boolean get() = pairing.ssidUnreadable || pairing.ssid.isNotEmpty() && pairing.passwordUnreadable

    override fun read(): BikeLink? =
        pairing.ssid.takeIf { it.isNotEmpty() }?.let { BikeLink(it, pairing.password, proven = pairing.joinedSsid == it, pairing.joinedPoints) }

    override fun write(link: BikeLink?): Boolean =
        if (link == null) pairing.swap("") else pairing.swap(link.id, link.password, link.proven, link.points)

    override fun joined(id: String): Boolean = id in pairing.joinedSsids
}

internal class PodSlot(private val store: PodStore) : LinkSlot {
    override val unreadable: Boolean get() = store.addressUnreadable

    override fun read(): BikeLink? = store.address?.let { BikeLink(it, proven = store.paired) }

    override fun write(link: BikeLink?): Boolean = store.swap(link?.id, link?.proven == true)
}

/** The place of each kind of panel. */
internal fun linkSlots(dash: DashPairing, pod: PodStore): Map<PanelType, LinkSlot> = mapOf(PanelType.DASH to DashSlot(dash), PanelType.POD to PodSlot(pod))
