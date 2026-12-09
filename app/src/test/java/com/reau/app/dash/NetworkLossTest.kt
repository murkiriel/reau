package com.reau.app.dash

import org.junit.Assert.assertEquals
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

    @Test
    fun `the sockets of the lost network are told whether it is the held one or not`() {
        val told = mutableListOf<Int>()
        assertTrue("the held one's loss is the link's", NetworkLoss.heard(300, held = 300) { told.add(it) })
        assertFalse("an old one said late is told and is not the link's", NetworkLoss.heard(299, held = 300) { told.add(it) })
        assertFalse("one the manager had let go of is told and is not the link's", NetworkLoss.heard(298, held = null) { told.add(it) })
        assertEquals(listOf(300, 299, 298), told)
    }

    @Test
    fun `the sockets are told before it is asked whose loss it is`() {
        val steps = mutableListOf<String>()
        val lost = object {
            override fun equals(other: Any?): Boolean {
                steps += "judged"
                return false
            }

            override fun hashCode() = 0
        }
        NetworkLoss.heard(lost, held = 300) { steps.add("told") }
        assertEquals(listOf("told", "judged"), steps)
    }

    @Test
    fun `the loss of no network is told to nobody`() {
        val told = mutableListOf<Int>()
        assertFalse(NetworkLoss.heard(null, held = 300) { told.add(it) })
        assertFalse(NetworkLoss.heard(null, held = null) { told.add(it) })
        assertTrue(told.isEmpty())
    }
}
