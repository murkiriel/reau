package standin.net

import android.net.ConnectivityManager.NetworkCallback
import android.net.NetworkSpecifier
import android.net.TransportInfo
import java.net.InetAddress
import standin.net.wifi.WifiInfo

/** Android's networks: the one of the phone's Wi-Fi, and what to do with a request for another. */
class ConnectivityManager(private val phone: Phone) {
    interface Phone {
        /** The network of the phone's Wi-Fi and what is known of it; null with none. */
        val joined: Pair<Network, WifiInfo>?

        fun asked(request: NetworkRequest, callback: NetworkCallback, timeoutMs: Int)

        /** [callback] is told of the Wi-Fi networks of the phone, whoever asked for them. */
        fun watched(callback: NetworkCallback)

        fun letGo(callback: NetworkCallback)
    }

    val allNetworks: Array<Network> get() = listOfNotNull(phone.joined?.first).toTypedArray()

    val activeNetwork: Network? get() = null

    fun getNetworkCapabilities(network: Network?): NetworkCapabilities? = phone.joined?.takeIf { it.first == network }?.let { NetworkCapabilities(it.second) }

    fun getLinkProperties(network: Network?): LinkProperties? = phone.joined?.takeIf { it.first == network }?.let { LinkProperties() }

    fun requestNetwork(request: NetworkRequest, callback: NetworkCallback, timeoutMs: Int) = phone.asked(request, callback, timeoutMs)

    fun requestNetwork(@Suppress("unused") request: NetworkRequest, callback: NetworkCallback) = phone.watched(callback)

    fun registerNetworkCallback(@Suppress("unused") request: NetworkRequest, callback: NetworkCallback) = phone.watched(callback)

    fun unregisterNetworkCallback(callback: NetworkCallback) = phone.letGo(callback)
}

data class Network(private val number: Int)

class NetworkCapabilities(val transportInfo: TransportInfo) {
    val networkSpecifier: NetworkSpecifier? get() = null

    fun hasTransport(type: Int): Boolean = type == android.net.NetworkCapabilities.TRANSPORT_WIFI

    fun hasCapability(@Suppress("unused") what: Int): Boolean = false
}

class LinkProperties {
    val linkAddresses: List<LinkAddress> get() = listOf(LinkAddress())
}

class LinkAddress {
    val address: InetAddress get() = InetAddress.getByName("192.168.1.50")
}

class NetworkRequest(val specifier: NetworkSpecifier?) {
    class Builder {
        private var specifier: NetworkSpecifier? = null

        fun addTransportType(@Suppress("unused") type: Int): Builder = this

        fun removeCapability(@Suppress("unused") what: Int): Builder = this

        fun setNetworkSpecifier(which: NetworkSpecifier): Builder = apply { specifier = which }

        fun build(): NetworkRequest = NetworkRequest(specifier)
    }
}

class MacAddress(private val text: String) {
    override fun toString(): String = text

    companion object {
        @JvmStatic fun fromString(text: String): MacAddress = MacAddress(text)
    }
}
