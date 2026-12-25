package com.reau.app.dash

import com.reau.app.dash.protocol.DashCommands
import com.reau.app.weather.RingIcon
import com.reau.app.weather.RingKind
import com.reau.app.weather.RingPage
import com.reau.app.weather.RingTone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The trial [DashTrial.ROUTE_PLACE]: off, the card is what it was; on, the destination and the road take turns with the next street, after every other use of the title. */
class DashRoutePlaceTest {
    private val scope = CoroutineScope(SupervisorJob())
    private val session = DashSession(scope)
    private var now = 100_000L
    private val logs = mutableListOf<String>()

    private val rain = TitleEntry(RingPage(RingKind.RAIN_SOON, 2, RingIcon.RAIN, RingTone.RAIN, emptyList()), "Chuva em 20 min")

    init {
        session.echo = TimedShow(ActionEcho.SHOW_MS, nowMs = { now })
        session.routePlaceTitle = RoutePlaceTitle(nowMs = { now }, log = { logs += it })
        session.infoTitle = InfoTitle(nowMs = { now })
        session.infoTitle.source = { TitleSource(listOf(rain), true, PERIOD) }
    }

    @After
    fun tearDown() {
        scope.cancel()
        DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)
    }

    private fun on() = DashTrials.apply(setOf(DashTrial.ROUTE_PLACE), NoTimeTrial.AS_NOW, debugBuild = true)

    private fun title(card: ByteArray = session.routeCardNow()): String = DashDump.outgoingTlvs(card).first { it.type == 0x05 && it.sub == 0x01 }
        .let { String(it.value, 0, it.value.size - 1, Charsets.ISO_8859_1) }

    private fun guide(meters: Int = 900) =
        session.updateNavInfo(0x14, meters, DashCommands.NAV_UNIT_METERS, 32, DashCommands.NAV_UNIT_KM_TENTHS, road = STREET)

    private fun said(destination: String = DESTINATION, road: String = ROAD) = session.routePlace(destination, road)

    private fun at(ms: Long): String {
        now = 100_000L + ms
        return title()
    }

    @Test
    fun `off, the card and the packet are what they were, whatever Android Auto says of the route`() {
        guide()
        val card = session.routeCardNow()
        val packet = session.navPacketNow()!!
        said()
        for (ms in listOf(0L, 16_000L, 38_000L)) {
            now = 100_000L + ms
            assertArrayEquals(card, session.routeCardNow())
            assertArrayEquals(packet, session.navPacketNow())
        }
        assertEquals(emptyList<String>(), logs)
    }

    @Test
    fun `on, the street, then the destination, then the street, then the road, in the card and in the packet`() {
        on()
        guide()
        said()
        assertEquals(STREET, at(0))
        assertEquals(STREET, at(STREET_MS - 1))
        assertEquals(DESTINATION, at(STREET_MS))
        assertEquals(DESTINATION, String(DashDump.outgoingTlvs(session.navPacketNow()!!).first { it.sub == 0x01 && it.type == 0x05 }.value.dropLast(1).toByteArray()))
        assertEquals(STREET, at(STREET_MS + PLACE_MS))
        assertEquals(ROAD, at(2 * STREET_MS + PLACE_MS))
    }

    @Test
    fun `on, a long destination is cut as every title is`() {
        on()
        guide()
        said("Avenida Paulista, 1000 - Bela Vista", "")
        at(0)
        assertEquals("Avenida Paulista, 1000 - Bela Vista".take(DashCommands.ROAD_MAX), at(STREET_MS))
    }

    @Test
    fun `on, with only one of the two it takes every turn, and line breaks become spaces`() {
        on()
        guide()
        said("", "Rua\nAugusta")
        at(0)
        assertEquals("Rua Augusta", at(STREET_MS))
        assertEquals("Rua Augusta", at(2 * STREET_MS + PLACE_MS))
    }

    @Test
    fun `on, near the maneuver the street only, and the turns start over after it`() {
        on()
        guide()
        said()
        at(0)
        guide(499)
        assertEquals(STREET, at(STREET_MS))
        guide(900)
        assertEquals(STREET, at(STREET_MS + 1_000))
        assertEquals(DESTINATION, at(2 * STREET_MS + 1_000))
    }

    @Test
    fun `on, a tap's name goes before it and the turns wait`() {
        on()
        guide()
        said()
        at(0)
        assertEquals(DESTINATION, at(STREET_MS))
        now = 100_000L + STREET_MS + PLACE_MS - 500
        session.echoAction("Next song")
        assertEquals("Next song", title())
        now += 1_500
        assertEquals("its turn was not spent under the name", DESTINATION, title())
    }

    @Test
    fun `on, a page of the info goes before it`() {
        on()
        session.infoTitle.enabled = true
        guide()
        said()
        assertEquals(STREET, at(0))
        assertEquals(DESTINATION, at(STREET_MS))
        assertEquals("Chuva em 20 min", at(21_000))
    }

    @Test
    fun `on, never in a call`() {
        on()
        guide()
        said()
        at(0)
        session.showCaller("Someone")
        assertEquals(STREET, at(5_000))
        assertEquals(STREET, at(STREET_MS))
        session.clearCaller()
        assertEquals("the turns waited", STREET, title())
    }

    @Test
    fun `on, with no route nothing of it is in the title`() {
        on()
        guide()
        said()
        at(0)
        session.clearNavInfo()
        assertEquals("REau", at(STREET_MS))
    }

    @Test
    fun `on, the next route does not show the one before while Android Auto has not said its own`() {
        on()
        guide()
        said()
        session.clearNavInfo()
        guide()
        at(0)
        assertEquals(STREET, at(STREET_MS))
    }

    @Test
    fun `the log says whether each text came, once per change, and never the text`() {
        on()
        guide()
        said()
        said()
        said("", ROAD)
        assertEquals(
            listOf("route in the title: destination came, current road came", "route in the title: destination did not come, current road came"),
            logs,
        )
        assertTrue(logs.none { DESTINATION in it || ROAD in it })
    }

    @Test
    fun `the guidance's route reaches the session before its figures`() {
        val live = File("src/main/java/com/reau/app/service/LiveSides.kt").readText()
        val show = live.substringAfter("private fun DashSession.showGuidance(").substringBefore("updateNavInfo(\n")
        assertTrue(show, "routePlace(guidance.destination, guidance.currentRoad)" in show)
    }

    private companion object {
        const val STREET = "Rua do Passo"
        const val DESTINATION = "Praca da Se"
        const val ROAD = "Rua Augusta"
        const val STREET_MS = RoutePlaceTitle.STREET_MS
        const val PLACE_MS = RoutePlaceTitle.PLACE_MS
        const val PERIOD = 7_000L
    }
}
