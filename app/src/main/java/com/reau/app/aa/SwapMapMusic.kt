package com.reau.app.aa

import com.reau.app.dash.EchoLabel
import com.reau.app.video.ScreenNet

/**
 * The joystick action "switch map and music" ([JoystickBindings.Action.SWAP_MAP_MUSIC]): with the map in front it opens the last music app (Android Auto's
 * own media button), and with anything else in front (Spotify, the app menu, another app, a screen not known) it opens the last navigation app (its
 * navigation button). The net only knows Spotify as music; a music app it does not know (YouTube Music, say) is [ScreenNet.Screen.OTHER], and "anything else
 * goes to the map" covers it.
 *
 * What is in front is read from the screen watch ([AaScreens.watch]: [AaScreenWatch.screen] and [AaScreenWatch.app]), the state the net's looks settle on
 * ([AaScreenWatch.look], fed by the compositor's thread) that the music mode ([MusicMode]) and the light-screen pace ([com.reau.app.stream.LightScreen])
 * already read. [ScreenNet.classify] itself is not called here: it is not thread-safe, its buffers belong to the compositor's thread. The watch needs a few
 * looks to settle (two of a map, three of anything else, after a wait the keys start), so a second tap right after the first, before the picture changed
 * ([SETTLE_MS]), sends the same key again, which opens what is already opening and does no harm.
 *
 * The net can take the map for the menu, and then every tap asked for the map and none reached the music. So a tap remembers where it went: when the one before asked for
 * the map, between [SETTLE_MS] and [MEMORY_MS] ago, and what is in front still reads as the menu or is not sure, this one goes to the music; an app read for sure (Spotify or another)
 * goes to the map, as always. Quick taps count from the first of them, so tapping on does not hold the music off. The memory is dropped by a reading of the map
 * and by a change of screen that the tap did not cause (one that comes [SETTLE_MS] or more after it) ([screenChanged]), and by another button or a new session ([forgetTap]).
 *
 * Pure: what is in front is given ([screen], [app]), and so are the clock and the log, so the JVM tests run it with no phone.
 */
class SwapMapMusic(
    private val screen: () -> AaScreen,
    private val app: () -> AaApp,
    private val log: (String) -> Unit,
    private val clock: () -> Long = { com.reau.app.util.MonotonicClock.nowMs() },
) {
    /** Where a tap goes: the music app or the navigation app. */
    enum class Target(val keycode: Int, val echo: EchoLabel) {
        MUSIC(ServiceDiscoveryResponse.KEY_MEDIA, EchoLabel.SWAP_TO_MUSIC),
        MAP(ServiceDiscoveryResponse.KEY_NAVIGATION, EchoLabel.SWAP_TO_MAP),
    }

    /** Where the last tap went, for the echo in the title of the dash's gold band ([echoFor]); null before any tap. */
    @Volatile var lastTarget: Target? = null
        private set

    // The last tap that did not find the map in front: where it went and when. Null: nothing to remember.
    private var asked: Asked? = null

    /** [atMs] is the first of a run of quick taps to the same place, [lastAtMs] the last of them: the picture may still be answering that one. */
    private class Asked(val target: Target, val atMs: Long, val lastAtMs: Long)

    /** One tap: the key to send for what is in front now, and a line in the log (the screen the net named and where it goes; never an app's or a song's name). */
    @Synchronized
    fun resolve(): AaCommand.Key {
        val front = seen(screen(), app())
        val now = clock()
        val last = asked?.takeIf { now - it.atMs in 0..MEMORY_MS }
        val soon = last != null && now - last.atMs < SETTLE_MS
        val target = when {
            !doubtful(front) || last == null -> targetFor(front)
            soon -> last.target
            last.target == Target.MAP -> Target.MUSIC
            else -> Target.MAP
        }
        asked = if (front == ScreenNet.Screen.NAV) null else Asked(target, if (last != null && soon && target == last.target) last.atMs else now, now)
        lastTarget = target
        log(logLine(front, target) + if (target != targetFor(front)) REMEMBERED else "")
        return AaCommand.Key(target.keycode)
    }

    /**
     * What is in front changed to [front]. The map ends the memory. So does any other change [SETTLE_MS] or more after the last tap: it is not that tap's doing
     * (the rider touched the phone, or Android Auto moved by itself); a change sooner than that is the tap's own screen coming in.
     */
    @Synchronized
    fun screenChanged(front: ScreenNet.Screen) {
        val last = asked ?: return
        if (front == ScreenNet.Screen.NAV || clock() - last.lastAtMs >= SETTLE_MS) asked = null
    }

    /** Another button, or a new Android Auto session: the next tap goes by the screen alone. */
    @Synchronized
    fun forgetTap() {
        asked = null
    }

    companion object {
        /** How long the picture may take to say what a tap opened (about 2 s seen): a tap sooner than this repeats the one before. */
        const val SETTLE_MS = 2_500L

        /** How long a tap is remembered. */
        const val MEMORY_MS = 30_000L

        /** What the log line says when the memory, and not the screen, chose the music. */
        const val REMEMBERED = " (the map was already asked for)"

        /** The net's own word for what the watch settled on: the map, the menu, Spotify, another app, or not sure ([AaScreen.UNKNOWN]). */
        fun seen(screen: AaScreen, app: AaApp): ScreenNet.Screen = when (screen) {
            AaScreen.NAV -> ScreenNet.Screen.NAV
            AaScreen.MENU -> ScreenNet.Screen.MENU
            AaScreen.APPS -> if (app == AaApp.SPOTIFY) ScreenNet.Screen.SPOTIFY else ScreenNet.Screen.OTHER
            AaScreen.UNKNOWN -> ScreenNet.Screen.UNSURE
        }

        /** The decision: the map goes to the music, and everything else (Spotify, the menu, another app, not sure) goes to the map. */
        fun targetFor(seen: ScreenNet.Screen): Target = if (seen == ScreenNet.Screen.NAV) Target.MUSIC else Target.MAP

        /** Whether [seen] may be the map misread, so the tap before has a say: the menu, or not sure. */
        fun doubtful(seen: ScreenNet.Screen): Boolean = seen == ScreenNet.Screen.MENU || seen == ScreenNet.Screen.UNSURE

        /** The echo label to show for a press whose label is [label], once the tap went to [target]: the swap says its destination, the others say themselves. */
        fun echoFor(label: EchoLabel, target: Target?): EchoLabel = if (label == EchoLabel.SWAP_MAP_MUSIC && target != null) target.echo else label

        /** The log line of a tap: `joystick swap: screen NAV -> music`, `joystick swap: screen SPOTIFY -> map`. */
        fun logLine(seen: ScreenNet.Screen, target: Target): String = "joystick swap: screen ${seen.name} -> ${target.name.lowercase()}"
    }
}
