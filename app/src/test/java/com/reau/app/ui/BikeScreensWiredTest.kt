package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the screens of the motorcycles that need no Android, and what joins the screens, read from the source. */
class BikeScreensWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private fun source(name: String) = File(main, name).readText()
    private val mine = TripsCopyMoto("A", mine = 0, all = 5, hasSpot = false)

    private fun copy(moto: TripsCopyMoto?, trips: Int = 0, hasSpot: Boolean = false, busy: TripsBusy? = null) =
        TripsCopyUi(trips, toShare = trips, hasSpot = hasSpot, hidden = "500 m", busy = busy, moto = moto)

    @Test
    fun `the copy takes every trip, also with none of the motorcycle on show`() {
        assertEquals(5, copy(mine).saved)
        assertEquals(5, TripsBusy(TripsWork.SAVING).of(copy(mine)))
        assertEquals(3, copy(null, trips = 3).saved)
        assertTrue(copy(mine).canErase)
    }

    @Test
    fun `what is erased of the motorcycle needs something of it`() {
        assertFalse(copy(mine).canEraseMoto)
        assertTrue(copy(mine.copy(hasSpot = true)).canEraseMoto)
        assertTrue(copy(mine.copy(mine = 1)).canEraseMoto)
        assertFalse(copy(mine.copy(mine = 1), busy = TripsBusy(TripsWork.SAVING)).canEraseMoto)
        assertFalse(copy(null, trips = 3).canEraseMoto)
    }

    @Test
    fun `a Pod is told apart by the end of its serial alone`() {
        assertEquals("••••9P", serialMask("ZQ7K4XW9P"))
        assertEquals("", serialMask(""))
    }

    @Test
    fun `the page of the motorcycle, the panel of the settings and the shortcut are joined to the motorcycles`() {
        assertTrue("BikeData(nav, live)\n" in source("MainScreens.kt"))
        assertTrue("com.reau.app.ui.BikePanelWaits(live.reload)" in source("MainScreens.kt"))
        assertTrue("com.reau.app.bikes.BikeWatch.panelChosen(this@MainActivity, before, it)" in source("MainActivity.kt"))
        assertTrue("val moto = bikes?.shownTrips\n" in source("ui/TripsScreen.kt"))
        assertTrue("val moto = bikes?.takeIf { it.several }?.shown\n" in source("ui/TripHomeCard.kt"))
        assertTrue("if (several) {" in source("ui/BikeCard.kt"))
    }

    @Test
    fun `the pencil of the card and of the list open the same box, whose button asks before it deletes, and only with the projection off`() {
        val screen = source("ui/BikeDataScreen.kt")
        assertTrue("{ renaming = shown?.number }" in screen && "onRename = { renaming = it.number }" in screen)
        assertTrue("BikeDialogs(all?.all?.firstOrNull { it.number == renaming }, stopped) { renaming = null }" in screen)
        assertTrue("with no motorcycle left the list is over", "all == null || all.all.isEmpty() || page == BikePage.DATA -> data(" in screen)
        val dialogs = source("ui/BikeDelete.kt")
        assertTrue("if (deleting && stopped) {\n        BikeDeleteDialog(bike," in dialogs)
        assertTrue("canDelete = stopped, onDelete = { deleting = true }" in dialogs)
        assertEquals("nowhere else", 1, dialogs.substringAfter("\n@Composable").split("eraseMotorcycle(").size - 1)
        assertTrue("= DialogTheme {\n    EraseDialog(" in dialogs)
        assertTrue("BikeDeleteButton(canDelete, onDelete)" in source("ui/BikeRename.kt"))
    }

    @Test
    fun `with no motorcycle of the panel in use the page still leads to the others, and the first question of the panel tells the motorcycles`() {
        val page = source("ui/WifiScreen.kt")
        assertTrue("} else if (motos != null) {\n                    BikesDoor(motos.note, motos.onChange)" in page)
        assertTrue("when (bikeGroups(bike?.type, podMode = pod != null)) {" in page)
        assertTrue("all?.takeIf { it.all.isNotEmpty() }?.let { BikeOnData(it, note," in source("ui/BikeDataScreen.kt"))
        val ask = source("ui/PanelAsk.kt").substringAfter("fun choose(")
        assertTrue(ask.indexOf("store.save(") in 0 until ask.indexOf("BikeWatch.panelChosen(context, before, now)"))
        assertTrue("it.panel = { runCatching { PanelWait.panel(app) }.getOrNull() }" in source("bikes/BikeBook.kt"))
    }

    @Test
    fun `the screens of the motorcycles never touch the connection, say nothing to a log, and read no file while composing`() {
        val screens = listOf("ui/BikeDataScreen.kt", "ui/BikesPage.kt", "ui/BikesLoosePage.kt", "ui/BikeCard.kt", "ui/BikeRename.kt", "ui/BikeWords.kt", "ui/BikeAdd.kt", "ui/BikeAddScreen.kt", "ui/BikeDelete.kt", "bikes/BikesShown.kt")
        for (name in screens) {
            val text = source(name)
            for (never in listOf("Log.", "RideDiagnostics", "ProjectionService", "DashPairing", "PodStore", "WifiManager", "Bluetooth")) {
                assertFalse("$name: $never", never in text)
            }
        }
        assertTrue("value = withContext(Dispatchers.IO) { store.entriesByBike().loose }" in source("ui/BikeDataScreen.kt"))
        assertTrue("nothing is said of none before they are read", "produceState<List<TripEntry>?>(null," in source("ui/BikeDataScreen.kt"))
    }

    @Test
    fun `the mode that waited is taken when the projection stops, at the next Ligar and at the process's start`() {
        val app = source("REauApp.kt")
        assertTrue(app.indexOf("PanelWait.apply(this)") in 0 until app.indexOf("var settings = SettingsStore.open(this).load()"))
        val service = source("service/ProjectionService.kt")
        assertTrue("if (controller.state.phase == Phase.STOPPED) runCatching { com.reau.app.bikes.PanelWait.atLigar(this) }\n        SidesChoice.podMode(card)" in service)
        val watch = source("bikes/BikeWatch.kt")
        assertTrue("if (stopped) runCatching { PanelWait.apply(app) }" in watch)
        // While it lets go of everything a mode waits, and no motorcycle can begin to be added: what was asked for then is done once that is over.
        assertTrue("projection.map { (it.phase == Phase.STOPPED) to it.stopping }.distinctUntilChanged().collect { (stopped) ->" in watch)
        assertTrue("stopped = live.projection.phase == com.reau.app.service.Phase.STOPPED && !live.projection.stopping,\n" in source("MainScreens.kt"))
    }

    @Test
    fun `while the trips of a motorcycle are erased nothing else is taken, and the question is of the motorcycle it was asked of`() {
        val busy = mine.copy(mine = 1, erasing = true)
        assertFalse(copy(busy).canEraseMoto)
        assertFalse(copy(busy).canErase)
        assertFalse(copy(busy).idle)
        val page = source("ui/TripsCopyPage.kt")
        assertTrue("LaunchedEffect(of) { if (askedOf != of) askedOf = null }" in page && "if (askedOf == of) {" in page)
        assertTrue("{ actions.onEraseMoto(moto.number) }, of = moto.number," in page)
    }

    @Test
    fun `an empty list says where the trips of no motorcycle are, and a join looks at every trip`() {
        assertTrue("if (loose > 0) LooseHint(loose)" in source("ui/TripsPage.kt"))
        assertTrue("if (ui.loose > 0 && ui.trips.all { it.received }) item(\"loose\") { LooseHint(ui.loose) }" in source("ui/TripsPage.kt"))
        assertTrue("read?.first?.loose?.size ?: 0)" in source("ui/TripsScreen.kt"))
        assertTrue("TripEditor.beside(trip, store.entries(), status.held" in source("ui/TripScreen.kt"))
        assertTrue("actions.onForgetPod, podBack, actions.onAllowPodBack, forgetPodShown(motos?.bikes))" in source("ui/WifiScreen.kt"))
        assertTrue("paired != null -> stringResource(R.string.moto_still_paired, paired)" in source("ui/BikeDataScreen.kt"))
        assertTrue("motoAsk(trip, held || current, status.changes, changer)" in source("ui/TripScreen.kt"))
        assertTrue("{ bike -> changer.change(failed) { it.changeBike(trip.id, bike) } }" in source("ui/TripScreen.kt"))
    }

    @Test
    fun `with each motorcycle paired the line under the card says what is open, and never to forget one to use the other`() {
        val screen = source("ui/BikeDataScreen.kt")
        val note = screen.substringAfter("private fun bikeNote(").substringBefore("\n}\n")
        val order = listOf(
            "bikes == null -> null", "shown == null -> null", "waiting == shown.number || bikes.pending -> stringResource(R.string.moto_mode_later)",
            "paired != null && bikes.linked -> stringResource(if (shown.here) R.string.moto_connects_other else R.string.moto_pair_again, paired)",
            "paired != null -> stringResource(R.string.moto_still_paired, paired)",
        ).map { note.indexOf(it) }
        assertTrue("$order", order.all { it >= 0 } && order == order.sorted())
    }

    @Test
    fun `a motorcycle is added before its panel's mode is changed, only with the projection off, and given up by choosing the one there was`() {
        val screen = source("ui/BikeDataScreen.kt")
        val one = screen.substringAfter("fun addOne(type: PanelType) {").substringBefore("\n    }\n")
        assertTrue(one, "startAdding(context, type) { if (type != inUse) save(PanelChoice.withType(settings, type)) }" in one)
        assertEquals("the mode is changed by no other way", 1, Regex("""save\(""").findAll(one).count())
        val start = source("ui/BikeAdd.kt").substringAfter("internal fun startAdding(").substringBefore("\n}\n")
        assertTrue(start, "if (yes) began() else Toast.makeText(" in start && "if (projectionOff(app)) R.string.trip_way_failed else R.string.moto_add_running" in start)
        val steps = source("bikes/BikeLinkSteps.kt").substringAfter("internal fun addBike(").substringBefore("\n}\n")
        assertTrue(steps, "val began = BikeLinks.of(app).add(type)" in steps && "then(began)" in steps)
        assertTrue("val stop: () -> Unit = { bikes?.all?.firstOrNull { it.number == bikes.before }?.let(::choose) ?: stopAddingBike(context) }" in screen)
        assertTrue("val add = bikeAdd(bikes, stopped, ::addOne)" in screen)
        val add = source("ui/BikeAdd.kt")
        assertTrue("in a release there is nothing of it", "if (bikes?.linked != true) return null" in add)
        assertTrue("if (asking && stopped && bikes.adding == null) {\n        DialogTheme {" in add)
        assertTrue("return BikeAdd(enabled = stopped) { asking = true }" in add)
        assertTrue("actions.add?.let { BikeAddRow(it) }" in source("ui/BikesPage.kt"))
        assertTrue("} else if (add?.enabled == true) {" in source("ui/BikeCard.kt"))
    }

    @Test
    fun `while one is being added the main screen's shortcut says so, and the screen looks for the dash again`() {
        assertTrue("its words count for the one column", "+ listOfNotNull(bikeAddingTile()?.sub)\n" in source("ui/MainParts.kt"))
        assertTrue("Shortcut.BIKE_DATA -> BikeTile(bikeAddingTile() ?: podData, wifi, extras, say, modifier)" in source("ui/MainShortcutRows.kt"))
        assertTrue("return bikes?.adding?.let { PodDataTile(true, stringResource(R.string.moto_adding_short)) }" in source("ui/BikeAdd.kt"))
        assertTrue("com.reau.app.ui.FollowBikeSwaps { dashSearch.again() }" in source("MainActivity.kt"))
    }

    @Test
    fun `while one is being added its page takes the place of the motorcycle's, with the main screen's Ligar, and only its button gives it up`() {
        val screen = source("ui/BikeDataScreen.kt")
        val pages = screen.substringAfter("    when {\n")
        assertTrue("before any other page", pages.trimStart().startsWith("all?.adding != null -> BikeAddRoute(all, host, stop, ::toData)"))
        assertTrue("BikeAddOver(all)" in screen)
        val route = source("ui/BikeAddScreen.kt")
        assertTrue("LaunchedEffect(Unit) { onShown() }" in route)
        assertTrue("BikeAddActions(onStop, host.onToggle, host.onBack, onName = { byHand = it; host.onName(it) })," in route)
        assertTrue("if (minutes == 0 && stopped) endLateBikeAdd(context)" in route)
        assertTrue("PrimaryPowerButton(ui.on, { null }, actions.onToggle, stopping = ui.stopping)" in route)
        assertTrue("REauTopBar(stringResource(R.string.moto_add_title), actions.onBack," in route)
        assertFalse("back does not give it up", "BackHandler" in route)
        assertTrue("permissionRows = { permissionRows }, activity = this, toggle = { toggle(projection) }," in source("MainActivity.kt"))
        assertTrue(
            "live.pairing.ssid, live.projection, live.state().podPinTriesLeft, live.toggle, onName = { live.actions.onPairing(live.pairing.copy(ssid = it)) },"
                in source("MainScreens.kt"),
        )
        assertTrue("internal fun endLateBikeAdd(context: Context) = settleBikes(context.applicationContext)" in source("bikes/BikeLinkSteps.kt"))
        assertTrue("heardBikeAddOver(context: Context) = BikeWatch.change(context) { BikeLinks.of(context).heardAddOver() }" in source("bikes/BikeLinkSteps.kt"))
    }

    @Test
    fun `the Dash's name is typed on the page of the one being added with the field of the Wi-Fi screen, and only saving writes it`() {
        val route = source("ui/BikeAddScreen.kt")
        assertTrue("if (naming) DashNameDialog({ naming = false; actions.onName(it) }) { naming = false }" in route)
        assertTrue("under = if (pod) null else ({ TypeName(onName) }))" in route)
        assertTrue("AddSteps(ui) { naming = true }" in route)
        assertTrue("val typed = host.dashName.takeIf { found && (it == byHand || it == DashSighting.enteredName) }" in route)
        assertTrue("ui.typed != null -> stringResource(R.string.pairing_known_title) to ui.typed" in route)
        assertTrue("typed?.let(SsidMask::of))," in route)
        assertTrue("val found = type == PanelType.DASH && DashName.isDashName(host.dashName)\n" in route)
        val wifi = source("ui/DashNameField.kt")
        val typing = source("ui/WifiScreen.kt") + wifi
        assertEquals("one field, for both places", 2, Regex("""\sDashNameField\(\s*typed,""").findAll(typing).count())
        val dialog = wifi.substringAfter("internal fun DashNameDialog(").substringBefore("\n}\n")
        assertTrue("if (given.isNotEmpty()) onSave(given)" in dialog)
        assertTrue("given = typed.trim()" in dialog)
        assertTrue("SuggestWhenLeft { given.isNotEmpty() }" in dialog)
        assertTrue("EnterNameWhenScreenLeft { given }" in dialog)
        assertTrue("DashNameField(typed, { typed = it }, onDone = save)" in dialog)
        assertTrue("TextButton(onCancel, " in dialog && "onDismissRequest = onCancel," in dialog)
        assertTrue("modifier = Modifier.countsAsTouch()," in dialog)
        assertEquals("cancelling writes nothing", 1, Regex("""onSave\(""").findAll(dialog).count())
    }

    @Test
    fun `a Ligar undoes an addition whose time ran out before it reads the panel's mode`() {
        val start = source("service/ProjectionService.kt").substringAfter("private fun podModeNow(").substringBefore("}.getOrDefault(false)")
        assertTrue(start, start.indexOf("PanelWait.atLigar(this)") in 0 until start.indexOf("SidesChoice.podMode"))
        val wait = source("bikes/PanelWait.kt").substringAfter("fun atLigar(").substringBefore("\n    }\n")
        assertTrue(wait, wait.indexOf("BikeLinks.of(context).endLate()") in 0 until wait.indexOf("apply(context)"))
    }

    @Test
    fun `the end of the time is waited for from the beginning of an addition and from the app's start, again after an early look`() {
        val steps = source("bikes/BikeLinkSteps.kt")
        val add = steps.substringAfter("internal fun addBike(").substringBefore("\n}\n")
        assertTrue(add, add.indexOf(".add(type)") in 0 until add.indexOf("armAddEnd(app)"))
        val arm = steps.substringAfter("internal fun armAddEnd(").substringBefore("\n}\n")
        assertTrue(arm, "addEndsIn(System.currentTimeMillis()) ?: return" in arm)
        assertTrue(arm, arm.indexOf("settleBikes(app)") in 0 until arm.indexOf("BikeWatch.change(app) { armAddEnd(app) }") && "}, left)" in arm)
        val watch = source("bikes/BikeWatch.kt")
        assertTrue(watch.indexOf("BikeLinks.of(app).begin()") in 0 until watch.indexOf("runCatching { armAddEnd(app) }"))
    }

    @Test
    fun `the page of the one being added says that the others stay and that REau goes to none of them meanwhile`() {
        val route = source("ui/BikeAddScreen.kt")
        assertTrue("stringResource(R.string.moto_add_kept) + \" \" + stringResource(R.string.moto_add_others_wait)" in route)
        for (folder in listOf("values", "values-pt", "values-es", "values-it", "values-fr", "values-de", "values-in", "values-hi", "values-th", "values-ko")) {
            assertTrue(folder, "name=\"moto_add_others_wait\"" in File("src/main/res/$folder/strings.xml").readText())
        }
    }

    @Test
    fun `the page of the one being added shows what keeps it from connecting with the cards of the main screen and the help of the Wi-Fi screen`() {
        val troubles = source("BikeAddTroubles.kt")
        assertTrue("for (warning in addTroubles(state)) Warning(warning, state, { live.activity.openAndroidAutoSettings() }, extras)" in troubles)
        assertTrue("if (help == DashFindingLook.Help.ALLOW_LIST || help == DashFindingLook.Help.LOCATION_OFF) FindingHelp(help, live.actions, openWifi)" in troubles)
        assertTrue("if (type != PanelType.DASH || found) return" in troubles)
        assertTrue("troubles = { type, found -> BikeAddTroubles(live, type, found) }," in source("MainScreens.kt"))
        val route = source("ui/BikeAddScreen.kt")
        assertTrue(") { host.troubles(type, found) }" in route)
        assertTrue("NewBikeCard(ui, actions.onStop)\n                troubles()\n" in route)
    }

    @Test
    fun `what explains that a new one shows up leaves with the button that adds one`() {
        val page = source("ui/BikesPage.kt")
        assertTrue("if (actions.add == null) {\n                    val both = bikes.paired.size == PanelType.entries.size" in page)
        assertTrue("stringResource(if (both) R.string.moto_new_hint_both else R.string.moto_new_hint)" in page)
    }

    @Test
    fun `each motorcycle of the list has the drawing of its panel, and one called by its panel does not say it twice`() {
        val page = source("ui/BikesPage.kt")
        assertTrue("painterResource(PanelArt.drawable(bike.type, LocalREauDark.current))" in page && "ic_ms_two_wheeler" !in page)
        val words = source("ui/BikeWords.kt")
        assertTrue("bikeEnd(bike) ?: bikePanel(bike) }" in words)
        assertTrue("val panel = if (bike.unnamed) null else stringResource(PanelArt.name(bike.type))" in words)
    }

    @Test
    fun `no dialog of the motorcycles is opened out of the theme`() {
        // These two are opened from places with no theme around them (the page of the motorcycle, the page of a trip): each carries its own, before anything of it is drawn.
        for ((file, name) in listOf("ui/BikeRename.kt" to "BikeRenameDialog", "ui/BikesLoosePage.kt" to "WhichBike")) {
            val dialog = source(file).substringAfter("internal fun $name(").substringBefore("\n}\n")
            assertTrue(name, "    DialogTheme {\n" in dialog && dialog.indexOf("DialogTheme {") < dialog.indexOf("MaterialTheme.") && dialog.indexOf("DialogTheme {") < dialog.indexOf("AlertDialog("))
        }
        assertTrue("REauTheme(dark = LocalREauNight.current, content = content)" in source("ui/BikeRename.kt"))
        // Every dialog of the screens of the motorcycles and of what they erase or forget is one of these, or is drawn inside a page that has the theme.
        val themed = mapOf("ui/BikeAddScreen.kt" to "DialogTheme {", "ui/BikeRename.kt" to "DialogTheme {", "ui/BikesLoosePage.kt" to "DialogTheme {")
        val files = main.resolve("ui").listFiles().orEmpty().filter { (it.name.startsWith("Bike") || it.name == "TripMoto.kt") && "AlertDialog(" in it.readText() }
        assertEquals(themed.keys, files.mapTo(HashSet()) { "ui/${it.name}" })
        // The questions of erasing and of forgetting the Pod are asked from within pages that begin with AppTheme.
        for (page in listOf("ui/TripsCopyPage.kt", "ui/TripPage.kt", "ui/WifiScreen.kt", "ui/BikesPage.kt", "ui/BikesLoosePage.kt")) {
            assertTrue(page, "AppTheme {" in source(page))
        }
    }
}
