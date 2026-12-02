package com.reau.app.dash

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the band and channel hint of the dash's request ([WifiHint]) is fed from and what it asks of Android. These are of the text of the source (the
 * request needs a real WifiNetworkSpecifier.Builder); what the hint decides is held by WifiHintTest.
 */
class WifiHintIsWiredTest {
    private val manager = File("src/main/java/com/reau/app/dash/DashWifiManager.kt").readText()

    @Test
    fun `the request asks for the band and the channels with the SDK checks and the build flag, and only through the decision`() {
        val request = manager.substringAfter("private fun dashNetworkRequest()").substringBefore("private class HintBuildException")
        assertTrue(request, "WifiHint.decide(\n            BuildConfig.DEBUG, hintSwitchText(), Build.VERSION.SDK_INT, WifiHint.lastDashMhz, maxHintChannels(), hintRefused," in request)
        assertTrue(request, "com.reau.app.data.RideDiagnostics.log(\"wifi\", decision.line)" in request)
        val apply = manager.substringAfter("private fun applyHint(").substringBefore("private fun buildDashRequest")
        assertTrue(apply, "if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setBand(ScanResult.WIFI_BAND_24_GHZ)" in apply)
        assertTrue(apply, "Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && plan.channels.isNotEmpty()" in apply)
        assertTrue(apply, "builder.setPreferredChannelsFrequenciesMhz(plan.channels.toIntArray())" in apply)
        assertEquals("the only call of the band", 1, Regex("""\.setBand\(""").findAll(manager).count())
        // Never both: the band only where the channels do not go (Android 14 refuses the pair at build()).
        assertTrue(apply, "} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setBand(ScanResult.WIFI_BAND_24_GHZ)" in apply)
    }

    @Test
    fun `the switch file is read only in a debug build, at each request`() {
        val switch = manager.substringAfter("private fun hintSwitchText()").substringBefore("/** The most channels")
        assertTrue(switch, "if (!BuildConfig.DEBUG) null else" in switch)
        assertTrue(switch, "File(context.filesDir, WifiHint.FILE)" in switch)
        assertEquals("debug/wifi_hint", WifiHint.FILE)
    }

    @Test
    fun `a builder that refuses the hint, or a quick unavailable of a request with it, sends the same request again without it, once per attempt`() {
        val request = manager.substringAfter("private fun dashNetworkRequest()").substringBefore("private class HintBuildException")
        assertTrue(request, "catch (e: HintBuildException)" in request && "hintRefused = true" in request)
        assertTrue(request, "WifiHint.REFUSED_LINE" in request && "return buildDashRequest(null)" in request)
        val again = manager.substringAfter("private fun askAgainWithoutHint()").substringBefore("/** Puts the band")
        assertTrue(again, "hintRefused = true" in again && "WifiHint.REFUSED_LINE" in again && "if (requests == sent) requestNetwork()" in again)
        val unavailable = manager.substringAfter("override fun onUnavailable()").substringBefore("override fun onLosing")
        assertTrue(unavailable, "WifiHint.retryWithoutDue(requestHinted && networkCallback === this, hintRefused, tookMs)) return askAgainWithoutHint()" in unavailable)
        val connect = manager.substringAfter("fun connect(ssid: String").substringBefore("requestNetwork()\n    }")
        assertTrue(connect, "hintRefused = false" in connect)
    }

    @Test
    fun `the channel of the dash is kept from a join and from the list of networks`() {
        assertTrue("(caps?.transportInfo as? WifiInfo)?.frequency?.takeIf { it > 0 }?.let { WifiHint.lastDashMhz = it }" in manager)
        assertTrue("WifiHint.noteSighting(seen, ssid, prefix)" in File("src/main/java/com/reau/app/dash/DashScan.kt").readText())
    }
}
