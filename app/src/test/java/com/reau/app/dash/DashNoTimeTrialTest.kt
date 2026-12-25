package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** The trials of the arrival time when the app says none ([NoTimeTrial]): as now, the card of ever; else the trial's four characters, and only in that case. */
class DashNoTimeTrialTest {
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope)

    @After
    fun tearDown() {
        scope.cancel()
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
    }

    private fun trial(noTime: NoTimeTrial) = DashTrials.apply(emptySet(), noTime, debugBuild = true)

    private fun guide(eta: String?, remaining: Long = DashCommands.REMAINING_OMIT) = session.updateNavInfo(
        0x14, 900, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, etaHHMM = eta, remainingSeconds = remaining,
    )

    private fun arrival() = String(DashDump.outgoingTlvs(session.routeCardNow()).first { it.type == 0x05 && it.sub == 0x08 }.value, Charsets.US_ASCII)

    @Test
    fun `as now, the card with no time is the one of ever`() {
        guide(null)
        val card = session.routeCardNow()
        assertEquals("0303", arrival())
        trial(NoTimeTrial.AS_NOW)
        assertArrayEquals(card, session.routeCardNow())
    }

    @Test
    fun `each trial writes its four characters when the app says neither time nor how long is left`() {
        guide(null)
        for ((noTime, text) in listOf(NoTimeTrial.KNOWN to "1234", NoTimeTrial.DASHES to "----", NoTimeTrial.SPACES to "    ")) {
            trial(noTime)
            assertEquals(noTime.key, text, arrival())
        }
    }

    @Test
    fun `with a time of arrival known nothing changes`() {
        guide("18:45")
        val card = session.routeCardNow()
        for (noTime in NoTimeTrial.entries) {
            trial(noTime)
            assertArrayEquals(noTime.key, card, session.routeCardNow())
        }
    }

    @Test
    fun `with how long is left known and no time of arrival nothing changes either`() {
        guide(null, remaining = 600)
        val card = session.routeCardNow()
        for (noTime in NoTimeTrial.entries) {
            trial(noTime)
            assertArrayEquals(noTime.key, card, session.routeCardNow())
        }
    }

    @Test
    fun `in the card itself a time of day always wins over the trial's characters`() {
        val card = DashCommands.routeCard("REau", etaHHMM = "18:45", etaNone = "----")
        assertArrayEquals(DashCommands.routeCard("REau", etaHHMM = "18:45"), card)
    }
}
