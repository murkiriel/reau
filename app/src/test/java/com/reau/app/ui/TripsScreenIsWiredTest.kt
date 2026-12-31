package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way to the trips and what their page asks for. The screens need Android, so what joins them is read from the source; the taps are in the instrumented tests (TripsScreenTest). */
class TripsScreenIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()
    private val all = main.walkTopDown().filter { it.extension == "kt" }.associate { it.relativeTo(main).path to it.readText() }
    private val screen = source("ui/TripsScreen.kt")

    /** The lines of the code that have [text], with no space around them, in the file [name]. */
    private fun lines(name: String, text: String) = source(name).lines().map { it.trim() }.filter { text in it }

    @Test
    fun `the one way to the page is the shortcut, which every build has`() {
        assertEquals(setOf("MainScreens.kt", "MainActivity.kt"), all.filterValues { "SettingsPage.TRIPS" in it }.keys)
        assertEquals("the shortcut alone", listOf("onOpenWeather = { nav.page = SettingsPage.WEATHER }, onOpenTrips = { nav.page = SettingsPage.TRIPS },"), lines("MainActivity.kt", "onOpenTrips"))
        assertEquals("only where it is drawn", listOf("} else if (page == SettingsPage.TRIPS) {"), lines("MainScreens.kt", "SettingsPage.TRIPS"))
        assertEquals(setOf("ui/UiState.kt", "MainActivity.kt", "ui/TripTile.kt"), all.filterValues { "onOpenTrips" in it }.keys)
        assertEquals("the switch as it is", listOf("weatherOn = settings.dashWeather, tripsOn = settings.tripHistory, podDistanceUnit = settings.podDistanceUnit,"), lines("MainActivity.kt", "tripsOn"))
        val parts = source("ui/MainParts.kt")
        assertTrue("val trips = state.tripsOn?.let { tripsSub(it) }" in parts)
        assertTrue("its words count for the one column", ".map { it.first } + ofTrips.map { it.first }" in parts && ".map { it.second } + ofTrips.map { it.second }" in parts)
        assertTrue("aaSub, weather, podData, trips,\n" in parts)
    }

    @Test
    fun `the shortcut comes before Seus dados, which is still the last one, and with none the rows are the ones they were`() {
        val rows = source("ui/MainShortcutRows.kt").substringAfter("WallpaperTile(extras, it) })\n").substringBefore("\n}\n")
        assertEquals(
            """
            if (trips == null) {
                TileRow(single, { if (pod) DataTile(extras, it) else WeatherTile(weather, extras, it) }, if (pod) null else { m -> DataTile(extras, m) })
            } else if (pod) {
                TileRow(single, { TripsTile(trips, extras, it) }, { DataTile(extras, it) })
            } else {
                TileRow(single, { WeatherTile(weather, extras, it) }, { TripsTile(trips, extras, it) })
                TileRow(single, { DataTile(extras, it) }, null)
            }
            """.trimIndent(),
            rows.trimIndent(),
        )
    }

    @Test
    fun `the page is given the settings, the panel in use and the question for the precise location, asked only at a tap`() {
        val opened = source("MainScreens.kt").substringAfter("} else if (page == SettingsPage.TRIPS) {").substringBefore("} else if").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals(
            listOf(
                "BackHandler { nav.page = SettingsPage.NONE }", "com.reau.app.ui.TripsScreen(",
                "settings, live.saveSettings, com.reau.app.ui.PodLook.podSide(live.projection, settings.tripperPodInUse()),",
                "onAskPrecise = { live.activity.askRuntime(com.reau.app.settings.StartAsks.LOCATION) },",
                "onShareLogs = { com.reau.app.util.DiagnosticsExport.shareFrom(live.activity, withRecordings = false) },", ") { nav.page = SettingsPage.NONE }",
            ),
            opened,
        )
        assertTrue("the switch asks Android for nothing", "onSwitch = { save(settings.copy(tripHistory = it)) }, onAskPrecise = onAskPrecise," in screen)
        assertTrue("onUseLocation = { save(settings.copy(useLocation = true)) }," in screen)
        val page = source("ui/TripsPage.kt")
        assertEquals("only the button's", listOf("onClick = actions.onAskPrecise"), Regex("""\S+ = actions\.onAskPrecise|actions\.onAskPrecise\(""").findAll(page).map { it.value }.toList())
        assertEquals(listOf("onClick = actions.onUseLocation"), Regex("""\S+ = actions\.onUseLocation|actions\.onUseLocation\(""").findAll(page).map { it.value }.toList())
    }

    @Test
    fun `what changed outside is looked at when the window is back, and the files are read off the main thread, again only when they changed`() {
        assertTrue("LaunchedEffect(focused, settings.tripHistory, settings.useLocation, status.moment == TripMoment.OFF) { if (settings.tripHistory) TripWatch.look(context) }" in screen)
        assertTrue("LocalWindowInfo.current.isWindowFocused" in screen)
        assertTrue("(null, status.changes) { value = withContext(Dispatchers.IO) { store.entries() to store.bytes() } }" in screen)
        val tile = source("ui/TripTile.kt")
        assertTrue("with the switch off the phone is asked nothing", "LaunchedEffect(focused, on, status.moment == TripMoment.OFF) { if (on) TripWatch.look(context) }" in tile)
        assertTrue("while a trip is recorded nothing is counted", "if (words == null) value = withContext(Dispatchers.IO) { store.entries().size }" in tile)
        assertFalse(
            "nothing here reads a file while composing",
            Regex("""remember[^\n]*(entries|bytes|read|logOf|around)\(""")
                .containsMatchIn(screen + tile + listOf("TripsPage", "TripsSummary", "TripScreen", "TripPage", "TripLogGroup", "LogAround").joinToString("") { source("ui/$it.kt") }),
        )
    }

    @Test
    fun `a trip opens over the list, which keeps its place, and is read off the main thread, again only when its line says something else`() {
        assertTrue("kept = TripsKeptActions(\n                    onOpen = { open = it }, onWish = { wish = it }," in screen)
        val row = source("ui/TripsPage.kt").substringAfter("private fun TripRow(")
        assertTrue("one with no name is called by its hours, and one with a name says them under it", "if (name.isEmpty()) NavRow(hours, onOpen, \"trip\", sub = said) else NavRow(name, onOpen, \"trip\", sub = \"\$hours · \$said\")" in row)
        assertTrue("one that is no longer in the list has no page", "val opened = open?.let { id -> kept?.first?.find { it.id == id } }" in screen)
        assertTrue(
            "        TripScreen(\n            opened, kept?.first.orEmpty(), status, today, numbers, store,\n" +
                "            onErase = { erase(opened.id) }, onShareLogs, onOpen = { open = it }, onBack = { open = null },\n        )\n" in screen,
        )
        val around = screen.substringAfter("var open by").substringBefore("if (opened != null) {")
        assertTrue("both outlive the page of a trip", "val list = rememberLazyListState()" in around && "val snackbar = remember { SnackbarHostState() }" in around)
        assertTrue("            list, snackbar,\n" in screen)
        val one = source("ui/TripScreen.kt")
        assertTrue("val current = trip.id == status.current\n" in one && "TripUi(trip, path, today, numbers, current, log," in one)
        assertTrue("a back leaves the trip, not the trips", "BackHandler(onBack = onBack)" in one)
        assertTrue("produceState<TripPath?>(null, trip) {\n" in one && "value = withContext(Dispatchers.IO) { TripPath.of(store.read(trip.id)) }\n" in one)
    }

    @Test
    fun `the log of a trip is read once each time the trip is opened, at the lowest pace, and its part opens over the page, which keeps its place`() {
        val one = source("ui/TripScreen.kt")
        assertTrue(
            "not at each ten seconds of the one being recorded, and again when it was cut",
            "produceState<TripLog?>(null, trip.id, trip.endMs.takeIf { !current }) { value = TripWatch.logOf(context, trip) }" in one,
        )
        assertTrue("LogViewerScreen(null, { part = null }, spot, onShareLogs)" in one)
        assertTrue("onBack, onErase, onOpenLog = { part = it }," in one && "            scroll, player, snackbar, viewer,\n" in one)
        val kept = one.substringAfter("val path by").substringBefore("if (spot != null) {")
        assertTrue("both outlive the part of the log", "val log by" in kept && "val scroll = rememberScrollState()" in kept)
        assertTrue("so does where the replay is, and it outlives REau put aside too", "val player = rememberSaveable(trip.id, saver = TripPlayer.Saver) { TripPlayer() }" in kept)
        assertTrue("a back leaves the part of the log first", one.indexOf("BackHandler(onBack = onBack)") > one.indexOf("} else {"))
        val watch = source("trips/TripWatch.kt").substringAfter("suspend fun logOf(").substringBefore("\n    }\n")
        assertTrue(watch.indexOf("Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)") in 1 until watch.indexOf("TripLogs("))
        assertTrue("the thread is not ours: it goes back as it came", "} finally {\n            Process.setThreadPriority(before)\n" in watch)
        assertTrue("no further once nobody waits", ".of(trip, reading) { isActive }" in watch)
        assertEquals("nobody else reads it", setOf("ui/TripScreen.kt"), all.filterValues { "TripWatch.logOf(" in it }.keys)
    }

    @Test
    fun `the page says what the log has, each sign with its hours, and only of a trip that this version can read`() {
        assertTrue("if (ui.trip.readable) TripLogGroup(ui.log, actions.onOpenLog)" in source("ui/TripPage.kt"))
        val group = source("ui/TripLogGroup.kt")
        assertTrue("for ((trouble, signs) in log?.signs.orEmpty().groupBy { it.trouble }) add { SignRow(trouble, signs, onOpen) }" in group)
        assertTrue("for (words in TripLook.log(log)) add { Said(words, \"trip_log_state\") }" in group)
        assertTrue("the hour of where it was", "RowAction(tripHour(sign.atMs, sign.offsetMin), \"trip_sign_hour\") { onOpen(sign.spot) }" in group)
        assertTrue("each file at where the trip begins in it", "for (spot in log?.spots.orEmpty()) add {" in group && "{ onOpen(spot) }, \"trip_log_open\", spot.file.name" in group)
        val page = source("ui/TripPage.kt")
        assertTrue("where each was, on the drawing", "remember(ui.log) { ui.log?.signs.orEmpty().mapNotNull { it.point } }" in page && "remember(shape, points) { points.map(shape::placeOf) }" in page)
        assertTrue("for (sign in signs) signMark(at(sign), ink)" in source("ui/TripDrawing.kt"))
    }

    @Test
    fun `the replay is on the drawing and on the chart, frame by frame with nothing composed again, and only while the page is seen`() {
        val page = source("ui/TripPage.kt")
        assertTrue("path.ride?.let { TripPlaying(player, it.replay) }" in page)
        assertTrue("numbers, highest, signs) { ride?.let { player.scene(it.replay) } }" in page)
        assertTrue("if (ride != null) add { TripReplayControls(ui.trip, ride, ui.numbers, player) }" in page)
        val drawing = source("ui/TripDrawing.kt").substringAfter("Canvas(modifier) {")
        assertEquals("asked for while drawing, and nowhere else", 1, Regex("""\bnow\(\)""").findAll(source("ui/TripDrawing.kt")).count())
        assertTrue("val scene = now()" in drawing)
        val chart = source("ui/TripPaceChart.kt")
        assertEquals("the same in the chart", 1, Regex("""player\.scene\(""").findAll(chart.substringAfter("onDrawBehind {")).count())
        assertFalse("where no frame goes through the whole trip", "legs" in chart)
        assertTrue("for ((from, to) in ride.lost) lost(area.x(from), area.x(to), area.bottom, ink)\n" in chart)
        assertTrue("a finger on it stays with the trip when that is read again", "val latest by rememberUpdatedState(ride)\n" in chart && ".movedOver({ latest }, side, player)\n" in chart)
        assertEquals(List(2) { "pointerInput(player, side)" }, Regex("""pointerInput\([^)]*\)""").findAll(chart).map { it.value }.toList())
        assertTrue("and lets it go however the gesture ends", "        player.heldIn {\n            detectHorizontalDragGestures(" in chart)
        val controls = source("ui/TripReplayControls.kt")
        assertTrue("the altitude of the moment, from the same ones as the chart", "ride.heights?.let { numbers.heightAt(it, tMs) to stringResource(R.string.trip_altitude) }," in controls)
        assertTrue("moment.height?.let { (value, name) -> MomentNumber(value, name, \"trip_replay_altitude\") }" in controls)
        assertTrue("and it is said to who does not see it", "listOfNotNull(moment.hour, moment.speed, moment.how, moment.distance, height)" in controls)
        assertEquals("the bar follows by whole steps", listOf("val share by remember(ride, player) { derivedStateOf { (ride.shareOf(player.atMs) * BAR_STEPS).roundToInt() / BAR_STEPS } }"), lines("ui/TripReplayControls.kt", "player.atMs"))
        assertTrue("and what is written less often", "momentOf(trip, ride, numbers, player.saidMs)" in controls)
        assertTrue("a screen reader has two steps too, to the moment of a cut", "customActions = steps.map { (words, ms) -> CustomAccessibilityAction(words) { player.step(ride.replay, ms); true } }\n" in controls)
        assertTrue("stringResource(R.string.trip_replay_ahead) to TripPlayer.STEP_MS, stringResource(R.string.trip_replay_back) to -TripPlayer.STEP_MS" in controls)
        assertTrue("the screen stays on for it, and only for it", "if (player.playing) Modifier.keepScreenOn() else Modifier" in controls)
        val playing = source("ui/TripPlayer.kt").substringAfter("internal fun TripPlaying(")
        assertTrue("LaunchedEffect(player, player.playing, smooth) { if (player.playing) player.run(smooth) { latest } }" in playing)
        assertTrue("val smooth = rememberAnimationsOn()" in playing && "val latest by rememberUpdatedState(replay)" in playing)
        assertTrue("LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }" in playing && "DisposableEffect(player) { onDispose(player::pause) }" in playing)
    }

    @Test
    fun `the name and the note are kept only at Salvar, whole even when the page is left at once, and it is said when they are not`() {
        val naming = source("ui/TripNaming.kt")
        assertEquals("the button's, with what was typed as it is kept", listOf("{ onSave(TripNote.of(name, text)) }, Modifier.heightIn(min = REauSpace.touch).testTag(\"trip_naming_save\"), shape = MaterialTheme.shapes.small,"), lines("ui/TripNaming.kt", "onSave("))
        assertTrue("a trip made of two may have more than can be typed", "name, { name = TripNote.typed(name, it, note.nameMost) }," in naming && "text, { text = TripNote.typed(text, it, note.textMost) }," in naming)
        assertTrue("a tap beside it does not lose what was typed", "properties = DialogProperties(dismissOnClickOutside = false)" in naming && "onDismissRequest = onCancel," in naming)
        assertTrue("nor does the phone put REau aside", "var name by rememberSaveable { mutableStateOf(note.name) }" in naming && "var text by rememberSaveable { mutableStateOf(note.text) }" in naming)
        assertTrue("a touch there counts for the lock mode", "modifier = Modifier.countsAsTouch()," in naming)
        val one = source("ui/TripScreen.kt")
        assertTrue("onNote = { note -> changer.change(unnamed) { it.notes.write(trip.id, note) } },\n" in one && "val unnamed = stringResource(R.string.trip_naming_failed)" in one)
        assertTrue("val went = TripWatch.change(context, step)\n" in one && "(if (went) done else failed)?.let { snackbar.showSnackbar(it) }" in one)
        val change = source("trips/TripWatch.kt").substringAfter("suspend fun change(").substringBefore("\n    }\n")
        assertTrue(change, "withContext(Dispatchers.IO + NonCancellable) {" in change && "told.update { it.copy(changes = it.changes + 1) }" in change)
        val page = source("ui/TripPage.kt")
        assertTrue("add { TripNamingRow(ui.trip.note, actions.onNote) }" in page && "TripHead(ui.trip.note.name, hours)" in page)
    }

    @Test
    fun `a trip is cut and joined only at the question's own button, never one that may still be written to, and the page that has it stays`() {
        val editing = source("ui/TripEditing.kt")
        assertEquals("each asks first", listOf("val at = asking ?: return", "if (!asking) return"), lines("ui/TripEditing.kt", "return"))
        assertEquals(1, Regex("""onYes\(\)""").findAll(editing).count())
        assertTrue("Button({ onClose(); onYes() }, " in editing && "onDismissRequest = onClose," in editing && "TextButton(onClose, " in editing)
        assertTrue("where the replay was paused for it, and not where it was when the row was drawn", "        player.pause()\n        asking = player.saidMs.takeIf { TripEditor.canCut(ride.points, it) }\n" in editing)
        assertTrue("if (canCut && !ui.held) add { CutRow(ui, ride, player) {" in editing && "val canCut = remember(ride) { TripEditor.canCut(ride.points) }\n" in editing)
        assertTrue("and it is said when one has to wait", "if (canCut && ui.held || ui.beside.waits) add { Said(R.string.trip_edit_later, \"trip_edit_later\") }" in editing)
        assertTrue("the oldest first, on both rows", "it, ui) { onEdit(TripEdit.Join(it.id, id)) }" in editing && "it, ui) { onEdit(TripEdit.Join(id, it.id)) }" in editing)
        assertTrue("nor one of which some could not be read", "path.ride?.let { if (!path.damaged) TripEditGroup(ui, it, player, actions.onEdit) }" in source("ui/TripPage.kt"))
        val one = source("ui/TripScreen.kt")
        assertTrue("remember(trip, trips, status.held) { TripEditor.beside(trip, trips, status.held) }" in one)
        assertTrue("val held = status.mayChange(trip.id)\n" in one && "current, log, held, beside)," in one && "onEdit = edit,\n" in one)
        assertTrue("and it is looked at again when it is done", "val edit = editor(changer, status.held, onOpen)" in one && "TripEditor(store, held).edit(edit)" in one)
        assertTrue("then = { onOpen(edit.first) }" in one && "if (went) then()\n" in one)
        assertEquals("nobody else changes a trip", setOf("ui/TripScreen.kt"), all.filterValues { "TripEditor(" in it && "class TripEditor(" !in it }.keys)
    }

    @Test
    fun `a trip that is over, and that can be drawn, has the button that shares it at the top of its page and again further down`() {
        val page = source("ui/TripPage.kt")
        assertTrue("val seen = ui.path?.shape != null" in page)
        assertEquals(listOf("if (seen && !ui.held) ShareButton(actions.onShare)", "if (seen) add { ShareRow(ui.held, actions.onShare) }"), lines("ui/TripPage.kt", "actions.onShare"))
        val row = page.substringAfter("private fun ShareRow(").substringBefore("\n}\n")
        assertTrue("one that the recorder may still write to says that it has to be over", "if (held) {\n        ButtonRow(title, stringResource(R.string.trip_share_later), \"trip_share_later\", null)\n    } else {\n        NavRow(title, onShare," in row)
        val one = source("ui/TripScreen.kt")
        assertTrue("onShare = { sharing = true }," in one && "var sharing by rememberSaveable(trip.id) { mutableStateOf(false) }" in one)
        assertTrue("nor does one that goes on being recorded stay on that page", "} else if (sharing && !held) {\n        TripShareScreen(listOf(trip), numbers, store, viewer.view) { sharing = false }\n" in one)
    }

    @Test
    fun `nothing is shared nor saved but at its button, with the ends hidden unless the rider says so, and as the page shows it`() {
        val screen = source("ui/TripShareScreen.kt")
        assertEquals("each time the page is opened", listOf("var hiding by rememberSaveable { mutableIntStateOf(HIDING) }", "private const val HIDING = 2"), lines("ui/TripShareScreen.kt", "HIDING"))
        assertTrue("val meters = if (hiding == 0) 0 else numbers.nearby[hiding - 1].first" in screen)
        assertTrue("the picture and the file hide the same", "store.cuts.plan(reading?.let { mapOf(trip.id to TripHiding.endsOf(it.points)) }.orEmpty(), meters)" in screen && "TripExport(store, meters, alive).write(trips, bytes).run {" in screen)
        assertTrue("the picture leaves only with what it hides written down", "check(sheet.keep())\n                check(it.image.compress(" in screen)
        assertTrue("and the video", "check(of.keep())\n                of.film.make(file," in screen)
        assertEquals(
            "only at a tap",
            listOf(
                "onSend = { if (it == TripFile.VIDEO) out.sendVideo(video.filming) else out.send(writing(it)) },",
                "onSave = { if (it == TripFile.VIDEO) out.saveVideo(video.filming) else out.save(writing(it)) },",
            ),
            lines("ui/TripShareScreen.kt", "onSend = ") + lines("ui/TripShareScreen.kt", "onSave = "),
        )
        assertEquals(4, Regex("""\bout\.(send|save)(Video)?\(""").findAll(screen).count())
        assertTrue("a file being made with other choices than the page's is given up", "fun giveUp() = out.cancel()" in screen && "onBack, { video.giveUp(); hiding = it }," in screen)
        assertTrue("what was made with another distance is there no more", "var made by remember(*keys) { mutableStateOf<T?>(null) }\n    LaunchedEffect(*keys) { made = withContext(Dispatchers.IO) { make { ensureActive() } } }" in screen)
        assertTrue("rememberMade(trip, meters) {" in screen && "rememberMade(sent, numbers, listed, locale, solid, view, light) {" in screen)
        assertTrue("and so is the still of the video", "rememberMade(sent, numbers, filmed.tags, locale, solid, view, light, wanted.moving) {" in screen)
        assertTrue("and the picture says that the ends are hidden", "rememberSheet(seen, numbers, TripWanted(kind, choice, video.moving, view), hidden = meters > 0)" in screen)
        val page = source("ui/TripSharePage.kt")
        assertTrue("it is said each time what the path may give away, cut or not", "val warning = cut?.let { (shown, whole) -> stringResource(R.string.trip_hide_goes, shown, whole) } ?: stringResource(R.string.trip_share_warning)\n" in page && "Text(warning, Modifier.testTag(\"trip_share_warning\")" in page)
        assertTrue("with no picture there is nothing to send", "TripFile.PICTURE -> picture != null\n        TripFile.VIDEO -> file != null\n        TripFile.GPX -> true\n" in page)
        assertTrue("nor with nothing left, a file being written, or a stop still looked for", "val ready: Boolean get() = !nothing && !busy && !checking && when (kind) {" in page)
        assertTrue("the two buttons are the only ones that send", "OutButtons(ui.kind, ui.ready, actions)" in page)
        assertEquals("the buttons' own", listOf("actions.onSave(file)", "actions.onSend(file)"), Regex("""actions\.on(Send|Save)\([^)]*\)""").findAll(page).map { it.value }.toList())
        assertEquals("each off until it may go", 2, Regex("""enabled = ready,""").findAll(page).count())
        assertTrue("a long stop is looked for before anything may leave, in one trip or in several, and no further once nobody waits for it", "val longStop = rememberLongStop(trips, seen, store, meters)" in screen && "    if (trips.size == 1) seen?.longStop else rememberMade(trips, meters) { TripExport(store, meters, it).hasLongStop(trips) }\n" in screen && "checking = longStop == null, longStop = longStop == true," in screen)
        assertEquals("with the drawing, and not each time the page is drawn", listOf("val longStop = sent?.seen?.hasLongStop() == true"), lines("ui/TripShareScreen.kt", "seen?.hasLongStop"))
        assertTrue("what is waited for is said", "if (!ui.ready && !ui.nothing) Text(stringResource(R.string.headline_preparing)" in page)
        assertTrue("the camera's switch is there in three dimensions alone", "if (video && ui.look.solid && ui.look.rises == true) {\n            add { SwitchRow(" in page)
        assertTrue("the video's two switches do what they say", "onMoving = video::move, onFullHd = video::inFullHd," in screen && "store.choices.moving = on\n" in screen && "store.choices.fullHd = on\n" in screen)
        assertTrue("and the video is made as they are", "TripFilmWish(choice.solid, seen, moving, fullHd, choice.light)" in screen && "TripEncoder.cameras(::draw, wish.fullHd)" in source("ui/TripFilm.kt"))
        assertTrue("a switch gives up what was made as it was before", "giveUp()\n        store.choices.moving = on" in screen && "giveUp()\n        store.choices.fullHd = on" in screen)
        assertTrue("so does the drawing, the colours and the numbers", "out.cancel()\n        drawn.value = on" in screen && "out.cancel()\n        choices.light = on" in screen && "out.cancel()\n        val kept = numbers" in screen)
        assertTrue("and they are what the page's taps do", "onSolid = choice::threeD, onLight = choice::inLight, onNumbers = { choice.pick(kind, it) }," in screen)
        assertFalse("the drawing picked here changes nothing on the page of the trip", "choices.solid =" in screen)
        assertTrue("smaller is than what was wished", "camera.wide.takeIf { it < wished }" in source("ui/TripFilm.kt"))
        assertTrue("a smaller one is said", "?.also { made -> smaller = made.smaller?.let {" in screen && "ui.smaller?.takeIf { ui.kind == TripFile.VIDEO }?.let {" in page)
        assertTrue("and it is only told", "if (ui.longStop) add { Said(R.string.trip_share_long_stop, \"trip_share_long_stop\", StatusKind.CONNECTING.textColor()) }" in page)
        val out = source("ui/TripOut.kt")
        assertTrue("one at a time", "        if (busy) return\n        busy = true\n" in out && "            } finally {\n                busy = false\n" in out)
        assertTrue("and until it is where the rider picked", "        busy = true\n        scope.launch {\n            onEnd(if (copied(context, file, place)) TripOutcome.SAVED else TripOutcome.FAILED)\n            busy = false\n" in out)
        assertTrue("if (place != null) out.put(file, place) else file?.let(TripPost::drop)\n" in out)
        val writing = out.substringAfter("fun goOn() {").substringBefore("\n                    }\n").lines().map { it.trim() }.filter { it.isNotEmpty() }
        assertEquals("one that nobody waits for any more is written no further, nor one that would fill the phone", listOf("ensureActive()", "seeRoom(context)"), writing)
        assertTrue("private fun seeRoom(context: Context) = check(TripRoom.isEnough(AndroidTripPhone.freeBytesOf(context), recording = true))\n" in out)
        assertTrue("job.make(TripPost.of(context), ::goOn)" in out && "writing(out, goOn)" in out && "filming(file, goOn)" in out)
        assertTrue("over a file that was there nothing of it is left", "private const val ANEW = \"wt\"" in out)
        assertTrue("what is saved is whole even when the page is left", "withContext(Dispatchers.IO + NonCancellable) {\n    val resolver = context.contentResolver\n" in out && "    TripPost.place(file, there)\n" in out)
    }

    @Test
    fun `no page of another app is opened from behind, and what is given up while it waits goes`() {
        val out = source("ui/TripOut.kt")
        assertTrue("if (file != null && inFront { runCatching { check(file.isFile).also { next(file) } }.isSuccess }) {" in out)
        assertEquals("by no other way", 1, Regex("""\bnext\(file\)""").findAll(out).count())
        assertTrue("{ open -> lifecycle.withResumed(open) }" in out)
        assertTrue("                busy = false\n                // Not handed to anyone, or given up when it was just ready.\n                made?.let(TripPost::drop)\n" in out)
        assertTrue("whatever file it is", "        making = scope.launch {\n            var made: File? = null\n" in out && "    fun cancel() {\n        making?.cancel()\n    }\n" in out)
        assertTrue("one given up because the page was left is told of", "                made?.let(TripPost::drop)\n                if (!scope.isActive) onLeft()\n" in out && "onEnd = { latest(it) }, onLeft = onLeft)" in out)
        assertTrue("by a message that outlives the page, for the copy of them all", "rememberTripOut(teller(snackbar), onLeft = { sayAfterLeaving(context, R.string.trips_copy_left) })" in source("ui/TripsCopying.kt"))
        // Android 10 to 12: the application's context keeps the phone's language, the screen's has the rider's.
        assertTrue("in the language chosen in REau", "Toast.makeText(context.applicationContext, context.getString(words), " in source("ui/AfterLeaving.kt"))
        assertTrue("its words are those of the screen", "TripFilm(context, TripFilmStory(sent, shape, filmed, numbers, locale))" in source("ui/TripShareScreen.kt"))
    }

    @Test
    fun `the list, its sum and what is shared are the same trips, the ones of the period and the words on show`() {
        assertTrue("val picked = remember(kept, wish) { TripPicked.of(kept?.first.orEmpty(), wish, weekStart) }" in screen)
        assertTrue("today, numbers, pod, saver, wish, picked, copier.busy)" in screen)
        assertTrue("and they stay so when Android gives the page back", "var wish by rememberSaveable(stateSaver = Wishes) { mutableStateOf(TripWish()) }" in screen)
        assertTrue("} else if (sharing && ui.toShare.isNotEmpty()) {\n        TripShareScreen(ui.toShare, numbers, store) { sharing = false }\n" in screen)
        val page = source("ui/TripsPage.kt")
        assertTrue("remember(ui.picked) { TripDays.of(ui.picked.trips) }" in page)
        val summary = source("ui/TripsSummary.kt")
        assertTrue("remember(ui.picked) { TripDays.sumOf(ui.picked.trips) }" in summary && "if (ui.toShare.isNotEmpty()) add {\n" in summary)
        assertTrue("words that find nothing are still in sight", "if (named || ui.wish.words.isNotEmpty()) add { SearchRow(ui.wish, actions.onWish) }" in summary)
        assertTrue("each arrow to its side", "R.string.trips_before, \"trips_before\", ui.picked.before, ::go)" in summary && "R.string.trips_after, \"trips_after\", ui.picked.after, ::go)" in summary)
        val share = source("ui/TripSharePage.kt")
        assertTrue("several have no picture", "if (ui.several == null) KindSelector(ui.kind, actions.onKind)" in share && "val kind = if (trips.size == 1) picked else TripFile.GPX" in source("ui/TripShareScreen.kt"))
        assertTrue("and how many were left out is said", "if (ui.left > 0) add { Said(pluralStringResource(R.plurals.trips_left_out, ui.left, ui.left), \"trips_left_out\") }" in source("ui/TripShareShown.kt"))
        assertTrue("var left by remember(trips, meters) { mutableIntStateOf(0) }" in source("ui/TripShareScreen.kt"))
    }

    @Test
    fun `all of them go in a copy, and come back from one, only at the buttons that say what is in it, also with none here`() {
        val copying = source("ui/TripsCopying.kt")
        assertEquals("each from its own button", listOf("actions.onBring()", "actions.onCopy()"), Regex("""\bactions\.on\w+\(\)""").findAll(copying).map { it.value }.toList())
        assertTrue("with none there is nothing to save", "if (some) Button({ asking = false; actions.onCopy() }, " in copying && "OutlinedButton({ asking = false; actions.onBring() }, " in copying)
        assertTrue("what the file tells is said first", "if (some) \"\${stringResource(R.string.trips_copy_text)}\\n\\n\$text\" else text, { asking = false }) {" in copying)
        assertTrue("one at a time", "{ asking = !ui.copying }" in copying && "return TripsCopier(out.busy || back.busy, onCopy, back.pick)" in copying)
        assertTrue("an empty one is not saved", "            check(TripCopy(store, alive).write(bytes) > 0)\n            TripCopy.fileName(LocalDate.ofEpochDay(today).toString())\n" in copying)
        assertTrue("val copier = rememberTripsCopier(store, today, snackbar)\n" in screen && "onCopy = copier.onCopy, onBring = copier.onBring,\n" in screen)
        assertEquals(listOf("if (whole) add { TripsCopyRow(ui, actions) }"), lines("ui/TripsSummary.kt", "TripsCopyRow("))
        assertEquals(listOf("item(\"copy\") { SettingsGroup(null, null, listOf({ TripsCopyRow(ui, actions.kept) })) }"), lines("ui/TripsPage.kt", "TripsCopyRow("))
        val way = source("ui/TripOut.kt").substringAfter("internal fun rememberTripIn(")
        assertTrue("nothing is read before a file is picked", "{ place ->\n        if (place != null) scope.launch {\n            busy = true\n            latest(brought(context, place))\n            busy = false\n" in way)
        assertTrue("the list is read again after it, and it stops where the phone has little room", "TripWatch.change(context) { store ->\n" in way && "TripCopy(store) { seeRoom(context) }.read(it)" in way)
        assertEquals("nobody else makes one or reads one", setOf("ui/TripsCopying.kt", "ui/TripOut.kt"), all.filterValues { "TripCopy(" in it && "class TripCopy(" !in it }.keys)
    }

    @Test
    fun `nothing is erased but at the question's own button, and it is said whether it is gone`() {
        assertEquals(setOf("trips/TripWatch.kt", "ui/TripsScreen.kt"), all.filterValues { "TripWatch.erase(" in it || "?.erase(" in it }.keys)
        assertTrue("val gone = TripWatch.erase(context, id)" in screen)
        assertTrue("snackbar.showSnackbar(if (id == null) if (gone) all else someLeft else if (gone) one else oneLeft)" in screen)
        for ((name, text) in listOf("one" to "trip_erased", "all" to "trips_erased", "oneLeft" to "trip_erase_failed", "someLeft" to "trips_erase_failed")) {
            assertTrue(name, "val $name = stringResource(R.string.$text)" in screen)
        }
        assertEquals(listOf("erase(opened.id)", "erase(null)"), Regex("""(?<!\.)\berase\([^)]*\)""").findAll(screen).map { it.value }.toList())
        assertTrue("onEraseAll = { erase(null) }" in screen)
        assertEquals("only with all of them on show", listOf("if (whole) add { TripEraseRow(TripErasing.ALL, enabled = !ui.copying, actions.onEraseAll) }"), lines("ui/TripsSummary.kt", "TripErasing.ALL"))
        assertTrue("val all = ui.wish.span == TripSpan.ALL\n" in source("ui/TripsSummary.kt") && "val whole = all && ui.wish.words.isBlank()\n" in source("ui/TripsSummary.kt"))
        assertTrue("TripEraseRow(TripErasing.ONE, onErase = actions.onErase)" in source("ui/TripPage.kt"))
        val asks = source("ui/TripErasing.kt")
        assertTrue("a tap on the row does no more than ask", "danger = true, enabled = enabled) { asking = true }\n" in asks)
        assertEquals(listOf("if (asking) {", "EraseDialog(erasing, onCancel = { asking = false }) {", "asking = false", "onErase()", "}", "}"), asks.lines().map { it.trim() }.dropWhile { it != "if (asking) {" }.take(6))
        assertEquals("from the button alone", listOf("onErase()", "onErase,"), Regex("""\bonErase(\(\)|,)""").findAll(asks).map { it.value }.toList())
        assertTrue(Regex("""OutlinedButton\(\s+onErase, """).containsMatchIn(asks))
        assertTrue("onDismissRequest = onCancel," in asks && "TextButton(onCancel," in asks)
    }

    @Test
    fun `the path is flat until the rider asks for the other, which is kept, and the replay is the same one in both`() {
        val screen = source("ui/TripScreen.kt")
        assertTrue("return rememberSaveable(id, saver = TripViewer.saver(keep)) { TripViewer(keep = keep) }" in screen)
        assertTrue("read off the main thread, before the path is shown", "viewer.opened(withContext(Dispatchers.IO) { store.choices.solid })\n" in screen)
        assertTrue("and written there too", "scope.launch(Dispatchers.IO + NonCancellable) { store.choices.solid = three }" in screen)
        val page = source("ui/TripPage.kt")
        assertTrue("if (ride == null) flat() else TripStage(ride, TripSketch(end, arrived, distance, hours, highest, points), seeing.viewer, player, flat)" in page)
        assertTrue("if (three) Solid(ride, solid, picture, viewer, player) else flat()" in source("ui/TripStage.kt"))
    }

    @Test
    fun `in three dimensions nothing moves the view but a finger or the button, and a frame of the replay works out nothing again`() {
        val drawing = source("ui/TripSolidDrawing.kt")
        assertEquals("only the fingers", 2, Regex("""viewer\.view = viewer\.view\.""").findAll(drawing).count())
        assertFalse("no animation at all", "animate" in drawing || "LaunchedEffect" in drawing)
        assertTrue("if (now == null || seen != viewer.view) {" in drawing)
        assertTrue("in the light theme the line is no string of beads", "(wide + EDGE * 2).toPx(), if (ahead) end() else StrokeCap.Butt)" in drawing)
        assertFalse("and a finger makes nothing again but the view", "viewer.view" in drawing.substringAfter("drawWithCache {").substringBefore("onDrawBehind {"))
        assertEquals("the moment is asked for while drawing", 1, Regex("""player\.scene\(""").findAll(drawing.substringAfter("onDrawBehind {")).count())
        assertTrue("val holds = grip == TripGrip.TURN || grip == TripGrip.PINCH\n" in drawing)
        assertTrue("if (holds) event.changes.forEach { it.consume() }" in drawing)
        assertEquals("the button is the other way back", 1, Regex("""viewer\.view = TripView\(\)""").findAll(source("ui/TripStage.kt")).count())
    }


    @Test
    fun `in three dimensions what moves is drawn the quick way with few nodes, and at rest it is drawn whole again`() {
        val drawing = source("ui/TripSolidDrawing.kt")
        assertTrue("val quick = viewer.moving || player.gliding\n" in drawing)
        assertTrue("val pen = if (quick) light else whole\n" in drawing)
        assertTrue("val light = if (solid.few === solid.nodes) whole else SolidPen(ink, TripPlot(solid.few))\n" in drawing)
        assertTrue("with(pen) { path(bike, quick) }" in drawing)
        assertTrue("a finger that holds the drawing moves it", "if (holds) viewer.moving = true\n" in drawing)
        assertTrue("and lets it go at the end of the gesture", "viewer.moved {\n            while (true) {" in drawing)
        assertTrue("its picture is kept, and the page scrolls over it", "graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {" in drawing)
        assertTrue("one path of curtain for each strength", "drawPath(curtainAhead, ink.path, CURTAIN_AHEAD)\n            drawPath(curtain, ink.path, CURTAIN)\n" in drawing)
        assertTrue(
            "each curtain goes into the path the same way round",
            "if (goesClockwise(footA, a, b, footB)) into.add(footA, a, b, footB) else into.add(footB, b, a, footA)\n" in drawing,
        )
        assertTrue("fun end() = if (quick) StrokeCap.Square else StrokeCap.Round" in drawing)
    }

    @Test
    fun `the main screen has the card of where the bike was left over the shortcuts' name, with the trips recorded, read off the main thread`() {
        assertTrue("ShortcutsHead(state, extras, snackbar)\n" in source("ui/MainScreen.kt"))
        val card = source("ui/TripHomeCard.kt")
        assertTrue("only with the trips on", "if (state.tripsOn == true) TripHomeCard(state, extras, snackbar)\n    GroupLabel(" in card)
        assertTrue("value = withContext(Dispatchers.IO) { ParkedRead(store.parked.read()) }" in card)
        assertTrue("useLocation = settings.useLocation," in source("MainActivity.kt"))
        assertFalse("nothing of it is written anywhere", "RideDiagnostics" in card)
    }

    @Test
    fun `the card hears the GPS and the compass only on a screen in front, with a point and no panel, and lets go of both`() {
        val card = source("ui/TripHomeCard.kt")
        assertTrue("val watched = !extras.screenCovered && !linked && state.useLocation && read?.point != null\n" in card)
        assertTrue("if (watched) {\n        LifecycleResumeEffect(Unit) {" in card)
        assertTrue("                gps?.invoke()\n                compass?.invoke()\n" in card)
        assertEquals("who listens", setOf("ui/TripHomeCard.kt"), all.filterValues { "TripParkedSense." in it }.keys)
        assertTrue("manager.removeUpdates(listener)" in source("ui/TripParkedSense.kt"))
        assertTrue("sensors.unregisterListener(listener)" in source("ui/TripParkedSense.kt"))
    }

    @Test
    fun `the permission is asked only from the confirmed tap, and leaving the screen ends the wait with nothing written`() {
        val card = source("ui/TripHomeCard.kt")
        assertEquals(listOf("if (blocker == ParkedUpdate.NO_PERMISSION) extras.onAskLocation()"), lines("ui/TripHomeCard.kt", "onAskLocation"))
        assertTrue("onAskLocation = { askRuntime(StartAsks.LOCATION) }," in source("MainActivity.kt"))
        assertTrue("onUpdate = { asking = true }" in card)
        assertTrue("if (looking && !extras.screenCovered) {\n        LifecycleResumeEffect(Unit) {" in card)
        assertTrue("                wait.cancel()\n                looking = false\n" in card)
        assertTrue("TripWatch.change(context) { it.parked.keep(TripParked.of(fix, atMs, AndroidTripPhone.offsetOf(atMs), byHand = true)) }" in card)
    }

    @Test
    fun `where the bike was left is read off the main thread, and is offered by its rule`() {
        assertTrue("val parked by produceState<TripParked?>(null, status.changes, withPanel) { value = withContext(Dispatchers.IO) { store.parked.read() } }" in screen)
        assertTrue("val withPanel = TripFacts().with(projection).linked" in screen)
        assertTrue(".copy(parked = TripParked.toShow(parked, settings.tripHistory, withPanel, kept?.first))" in screen)
        assertTrue("onBack = onBack, onParked = maps," in screen)
        assertEquals(listOf("ui.parked?.let { item(\"parked\") { TripParkedRow(it, ui.today, actions.onParked) } }"), lines("ui/TripsPage.kt", "TripParkedRow("))
        assertTrue("if (!showOnMap(context, parked)) scope.launch { snackbar.showSnackbar(none) }" in source("ui/TripMaps.kt"))
        val row = source("ui/TripParkedRow.kt")
        assertTrue("val said = if (parked.byHand) R.string.trips_parked_sub_hand else R.string.trips_parked_sub\n" in row)
        assertTrue("val sub = stringResource(said, tripDayAndHour(parked.atMs, parked.offsetMin, today))" in row)
        assertEquals("the switch turned off, with nothing being recorded", listOf("if (was && !now.tripHistory) scope.launch { change(app) { it.parked.forget() } }"), lines("trips/TripWatch.kt", "parked"))
        assertTrue("val gone = store.eraseAsked(id)" in source("trips/TripWatch.kt"))
    }
}
