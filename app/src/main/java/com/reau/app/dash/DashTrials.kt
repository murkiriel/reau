package com.reau.app.dash

import com.reau.app.BuildConfig
import com.reau.app.data.RideDiagnostics

/**
 * What can be tried on the dash one thing at a time (25/12/2026): each is off as it comes and changes nothing while off. They are rows of "Avançado", marked experimental, in the Dev
 * build only; a release has none of them on, whatever a file stored ([DashTrials.apply]). [key] is the row's tag, the name it is stored under and the word of the log.
 */
enum class DashTrial(val key: String) {
    /** The video's packets go on with their numbers when the stream starts again on the same link. */
    VIDEO_NUMBERS("trial_video_numbers"),

    /** A small packet after each picture, for the dash to take it as whole at once. */
    PICTURE_SOONER("trial_picture_sooner"),

    /** The commands go to the dash's own address, not to the whole network. */
    DIRECT_COMMANDS("trial_direct_commands"),

    /** A second full picture soon after the first one of a stream. */
    SECOND_KEYFRAME("trial_second_keyframe"),

    /** The phone's signal goes in steps, not only as there or not. */
    SIGNAL_STEPS("trial_signal_steps"),

    /** The route's destination and the road the rider is on, in the dash's title. */
    ROUTE_PLACE("trial_route_place"),

    /** Android Auto is asked for 1280×720 ([com.reau.app.aa.AaHighRes]); the dash gets the same size as always. */
    AA_HIGH_RES("trial_aa_high_res"),

    /** All that runs at 6 frames a second runs at [DashConfig.TRIAL_FULL_FPS]: profile A of REau's pace, the menu and the other apps, the wallpaper ([com.reau.app.settings.REauSettings.topFps]). */
    FPS_8("trial_fps_8"),

    /** A test phone in the dash's place: off the bike's network, the commands and the video go to the network's gateway ([TestDash]). */
    TEST_DASH("trial_test_dash"),
}

/** What the arrival time says when the navigation app gives neither a time nor how long is left, to find what the dash draws as "none". [key] as in [DashTrial]. */
enum class NoTimeTrial(val key: String) { AS_NOW("now"), KNOWN("known"), DASHES("dashes"), SPACES("spaces") }

/** The trials that are on now, read by the code each one changes. Set from the settings, at the start and at each change. */
object DashTrials {
    private data class Choice(val on: Set<DashTrial> = emptySet(), val noTime: NoTimeTrial = NoTimeTrial.AS_NOW)

    @Volatile private var choice = Choice()

    fun on(trial: DashTrial): Boolean = trial in choice.on

    val noTime: NoTimeTrial get() = choice.noTime

    /** Takes the rider's choice; a release takes none. Said in the log when it changes, so a ride's log tells what was being tried. */
    @Synchronized
    fun apply(on: Set<DashTrial>, noTime: NoTimeTrial, debugBuild: Boolean = BuildConfig.DEBUG) {
        val next = if (debugBuild) Choice(on.toSet(), noTime) else Choice()
        if (next == choice) return
        choice = next
        RideDiagnostics.log("trials", line())
    }

    /** The trials on now, for the log. */
    fun line(): String {
        val arrival = noTime.takeIf { it != NoTimeTrial.AS_NOW }?.let { "trial_no_time=${it.key}" }
        val names = DashTrial.entries.filter { on(it) }.map { it.key } + listOfNotNull(arrival)
        return "dash trials on: " + names.joinToString(" ").ifEmpty { "none" }
    }
}
