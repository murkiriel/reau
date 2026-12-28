package com.reau.app.dash

import android.content.Context
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.view.Display

/**
 * Reads the phone's Wi-Fi link to the dash for [LinkReport]. Needs no new permission (ACCESS_WIFI_STATE and
 * ACCESS_NETWORK_STATE are already in the manifest); the SSID is never read.
 *
 * The dash network's own [WifiInfo] comes first: it is the network REau asked for, and the one the dash's UDP goes
 * over. When Android has no such snapshot yet, the phone's active Wi-Fi stands in, marked as not the dash network.
 */
class PhoneLinkProbe(context: Context) {
    private val app = context.applicationContext
    private val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager

    /** One reading, or null when Android refuses it (never throws: the heartbeat that calls it must not die of a log). */
    fun read(network: Network?): LinkSample? = runCatching {
        val own = network?.let { cm.getNetworkCapabilities(it)?.transportInfo as? WifiInfo }
        @Suppress("DEPRECATION")
        val info = own ?: wifi.connectionInfo ?: return@runCatching null
        LinkSample(
            rssiDbm = info.rssi.takeIf { it > NO_RSSI },
            txMbps = info.txLinkSpeedMbps.takeIf { it > 0 },
            rxMbps = info.rxLinkSpeedMbps.takeIf { it > 0 },
            mhz = info.frequency.takeIf { it > 0 },
            powerSave = power.isPowerSaveMode,
            screenOn = OwnScreen.on(app),
            viaDashNetwork = own != null,
        )
    }.getOrNull()

    /**
     * The scan list Android already has in its cache, for [ChannelCrowd] (the ride log only). It never asks for a scan: that would disturb the video.
     * Null when Android refuses it (no location permission, Wi-Fi off).
     */
    @android.annotation.SuppressLint("MissingPermission")
    @Suppress("DEPRECATION") // ScanResult.SSID, as in DashScan: read only to leave the dash out of the count, never written
    fun readScan(): List<ChannelCrowd.Row>? = runCatching {
        wifi.scanResults.map { ChannelCrowd.Row(it.SSID.orEmpty().trim('"'), it.frequency, it.level, it.timestamp) }
    }.getOrNull()

    /**
     * What [LocalAddressRetry] needs of [network], the one that refused a bind: whether Android still knows it as a Wi-Fi network, and the phone's IPv4 address on it
     * (not a loopback or link-local one). Never throws: what Android refuses to say is "no".
     */
    fun localFacts(network: Network?): LocalAddressRetry.Facts = runCatching {
        if (network == null) return@runCatching LocalAddressRetry.NONE
        val caps = cm.getNetworkCapabilities(network)
        val alive = JoinedNetwork.usable(caps != null, caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true)
        val ip = if (alive) {
            cm.getLinkProperties(network)?.linkAddresses?.map { it.address }
                ?.firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        } else {
            null
        }
        LocalAddressRetry.Facts(alive, ip)
    }.getOrDefault(LocalAddressRetry.NONE)

    /**
     * What [TestDash] needs of [network]: the phone's addresses on it, the gateway of its IPv4 default route and, from Android 11, its DHCP server. Null with no
     * network or when Android refuses to say; never throws.
     */
    internal fun dashRoutes(network: Network?): TestDash.Routes? = runCatching {
        val link = network?.let { cm.getLinkProperties(it) } ?: return@runCatching null
        TestDash.Routes(
            phone = link.linkAddresses.map { it.address },
            gateway = TestDash.defaultGateway(link.routes.map { it.isDefaultRoute to it.gateway }),
            dhcp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) link.dhcpServerAddress else null,
        )
    }.getOrNull()

    private companion object {
        /** WifiInfo's own "no signal reading" (INVALID_RSSI is hidden from the public SDK). */
        const val NO_RSSI = -127
    }
}

/**
 * Whether the phone's own screen is lit, for the link's lines in the log: the state of the default display, as the `[device]` line reads it. Not
 * `PowerManager.isInteractive`, which stays true with the screen off while Android Auto's virtual display is up. Null when Android does not say.
 */
internal object OwnScreen {
    fun on(context: Context): Boolean? = of { context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).state }

    fun of(state: () -> Int): Boolean? = runCatching { state() }.getOrNull()?.takeIf { it != Display.STATE_UNKNOWN }?.let { it == Display.STATE_ON }
}
