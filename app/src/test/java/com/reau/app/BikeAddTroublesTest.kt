package com.reau.app

import com.reau.app.service.AaLinkState
import com.reau.app.service.Phase
import com.reau.app.service.Projection
import com.reau.app.ui.MainLook
import com.reau.app.ui.MainUiState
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
    fun `for the Pod the permission and the Bluetooth off are said, and not the Wi-Fi`() {
        val pod = MainUiState(podInUse = true, podPermissionMissing = true, podBluetoothOff = true, wifiRadioOff = true)
        assertEquals(listOf(MainLook.Warning.POD_PERMISSION, MainLook.Warning.POD_BLUETOOTH_OFF), addTroubles(pod))
    }
}
