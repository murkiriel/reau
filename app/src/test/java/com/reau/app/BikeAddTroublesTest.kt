package com.reau.app

import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodFailure
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.ui.AddPin
import com.reau.app.ui.MainLook
import com.reau.app.ui.MainUiState
import com.reau.app.ui.addPin
import org.junit.Assert.assertEquals
import org.junit.Test

/** What "Adicionar moto" shows of what keeps a motorcycle from connecting. */
class BikeAddTroublesTest {
    private val server = Projection(phase = Phase.RUNNING, androidAuto = AaLinkState.SERVER_OFF)

    @Test
    fun `with nothing wrong the page has no warning`() = assertEquals(emptyList<MainLook.Warning>(), addTroubles(MainUiState()))

    @Test
    fun `the Wi-Fi off and Android Auto's server off are said`() {
        assertEquals(listOf(MainLook.Warning.WIFI_OFF), addTroubles(MainUiState(wifiRadioOff = true)))
        assertEquals(listOf(MainLook.Warning.SERVER_OFF), addTroubles(MainUiState(projection = server)))
    }

    @Test
    fun `under the PIN's step goes what to do with no PIN, nothing while it is asked for, and why once the session gave up`() {
        val on = Projection(phase = Phase.RUNNING, podMode = true)
        assertEquals(AddPin(null, R.string.moto_add_pin_sub), addPin(on, null))
        assertEquals(AddPin(3, null), addPin(on.copy(pod = PodLink.PIN_NEEDED), 3))
        val why = (PodFailure.entries + null).map { addPin(on.copy(pod = PodLink.GAVE_UP, podFailure = it), null).help }
        val said = listOf(PodFailure.NOT_FOUND to R.string.sub_pod_not_found, PodFailure.PIN_REFUSED to R.string.sub_pod_pin_refused, PodFailure.PIN_TIMEOUT to R.string.sub_pod_pin_timeout)
        assertEquals((PodFailure.entries.map { f -> said.single { it.first == f }.second } + R.string.sub_pod_gave_up), why)
        for (f in PodFailure.entries + null) assertEquals("no trying again once the time is over", R.string.moto_add_over, addPin(on.copy(pod = PodLink.GAVE_UP, podFailure = f), null, over = true).help)
        assertEquals("one still asked for goes on", AddPin(3, null), addPin(on.copy(pod = PodLink.PIN_NEEDED), 3, over = true))
    }

    @Test
    fun `for the Pod the permission and the Bluetooth off are said, and not the Wi-Fi`() {
        val pod = MainUiState(podInUse = true, podPermissionMissing = true, podBluetoothOff = true, wifiRadioOff = true)
        assertEquals(listOf(MainLook.Warning.POD_PERMISSION, MainLook.Warning.POD_BLUETOOTH_OFF), addTroubles(pod))
    }
}
