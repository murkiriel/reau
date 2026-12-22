package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Who sees the dash's notice of the phone's own lock. */
class LockPillRuleTest {
    private val ready = Projection(phase = Phase.RUNNING, dash = DashLink.READY)

    private fun why(state: Projection = ready, lockMode: Boolean = true, locked: Boolean? = true, reau: Boolean = false) =
        LockPillRule.ineligible(state, { lockMode }, { locked }, reau)

    @Test
    fun `eligible with the dash ready, the switch on, the phone locked and REau's lock off`() = assertNull(why())

    @Test
    fun `only the running projection with a ready dash`() {
        for (phase in Phase.entries - Phase.RUNNING) assertEquals(phase.name, "dash", why(ready.copy(phase = phase)))
        for (dash in DashLink.entries - DashLink.READY) assertEquals(dash.name, "dash", why(ready.copy(dash = dash)))
    }

    @Test
    fun `not the wallpaper, the Tripper Pod or the network server`() {
        assertEquals("dash", why(ready.copy(card = true)))
        assertEquals("dash", why(ready.copy(podMode = true)))
        assertEquals("dash", why(ready.copy(networkServer = true)))
    }

    @Test
    fun `the switch, the lock screen and REau's own lock`() {
        assertEquals("off", why(lockMode = false))
        assertEquals("unlocked", why(locked = false))
        assertEquals("a lock screen not read is not locked", "unlocked", why(locked = null))
        assertEquals("reau-lock", why(reau = true))
    }

    @Test
    fun `nothing is read while the projection is not for it`() {
        val never = { error("read") }
        assertEquals("dash", LockPillRule.ineligible(Projection(), never, never, false))
        assertEquals("off", LockPillRule.ineligible(ready, { false }, never, false))
    }
}
