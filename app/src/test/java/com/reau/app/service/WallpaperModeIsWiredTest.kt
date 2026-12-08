package com.reau.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Where the wallpaper mode's rules are fed from needs the live sides (a Context, the compositor, the dash session), so those lines are read from the source, as the other
 * "...IsWired" tests do: what decides them is in WallpaperOverlaysTest, DashSessionWallpaperModeTest, CardShowTest and ProjectionMachineCardFailedTest.
 */
class WallpaperModeIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private val live = File(main, "service/LiveSides.kt").readText()
    private val painter = File(main, "card/CardPainter.kt").readText()

    private fun String.between(start: String, end: String): String {
        assertTrue("the anchor is gone: $start", contains(start))
        val rest = substringAfter(start)
        assertTrue("the end anchor is gone after '$start': $end", rest.contains(end))
        return rest.substringBefore(end)
    }

    @Test
    fun `the wallpaper mode is the card mode, and it is told to the dash session before anything runs`() {
        assertTrue(live, "private val wallpaper = setup.card != null" in live)
        assertTrue(live, "init {\n        // Before anything of the dash runs: the wallpaper mode never sends the dash's maneuver ring.\n        session.wallpaperMode = wallpaper\n" in live)
        assertTrue("before the init block that uses the compositor", live.indexOf("private val wallpaper =") < live.indexOf("private val legend:"))
    }

    @Test
    fun `the volume card, the call card, the legend and the info ring are held back by the wallpaper rule`() {
        assertTrue(live, "compositor.setLegend(WallpaperOverlays.drawn(wallpaper, legend.current()))" in live)
        assertTrue(live, "val showing = WallpaperOverlays.drawn(wallpaper, volumeCard.current())" in live)
        assertTrue(live, "scope, ::callCardShown," in live)
        assertTrue(live, "private fun callCardShown(notice: com.reau.app.dash.CallNotice?) = batteryPill.callChanged(WallpaperOverlays.drawn(wallpaper, notice))" in live)
        assertTrue(live, "WallpaperOverlays.infoRing(wallpaper, InfoRingFeed.ringDrawn(tuned?.infoRing == true, tuned?.infoTitle == true))" in live)
    }

    @Test
    fun `the low battery's pill is not held back by it`() {
        val pill = live.between("override fun showBatteryLow(pct: Int): Boolean =", "override fun stopBatteryLow()")
        assertFalse(pill, "wallpaper" in pill)
        assertTrue(live, "show = compositor::setCallCard" in live)
    }

    @Test
    fun `the card is drawn picture after picture, each bounded, and a card that cannot be drawn ends the projection with a reason`() {
        val show = live.between("private fun showCard(card: () -> Bitmap) {", "/** One picture of the card on the compositor's input")
        assertTrue(show, "drawCardTries(surface, card, setup.cardFallbacks)" in show)
        assertTrue(show, "(listOf(card) + fallbacks)" in show && "CardShow.run(tries, CARD_TRY_MS)" in show)
        assertTrue(show, "report(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))" in show)
        assertTrue("no surface is told, not a silent return", show.indexOf("cardFailed(R.string.problem_compositor") in 0 until show.indexOf("drawCardTries(surface"))
        assertTrue(show, "is CardShow.Result.NothingDrawn -> cardFailed(R.string.problem_card_draw" in show)
        val failed = live.between("private fun cardFailed(reason: Int, logLine: String) {", "\n    }")
        assertTrue(failed, "RideDiagnostics.error(\"projection\", logLine)" in failed && "report(ProjectionEvent.CardFailed(appContext.getString(reason)))" in failed)
    }

    @Test
    fun `a picture that came after others says why they did not, and one on the first try leaves what the rider was told alone`() {
        val drawn = live.between("is CardShow.Result.Drawn -> {", "is CardShow.Result.NothingDrawn")
        assertTrue(drawn, "shown.problem?.let(WallpaperNotice::raise)" in drawn)
        assertFalse(drawn, "WallpaperNotice.clear()" in drawn)
    }

    @Test
    fun `the ride reads no address of the riders, no content resolver, no stream from a provider, no permission`() {
        for (name in listOf("LiveSides", "CardPainter", "CardChoice", "CardShow")) {
            val file = File(main, (if (name == "LiveSides") "service/" else "card/") + "$name.kt")
            val text = file.readText().lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/**") }.joinToString("\n")
            for (word in listOf("contentResolver", "ContentResolver", "openInputStream", "takePersistableUriPermission", "toUri()")) {
                if (name == "LiveSides" && word == "toUri()") continue
                assertFalse("$name has $word", word in text)
            }
        }
    }

    @Test
    fun `a picture is drawn only by the try that is current, one at a time`() {
        val draw = live.between("private fun drawCard(", "/** The card cannot be shown at all")
        assertTrue(draw, "CardShow.drawIfCurrent(cardDrawLock, turn) {" in draw)
        assertTrue(live, "make -> { turn: CardShow.Turn -> drawCard(surface, make(), turn) }" in live)
        assertTrue(live, "private const val CARD_TRY_MS = 4_000L" in live)
    }

    @Test
    fun `a choice given up as slow is passed by in the store, and the stores of a folder are not made apart`() {
        val intake = File(main, "card/WallpaperIntake.kt").readText()
        assertEquals("the choice, the example and the carrying over all give up a slow provider's choice", 3, Regex("WallpaperPick.importBounded\\(").findAll(intake).count())
        assertFalse(intake, "store.import" in intake || ".import {" in intake)
        val guard = "if (outcome == WallpaperStore.Outcome.Superseded) return@launch"
        // The guard is in each of the two choices, one by one (the same line in the other would hide its loss).
        val pick = intake.substringAfter("fun pick(uri: Uri) {").substringBefore("fun pickExample(")
        val example = intake.substringAfter("fun pickExample(").substringBefore("fun migrate(")
        assertTrue(pick, guard in pick && "settings.save" in pick && pick.indexOf(guard) < pick.indexOf("settings.save"))
        assertTrue(example, guard in example && "settings.save" in example && example.indexOf(guard) < example.indexOf("settings.save"))
        assertEquals("the guard is in those two and nowhere else", 2, Regex(Regex.escape(guard)).findAll(intake).count())
    }

    @Test
    fun `a frame found damaged is drawn again from the original once`() {
        assertTrue(painter, "store.rebuildFrame(force = true)" in painter)
    }

    @Test
    fun `the card reads only the finished frame of the app's own folder`() {
        val own = painter.between("fun own(store: WallpaperStore): Bitmap {", "/** The picture of")
        assertTrue(own, "store.rebuildFrame()" in own)
        assertTrue(painter, "BitmapFactory.decodeFile(store.frameFile.path)" in painter)
        assertEquals("the old reading of an address is gone", false, "fun load(" in painter)
    }
}
