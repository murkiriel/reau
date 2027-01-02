package com.reau.app.bikes

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the app's own code asks the pairings of the motorcycles to change, which no JVM test can run: read from the source, comments left out. */
class BikeLinksWiredTest {
    private val root = File("src/main/java/com/reau/app")

    private fun code(name: String) =
        File(root, name).readLines().map { it.trim() }.filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }.joinToString("\n")

    private fun String.between(from: String, to: String) = substringAfter(from).substringBefore(to)

    private fun inOrder(text: String, vararg parts: String) {
        var at = -1
        for (part in parts) {
            val next = text.indexOf(part, at + 1)
            assertTrue("missing or out of order: $part\n$text", next > at)
            at = next
        }
    }

    @Test
    fun `a Ligar does what waited after the last projection let go of all, and before any side reads the pairing`() {
        val service = code("service/ProjectionService.kt")
        inOrder(
            service.between("private fun handle(", "private fun awaitEarlierRelease"),
            "awaitEarlierRelease()", "com.reau.app.bikes.BikeLinks.of(this).ligar(builds, goesOn = !fresh) {", "buildSides(card, pod)", "controller.submit(event)", "}",
        )
        val sides = service.between("private fun sidesOfKind(", "private fun goForeground")
        inOrder(
            sides, "val swaps = com.reau.app.bikes.BikeLinks.changes.value", "if (sides?.takeIf { sidesForSwap == swaps } != null && ", "sides = null", "sides = SidesChoice.factory(", "sidesForSwap = swaps",
        )
    }

    @Test
    fun `a projection that the system cut is known by its mark, and by the kind of panel that did not change as the process began`() {
        inOrder(
            code("bikes/BikeLinks.kt").substringAfter("private fun comesBack("), "PanelWait.applied.value == 0 &&",
            "ProjectionResume.mayComeBack(ProjectionResumeBook.open(app).read(), SettingsStore.open(app).load().resumeAfterKillInUse(), System.currentTimeMillis())",
        )
        inOrder(code("REauApp.kt"), "com.reau.app.bikes.PanelWait.apply(this)", "com.reau.app.bikes.BikeWatch.start(this, settings)")
        assertTrue("only a resume is not the rider's own", Regex("""fresh = false""").findAll(code("service/ProjectionService.kt")).count() == 1)
    }

    @Test
    fun `who forgets a panel holds the others before the projection stops, and lets them go if it was not forgotten`() {
        val main = code("MainActivity.kt")
        inOrder(main.between("onForgetDash = {", "onBack = onBack"), "} else {", ".holdForForget()", "ProjectionService.stop(this)", "forgetDash(app, pairingStore)")
        // What is kept of it goes before the panel does: in the other order an app that ended between the two would put it back.
        inOrder(
            main.substringAfter("private fun forgetDash("), ".forgets(com.reau.app.settings.PanelType.DASH)", "val name = pairingStore.ssid", "pairingStore.forget()", "BikeWatch.forgetDash(context, name)",
        )
        inOrder(
            code("service/PodForgetAction.kt").substringAfter("fun run("),
            "pairings.holdForForget()", "ProjectionService.stop(context)", "val address = store.address", "pairings.forgets(PanelType.POD)", "PodForget.forget(store", "BikeWatch.forgetPod(app, address, serial)",
            "} else {", "pairings.forgotten(null)",
        )
    }

    @Test
    fun `the screen's search writes the name it found by way of the pairings, and nobody else writes one behind them`() {
        assertTrue("{ BikeLinks.of(this).learned(pairing, it) }).learn()" in code("MainActivity.kt"))
        val writes = Regex("""\b(pairing|pairingStore|store)\.(ssid = |swap\()""")
        val files = root.walkTopDown().filter { it.extension == "kt" }.associate { it.relativeTo(root).path to code(it.relativeTo(root).path) }
        assertEquals(
            "the rider's own typing, the connection, and the pairings",
            setOf("MainActivity.kt", "service/LiveSides.kt", "bikes/BikeLink.kt", "bikes/BikeTurns.kt"), files.filterValues { writes.containsMatchIn(it) }.keys,
        )
    }

    @Test
    fun `the app's start keeps the pairings once what an update moves was moved, and follows each stop after what the stop left to the main thread`() {
        val watch = code("bikes/BikeWatch.kt")
        inOrder(
            watch.between("fun start(", "fun choose("), "passOverPaired(app)", "scope.launch { followStops(app) }", "steps.start { migrateBikes(", "BikeLinks.of(app).begin()", "publish(app, book)",
        )
        val steps = code("bikes/BikeLinkSteps.kt")
        assertTrue("the first look is the app's start, and no stop", "projection.map { it.phase == Phase.STOPPED && !it.stopping }.distinctUntilChanged().drop(1).collect" in steps)
        assertTrue("if (idle) { Handler(Looper.getMainLooper()).post { settleBikes(app) }" in steps.replace(Regex("\\s+"), " "))
        assertTrue("a choice that waits is on the screens as soon as something is on again", "} else if (BikeLinks.of(app).open) BikeWatch.refresh(app)" in steps)
        assertTrue("in a release a stop does nothing", "due = { BikeLinks.of(app).open }) { BikeLinks.of(app).settle() }" in steps)
        assertTrue("if (!due()) return@launch" in watch)
        assertTrue("one left open ends by itself", "armAddEnd(app)" in steps.substringAfter("internal fun addBike(").substringBefore("\n}\n"))
    }

    @Test
    fun `a panel chosen as the projection ends does not wait for a stop that there was already`() {
        inOrder(
            code("bikes/BikeWatch.kt").between("fun choose(", "fun panelChosen("), "PanelWait.keep(context.applicationContext, null, wait)", "it.choose(number)", "PanelWait.keep(context.applicationContext, number, wait)",
            "if (wait != null && projectionOff(context.applicationContext)) PanelWait.apply(context.applicationContext)",
        )
    }

    @Test
    fun `a Ligar is said before it reads the panel, and nothing of that can stop it`() {
        inOrder(
            code("service/ProjectionService.kt").between("private fun podModeNow(", "private fun resumeSwitchOn("), "runCatching {", "com.reau.app.bikes.BikeLinks.ligarAsked(this)", "PanelWait.atLigar(this)", "SidesChoice.podMode(card)",
        )
        assertTrue("runCatching { of(context).asked.begin() }" in code("bikes/BikeLinks.kt"))
    }

    @Test
    fun `a debug build keeps a pairing for each motorcycle, and the panel of the settings reaches the pairings`() {
        assertTrue("always in a debug build, never in a release", "on = { BuildConfig.DEBUG }," in code("bikes/BikeLinks.kt"))
        assertTrue("nor does it look for what is kept", "made = { if (BuildConfig.DEBUG) BikeLinkStore.made(app) else null }," in code("bikes/BikeLinks.kt"))
        val chosen = code("bikes/BikeWatch.kt").between("fun panelChosen(", "fun refresh(")
        inOrder(
            chosen, "if (after.tripperPod == before.tripperPod) return",
            "step { on -> on && adds(type) } != true) it.panelChosen(type)",
        )
        val steps = code("bikes/BikeLinkSteps.kt")
        assertTrue("BikeWatch.change(app) { BikeLinks.of(app).add(type) }" in steps)
        assertTrue("stopAddingBike(context: Context) = BikeWatch.change(context) { BikeLinks.of(context).stopAdding() }" in steps)
    }

    @Test
    fun `the running app gives the pairings its own stores, the clock that outlives the process and the real projection`() {
        val links = code("bikes/BikeLinks.kt")
        assertTrue("val slots = linkSlots(DashPairing.open(app), PodStore.open(app))" in links)
        assertTrue("val world = SwapWorld(idle, System::currentTimeMillis)" in links && "BikeSwap(book, kept, places, world)" in links)
        val back = links.substringAfter("world.expired = { bike ->").substringBefore("BikeSwap(")
        assertTrue("the panel's mode comes back, on the disk first", "PanelWait.keep(app, bike.number, bike.type, atOnce = true)" in back && "if (idle()) PanelWait.apply(app)" in back)
        assertTrue("projection = { ProjectionService.projection.value }," in links)
        val shelf = code("bikes/BikeShelves.kt").between("internal fun bikeShelf(", "internal fun bikeSources(")
        inOrder(shelf, "BikeShelf = LinkedShelf(", "TripWatch.store(app).joinBikes(from, into) && DashReadingsStore.open(app).join(from, into)", "BikeLinks.of(app),")
    }

    @Test
    fun `a connection is told to the pairings, and a choice that it found waiting to the screens`() {
        inOrder(code("bikes/BikeShelves.kt").substringAfter("internal fun bikeSources("), "dashCame = steps::dashCame,", "found = steps::found,", "podCame = steps::podCame,")
        assertTrue("withLinks(app: Context): BikesShown = BikeLinks.of(app).shown(this)" in code("bikes/BikeLinkSteps.kt"))
        // The mode of the panel that waits is looked at once the choice is the current one again.
        inOrder(code("bikes/BikeWatch.kt").substringAfter("distinctUntilChanged().collect { now ->"), "all.see(now)", "publish(app, book)")
    }

    @Test
    fun `what the phone holds of the panel that was in use goes, and the log says nothing of which motorcycle it is`() {
        val links = code("bikes/BikeLinks.kt")
        inOrder(
            links.substringAfter("private fun swapped("), "swaps.update { it + 1 }", "if (type == PanelType.DASH) DashWifiSuggestions.sync(app) else PodReadings.shared.clearAnswers()",
            "BikeWatch.refresh(app)",
        )
        val said = Regex("""RideDiagnostics\.\w+\((.*)\)""").findAll(links).map { it.groupValues[1] }.toList()
        assertEquals(1, said.size)
        assertFalse(Regex("""ssid|address|number|nickname|\.id\b""").containsMatchIn(links.substringAfter("private fun swapped(").substringBefore("runCatching")))
        for (name in listOf("BikeLink", "BikeLinkStore", "BikePlaces", "BikeSwap", "BikeTurns", "LinkedShelf", "BikeLinkSteps")) assertFalse(name, "RideDiagnostics" in code("bikes/$name.kt") || "Log." in code("bikes/$name.kt"))
    }

    @Test
    fun `only the encrypted store keeps the pairings, out of the backup`() {
        val store = code("bikes/BikeLinkStore.kt")
        assertTrue("BikeLinkStore(KeystoreBackedPrefs.open(context.applicationContext, FILE))" in store)
        assertTrue("it is not made to be asked", "if (File(context.dataDir, \"shared_prefs/\$FILE.xml\").exists()) open(context) else null" in store)
        for (rules in listOf("backup_rules", "data_extraction_rules")) {
            val said = File("src/main/res/xml/$rules.xml").readText()
            assertTrue(rules, "<exclude domain=\"sharedpref\" path=\".\" />" in said && "<include" !in said)
        }
    }

    @Test
    fun `what is deleted of a motorcycle on this phone is its own alone, held until the book has it no more`() {
        val text = code("bikes/BikeErase.kt")
        inOrder(
            text.substringAfter("private fun bikeThings("), "linkSlots(DashPairing.open(app), PodStore.open(app)), BikeLinks.of(app),",
            "BikeUnpairing.Out({ BikeLinks.emptied(app, it) }, ::leavePod, { DashPairing.open(app).unjoin(it) }),", "trips.tripsOf(bike.number)", "pairing.another(bike)", "trips.letGoOf(bike, last)",
            "pairing.unpair(bike, last)", "PodReadings.shared.clearAnswers()", "leavePodCompanion(app, bike.key.address, all)",
        )
        inOrder(
            text.between("override fun forgetReadings(", "override fun become("), "DashReadings.clear(bike.number)", "if (last) DashReadings.clear(null)",
            "return DashReadingsStore.open(app).erase(bike.number)",
        )
        inOrder(text.between("override fun become(", "override fun released("), "PanelWait.keep(app, next.number, next.type, atOnce = true)", "steps.choose(next.number)", "if (idle) PanelWait.apply(app)")
        inOrder(text.between("override fun released(", "internal fun finishErasing(app: Context,"), "BikeLinks.of(app).forgotten(number)", "DashReadings.use(book.shownOf(PanelType.DASH)?.number)")
        assertTrue("override val free: Boolean get() = idle && trips.restoring.get() == 0 && !erasingBike.value" in text)
        assertTrue("override val idle: Boolean get() = nothingOn(app)" in text)
        assertTrue("also a Ligar that is beginning", "nothingOn(app: Context): Boolean = projectionOff(app) && TripWatch.runs?.run == null" in text)
        assertTrue("BikeLinks.of(app).let { !it.asked.on && !it.starting } && ProjectionService.projection.value.let { it.phase == Phase.STOPPED && !it.stopping }" in code("bikes/BikeLinkSteps.kt").between("fun projectionOff(", "internal fun settleBikes("))
        inOrder(text.substringAfter("internal fun eraseMotorcycle("), "waitForNothing(app)", "BikeWatch.change(app)", ".erase(number)", "if (book.leaving == number) R.string.moto_delete_later else R.string.moto_delete_failed")
        assertTrue("if (!book.waits && book.leaving != null && !BikeLinks.comesBack(app)) BikeErasing(book, bikeThings(app, book, steps)).finish()" in text)
        inOrder(text.substringAfter("internal fun finishErasingSoon("), "waitForNothing(app)", "BikeWatch.change(app, due = { BikeBook.open(app).leaving != null })", "finishErasing(app, BikeBook.open(app), it)")
        inOrder(code("bikes/BikeLinkSteps.kt").between("suspend fun followStops(", "internal fun settleBikes("), "if (idle) {", "settleBikes(app)", "finishErasingSoon(app)", "} else if")
        inOrder(
            code("bikes/BikeWatch.kt").between("fun start(", "fun choose("), "book.heedStart(", "finishErasing(app, book, steps)", "steps.start { migrateBikes(", "BikeLinks.of(app).begin()",
        )
        val said = Regex("""RideDiagnostics\.\w+\((.*)\)""").findAll(text).map { it.groupValues[1] }.toList()
        assertEquals(listOf("\"ui\", \"the rider deleted a motorcycle\${if (gone) \"\" else \": not done\"}\""), said)
    }

    @Test
    fun `the association with a Pod that goes is let go by its address, and every one with the last Pod`() {
        val leave = code("pod/PodCompanionLeave.kt")
        inOrder(
            leave, "all || address.isNotEmpty() && address.equals(other, ignoreCase = true)", "its(it.deviceMacAddress?.toString())", "manager.disassociate(it.id)",
            "manager.associations.filter(::its).forEach(manager::disassociate)",
        )
        for (word in listOf("RideDiagnostics", "Log.", "println")) assertFalse(word, word in leave)
    }
}
