package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small card "Onde estacionei": its drawings (the compass that turns, stands still or says "?", and the bike close by) and a height that does not follow the line. No JVM test draws it, so its text is read. */
class TripParkedStillCardTest {
    private fun source(path: String) = File("src/main/java/com/reau/app/$path").readText()

    private val card = source("ui/TripParkedCard.kt")
    private val dial = source("ui/TripParkedDial.kt")

    @Test
    fun `each face of the card has its own drawing`() {
        val faces = card.substringAfter("when (parkedFace(card)) {").substringBefore("\n    }\n")
        assertTrue(faces, "ParkedFace.NEAR -> ParkedNearMark(DIAL)\n" in faces && "ParkedFace.STILL -> ParkedStillDial(DIAL)" in faces)
        assertTrue(faces, "ParkedFace.TURNING -> ParkedDial({ parkedArrow(card.bearing, heading()) }, DIAL)\n" in faces)
        assertTrue(faces, "ParkedFace.UNSURE -> ParkedUnsureDial(DIAL)\n" in faces)
        assertEquals("in both layouts", 2, Regex("""ParkedCompass\(card, heading\)\n""").findAll(card).count())
        assertTrue("ParkedSight(watch.fix, watch.nowMs, watch.says, nearness.was)" in source("ui/TripHomeCard.kt"))
    }

    @Test
    fun `the question mark is a drawing with no needle, which the screen reader does not read and large letters do not grow`() {
        val unsure = dial.substringAfter("internal fun ParkedUnsureDial(size: Dp) {").substringBefore("\n}\n")
        assertTrue(unsure, "dial(ink, null)" in unsure && "Text(\"?\", Modifier.clearAndSetSemantics {}," in unsure)
        assertTrue(unsure, "(size * MARK).toSp()" in unsure)
        assertFalse(unsure, "contentDescription" in unsure || "stringResource" in unsure)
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
        assertTrue("ParkedSight(watch.fix, watch.nowMs, watch.says, nearness.was)" in home)
        assertTrue("val card = nearness.keep(TripParkedLook.card(read, update.looking, linked, status, sight))\n" in home)
    }

    @Test
    fun `the card is small, holds the name and two lines, and the touch of its buttons is not small`() {
        assertTrue("private val DIAL = 41.dp\n" in card && "private val HEIGHT = 64.dp\n" in card)
        assertTrue(".padding(horizontal = 12.dp).testTag(\"parked_card\")" in card)
        assertTrue("Row(Modifier.heightIn(min = HEIGHT).padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {" in card)
        assertEquals(2, Regex("""Modifier\.size\(48\.dp\)\.testTag\("parked_(update|map)"\)""").findAll(card).count())
        val words = card.substringAfter("private fun ParkedWords(").substringBefore("\n}\n")
        assertFalse("nothing between the name and the line, so that two lines fit", "spacedBy" in words)
    }

    @Test
    fun `how to set the compass is a line like the others, short, with its room held`() {
        assertTrue("if (card.poor) parkedWarning(card.meters, numbers) else line" in card)
        assertFalse("bodySmall" in card.substringAfter("private fun ParkedWords(").substringBefore("private fun parkedWarning("))
        assertTrue("parkedWarning(FAR_METERS, numbers),\n" in card)
        fun said(dir: String) = Regex("""name="parked_compass_poor">([^<]*)<""").find(File("src/main/res/$dir/strings.xml").readText())!!.groupValues[1]
        assertEquals("Move the phone in a figure 8", said("values"))
        assertEquals("Gire o celular em 8", said("values-pt"))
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
