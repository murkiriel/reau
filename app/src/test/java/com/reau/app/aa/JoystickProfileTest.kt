package com.reau.app.aa

import com.reau.app.aa.JoystickBindings.Action
import com.reau.app.aa.JoystickBindings.Control
import com.reau.app.aa.JoystickBindings.Gesture
import com.reau.app.aa.JoystickBindings.Mode
import com.reau.app.aa.JoystickBindings.Slot
import com.reau.app.dash.protocol.DashButtonEvent
import com.reau.app.data.KeystoreBackedPrefsTest.FakePrefs
import com.reau.app.phone.CallState
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R32 (08/12/2026): the three profiles of the joystick, as presets of the page. The table of what each button does is held here, whole (five controls, two modes,
 * three profiles), once through the page's actions and once through the buttons ([JoystickMap]), and the calls, the dash's own buttons and the app's old pages
 * are held to stay as they were.
 */
class JoystickProfileTest {
    private fun slot(mode: Mode, control: Control) = Slot(mode, control, Gesture.ONCE)

    private val left = DashButtonEvent.PrevTrack(0x0A)
    private val right = DashButtonEvent.NextTrack(0x09)
    private val up = DashButtonEvent.VolumeUp(0x06)
    private val down = DashButtonEvent.VolumeDown(0x07)
    private val center = DashButtonEvent.PlayPause(0x05)
    private val mapLeft = DashButtonEvent.ZoomIn(0x14)
    private val mapRight = DashButtonEvent.ZoomOut(0x13)
    private val mapUp = DashButtonEvent.JoystickBack(0x12)
    private val mapDown = DashButtonEvent.Unknown(0x15)
    private val mapCenter = DashButtonEvent.JoystickIn(0x18)

    private val mediaEvents = mapOf(Control.LEFT to left, Control.RIGHT to right, Control.UP to up, Control.DOWN to down, Control.CENTER to center)
    private val mapEvents = mapOf(Control.LEFT to mapLeft, Control.RIGHT to mapRight, Control.UP to mapUp, Control.DOWN to mapDown, Control.CENTER to mapCenter)

    private val music = listOf(
        Action.PREVIOUS_SONG, Action.NEXT_SONG, Action.VOLUME_UP, Action.VOLUME_DOWN, Action.PLAY_PAUSE,
    )

    /** What each profile says for each control: the media mode's five, then the map mode's five (up and centre locked). */
    private val table: Map<JoystickProfile, Map<Pair<Mode, Control>, Action>> = mapOf(
        JoystickProfile.FULL to mapOf(
            Mode.MEDIA to Control.LEFT to Action.WHEEL_PREVIOUS, Mode.MEDIA to Control.RIGHT to Action.WHEEL_NEXT,
            Mode.MEDIA to Control.UP to Action.HOME, Mode.MEDIA to Control.DOWN to Action.ASSISTANT, Mode.MEDIA to Control.CENTER to Action.CONFIRM,
            Mode.MAP to Control.LEFT to Action.ZOOM_OUT, Mode.MAP to Control.RIGHT to Action.ZOOM_IN, Mode.MAP to Control.UP to Action.NOTHING,
            Mode.MAP to Control.DOWN to Action.INFO_RING, Mode.MAP to Control.CENTER to Action.NOTHING,
        ),
        JoystickProfile.MAP_AND_MUSIC to mapOf(
            Mode.MEDIA to Control.LEFT to Action.PREVIOUS_SONG, Mode.MEDIA to Control.RIGHT to Action.NEXT_SONG,
            Mode.MEDIA to Control.UP to Action.VOLUME_UP, Mode.MEDIA to Control.DOWN to Action.VOLUME_DOWN, Mode.MEDIA to Control.CENTER to Action.PLAY_PAUSE,
            Mode.MAP to Control.LEFT to Action.ZOOM_OUT, Mode.MAP to Control.RIGHT to Action.ZOOM_IN, Mode.MAP to Control.UP to Action.NOTHING,
            Mode.MAP to Control.DOWN to Action.INFO_RING, Mode.MAP to Control.CENTER to Action.NOTHING,
        ),
        JoystickProfile.MAP_ONLY_MEDIA to mapOf(
            Mode.MEDIA to Control.LEFT to Action.PREVIOUS_SONG, Mode.MEDIA to Control.RIGHT to Action.NEXT_SONG,
            Mode.MEDIA to Control.UP to Action.VOLUME_UP, Mode.MEDIA to Control.DOWN to Action.VOLUME_DOWN, Mode.MEDIA to Control.CENTER to Action.PLAY_PAUSE,
            Mode.MAP to Control.LEFT to Action.PREVIOUS_SONG, Mode.MAP to Control.RIGHT to Action.NEXT_SONG, Mode.MAP to Control.UP to Action.NOTHING,
            Mode.MAP to Control.DOWN to Action.PLAY_PAUSE, Mode.MAP to Control.CENTER to Action.NOTHING,
        ),
    )

