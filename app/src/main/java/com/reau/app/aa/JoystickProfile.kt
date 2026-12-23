package com.reau.app.aa

import com.reau.app.settings.REauSettings

/**
 * The three ways to use the dash's joystick (08/12/2026), chosen in Settings, on the joystick page. A profile is a preset: the text of a page, in the
 * format [JoystickBindings.encode] writes, that choosing the profile saves as the page, and that "Reset to default" saves again. It changes only what
 * each button does; the dash's own buttons (the map mode's up and centre) and the calls stay as they are, and no mode of the dash is hidden.
 *
 * The presets are a layer over the two tables of defaults ([JoystickBindings.defaultOf], [REauSettings.DEFAULT_JOYSTICK]), which stay as they are: each
 * preset only writes what differs from [JoystickBindings.defaultOf], like [REauSettings.DEFAULT_JOYSTICK] does.
 *
 *  - [FULL]: today's default page, exactly [REauSettings.DEFAULT_JOYSTICK]: the media mode moves Android Auto's focus, confirms, opens the app menu and Gemini; the map mode zooms.
 *  - [MAP_AND_MUSIC]: nothing that moves Android Auto's focus or menus (no wheel, confirm, app menu or Gemini). The map mode zooms and switches the info ring; the media mode is the music: previous and next song on the
 *    sides, volume up and down, play/pause on the centre.
 *  - [MAP_ONLY_MEDIA]: as [MAP_AND_MUSIC] in the media mode, and the map mode's free buttons are the music's too (previous song, next song, play/pause), with no zoom.
 */
enum class JoystickProfile(val preset: String) {
    FULL(REauSettings.DEFAULT_JOYSTICK),
    MAP_AND_MUSIC("$MUSIC_IN_MEDIA;map.left.once=ZOOM_OUT;map.right.once=ZOOM_IN"),
    MAP_ONLY_MEDIA("$MUSIC_IN_MEDIA;map.left.once=PREVIOUS_SONG;map.right.once=NEXT_SONG;map.down.once=PLAY_PAUSE"),
    ;

    /** Whether [page] (the text saved as the joystick page) reads the same as this profile's preset: the page the profile writes, with nothing changed since. */
    fun matches(page: String): Boolean = JoystickBindings.decode(page).encode() == JoystickBindings.decode(preset).encode()

    /**
     * Whether picking this profile in the list, with [current] in use, saves its page over the rider's: only another profile does. The one already in use changes nothing (his own buttons
     * would go with no question asked); "Reset to default" is what brings its preset back.
     */
    fun replaces(current: JoystickProfile): Boolean = this != current

    companion object {
        /** The profile of a saved [name]; none saved, or one this version does not know (a newer build's), is [FULL]: today's page. */
        fun of(name: String?): JoystickProfile = entries.firstOrNull { it.name == name } ?: FULL
    }
}

private const val MUSIC_IN_MEDIA =
    "media.left.once=PREVIOUS_SONG;media.right.once=NEXT_SONG;media.up.once=VOLUME_UP;media.down.once=VOLUME_DOWN;media.center.once=PLAY_PAUSE"
