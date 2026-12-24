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
    fun `the request's loss tells the sockets whether it is the held network or not, and is the link's only when it is`() {
        val held = NetworkLoss.ofRequest(300, held = 300)
        assertTrue(held.tellSockets)
        assertTrue(held.linkLost)
        val old = NetworkLoss.ofRequest(299, held = 300) // an old one said late
        assertTrue("told", old.tellSockets)
        assertFalse("and none of the link's", old.linkLost)
        val letGo = NetworkLoss.ofRequest(298, held = null) // one the manager had let go of by another way
        assertTrue(letGo.tellSockets)
        assertFalse(letGo.linkLost)
    }

    @Test
    fun `the loss of no network is nothing`() {
        for (reaction in listOf(NetworkLoss.ofRequest(null, held = 300), NetworkLoss.ofRequest(null, held = null), NetworkLoss.ofWatcher(null, null, null, inForce = true))) {
            assertFalse(reaction.tellSockets)
            assertFalse(reaction.linkLost)
        }
    }

    @Test
    fun `a watcher of one network is moved only by that network's loss`() {
        val other = NetworkLoss.ofWatcher(299, watched = 300, held = 299, inForce = true)
        assertFalse("the loss of another network is none of its business", other.tellSockets)
        assertFalse(other.linkLost)
        val ours = NetworkLoss.ofWatcher(300, watched = 300, held = 300, inForce = true)
        assertTrue(ours.tellSockets)
        assertTrue(ours.linkLost)
    }

    @Test
    fun `a watcher tells the sockets of its network even when the manager no longer holds it, and loses no link`() {
        val letGo = NetworkLoss.ofWatcher(300, watched = 300, held = null, inForce = true)
        assertTrue(letGo.tellSockets)
        assertFalse(letGo.linkLost)
        val replaced = NetworkLoss.ofWatcher(300, watched = 300, held = 301, inForce = true)
        assertTrue(replaced.tellSockets)
        assertFalse(replaced.linkLost)
    }

    @Test
    fun `a watcher the manager let go of tells the sockets and loses no link`() {
        val old = NetworkLoss.ofWatcher(300, watched = 300, held = 300, inForce = false)
        assertTrue(old.tellSockets)
        assertFalse(old.linkLost)
    }

    @Test
    fun `the networks waiting for sockets are kept one by one, newest last, and only the last few`() {
        val lost = LostNetworks(limit = 3)
        for (n in 1..3) lost.add(n)
        assertTrue((1..3).all { lost.contains(it) })
        lost.add(2) // again: not twice, and the newest
        lost.add(4) // the oldest goes
        assertFalse(lost.contains(1))
        assertTrue(listOf(2, 3, 4).all { lost.contains(it) })
        lost.add(5)
        assertFalse("2 was renewed before 3, so 3 goes first", lost.contains(3))
        assertTrue(lost.contains(2))
    }

    @Test
    fun `letting one network go leaves the others and the one not kept`() {
        val lost = LostNetworks()
        lost.add(300)
        lost.add(301)
        lost.remove(300)
        lost.remove(999)
        assertFalse(lost.contains(300))
        assertTrue(lost.contains(301))
    }
}
