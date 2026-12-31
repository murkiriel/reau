package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small card "Onde estacionei": a compass that stands still, with nothing of the phone's compass behind it, and a height that does not follow the line. No JVM test draws it, so its text is read. */
class TripParkedStillCardTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private val card = source("ui/TripParkedCard.kt")
    private val dial = source("ui/TripParkedDial.kt")

    @Test
    fun `the needle does not turn, and one constant alone brings the turning one back`() {
        assertFalse(PARKED_ARROW_TURNS)
        assertTrue("when (parkedFace(card.near, PARKED_ARROW_TURNS)) {\n        ParkedFace.NEAR -> ParkedNearMark(DIAL)\n" in card)
        assertTrue("ParkedFace.TURNING -> ParkedDial({ parkedArrow(card.bearing, heading()) }, DIAL)\n" in card)
        assertTrue("ParkedFace.STILL -> ParkedStillDial(DIAL)\n" in card)
        assertEquals("in both layouts", 2, Regex("""ParkedCompass\(card, heading\)\n""").findAll(card).count())
        assertTrue("ParkedWatch(TripParkedSense.phone(context) { view.display?.rotation ?: 0 }, turns = PARKED_ARROW_TURNS)" in source("ui/TripHomeCard.kt"))
    }

    @Test
    fun `the still dial is a drawing with its needle at 35 degrees and no words`() {
        val still = dial.substringAfter("internal fun ParkedStillDial(size: Dp) {").substringBefore("\n}\n")
        assertTrue(still, "dial(ink, STILL_ARROW)" in still && "Canvas(Modifier.size(size).testTag(\"parked_dial\"))" in still)
        assertFalse(still, "contentDescription" in still || "stringResource" in still || "semantics" in still)
        assertTrue("private const val STILL_ARROW = 35f\n" in dial)
    }

    @Test
    fun `close by the line says it in place of the metres, and the drawing stands still with no words`() {
        assertTrue("if (card.near) nearby else card.meters?.let { TripParkedLook.distance(numbers, it) }," in card)
        assertTrue("val nearby = stringResource(R.string.parked_nearby)\n" in card)
        val mark = dial.substringAfter("internal fun ParkedNearMark(size: Dp) {").substringBefore("\n}\n")
        assertTrue(mark, "Box(Modifier.size(size).testTag(\"parked_near\"), Alignment.Center)" in mark && "MsIcon(R.drawable.ic_ms_two_wheeler, size * BIKE, colors.onPrimary)" in mark)
        assertTrue("if (LocalREauDark.current) colors.primary else colors.secondary" in mark)
        assertFalse(mark, "contentDescription" in mark || "description =" in mark || "stringResource" in mark || "Transition" in mark || "animate" in mark)
    }

    @Test
    fun `what was close by is kept from one reading to the next, for one point`() {
        val home = source("ui/TripHomeCard.kt")
        assertTrue("val nearness = remember(read?.point?.atMs) { ParkedNear() }\n" in home)
        assertTrue("ParkedSight(watch.fix, watch.nowMs, watch.poor, nearness.was)" in home)
        assertTrue("val card = nearness.keep(TripParkedLook.card(read, update.looking, linked, status, sight))\n" in home)
    }

    @Test
    fun `the card is small, the touch of its buttons is not`() {
        assertTrue("private val DIAL = 41.dp\n" in card)
        assertTrue(".padding(horizontal = 12.dp, vertical = 8.dp).testTag(\"parked_card\")" in card)
        assertEquals(2, Regex("""Modifier\.size\(48\.dp\)\.testTag\("parked_(update|map)"\)""").findAll(card).count())
    }

    @Test
    fun `nothing is said of a compass that is not listened to, and no room is held for it`() {
        assertTrue("val poor = PARKED_ARROW_TURNS && card.poor\n" in card)
        assertTrue("if (PARKED_ARROW_TURNS && card.point != null) {" in card)
        assertFalse("the card's own flag is read through it alone", Regex("""if \(card\.poor\)""").containsMatchIn(card))
    }

    @Test
    fun `the room of every line is held, unseen and unread, so that the card does not move with what it says`() {
        val room = card.substringAfter("private fun ParkedRoom(").substringBefore("\n}\n")
        for (line in listOf("R.string.parked_looking", "R.string.parked_auto", "R.string.parked_none", "TripParkedLook.distance(numbers, FAR_METERS)} · \$date", "R.string.parked_nearby)} · \$date")) {
            assertTrue(line, line in room)
        }
        assertTrue(room, "for (other in lines) Text(other, Modifier.alpha(0f).clearAndSetSemantics {}, style = MaterialTheme.typography.bodyMedium)" in room)
        assertTrue("tripDayAndHour(point?.atMs ?: (today * TripDays.DAY_MS), point?.offsetMin ?: 0, today)" in room)
        assertTrue("ParkedRoom(card.point, numbers, today)\n" in card)
    }
}
