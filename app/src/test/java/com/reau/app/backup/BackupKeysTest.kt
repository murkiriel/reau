package com.reau.app.backup

import com.reau.app.aa.AaVehicle
import com.reau.app.aa.JoystickProfile
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.settings.DrivingSideMode
import com.reau.app.settings.Fit
import com.reau.app.settings.MapTheme
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.PodDistanceUnit
import com.reau.app.settings.REauSettings
import com.reau.app.settings.VideoPace
import com.reau.app.settings.WebAudioMode
import com.reau.app.trips.TripChoices
import com.reau.app.video.PodLandscapeSize
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Every setting goes in a backup and comes back, and one that is made later cannot be forgotten. */
class BackupKeysTest {
    @get:Rule val tmp = TemporaryFolder()

    @After
    fun noTrials() = DashTrials.apply(emptySet(), NoTimeTrial.AS_NOW, debugBuild = true)

    /** What is stored once the app has read [start] and saved it. */
    private fun stored(start: Map<String, Any>, dev: Boolean): Map<String, Any> = FakePrefs().run {
        map.putAll(start)
        settingsOver(this, dev).run { save(load()) }
        map.mapNotNull { (name, value) -> value?.let { name to it } }.toMap()
    }

    /** What a save always writes the same, or takes away: there is no other value to bring. */
    private val fixed = setOf(
        "clock_slow_percent", "bitrate_mode", "keyframe_sec", "phone_touch", "maneuver_data", "clear_aa_focus", "aa_new_protocol",
        "maneuver_fps_profile", "speed_fps_profile", "nav_profile_mode",
        "conservative_video_20261010", "info_ring_cards_20261112", "joystick_one_tap", "lock_mode_on_0_3_100", "video_encoder_default_0_4_1",
        "crop_center_x", "crop_center_y", "menu_crop_center_x", "menu_crop_center_y",
    )

    /** What goes from a phone to another as it is. */
    private val goes = BackupKeys.ALL.filter(BackupTravel::leaves).toSet() - fixed

    private val words = listOf(
        PodLandscapeSize.entries, PodDistanceUnit.entries, Fit.entries, MapTheme.entries, DrivingSideMode.entries, VideoPace.entries,
        VideoEncoder.entries, AaVehicle.entries, WebAudioMode.entries, JoystickProfile.entries,
    ).flatten().map { it.name } + NoTimeTrial.entries.map { it.key } + "media.up.once=HOME" + ""

    /** What a setting needs beside it to be another than it is from the factory. */
    private fun beside(name: String): Map<String, Any> = if (name == "video_encoder") mapOf("video_encoder_chosen" to true) else emptyMap()

    private fun other(name: String, base: Map<String, Any>, dev: Boolean): Any? {
        val all: Sequence<Any> = when (name) {
            in BackupKeys.FLAGS -> sequenceOf(true, false)
            in BackupKeys.INTS -> (0..2_000).asSequence()
            // Any other text would be the address of a picture, which does not go.
            BackupKeys.CARD -> sequenceOf("", REauSettings.OWN_CARD)
            else -> words.asSequence()
        }
        return all.firstOrNull { it != base[name] && stored(base + beside(name) + (name to it), dev)[name] == it }
    }

    private fun bring(from: Map<String, Any>, fromDev: Boolean, to: FakePrefs, dev: Boolean): Boolean {
        val theirs = BackupSettings(FakePrefs().apply { map.putAll(from) }, fromDev) { settingsOver(it, fromDev) }.read()
        return BackupSettings(to, dev) { settingsOver(it, dev) }.write(BackupText.read(BackupText.write(theirs)), fromDev, pictures = true, places = false)
    }

    private fun goesAndComesBack(from: Boolean, to: Boolean, names: Set<String>) {
        val base = stored(emptyMap(), from)
        for (name in names) {
            val value = other(name, base, from)
            assertTrue("$name has no other value: is it one that a save always writes the same?", value != null)
            val phone = FakePrefs().apply { map.putAll(stored(emptyMap(), to)) }
            assertTrue(bring(base + beside(name) + (name to value!!), from, phone, to))
            assertEquals(name, value, phone.map[name])
        }
    }