    private fun page(profile: JoystickProfile) = JoystickBindings.decode(profile.preset)

    @Test
    fun `the full profile is exactly the page a new install starts with, character for character`() {
        assertEquals(REauSettings.DEFAULT_JOYSTICK, JoystickProfile.FULL.preset)
        assertEquals("a new install starts in it", JoystickProfile.FULL, REauSettings().joystickProfile)
        assertEquals(REauSettings.DEFAULT_JOYSTICK, REauSettings().joystick)
    }

    @Test
    fun `the three profiles are the three of the owner's, in his order, each with its own page`() {
        assertEquals(listOf("FULL", "MAP_AND_MUSIC", "MAP_ONLY_MEDIA"), JoystickProfile.entries.map { it.name })
        assertEquals("three pages that differ", 3, JoystickProfile.entries.map { it.preset }.toSet().size)
    }

    @Test
    fun `every preset is written as encode writes it, so it reads back as itself, and only what differs from the page's defaults is in it`() {
        for (profile in JoystickProfile.entries) {
            assertEquals("$profile: preset -> decode -> encode", profile.preset, page(profile).encode())
            for (entry in profile.preset.split(';')) {
                val (key, name) = entry.split('=')
                val slot = JoystickBindings.SLOTS.first { it.key == key }
                assertNotEquals("$profile: $key is the page's default, so it need not be written", JoystickBindings.defaultOf(slot).name, name)
            }
        }
    }

    @Test
    fun `an unknown, empty or missing profile name is the full profile, so an install from before the profiles reads as it did`() {
        assertEquals(JoystickProfile.FULL, JoystickProfile.of(null))
        assertEquals(JoystickProfile.FULL, JoystickProfile.of(""))
        assertEquals(JoystickProfile.FULL, JoystickProfile.of("SOMETHING_FROM_A_NEWER_BUILD"))
        assertEquals(JoystickProfile.FULL, JoystickProfile.of("full"))
        for (profile in JoystickProfile.entries) assertEquals(profile, JoystickProfile.of(profile.name))
    }

    @Test
    fun `the profile is kept in the settings and read back, and a file with none or an unknown one reads full`() {
        for (profile in JoystickProfile.entries) {
            val prefs = FakePrefs()
            SettingsStore(prefs).save(REauSettings(joystick = profile.preset, joystickProfile = profile))
            assertEquals(profile.name, prefs.getString("joystickProfile", null))
            val back = SettingsStore(prefs).load()
            assertEquals(profile, back.joystickProfile)
            assertEquals(profile.preset, back.joystick)
        }
        val old = FakePrefs()
        old.edit().putString("joystick", "media.up.once=BACK").putBoolean("joystick_one_tap", true).apply()
        val kept = SettingsStore(old).load()
        assertEquals("an install from before the profiles: full", JoystickProfile.FULL, kept.joystickProfile)
        assertEquals("and its page is the one it had", "media.up.once=BACK", kept.joystick)
        val unknown = FakePrefs()
        unknown.edit().putString("joystickProfile", "FUTURE").apply()
        assertEquals(JoystickProfile.FULL, SettingsStore(unknown).load().joystickProfile)
    }

    @Test
    fun `the whole table, by the page's actions, five controls in two modes in three profiles`() {
        var cells = 0
        for ((profile, wanted) in table) {
            val bindings = page(profile)
            for (mode in Mode.entries) {
                for (control in Control.entries) {
                    assertEquals("$profile ${mode.name} ${control.name}", wanted.getValue(mode to control), bindings[slot(mode, control)])
                    cells++
                }
            }
        }
        assertEquals(30, cells)
    }

