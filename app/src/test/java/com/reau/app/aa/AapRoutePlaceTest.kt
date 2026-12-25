package com.reau.app.aa

import com.google.protobuf.Message
import com.reau.app.aa.proto.NavigationStatus
import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The destination and the current road of Android Auto's messages are read only under the trial [DashTrial.ROUTE_PLACE]: off, the guidance is what it was, message by message. */
class AapRoutePlaceTest {
    private val seen = mutableListOf<NavGuidance>()
    private val control = AapControlNavigation { seen += it }

    @After
    fun tearDown() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun on() = DashTrials.apply(setOf(DashTrial.ROUTE_PLACE), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun send(type: Int, proto: Message) = control.execute(AapMessage(Channel.ID_NAV, type, proto))

    private fun state(destination: String?) {
        val state = NavigationStatus.NavigationState.newBuilder().addSteps(NavigationStatus.NavigationStep.newBuilder().buildPartial())
        destination?.let { state.addDestinations(NavigationStatus.NavigationDestination.newBuilder().setAddress(it).buildPartial()) }
        send(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_STATE_VALUE, state.buildPartial())
    }

    private fun position(road: String?) {
        val position = NavigationStatus.NavigationCurrentPosition.newBuilder()
        road?.let { position.setCurrentRoad(NavigationStatus.NavigationRoad.newBuilder().setName(it).buildPartial()) }
        send(NavigationStatus.MsgType.INSTRUMENT_CLUSTER_NAVIGATION_CURRENT_POSITION_VALUE, position.buildPartial())
    }

    @Test
    fun `off, neither text is read and a change of them publishes nothing`() {
        state("Praca da Se")
        position("Rua Augusta")
        val count = seen.size
        state("Another")
        position("Another")
        assertEquals("nothing new to publish", count, seen.size)
        assertEquals("", seen.last().destination)
        assertEquals("", seen.last().currentRoad)
    }

    @Test
    fun `on, both are read, and a message without one keeps it`() {
        on()
        state("Praca da Se")
        position("Rua Augusta")
        state(null)
        position(null)
        assertEquals("Praca da Se", seen.last().destination)
        assertEquals("Rua Augusta", seen.last().currentRoad)
    }
}
