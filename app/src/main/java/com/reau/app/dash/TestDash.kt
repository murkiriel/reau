package com.reau.app.dash

import java.net.Inet4Address
import java.net.InetAddress

/**
 * Where the dash is under the trial [DashTrial.TEST_DASH], for a test phone in the dash's place: a phone's hotspot gives itself an address of its own, so the dash is the
 * gateway of the network REau joined (the DHCP server where there is no default route). Pure: [PhoneLinkProbe.dashRoutes] reads Android, this decides.
 * On 192.168.1.x, the bike's network, and whenever something is missing, the destinations are those of always.
 */
internal object TestDash {
    /** What the phone knows of the dash's network: its own addresses on it, the gateway of the IPv4 default route and the DHCP server (Android 11 on). */
    data class Routes(val phone: List<InetAddress>, val gateway: InetAddress?, val dhcp: InetAddress?)

    /** Why the trial is on and the destinations stayed those of always. */
    enum class Kept(val why: String) {
        NO_NETWORK("Android said nothing of the network"),
        BIKE_NETWORK("the phone's address is 192.168.1.x, as on the bike's network"),
        NO_ADDRESS("the phone has no IPv4 address on the network"),
        NO_GATEWAY("the network has neither a gateway nor a DHCP server"),
    }

    sealed interface Choice {
        /** The destinations of always; [kept] is null with the trial off. */
        data class Usual(val kept: Kept?) : Choice

        /** The dash is at [dash], which [from] said. */
        data class Phone(val dash: InetAddress, val from: String) : Choice
    }

    /**
     * The choice for a link that opens now. [routes] is null when there is no network or Android refuses to say; [bound] is the address the sockets are bound to
     * ([LocalAddressRetry]), one of the phone's too: on 192.168.1.x it keeps the usual destinations, whatever was read.
     */
    fun choose(on: Boolean, routes: Routes?, bound: InetAddress? = null): Choice {
        if (!on) return Choice.Usual(null)
        if (routes == null) return Choice.Usual(Kept.NO_NETWORK)
        val own = (routes.phone + listOfNotNull(bound)).filter { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        val gateway = routes.gateway?.takeIf(::named)
        val dhcp = routes.dhcp?.takeIf(::named)
        return when {
            own.any(::onBikeSubnet) -> Choice.Usual(Kept.BIKE_NETWORK)
            own.isEmpty() -> Choice.Usual(Kept.NO_ADDRESS)
            gateway != null -> Choice.Phone(gateway, "the network's gateway")
            dhcp != null -> Choice.Phone(dhcp, "the DHCP server")
            else -> Choice.Usual(Kept.NO_GATEWAY)
        }
    }

    /** The gateway of the IPv4 default route among [routes], each one as whether it is a default route and its gateway; null with none. */
    fun defaultGateway(routes: List<Pair<Boolean, InetAddress?>>): InetAddress? =
        routes.firstNotNullOfOrNull { (isDefault, gateway) -> gateway?.takeIf { isDefault && named(it) } }

    /** The ride log's line for [choice]; null with the trial off. */
    fun line(choice: Choice): String? = when (choice) {
        is Choice.Phone -> "test dash: commands and video go to ${choice.dash.hostAddress} (${choice.from})"
        is Choice.Usual -> choice.kept?.let { "test dash: on, but the destinations are the usual ones: ${it.why}" }
    }

    private fun named(a: InetAddress) = a is Inet4Address && !a.isAnyLocalAddress

    private fun onBikeSubnet(a: InetAddress): Boolean {
        val bike = InetAddress.getByName(DashSocket.DASH_IP).address
        return (0 until SUBNET_BYTES).all { a.address[it] == bike[it] }
    }

    /** The bike's network is a /24. */
    private const val SUBNET_BYTES = 3
}