    @Test
    fun `the whole table, by the buttons - what each press of each profile sends`() {
        for ((profile, wanted) in table) {
            // Spaced far apart: no bounce, no centre that comes with a side; a side's key goes when its time has come.
            val map = JoystickMap(page(profile), assistant = true)
            var at = 100_000L
            for ((mode, events) in listOf(Mode.MEDIA to mediaEvents, Mode.MAP to mapEvents)) {
                for ((control, event) in events) {
                    at += 10_000
                    val sent = map.press(event, at).sent + (map.release(at + JoystickMap.HELD_SIDE_MS)?.sent ?: emptyList())
                    val action = wanted.getValue(mode to control)
                    val expected = listOfNotNull(action.command(assistant = true))
                    assertEquals("$profile ${mode.name} ${control.name} ($action)", expected, sent)
                }
            }
        }
    }

    @Test
    fun `the dash's own buttons stay locked in every profile, and no profile gives them an action`() {
        for (profile in JoystickProfile.entries) {
            val bindings = page(profile)
            for (locked in JoystickBindings.LOCKED) assertEquals("$profile $locked", Action.NOTHING, bindings[slot(locked.first, locked.second)])
            assertFalse("$profile has no key for a locked control", profile.preset.contains("map.up") || profile.preset.contains("map.center"))
            assertEquals("$profile: the info ring's slot is never given a stray action by the media actions", true, bindings[JoystickBindings.INFO_RING_SLOT] in setOf(Action.INFO_RING, Action.PLAY_PAUSE))
        }
    }

    @Test
    fun `the two map profiles have nothing that moves Android Auto's focus or menus, and the full profile keeps them`() {
        val touchesAndroidAuto = setOf(Action.WHEEL_PREVIOUS, Action.WHEEL_NEXT, Action.CONFIRM, Action.HOME, Action.ASSISTANT, Action.BACK)
        for (profile in listOf(JoystickProfile.MAP_AND_MUSIC, JoystickProfile.MAP_ONLY_MEDIA)) {
            val chosen = JoystickBindings.SLOTS.filter { it.gesture == Gesture.ONCE }.map { page(profile)[it] }
            assertTrue("$profile: ${chosen.toSet()}", chosen.none { it in touchesAndroidAuto })
        }
        val full = JoystickBindings.SLOTS.filter { it.gesture == Gesture.ONCE }.map { page(JoystickProfile.FULL)[it] }
        assertTrue(full.any { it in touchesAndroidAuto })
    }

    @Test
    fun `the media mode of the two map profiles is the music and the volume, and nothing else`() {
        for (profile in listOf(JoystickProfile.MAP_AND_MUSIC, JoystickProfile.MAP_ONLY_MEDIA)) {
            val media = Control.entries.map { page(profile)[slot(Mode.MEDIA, it)] }
            assertEquals(profile.name, music, media)
        }
    }

    @Test
    fun `the zoom, the info ring and the music card by profile`() {
        assertEquals(true, page(JoystickProfile.FULL).zoomControls)
        assertEquals(true, page(JoystickProfile.MAP_AND_MUSIC).zoomControls)
        assertEquals("the third has no zoom: the free buttons of the map mode are the music's", false, page(JoystickProfile.MAP_ONLY_MEDIA).zoomControls)
        assertEquals(true, page(JoystickProfile.FULL).infoRingControl)
        assertEquals(true, page(JoystickProfile.MAP_AND_MUSIC).infoRingControl)
        assertEquals("play/pause took the map's down", false, page(JoystickProfile.MAP_ONLY_MEDIA).infoRingControl)
        assertEquals("the full page has no music control, as before", false, page(JoystickProfile.FULL).mediaControls)
        assertEquals(true, page(JoystickProfile.MAP_AND_MUSIC).mediaControls)
        assertEquals(true, page(JoystickProfile.MAP_ONLY_MEDIA).mediaControls)
        // The third's music card does not depend on the media mode: even with that mode's music keys taken away, the map mode's keep it on.
        val mapOnly = page(JoystickProfile.MAP_ONLY_MEDIA)
        val noMedia = Control.entries.fold(mapOnly) { p, c -> p.with(slot(Mode.MEDIA, c), Action.NOTHING) }
        assertEquals(true, noMedia.mediaControls)
    }