    @Test
    fun `every setting goes to another Dev and is there as it was`() = goesAndComesBack(from = true, to = true, goes)

    @Test
    fun `and to another release`() = goesAndComesBack(from = false, to = false, goes - BackupKeys.DEV_ONLY)

    @Test
    fun `and from either of them to the other`() {
        val both = goes - BackupKeys.DEV_ONLY - BackupKeys.byBuild(true).keys
        goesAndComesBack(from = true, to = false, both)
        goesAndComesBack(from = false, to = true, both)
    }

    @Test
    fun `a setting made later is in the backup, or said to stay`() {
        for (dev in listOf(true, false)) for ((name, value) in stored(emptyMap(), dev)) {
            assertTrue("$name is stored and the backup does not know it: put it in BackupKeys", BackupKeys.fits(name, value) || name in BackupKeys.STAYS)
        }
        // And the ones that are not of every save.
        val store = File("src/main/java/com/reau/app/settings/SettingsStore.kt").readText()
        val keys = Regex("""const val (KEY_\w+) = "([^"]+)"""").findAll(store).map { it.destructured.component1() to it.destructured.component2() }.toList()
        assertTrue("the keys are found", keys.size > 80)
        for ((constant, name) in keys) {
            val gone = Regex("""\b$constant\b""").findAll(store).count() == 1 + Regex("""remove\($constant\)""").findAll(store).count()
            assertTrue("$name is in no list of BackupKeys", gone || name in BackupKeys.ALL || name in BackupKeys.STAYS)
        }
    }

    @Test
    fun `the lists say nothing twice, and nothing that is not stored`() {
        assertEquals(BackupKeys.INTS.size + BackupKeys.FLAGS.size + BackupKeys.TEXTS.size, BackupKeys.ALL.size)
        assertEquals(emptySet<String>(), BackupKeys.ALL intersect BackupKeys.STAYS)
        val ofPlaces = BackupKeys.PLACES.flatMap { it.value + it.key }
        assertEquals(emptySet<String>(), (BackupKeys.DEV_ONLY + BackupKeys.byBuild(true).keys + ofPlaces) - BackupKeys.ALL)
        val marks = setOf("nav_fit_left_hand_checked_20261216", "crop_center_x", "crop_center_y", "menu_crop_center_x", "menu_crop_center_y")
        val places = BackupKeys.PLACES.values.flatten().toSet()
        assertEquals("each is a setting of today", emptySet<String>(), BackupKeys.ALL - stored(emptyMap(), true).keys - marks - places)
    }

    @Test
    fun `no experiment of the Dev build reaches a release, nor one that a file made up says`() {
        val flags = BackupKeys.DEV_ONLY.filter { it in BackupKeys.FLAGS }.associateWith { true }
        val dev = stored(emptyMap(), true) + flags + ("trial_no_time" to "dashes") + ("stats_x" to 7)
        val before = stored(emptyMap(), false)
        for (said in listOf(true, false)) {
            val phone = FakePrefs().apply { map.putAll(before) }
            val settings = BackupSettings(phone, dev = false) { settingsOver(it, false) }
            assertTrue(settings.write(dev, fromDev = said, pictures = true, places = false))
            for (name in BackupKeys.DEV_ONLY) assertEquals(name, before[name], phone.map[name])
            val now = settingsOver(phone, false).load()
            assertTrue(now.dashTrials.on.isEmpty() && now.noTimeTrial == NoTimeTrial.AS_NOW)
            assertFalse(now.statsOverlay || now.buttonOverlay || now.fpsTestCard || now.msClock || now.resumeAfterKill || now.quietReaction)
        }
    }

    @Test
    fun `a release's file leaves the experiments of a Dev as they are`() {
        val phone = FakePrefs().apply { map.putAll(stored(mapOf("stats_overlay" to true), true)) }
        assertTrue(bring(stored(emptyMap(), false), fromDev = false, phone, dev = true))
        assertEquals(true, phone.map["stats_overlay"])
    }

    @Test
    fun `what the other build starts with is no choice, and what was chosen there is`() {
        fun on(dev: Boolean, theirs: Map<String, Any>, own: Map<String, Any> = BackupKeys.byBuild(dev)): Map<String, Any?> {
            val phone = FakePrefs().apply { map.putAll(stored(own, dev)) }
            assertTrue(BackupSettings(phone, dev) { settingsOver(it, dev) }.write(theirs, fromDev = !dev, pictures = true, places = false))
            return phone.map
        }
        for (dev in listOf(true, false)) {
            val own = BackupKeys.byBuild(dev)
            val theirs = BackupKeys.byBuild(!dev)
            assertEquals("the two differ in each", emptySet<String>(), own.filter { it.value == theirs[it.key] }.keys)
            val kept = on(dev, theirs)
            for ((name, value) in own) assertEquals(name, value, kept[name])
        }
        assertEquals("off, chosen in the Dev", false, on(false, mapOf("record_video" to false), mapOf("record_video" to true))["record_video"])
        assertEquals("and on, chosen in the release", true, on(true, mapOf("record_video" to true), mapOf("record_video" to false))["record_video"])
    }

    @Test
    fun `a file of anybody's goes through the rules of the settings`() {
        // The music is off here: what is of another type does not put it back to the factory's.
        val phone = FakePrefs().apply { map.putAll(stored(mapOf("density" to 200, "dash_music" to false), true)) }
        val before = phone.map.toMap()
        val text = "i density 99999\ni dash_music 1\nb crop_percent true\ns margin_w 5\ni nobody 5\nb web_view true\nq\nb gemini maybe\ni zoom\n" +
            "s card_image content%3A%2F%2Fsecret\ns map_theme %zz\n"
        val settings = BackupSettings(phone, true) { settingsOver(it, true) }
        assertTrue(settings.write(BackupText.read(text), fromDev = true, pictures = true, places = false))
        assertEquals("one that is not offered is the factory's, and the rest is as it was", before + ("density" to 180), phone.map.toMap())
    }

    @Test
    fun `the place of a crop goes with its fit, also when it is the centre`() {
        val base = stored(emptyMap(), true)
        val centred = base - BackupKeys.PLACES.getValue("fit")
        val phone = FakePrefs().apply { map.putAll(stored(base + ("crop_x" to 11), true)) }
        assertEquals(11, phone.map["crop_x"])
        assertTrue(bring(centred, true, phone, true))
        assertFalse("crop_x" in phone.map)
    }

    @Test
    fun `the wallpaper is the rider's own only with a picture of his to show`() {
        for (pictures in listOf(true, false)) {
            val phone = FakePrefs().apply { map.putAll(stored(emptyMap(), true)) }
            val own = mapOf("card_image" to REauSettings.OWN_CARD)
            assertTrue(BackupSettings(phone, true) { settingsOver(it, true) }.write(own, fromDev = true, pictures, places = false))
            assertEquals(if (pictures) REauSettings.OWN_CARD else REauSettings.DEFAULT_CARD, phone.map["card_image"])
        }
        // Also when it is this phone that says so, and the file has nothing for it: its pictures may be marked no more.
        val phone = FakePrefs().apply { map.putAll(stored(mapOf("card_image" to REauSettings.OWN_CARD), true)) }
        assertTrue(BackupSettings(phone, true) { settingsOver(it, true) }.write(emptyMap(), fromDev = true, pictures = false, places = false))
        assertEquals(REauSettings.DEFAULT_CARD, phone.map["card_image"])
    }

    @Test
    fun `the address of a picture that an earlier version kept does not leave`() {
        val settings = BackupSettings(FakePrefs().apply { map["card_image"] = "content://media/secret" }, true) { settingsOver(it, true) }
        assertFalse("card_image" in settings.read())
    }

    private val recording = mapOf("trip_history" to true, "trip_history_answered" to true, "parked_place" to true)

    @Test
    fun `with a place kept here no file turns off what keeps it, and with none it does`() {
        for (off in recording.keys) for (places in listOf(true, false)) {
            val phone = FakePrefs().apply { map.putAll(stored(recording, true)) }
            val settings = BackupSettings(phone, true) { settingsOver(it, true) }
            assertTrue(settings.write(recording + (off to false) + ("density" to 200), fromDev = true, pictures = true, places))
            assertEquals("$off $places", places, settingsOver(phone, true).load().keepsParked)
            assertEquals("the rest comes", 200, phone.map["density"])
        }
    }

    @Test
    fun `for how long the logs and the recordings stay is this phone's own`() {
        val phone = FakePrefs().apply { map.putAll(stored(mapOf("log_keep_days" to 14), true)) }
        val theirs = stored(mapOf("log_keep_days" to 7), true)
        assertTrue(bring(theirs, fromDev = true, phone, dev = true))
        // Nor by a file that somebody wrote.
        assertTrue(BackupSettings(phone, true) { settingsOver(it, true) }.write(mapOf("log_keep_days" to 1), fromDev = true, pictures = true, places = false))
        assertEquals(14, phone.map["log_keep_days"])
    }

    @Test
    fun `the lock mode neither leaves nor is taken in`() {
        val base = stored(emptyMap(), true)
        val here = base["lock_mode_on"] as Boolean
        val settings = BackupSettings(FakePrefs().apply { map.putAll(base) }, true) { settingsOver(it, true) }
        assertEquals(emptyList<String>(), settings.read().keys.filter { "lock_mode" in it })
        val phone = FakePrefs().apply { map.putAll(base) }
        val said = mapOf("lock_mode_on" to !here)
        assertTrue(BackupSettings(phone, true) { settingsOver(it, true) }.write(said, fromDev = true, pictures = true, places = false))
        assertEquals(here, phone.map["lock_mode_on"])
    }

    @Test
    fun `the encoder of another phone is not taken in where the default is the software one`() {
        val theirs = mapOf("video_encoder" to VideoEncoder.PHONE.name, "video_encoder_chosen" to true, "density" to 200)
        for (mediaTek in listOf(true, false)) {
            val phone = FakePrefs()
            settingsOver(phone, true, mediaTek).run { save(load().copy(videoEncoder = VideoEncoder.SOFTWARE)) }
            val settings = BackupSettings(phone, true, { mediaTek }) { settingsOver(it, true, mediaTek) }
            assertTrue(settings.write(theirs, fromDev = true, pictures = true, places = false))
            assertEquals(if (mediaTek) VideoEncoder.SOFTWARE.name else VideoEncoder.PHONE.name, phone.map["video_encoder"])
            assertEquals(200, phone.map["density"])
        }
    }

    @Test
    fun `how the trips are shown is kept also where there was never a trip`() {
        val folder = tmp.root.resolve("none/trips")
        val here = BackupChoices(choicesOf(TripChoices(folder)), dev = true)
        val theirs = here.read() + mapOf(
            "trips_solid" to true, "trips_moving" to false, "trips_full_hd" to true, "trips_places" to false, "trips_signs" to true, "trips_light" to true,
            "trips_picture_numbers" to "a\nb", "trips_video_numbers" to "c",
        )
        here.write(theirs)
        assertEquals(theirs, BackupChoices(choicesOf(TripChoices(folder)), dev = true).read())
        assertEquals("the whole of it", 8, theirs.size)
    }

    @Test
    fun `numbers alone make the folder too`() {
        val folder = tmp.root.resolve("other/trips")
        TripChoices(folder).pictureNumbers = listOf("a")
        assertEquals(listOf("a"), TripChoices(folder).pictureNumbers)
    }

    @Test
    fun `the question of the panel goes back to what it was`() {
        for (was in PanelChoice.Question.entries) {
            val question = PanelQuestionStore(FakePrefs()).apply { putBack(was) }
            val choices = BackupChoices(listOf(choiceOf(question)), dev = true)
            val before = BackupText.read(BackupText.write(choices.kept()))
            choices.write(mapOf("panel_answered" to true))
            assertEquals(PanelChoice.Question.DONE, question.question())
            choices.putBack(before)
            assertEquals(was, question.question())
        }
    }
}
