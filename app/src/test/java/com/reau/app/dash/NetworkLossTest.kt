package com.reau.app.dash

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whose loss it is ([NetworkLoss]): only the network the link holds now. The network is a number here (a JVM test has no Android `Network`). */
class NetworkLossTest {
    @Test
    fun `the loss of the network held is the link's`() {
        assertTrue(NetworkLoss.isCurrent(lost = 300, held = 300))
    }

    @Test
    fun `an old network lost late, after the new one came, is not the link's`() {
        assertFalse(NetworkLoss.isCurrent(lost = 300, held = 301))
    }

    @Test
    fun `a loss with nothing held, the network already forgotten, is not the link's`() {
        assertFalse(NetworkLoss.isCurrent(lost = 300, held = null))
        assertFalse(NetworkLoss.isCurrent(lost = null, held = null))
        assertFalse(NetworkLoss.isCurrent(lost = null, held = 300))
    }
}