    @Test
    fun `a page is the profile's while it reads the same as its preset, however it is written, and changed after one button`() {
        for (profile in JoystickProfile.entries) {
            assertTrue(profile.name, profile.matches(profile.preset))
            val reversed = profile.preset.split(';').reversed().joinToString(";")
            assertTrue("$profile in another order", profile.matches(reversed))
            assertTrue("$profile with a choice that is the default, written", profile.matches(profile.preset + ";media.left.once=" + page(profile)[slot(Mode.MEDIA, Control.LEFT)].name))
            for (other in JoystickProfile.entries - profile) assertFalse("${other.name}'s page is not $profile's", profile.matches(other.preset))
            val touched = page(profile).with(slot(Mode.MEDIA, Control.CENTER), Action.BACK).encode()
            assertFalse("$profile after one button", profile.matches(touched))
            assertFalse(profile.matches("garbage that reads as nothing at all"))
        }
        assertTrue("an old install's page, written as the default is", JoystickProfile.FULL.matches(REauSettings.DEFAULT_JOYSTICK))
        assertFalse("an old install's own page is 'changed' in the full profile", JoystickProfile.FULL.matches("media.up.once=BACK"))
    }

    @Test
    fun `an old page is read as it always was, whatever the profile says`() {
        // The page is the text; the profile only names the preset it is compared with and "Reset" saves again.
        val old = "media.up.once=BACK;map.right.once=CONFIRM"
        val bindings = JoystickBindings.decode(old)
        assertEquals(Action.BACK, bindings[slot(Mode.MEDIA, Control.UP)])
        assertEquals(Action.CONFIRM, bindings[slot(Mode.MAP, Control.RIGHT)])
        assertEquals(Action.WHEEL_PREVIOUS, bindings[slot(Mode.MAP, Control.LEFT)])
        assertEquals("the page's own defaults are not the profiles'", Action.WHEEL_PREVIOUS, JoystickBindings.defaultOf(slot(Mode.MEDIA, Control.LEFT)))
    }

    @Test
    fun `the calls are the same in every profile, ringing and on a call, in both modes`() {
        // What a call takes above the page: the sides in both modes and the dash's own call codes; with REau's own call card on, every button (up and down do nothing, the centre ends it).
        val sides = listOf(left, right, mapLeft, mapRight)
        val dashCall = listOf(0x01, 0x02, 0x16, 0x03, 0x04).map { DashButtonEvent.Unknown(it) }
        for (state in listOf(CallState.RINGING, CallState.IN_CALL)) {
            for (callCard in listOf(false, true)) {
                val events = sides + dashCall + if (callCard) listOf(center, up, down, mapCenter, mapDown) else emptyList()
                fun run(profile: JoystickProfile): List<Pair<List<AaCommand>, String?>> {
                    val map = JoystickMap(page(profile), assistant = true, callState = { state }).also { it.callCard = callCard }
                    var at = 1_000L
                    return events.map { event ->
                        at += 10_000
                        val press = map.press(event, at)
                        press.sent to press.echo?.name
                    }
                }
                val full = run(JoystickProfile.FULL)
                assertTrue("something answers or ends: $state $callCard", full.any { it.first.isNotEmpty() })
                for (profile in JoystickProfile.entries - JoystickProfile.FULL) assertEquals("$profile, $state, call card $callCard", full, run(profile))
            }
        }
    }

    @Test
    fun `a profile's pages are all the page the owner's table says, in text`() {
        assertEquals(
            "media.left.once=PREVIOUS_SONG;media.right.once=NEXT_SONG;media.up.once=VOLUME_UP;media.down.once=VOLUME_DOWN;media.center.once=PLAY_PAUSE;" +
                "map.left.once=ZOOM_OUT;map.right.once=ZOOM_IN",
            JoystickProfile.MAP_AND_MUSIC.preset,
        )
        assertEquals(
            "media.left.once=PREVIOUS_SONG;media.right.once=NEXT_SONG;media.up.once=VOLUME_UP;media.down.once=VOLUME_DOWN;media.center.once=PLAY_PAUSE;" +
                "map.left.once=PREVIOUS_SONG;map.right.once=NEXT_SONG;map.down.once=PLAY_PAUSE",
            JoystickProfile.MAP_ONLY_MEDIA.preset,
        )
    }

    @Test
    fun `picking the profile in use saves nothing, and picking another one saves its page`() {
        for (current in JoystickProfile.entries) {
            for (picked in JoystickProfile.entries) assertEquals("$picked with $current in use", picked != current, picked.replaces(current))
        }
    }
}
