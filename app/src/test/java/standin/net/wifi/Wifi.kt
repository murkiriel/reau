package standin.net.wifi

import android.net.NetworkSpecifier
import android.net.TransportInfo
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import android.os.PatternMatcher
import standin.net.MacAddress

/** The phone's Wi-Fi. */
class WifiManager(private val phone: Phone) {
    interface Phone {
        val radio: Boolean
        val list: List<ScanResult>
        val connection: WifiInfo

        /** REau asks for a scan; whether Android takes it. */
        fun scanAsked(): Boolean
    }

    val isWifiEnabled: Boolean get() = phone.radio

    val connectionInfo: WifiInfo get() = phone.connection

    val scanResults: List<ScanResult> get() = phone.list

    fun startScan(): Boolean = phone.scanAsked()
}

@Suppress("PropertyName") // Android's names
class WifiInfo(val supplicantState: SupplicantState, name: String = "<unknown ssid>", val BSSID: String? = null) : TransportInfo {
    val SSID: String = name
    val networkId: Int get() = -1
    val frequency: Int get() = 2_437
    val rssi: Int get() = -50
}

/** What a request asks for: the dash's name or its beginning, which nothing here looks at, and the [address] of its access point if it names one. */
class WifiNetworkSpecifier(val address: String?) : NetworkSpecifier() {
    class Builder {
        private var address: String? = null

        fun setSsid(@Suppress("unused") name: String): Builder = this

        fun setSsidPattern(@Suppress("unused") pattern: PatternMatcher): Builder = this

        fun setBssid(address: MacAddress): Builder = apply { this.address = address.toString() }

        fun setWpa2Passphrase(@Suppress("unused") password: String): Builder = this

        fun build(): WifiNetworkSpecifier = WifiNetworkSpecifier(address)
    }
}
