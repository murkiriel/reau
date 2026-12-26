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
    fun `the settings changed with the wallpaper on the dash are taken at once, not at the next start`() {
        val retune = live.between("fun retune(settings: REauSettings) {", "/** What Android Auto is told when a session begins")
        assertTrue("only a projection that did not start, or a test's with no settings, keeps the old ones", "if (!started || before == null) return remap(fitOf(settings))" in retune)
        assertTrue(retune, retune.indexOf("tuned = settings") in 0 until retune.indexOf("val steps = LiveTuning.steps(before, settings, wallpaper)"))
        assertTrue("the weather just switched on is fetched now", "settings.weatherWanted && !before.weatherWanted" in retune)
    }

    @Test
    fun `the low battery's pill is not held back by it`() {
        val pill = live.between("override fun showBatteryLow(pct: Int, plugged: Boolean): Boolean =", "override fun stopBatteryLow()")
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
        assertTrue(failed, "RideDiagnostics.error(\"projection\", logLine)" in failed && "report(ProjectionEvent.CardFailed(textContext.getString(reason)))" in failed)
    }

    @Test
    fun `a picture that came after others says why they did not, and one on the first try leaves what the rider was told alone`() {
        val drawn = live.between("is CardShow.Result.Drawn -> {", "is CardShow.Result.NothingDrawn")
        assertTrue(drawn, "raiseNoted(slide, shown.problem)" in drawn)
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
        assertEquals("a photo taken and an example kept both give up a slow provider's choice", 2, Regex("WallpaperPick.importBounded\\(").findAll(intake).count())
        assertFalse(intake, "store.import" in intake || ".import {" in intake)
        assertTrue("the carrying over of an old address goes through the same taking", "WallpaperMigration.run(before, told::lastTry) { address -> take(untouched, animatedAsStill = true) {" in intake)
        val guard = "if (outcome == WallpaperStore.Outcome.Superseded) return"
        val after = intake.substringAfter("private fun afterTaking(").substringBefore("/**")
        assertTrue(after, guard in after && "settings.save" in after && after.indexOf(guard) < after.indexOf("settings.save"))
        assertEquals("the guard is in the one place the settings are written after a taking", 1, Regex(Regex.escape(guard)).findAll(intake).count())
    }

    @Test
    fun `every screen's carrying over goes by the one gate of the app`() {
        val intake = File(main, "card/WallpaperIntake.kt").readText()
        assertTrue("private val gate: WallpaperMigrationGate = WallpaperMigrationGate.ofThisRun," in intake)
        assertTrue("scope.launch { gate.once(changed) { migrateNow() } }" in intake)
        assertEquals("nothing else runs it", 2, Regex("migrateNow\\(\\)").findAll(intake).count())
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

    @Test
    fun `the slides' clock walks only with the video going out, starts after the first picture and asks for one keyframe at each change, after the draw, and for none of the editing's`() {
        val slides = live.between("// The slides of the wallpaper:", "// One picture at a time on the compositor")
        assertTrue(slides, "slideshow.tick(ids, state.interval.ms, now, showing = loops.loop != null, lapMs = movie::lapMs)" in slides)
        val show = live.between("private fun showCard(card: () -> Bitmap) {", "/** One picture of the card on the compositor's input")
        val first = show.substringBefore("override fun redrawCard")
        assertTrue(first, "synchronized(slideLock) {\n                    val slide = currentSlide()\n                    drawnSlide = slide.id\n                    drawnRoad = road\n                    raiseNoted(slide, shown.problem)\n                }" in first)
        assertTrue(first, "                startSlides()\n" in first)
        assertEquals("the clock is started once, by the first picture that was drawn", 1, Regex("startSlides\\(\\)").findAll(first).count())
        assertTrue("the first picture is drawn before the clock begins", first.indexOf("report(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))") < first.indexOf("startSlides()"))
        // A change of slide asks for the keyframe (09/12/2026): once, only when the new picture was drawn, after the draw, and the rider's own edit (redrawCard) asks for none.
        val step = live.between("private fun slideStep(gallery: WallpaperGallery): Slides {", "/** The dash is given the gallery's picture")
        assertEquals("one request in the step of the clock", 1, Regex("loops.loop\\?.requestKeyframe\\(").findAll(slides).count())
        assertTrue(step, "if (changed) loops.loop?.requestKeyframe(SLIDE_KEYFRAME_REASON)" in step)
        assertTrue("the request comes after the draw", step.indexOf("changeSlide(it.id, it.ids)") < step.indexOf("requestKeyframe"))
        assertTrue("the request is asked outside the lock of the drawing", step.indexOf("requestKeyframe") > step.indexOf("}\n        // The whole new picture"))
        assertTrue(live, "private const val SLIDE_KEYFRAME_REASON = \"slide change\"" in live)
        val change = slides.substringAfter("private fun changeSlide(").substringBefore("private fun changeRoad(")
        assertTrue("only a picture that was drawn counts as a change", "is CardShow.Result.Drawn -> {" in change && "true\n            }" in change && "false\n            }" in change)
        assertFalse("the rider's edit asks for no keyframe", "requestKeyframe" in live.between("override fun redrawCard(): Boolean {", "// The slides of the wallpaper:"))
        assertTrue("the change is dry: one picture, drawn once", "drawCardTries(surface, pictures.first(), pictures.drop(1))" in slides.substringAfter("private fun changeSlide("))
    }

    @Test
    fun `the next slide is made ready before its time, and a drawing of the rider's change and the clock's never run together`() {
        val loop = live.between("private suspend fun runSlides() {", "/** The dash is given the gallery's picture")
        assertTrue(loop, "slideshow.upcoming(now.ids)?.let { next -> runCatching { CardPainter.own(gallery.store(next)) } }" in loop)
        assertTrue(loop, "synchronized(slideLock) {" in loop)
        // What the pause is and which failure is said is behavior (WallpaperSlideLoopTest); here only that the loop asks it.
        assertTrue("the loop sleeps until the gallery changes or ticks, as the pause says", "when (WallpaperSlideLoop.pauseAfter(now?.ids?.size, road = now?.road != null)) {" in loop && "UNTIL_GALLERY_CHANGES -> WallpaperChanges.version.first { it != seen }" in loop && "ONE_TICK -> delay(now?.waitMs?.coerceIn(SLIDE_LAP_MIN_MS, SLIDE_TICK_MS) ?: SLIDE_TICK_MS)" in loop)
        assertTrue("a step that fails is said in the log, once while it lasts, and the clock goes on", "val now = runCatching { slideStep(gallery) }.onFailure {" in loop && "a step of the wallpaper's slides failed" in loop)
        assertTrue("the failure goes through the dedupe, and a step that went well ends it", "val told = slideFailures.told(" in loop && "if (told != null) RideDiagnostics.warn(" in loop && ".onSuccess { slideFailures.recovered() }" in loop)
        assertTrue("a slide is drawn only when the loop's rule says so", "WallpaperSlideLoop.needsDraw(it.id, drawnSlide)" in live)
        val change = live.between("private fun changeSlide(", "// One picture at a time on the compositor")
        assertTrue("the notice of a fallback is told once for as long as it lasts (WallpaperNoticeEpisodeTest)", "slideNotice.after(id, shown.problem, ids)?.let(WallpaperNotice::raise)" in change)
        assertFalse("the slides' loop does not raise the notice straight", "shown.problem?.let(WallpaperNotice::raise)" in change)
        val redraw = live.between("override fun redrawCard(): Boolean {", "// The slides of the wallpaper:")
        assertTrue(redraw, "return synchronized(slideLock) {" in redraw)
        // The first picture and the rider's redraw tell their problem and note it for the slide, so the clock coming round to it does not tell it again (WallpaperNoticeEpisodeTest).
        assertTrue(redraw, "raiseNoted(now, shown.problem)" in redraw)
        assertFalse(redraw, "shown.problem?.let(WallpaperNotice::raise)" in redraw)
        val shownFirst = live.between("private fun showCard(card: () -> Bitmap) {", "/** One picture of the card on the compositor's input").substringBefore("override fun redrawCard")
        assertFalse(shownFirst, "shown.problem?.let(WallpaperNotice::raise)" in shownFirst)
        val noted = live.between("private fun raiseNoted(", "/** The picture on the dash (null: none marked)")
        assertTrue(noted, "slide.id?.let { slideNotice.noted(it, problem, slide.ids) }" in noted && "problem?.let(WallpaperNotice::raise)" in noted)
    }

    @Test
    fun `a frame kept in memory is the one of the file as it is now, and the preview is the picture looked at`() {
        assertTrue(painter, "frames.get(file.path, \"${'$'}{file.lastModified()}:${'$'}{file.length()}\") {" in painter)
        assertTrue(painter, "if (looked != null) return own(looked)" in painter)
    }

    @Test
    fun `the default road is drawn again when it changes, as a slide is, and only while it is the picture of the dash`() {
        val step = live.between("private fun slideStep(gallery: WallpaperGallery): Slides {", "/** The dash is given the gallery's picture")
        assertTrue(step, "it.road = roadNow()\n" in step && "val redrawn = WallpaperSlideLoop.needsDraw(it.road, drawnRoad) && changeRoad()\n" in step && "changed = changed || redrawn\n" in step)
        assertTrue("a road that was not drawn is tried again", "if (redrawn || it.road == null) drawnRoad = it.road\n" in step)
        val change = live.between("private fun changeRoad(): Boolean {", "\n    }\n")
        assertTrue("the legibility card never takes a road's place", "drawCardTries(surface, pictures.first(), pictures.drop(1).dropLast(1))" in change)
        val now = live.between("private fun roadNow(): RoadLook? {", "\n    }\n")
        assertTrue(now, "playlist().isNotEmpty() || SettingsStore.open(appContext).load().cardImage == null" in now && "if (another) null else RoadWallpaper.now(appContext)" in now)
        val loop = live.between("private suspend fun runSlides() {", "private fun slideStep(")
        assertTrue(loop, "ROAD_TICK -> withTimeoutOrNull(ROAD_TICK_MS) { WallpaperChanges.version.first { it != seen } }" in loop)
        // The road is read before each drawing, so that one that changes meanwhile is drawn at the next look.
        for ((start, draw) in listOf("private fun showCard(card: () -> Bitmap) {" to "drawCardTries(", "override fun redrawCard(): Boolean {" to "Setup.cardPictures(")) {
            val body = live.between(start, "\n    }\n")
            assertTrue(start, body.indexOf("val road = runCatching { roadNow() }.getOrNull()") in 0 until body.indexOf(draw) && "drawnRoad = road\n" in body)
        }
    }

    @Test
    fun `the log says neither which road it is nor that it changed, for the sun and the time together tell the place`() {
        val change = live.between("private fun changeRoad(): Boolean {", "\n    }\n")
        val lines = change.lines().filter { "RideDiagnostics" in it }
        assertEquals("only the failure is said", 1, lines.size)
        assertTrue(lines[0], "RideDiagnostics.warn(" in lines[0] && "could not be drawn" in lines[0] && "road" !in lines[0].lowercase())
        assertFalse("RideDiagnostics" in File(main, "card/RoadWallpaper.kt").readText())
    }

    @Test
    fun `the default picture is the road of now, or the one at dusk when it cannot be read`() {
        assertTrue(painter, "fun defaultPicture(context: Context, look: RoadLook = RoadWallpaper.now(context)): Bitmap {" in painter)
        assertTrue(painter, "if (asset == null && look.picture != RoadWallpaper.ORIGINAL) wallpaper else RoadPainter.on(context, wallpaper, look)" in painter)
        assertTrue(painter, "runCatching { context.assets.open(path).use(BitmapFactory::decodeStream) }.getOrNull()" in painter)
        assertTrue(painter, "val wallpaper = asset ?: BitmapFactory.decodeResource(context.resources, R.drawable.grade_medicao" in painter)
        val road = File(main, "card/RoadWallpaper.kt").readText().substringAfter("fun now(context: Context")
        assertTrue("the place only with the switch and the permission", "pick(SunPlace.saved(context, settings.useLocation), RoadAir.of(WeatherKeeper.snapshot.value, nowMs), nowMs," in road)
        assertTrue("with the weather off it is the original, before anything else", "load()\n        if (!settings.weatherWanted) return RoadLook(ORIGINAL)\n        WeatherKeeper.attach(context)\n" in road)
    }
}
