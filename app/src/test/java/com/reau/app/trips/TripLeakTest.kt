package com.reau.app.trips

import com.reau.app.data.AppFolders
import com.reau.app.data.CrashRecorder
import com.reau.app.data.LogFiles
import com.reau.app.data.RideDiagnostics
import com.reau.app.ui.CompassSays
import com.reau.app.ui.ParkedCard
import com.reau.app.ui.ParkedRead
import com.reau.app.ui.ParkedSays
import com.reau.app.ui.ParkedSight
import com.reau.app.ui.TripCard
import com.reau.app.ui.TripCardWords
import com.reau.app.ui.TripNumbers
import com.reau.app.ui.TripPath
import com.reau.app.ui.TripPlayer
import com.reau.app.ui.TripRide
import com.reau.app.ui.TripShareUi
import com.reau.app.ui.TripUi
import com.reau.app.ui.TripsCopyUi
import com.reau.app.ui.TripsUi
import com.reau.app.ui.tripFigures
import com.reau.app.util.DiagnosticsExport
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Where the rider was, and when, is in the trips' files and on their page, and nowhere else: not in the ride log, in the zip of "Compartilhar", in a crash's report, in the web server, in the recordings or on
 * the dash. PrivacyGuardTest looks at the files of the repository; this looks at what the app does.
 */
class TripLeakTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var diag: File
    private lateinit var rig: TripRig

    /** Where the files that the rider hands to another app wait. */
    private val post by lazy { TripPost(File(tmp.root, "cache/${TripPost.FOLDER}")) }

    @Before
    fun setUp() {
        diag = tmp.newFolder("files", "diag")
        RideDiagnostics.testOnlyUseDir(diag, today = { "20260321" })
        RideDiagnostics.startProcess("app")
        rig = TripRig(File(tmp.root, "no_backup/trips"), lat = LAT, lon = -122.084)
    }

    @After
    fun tearDown() = RideDiagnostics.testOnlyReset()

    /** A day with everything in it: two trips, a pause, a tunnel, each thing that gets in the way, a disk that fails, trips erased, one file handed to another app, and all of what the recorder says written to the real log. */
    private fun day(): TripRig {
        rig.turnOn().ride(20).now(TripRig.DASH).ride(120).stand(60).ride(60, errorM = 60f).ride(60)
        rig.phone.settings = rig.phone.settings.copy(phoneLocation = false)
        rig.ride(30)
        rig.phone.settings = rig.phone.settings.copy(phoneLocation = true)
        rig.ride(60)
        rig.phone.free = 0
        rig.ride(20)
        rig.phone.free = 10L shl 30
        rig.ride(60).turnOff()
        rig.clock.pass(3 * TripRules.PAUSE_MS)
        rig.turnOn(TripRig.POD).ride(120).now(TripRig.POD_ON_CLOCK).ride(120).turnOff()
        val broken = TripRig(File(tmp.root, "broken"), lat = LAT, lon = -122.084)
        broken.dir.writeText("a file where the folder should be")
        broken.turnOn(TripRig.DASH).ride(30).turnOff()
        broken.phone.refuses = true
        broken.turnOn(TripRig.DASH).ride(30).turnOff()
        rig.log += broken.log
        for (trip in rig.trips) assertTrue(rig.store.notes.write(trip.id, TripNote(NAME, NOTE)))
        val sent = checkNotNull(post.put { TripExport(rig.store, meters = 0).writeZip(rig.trips, it).fileName })
        val said = ZipFile(sent).use { zip -> zip.entries().asSequence().joinToString("") { zip.getInputStream(it).readBytes().decodeToString() } }
        assertTrue("what the rider sends has the name, and not the note", NAME in said && NOTE !in said)
        assertTrue(post.put { TripCopy(rig.store).write(it); TripCopy.fileName("2026-03-21") } != null)
        rig.log.forEach { RideDiagnostics.log("trips", it) }
        RideDiagnostics.logAndWait("trips", "the end of the day", timeoutMs = 20_000)
        return rig
    }

    /** Every way of writing where and when: the places in three to seven decimals and as whole numbers, the hours here and in UTC, and the files' names; and what the rider calls the trips and wrote of them. */
    private fun secrets(places: Boolean = true, hours: Boolean = true): Set<String> = buildSet {
        addAll(NAME.split(' '))
        addAll(NOTE.split(' '))
        for (trip in rig.trips) {
            add(trip.id.toString())
            add((trip.id / 1_000).toString())
            if (hours) for (at in listOf(trip.id, trip.endMs)) for (offset in listOf(0, trip.startOffsetMin)) add(hourOf(at, offset))
            if (!places) continue
            for (point in rig.store.read(trip.id)!!.points) {
                for (decimals in 3..7) for (degrees in listOf(point.lat, point.lon)) add("%.${decimals}f".format(Locale.ROOT, degrees))
                add(point.latE7.toString())
                add(point.lonE7.toString())
            }
        }
    }

    private fun hourOf(at: Long, offsetMin: Int) = Instant.ofEpochMilli(at).atOffset(ZoneOffset.ofTotalSeconds(offsetMin * 60)).toLocalTime().toString().take(5)

    private companion object {
        /** Above 60, or three decimals of it would be the seconds of some line of the log. */
        const val LAT = 67.421
        const val OUT = "ui/TripOut.kt"
        const val MAPS = "ui/TripMaps.kt"
        /** Where a GPX file is picked, received and opened, and what each may say or use for it. */
        val IN = mapOf(
            "trips/TripOpenIntent.kt" to setOf("android.content.Intent"),
            "trips/TripOpen.kt" to setOf("contentResolver"),
            "ui/TripOpenPick.kt" to setOf("Toast", "ActivityResult"),
            "ui/TripOpenHost.kt" to setOf("Toast"),
        )
        const val NAME = "Fjordtur bestemor"
        const val NOTE = "Hytta nøkkelen"
    }

    private fun assertHoldsNone(where: String, text: String, secrets: Set<String>) {
        for (secret in secrets) assertFalse("$where has $secret", secret in text)
    }

    @Test
    fun `the log says nothing of where, of when or of the files`() {
        day()
        assertTrue(rig.trips.size > 1)
        val said = rig.log.joinToString("\n")
        assertTrue(said, "the GPS is on" in said && "FileNotFoundException" in said && "no GPS given" in said && "NO_ROOM" in said)
        assertHoldsNone("what the recorder says", said, secrets())
        assertFalse("not even that there was a trip", Regex("(?i)trip|point|metre|km|started|over").containsMatchIn(said))
        // The log writes the hour of the computer in every line, whatever the line says.
        val file = diag.listFiles()!!.filter { it.isFile }.joinToString("\n") { it.readText() }
        assertTrue(file, "[trips] the GPS is on" in file)
        assertHoldsNone("the log's file", file, secrets(hours = false))
    }

    @Test
    fun `the shared zip has the log and the recordings alone`() {
        day()
        val files = File(tmp.root, "files")
        for (name in listOf("video", "sessions")) File(files, name).apply { mkdirs() }.resolve("recording.bin").writeText("a recording")
        val sources = listOf("" to diag, "video" to File(files, "video"), "sessions" to File(files, "sessions"))
        val zip = checkNotNull(DiagnosticsExport.export(sources, tmp.newFolder("out"), freeBytes = { Long.MAX_VALUE }))
        val texts = ZipFile(zip).use { all -> all.entries().asSequence().flatMap { sequenceOf(it.name, all.getInputStream(it).readBytes().toString(Charsets.ISO_8859_1)) }.toList() }
        assertTrue(texts.any { "[trips] the GPS is on" in it })
        assertHoldsNone("the zip", texts.joinToString("\n"), secrets(hours = false) + ".trip" + "RTRP" + "parked.spot" + rig.store.parked.read()!!.place.substringAfter("?q=").split(','))
        // The folders are the ones above: the export takes the log's and these two, and the trips are in none of them.
        val export = File("src/main/java/com/reau/app/util/DiagnosticsExport.kt").readText()
        assertTrue("the zips wait in another folder than the trips' files do", DiagnosticsExport.SHARED_DIR != TripPost.FOLDER && "File(context.cacheDir, SHARED_DIR)" in export)
        assertTrue("private val RECORDINGS = listOf(\"video\", \"sessions\")" in export)
        assertEquals(2, Regex("""listOf\("" to sourceDir\)""").findAll(export).count())
        assertEquals(listOf("diag", "video", "sessions"), AppFolders.NAMES)
        assertTrue("TripStore(File(context.noBackupFilesDir, FOLDER)" in File("src/main/java/com/reau/app/trips/TripWatch.kt").readText())
    }

    @Test
    fun `no crash can say it - what the code throws, and what each thing prints as, has nothing of it`() {
        day()
        val trip = rig.trips.first()
        val file = rig.store.fileOf(trip.id)
        val point = rig.store.read(trip.id)!!.points.first()
        val reading = rig.store.read(trip.id)!!
        val shape = TripShape.of(reading.points)!!
        val numbers = TripNumbers(miles = false, Locale.ROOT)
        val log = LogFiles.Spot(file, trip.id).let { spot -> TripLog(listOf(spot), true, listOf(TripSign(TripTrouble.DASH_GONE, trip.id, trip.startOffsetMin, spot, point))) }
        val replay = TripReplay.of(reading.points, shape)!!
        val hiding = TripHiding(listOf(point), 500)
        val sent = TripSent.of(trip, reading, TripHiding(emptyList(), 0))!!
        val words = TripCardWords(sent.name, sent.day, listOf(sent.startMs.toString() to ""), TripCardWords.Marks("", "", "", ""), null)
        val texts = arrayListOf(
            sent, sent.seen, post, TripCopy(rig.store), TripCopy(rig.store).read({ java.io.ByteArrayInputStream(file.readBytes()) }), TripExport(rig.store, 500), TripExport(rig.store, 0).writeZip(rig.trips, java.io.ByteArrayOutputStream()), TripFileNames(), TripGpxTrack(trip.id, NAME, ByteArray(0)), TripGpxReader({ 0 }) {}, TripsBack(1, 0, false), words, words.marks, TripCard(shape, words, numbers, Locale.ROOT),
            TripShareUi(numbers, 2), TripWish(TripSpan.WEEK, TripDays.dayOf(trip.id, 0), NAME), TripPicked.of(rig.trips, TripWish(words = NAME), java.time.DayOfWeek.MONDAY), trip.note, rig.store.notes, rig.store, rig.store.cuts, TripCut.at(point), rig.store.cuts.plan(mapOf(trip.id to listOf(point)), 500), replay, replay.at(5_000), replay.legs.first(), TripPace.of(replay, 10), hiding, hiding.of(reading.points)!!, TripRide.of(reading, shape)!!, TripPlayer(),
            trip, point, rig.reading(), TripMark(TripKind.MOVE, rig.reading()), TripStatus(TripMoment.MOVING, current = trip.id), TripFormat.header(file.readBytes()), rig.trips,
            TripReading(trip.id, 0, true), TripFormat.record(file.readBytes(), 64 + 20), reading.points, shape, shape.start, shape.lines, shape.lines.map { it.places }, TripDays.of(rig.trips),
            rig.store.parked, rig.store.parked.read(), ParkedRead(rig.store.parked.read()), ParkedCard(ParkedSays.POINT, rig.store.parked.read(), 320, 90f), ParkedSight(rig.reading(), 1, CompassSays.WRONG), TripsUi(true, TripStatus(), rig.trips, 0, numbers), TripsCopyUi(1, 1, rig.store.parked.read() != null, "500 m", null),
            TripGuess.of(reading.points.map { it.copy(errorM = 0, altitudeErrorM = null) })!!, log, log.spots, log.signs, log.signs.first().spot, TripUi(trip, TripPath.of(reading), 0, numbers, log = log), TripsUi(true, TripStatus(current = trip.id), rig.trips, 0, numbers), tripFigures(trip.totals, numbers),
        ).map { it.toString() }
        // Files with all that a phone can do to them: each is read, listed, written on and erased, and nothing comes out.
        val whole = file.readBytes()
        val spot = File(rig.dir, "parked.spot")
        for (bytes in listOf(ByteArray(0), ByteArray(50), spot.readBytes().copyOf(9), ByteArray(500) { -1 })) {
            spot.writeBytes(bytes)
            assertEquals(null, rig.store.parked.read())
        }
        spot.delete()
        spot.mkdirs()
        assertFalse(rig.store.parked.keep(TripParked(1, 0, 1, 1)))
        assertEquals(null, rig.store.parked.read())
        spot.deleteRecursively()
        val dirt = listOf(ByteArray(0), ByteArray(3), whole.copyOf(70), whole.copyOf(whole.size - 7), ByteArray(500) { -1 }, whole.also { it[100] = 99 })
        val thrown = dirt.mapNotNull { bytes ->
            file.writeBytes(bytes)
            runCatching {
                TripStore(rig.dir) { 0 }.entries()
                rig.store.read(trip.id)
                rig.turnOn(TripRig.DASH).ride(30).turnOff()
            }.exceptionOrNull()
        }
        assertEquals(emptyList<Throwable>(), thrown)
        file.delete()
        file.mkdirs()
        val folder = runCatching { TripStore(rig.dir) { 0 }.entries() }.exceptionOrNull()
        assertEquals("a folder in the file's place is no trip", null, folder)
        // What would come out if some of it did: the report of a crash has the error's whole text.
        val report = CrashRecorder(tmp.newFolder("crash")).record(Thread.currentThread(), IllegalStateException(texts.joinToString()), 1)!!.readText()
        assertTrue(report, "TripPoint MOVE" in report && "TripStatus MOVING" in report && "TripParked" in report)
        assertFalse("geo:" in report)
        assertHoldsNone("the crash report", report, secrets(hours = false) + point.latE7.toString() + trip.id.toString())
    }

    private val main = File("src/main/java/com/reau/app")

    private fun sources() = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.associate { it.relativeTo(main).path to codeOf(it) }

    private fun codeOf(file: File) = file.readLines().filterNot { line -> line.trimStart().let { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") } }.joinToString("\n")

    /** The trips' own code: the recording, and the screens with what they say. */
    private fun isOfTrips(name: String) = name.startsWith("trips/") || name.startsWith("ui/Trip")

    @Test
    fun `only the app's start, the activity and the screens know of the trips`() {
        val names = Regex("""\bapp\.trips\b|\bTrips?[A-Z]\w+|\btrips?(?!History)[A-Z]\w+\(""")
        val know = sources().filter { (name, code) -> !isOfTrips(name) && names.containsMatchIn(code) }.keys
        val allowed = setOf(
            "REauApp.kt", "MainActivity.kt", "OpenGpxActivity.kt", "MainScreens.kt", "ui/MainParts.kt", "ui/MainShortcutRows.kt", "service/ProjectionService.kt", "settings/SettingsStore.kt", "ui/DonateAutoOpen.kt",
            // The book of the motorcycles gives the trips kept theirs.
            "bikes/BikeMigration.kt", "bikes/BikeWatch.kt", "bikes/BikeShelves.kt",
            // A change of panel that waited has the recording follow the settings.
            "bikes/PanelWait.kt",
            // The deleting of a motorcycle: its trips stay, of none.
            "bikes/BikeErase.kt",
            // The screens of the motorcycles: their data, and the trips that are of none.
            "ui/BikeDataScreen.kt", "ui/BikesLoosePage.kt",
            // The backup of the whole app, which has the copy of the trips in it.
            "backup/BackupAndroid.kt", "backup/BackupChange.kt", "backup/BackupChoices.kt", "backup/BackupCounts.kt", "backup/BackupDesk.kt",
            "backup/BackupPictures.kt", "backup/BackupReader.kt", "backup/BackupRunner.kt", "backup/Backups.kt", "backup/BackupTrips.kt",
        )
        assertEquals("the web server, the dash, the Pod, the video, the recordings and the log do not", allowed, know)
        val service = Regex("""\bapp\.trips\.\w+(\.\w+)?|\bTrip[A-Z]\w+(\.\w+)?""").findAll(sources().getValue("service/ProjectionService.kt")).map { it.value }.toList()
        assertEquals("the service asks when the bike last moved, and nothing else", listOf("app.trips.TripWatch.movedMs"), service)
        val settings = Regex("""\bapp\.trips\.\w+(\.\w+)?|\bTrip[A-Z]\w+(\.\w+)?""").findAll(sources().getValue("settings/SettingsStore.kt")).map { it.value }.toSet()
        assertEquals("the settings ask whether there is any trip, once, and nothing else", setOf("app.trips.tripsKeptOn"), settings)
        val donation = Regex("""\bapp\.trips\.\w+(\.\w+)?|\bTrip[A-Z]\w+(\.\w+)*( != null)?""").findAll(sources().getValue("ui/DonateAutoOpen.kt")).map { it.value }.toSet()
        assertEquals("the donation asks whether a file is open, and nothing of it", setOf("app.trips.TripOpen", "TripOpen.state.value != null"), donation)
        val folder = sources().filterValues { "noBackupFilesDir" in it }.keys
        // The backup's mark is an empty file in the same folder of the phone, which Android copies nowhere.
        assertEquals("nobody else reads where they are", setOf("trips/TripPhone.kt", "trips/TripWatch.kt", "backup/BackupMark.kt"), folder)
        val mark = sources().getValue("backup/BackupMark.kt").lines().filter { "noBackupFilesDir" in it }.map { it.trim() }
        assertEquals("the mark has its own file there, and nothing else", listOf("fun of(app: Context): BackupMark = BackupMark(File(app.noBackupFilesDir, \"backup.saving\"))"), mark)
    }

    @Test
    fun `the trips' own code has one way to the log, and none to the network, to another app or to a text with a number of the ride`() {
        val ways = Regex("""\bLog\.|println|printStackTrace|java\.net|Socket|HttpURL|SharedPreferences|getExternal|Toast|Notification""")
        val apps = Regex("""android\.content\.Intent|[cC]ontentResolver|ClipData|FileProvider|startActivity|ActivityResult|Clipboard|DocumentsContract""")
        for ((name, code) in sources().filterKeys(::isOfTrips)) {
            // A file of someone else comes in through these, each with only what it needs.
            val let = IN.getOrDefault(name, emptySet())
            assertEquals(name, emptyList<String>(), ways.findAll(code).map { it.value }.filterNot(let::contains).toList())
            if (name != OUT && name != MAPS) assertEquals(name, emptyList<String>(), apps.findAll(code).map { it.value }.filterNot(let::contains).toList())
            assertFalse("$name throws a text of its own", Regex("""\b(require|check|error|Exception)\w*\([^\n]*"""").containsMatchIn(code))
            if (name != "trips/TripWatch.kt") assertFalse(name, "RideDiagnostics.log" in code)
        }
        // What is said on the way in is a text of the app, never one of the file.
        assertTrue("private fun say(context: Context, words: Int) = Toast.makeText(context.applicationContext, words, " in sources().getValue("ui/TripOpenHost.kt"))
        assertEquals(1, Regex("""Toast\.makeText""").findAll(sources().getValue("ui/TripOpenHost.kt")).count())
        assertEquals(listOf("Toast.makeText(context, R.string.trip_open_unreadable,"), Regex("""Toast\.makeText\([^,]*, [^,]*,""").findAll(sources().getValue("ui/TripOpenPick.kt")).map { it.value }.toList())
        val told = Regex("""\blog\((.*)\)""").findAll(sources().getValue("trips/TripRecorder.kt")).map { it.groupValues[1] }.toSet()
        assertEquals(
            "each line is decided on: a name of a list, of an error's class, or a fixed text",
            setOf(
                "\"not recording: \$hindrance\"", "\"the GPS is on\"", "\"the GPS is off\"",
                "\"\${RideDiagnostics.WARN}the end was not written: \${it.javaClass.simpleName}\"",
                "\"\${RideDiagnostics.WARN}not recording: \$why; tried again in \${REST_MS / 60_000} min\"",
            ),
            told,
        )
        assertEquals(
            setOf("\"no GPS given\"", "it.javaClass.simpleName"),
            Regex("""\brest\((?!why)(.*?)\)""").findAll(sources().getValue("trips/TripRecorder.kt")).map { it.groupValues[1] }.toSet(),
        )
    }

    @Test
    fun `a trip goes to another app only from its share page, one file at a time, to be read and nothing else`() {
        val out = sources().getValue(OUT)
        assertEquals("nobody else has a file handed over or saved", setOf(OUT, "ui/TripShareScreen.kt", "ui/TripsCopying.kt"), sources().filterValues { Regex("""\brememberTripOut\(|\bTripOut\(""").containsMatchIn(it) }.keys)
        assertEquals("nor written in the folder that other apps are handed from", setOf(OUT, "trips/TripPost.kt", "trips/TripWatch.kt", "trips/TripsOfBike.kt", "backup/Backups.kt", "backup/BackupRunner.kt", "backup/BackupAndroid.kt"), sources().filterValues { "TripPost" in it }.keys)
        assertEquals(1, Regex("startActivity\\(").findAll(out).count())
        assertEquals("the file, its name and its kind, with no words beside it", listOf("Intent.EXTRA_STREAM"), Regex("Intent\\.EXTRA_\\w+").findAll(out).map { it.value }.toList())
        assertEquals("to be read", listOf("Intent.FLAG_GRANT_READ_URI_PERMISSION"), Regex("Intent\\.FLAG_\\w+").findAll(out).map { it.value }.toList())
        assertEquals("the copy of them all is saved where the rider picks, and only the zip of GPX files goes to another app", listOf("out.save", "out.send"), Regex("""\bout\.(send|save)\b""").findAll(sources().getValue("ui/TripsCopying.kt")).map { it.value }.toList())
        assertEquals("only what the rider picked is written on, and read", listOf("openOutputStream(place, ANEW)", "openInputStream(place)", "deleteDocument(resolver, place)", "openInputStream(place)"), Regex("""(open|delete|create|query|insert|update|call)\w*\((resolver, )?place[^)]*\)""").findAll(out).map { it.value }.toList())
        assertFalse(Regex("takePersistable|getContentResolver").containsMatchIn(out))
        val provided = Regex("""<[\w-]+-path .*/>""").findAll(File("src/main/res/xml/file_paths.xml").readText()).map { it.value }.toList()
        val trips = "<cache-path name=\"trips\" path=\"${TripPost.FOLDER}/\" />"
        assertEquals("there is the folder of these files beside that of the zips, and not the one where the trips are kept", listOf("<cache-path name=\"shared\" path=\"shared/\" />", trips), provided)
        assertTrue("File(context.cacheDir, FOLDER)" in sources().getValue("trips/TripPost.kt"))
        val provider = File("src/main/AndroidManifest.xml").readText().substringAfter("androidx.core.content.FileProvider").substringBefore("</provider>")
        assertTrue(provider, "android:exported=\"false\"" in provider && "android:grantUriPermissions=\"true\"" in provider)
    }

    @Test
    fun `where the bike was left goes to a map app at a tap, as a place and nothing else, and a failure says nothing`() {
        val maps = sources().getValue(MAPS)
        assertEquals("the place has one reader", setOf(MAPS), sources().filterValues { Regex("""\.place\b""").containsMatchIn(it) && "TripParked" in it }.keys)
        assertEquals("and the map one caller, the card of the main screen", setOf(MAPS, "ui/TripHomeCard.kt"), sources().filterValues { "rememberTripMaps" in it }.keys)
        assertEquals(1, Regex("startActivity\\(").findAll(maps).count())
        assertEquals("to be shown", listOf("Intent.ACTION_VIEW"), Regex("Intent\\.ACTION_\\w+").findAll(maps).map { it.value }.toList())
        assertEquals("on its own, with nothing granted", listOf("Intent.FLAG_ACTIVITY_NEW_TASK"), Regex("Intent\\.FLAG_\\w+").findAll(maps).map { it.value }.toList())
        assertFalse(Regex("putExtra|EXTRA_|setPackage|setClass|createChooser|saveable").containsMatchIn(maps))
        assertTrue("the error, with the place in its message, is dropped", "}.isSuccess" in maps && !Regex("catch|onFailure|getOrThrow|Exception").containsMatchIn(maps))
    }

    @Test
    fun `the other ways out of the phone are the ones they were`() {
        val routes = Regex("""request\.path (?:==|in) ([^>&]+?) (?:->|&&)""").findAll(File(main, "web/WebServer.kt").readText()).map { it.groupValues[1] }.toList()
        assertEquals("the browser asks for the page, the PIN and the picture", listOf("\"/\"", "listOf(\"/auth\", \"/ws\")", "\"/auth\"", "\"/ws\""), routes)
        assertFalse("one list of them for both builds", File("src/debug/res/xml/file_paths.xml").exists())
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue("android:allowBackup=\"false\"" in manifest)
        val collected = File("../scripts/coletar_do_celular.sh").readText()
        assertTrue("for pasta in diag sessions video; do" in collected)
        assertFalse("no_backup" in collected)
    }
}
