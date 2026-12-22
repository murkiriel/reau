package com.reau.app.ui

import androidx.annotation.StringRes
import com.reau.app.R

/** The six screens that have the "?" in their bar (and a group in the Help page), in the order the Help page lists them. */
enum class HelpScreenId(val tag: String, @param:StringRes val title: Int) {
    HOME("home", R.string.help_screen_home),
    AA_SCREEN("aa", R.string.help_screen_aa),
    JOYSTICK("joystick", R.string.help_screen_joystick),
    LOCK("lock", R.string.help_screen_lock),
    SETTINGS("settings", R.string.help_screen_settings),
    PERMISSIONS("permissions", R.string.help_screen_permissions),
}

/**
 * One question of the help: a [tag] (its texts are `help_<tag>_title` and `help_<tag>_text`), a short [title] of about five words and a [text] of one sentence. [faq] is the
 * `id` of its section in the site's FAQ page (`docs/<language>/faq.html`), when the long answer is there: the "Learn more" link opens that section. [serves] is the panel it is for:
 * the dash mode lists the common questions and the dash's, the pod mode the common ones and the pod's ([Help.of]). A common question may have words of its own for the pod mode ([podTitle], [podText]).
 */
@Suppress("LongParameterList") // the tag, the two texts, the FAQ link, the panel and the pod mode's two words: one declaration, read in one place
class HelpQuestion(
    val tag: String,
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    val faq: String? = null,
    /** The panel the question is for: both (a common one, the default), only the dash or only the pod. */
    val serves: Serves = Serves.BOTH,
    /** For a common question whose words name the dash: the title and the text the pod mode shows (the dash mode keeps [title] and [text]). */
    @param:StringRes val podTitle: Int? = null,
    @param:StringRes val podText: Int? = null,
) {
    /** The title for the mode where the pod side is [pod]. */
    @StringRes
    fun titleFor(pod: Boolean): Int = if (pod) podTitle ?: title else title

    /** The text for the mode where the pod side is [pod]. */
    @StringRes
    fun textFor(pod: Boolean): Int = if (pod) podText ?: text else text
}

/**
 * The help of the app, declared in one place: the questions of each screen, each marked with the panel it is for ([HelpQuestion.serves]). The "?" of a screen opens the sheet with its
 * questions, and the Help page lists all of them, grouped by screen, from this same list (a question is written once and shows in both). In the dash mode a screen shows the common
 * questions and the dash's, in the pod mode the common ones and the pod's ([of]); the order is the order of this list. The app stays short: [MAX_PER_SCREEN] questions to a screen
 * ([MAX_ON_AA_SCREEN] on the Android Auto screen, [MAX_PER_SCREEN_POD] in the pod mode, which has more to tell), one sentence each; what needs more goes to the site's FAQ, with a "Learn more" link to its section.
 */
object Help {
    /** The most questions one screen's help has in the dash mode. */
    const val MAX_PER_SCREEN = 4

    /** The most questions one screen's help has in the pod mode (the owner's decision of 11/12/2026: the home screen and the permissions have the pod's own on top of the common ones). */
    const val MAX_PER_SCREEN_POD = 5

    /** The most questions the Android Auto screen has in the dash mode: one more than the others, for the background and the theme (the owner's request of 22/12/2026). */
    const val MAX_ON_AA_SCREEN = 5

    /** The most questions [screen] has in the mode where the pod side is [pod]. */
    fun maxPerScreen(screen: HelpScreenId, pod: Boolean): Int = when {
        pod -> MAX_PER_SCREEN_POD
        screen == HelpScreenId.AA_SCREEN -> MAX_ON_AA_SCREEN
        else -> MAX_PER_SCREEN
    }

    /** Every question of every screen, both modes' (what [of] picks from). */
    val ALL: Map<HelpScreenId, List<HelpQuestion>> = mapOf(
        HelpScreenId.HOME to listOf(
            HelpQuestion("pocket", R.string.help_pocket_title, R.string.help_pocket_text, faq = "s6-q7", serves = Serves.DASH),
            HelpQuestion("one_app", R.string.help_one_app_title, R.string.help_one_app_text, faq = "s5-q6", serves = Serves.DASH),
            HelpQuestion("frozen", R.string.help_frozen_title, R.string.help_frozen_text, faq = "s18-q2", serves = Serves.DASH),
            HelpQuestion("pod_pairing", R.string.help_pod_pairing_title, R.string.help_pod_pairing_text, faq = "s17-q3", serves = Serves.POD),
            HelpQuestion("pod_pin", R.string.help_pod_pin_title, R.string.help_pod_pin_text, faq = "s17-q3", serves = Serves.POD),
            HelpQuestion("pod_not_found", R.string.help_pod_not_found_title, R.string.help_pod_not_found_text, faq = "s17-q7", serves = Serves.POD),
            HelpQuestion("pod_gave_up", R.string.help_pod_gave_up_title, R.string.help_pod_gave_up_text, faq = "s17-q3", serves = Serves.POD),
            HelpQuestion("helmet", R.string.help_helmet_title, R.string.help_helmet_text, faq = "s18-q8"),
        ),
        HelpScreenId.AA_SCREEN to listOf(
            HelpQuestion("maps_not_waze", R.string.help_maps_not_waze_title, R.string.help_maps_not_waze_text, faq = "s6-q4"),
            // 26/11/2026: a rider tapped search and nothing happened: with the projection on, Android Auto blocks typing (its normal rule for a car).
            HelpQuestion("destination", R.string.help_destination_title, R.string.help_destination_text, faq = "s6-q11", serves = Serves.DASH),
            // 13/12/2026: on the pod's full screen the same search is typed on the phone's keyboard, which Android Auto's own keyboard opens by a key (measured on the owner's phone).
            HelpQuestion("destination_pod", R.string.help_destination_pod_title, R.string.help_destination_pod_text, faq = "s17-q5", serves = Serves.POD),
            // The offline-map advice is the pod's only (the dash's copy on the joystick page was off its subject and became the three profiles); it is with the Android Auto screen.
            HelpQuestion("offline_route_pod", R.string.help_offline_route_pod_title, R.string.help_offline_route_pod_text, serves = Serves.POD),
            // 14/12/2026: the pod's sound is the phone's own (the helmet by Bluetooth); the assistant listens through the helmet's headset or, without one, the phone, where the wind may disturb it.
            HelpQuestion("pod_sound", R.string.help_pod_sound_title, R.string.help_pod_sound_text, faq = "s17-q6", serves = Serves.POD),
            // 22/12/2026: a picture behind Android Auto's menu, or a light screen, is what the reading of the screen gets wrong most; the fit follows that reading (the dash's only).
            HelpQuestion("aa_look", R.string.help_aa_look_title, R.string.help_aa_look_text, faq = "s7-q3", serves = Serves.DASH),
            HelpQuestion("mask", R.string.help_mask_title, R.string.help_mask_text, faq = "s7-q4", serves = Serves.DASH),
            HelpQuestion("notifications", R.string.help_notifications_title, R.string.help_notifications_text,
                podTitle = R.string.help_notifications_pod_title),
        ),
        HelpScreenId.JOYSTICK to listOf(
            HelpQuestion("waze_zoom", R.string.help_waze_zoom_title, R.string.help_waze_zoom_text, faq = "s9-q8", serves = Serves.DASH),
            // 17/12/2026: the joystick page has three profiles at its top; the question took the place of "Route first, offline map" (off the subject of the screen).
            HelpQuestion("joystick_profile", R.string.help_joystick_profile_title, R.string.help_joystick_profile_text, faq = "s8-q10", serves = Serves.DASH),
            HelpQuestion("fixed_buttons", R.string.help_fixed_buttons_title, R.string.help_fixed_buttons_text, faq = "s8-q1", serves = Serves.DASH),
            HelpQuestion("music", R.string.help_music_title, R.string.help_music_text, faq = "s8-q11", serves = Serves.DASH),
        ),
        HelpScreenId.LOCK to listOf(
            HelpQuestion("screen_off", R.string.help_screen_off_title, R.string.help_screen_off_text, faq = "s6-q7", serves = Serves.DASH),
            HelpQuestion("black_screen", R.string.help_black_screen_title, R.string.help_black_screen_text, faq = "s6-q7", serves = Serves.DASH),
            HelpQuestion("unlock", R.string.help_unlock_title, R.string.help_unlock_text, faq = "s6-q7", serves = Serves.DASH),
            HelpQuestion("power_button", R.string.help_power_button_title, R.string.help_power_button_text, faq = "s6-q7", serves = Serves.DASH),
        ),
        HelpScreenId.SETTINGS to listOf(
            HelpQuestion("profile", R.string.help_profile_title, R.string.help_profile_text, faq = "s9-q2", serves = Serves.DASH),
            HelpQuestion("fps", R.string.help_fps_title, R.string.help_fps_text, faq = "s9-q3", serves = Serves.DASH),
            HelpQuestion("no_dash_stop", R.string.help_no_dash_stop_title, R.string.help_no_dash_stop_text, faq = "s10-q6", serves = Serves.DASH),
            HelpQuestion("lock_mode", R.string.help_lock_mode_title, R.string.help_lock_mode_text, faq = "s6-q7", serves = Serves.DASH),
        ),
        HelpScreenId.PERMISSIONS to listOf(
            HelpQuestion("why_each", R.string.help_why_each_title, R.string.help_why_each_text, faq = "s3-q3", podText = R.string.help_why_each_pod_text),
            HelpQuestion("battery", R.string.help_battery_title, R.string.help_battery_text, faq = "s10-q2"),
            HelpQuestion("brand_steps", R.string.help_brand_steps_title, R.string.help_brand_steps_text, faq = "s18-q1"),
            HelpQuestion("closed", R.string.help_closed_title, R.string.help_closed_text, faq = "s6-q8"),
            HelpQuestion("pod_bluetooth", R.string.help_pod_bluetooth_title, R.string.help_pod_bluetooth_text, faq = "s17-q2", serves = Serves.POD),
        ),
    )

    /** The questions of [screen] for the mode where the pod side is [pod] ([PodLook.podSide]), in order: the common ones and the panel's own. The dash mode (the default) lists what it always listed. */
    fun of(screen: HelpScreenId, pod: Boolean = false): List<HelpQuestion> = ALL.getValue(screen).filter { it.serves.shownIn(pod) }
}

/**
 * The addresses the help leads to, on the project's site. The site has the ten languages of the app (`pt`, `en`, `es`, `it`, `de`, `fr`, `hi`, `th`, `id`, which is
 * Android's `in` for Indonesian, and `ko`); a language the app does not have goes to the English pages. Pure, so the JVM tests cover it.
 */
object HelpLinks {
    const val SITE = "https://murkiriel.github.io/reau/"

    /** The folder of the site for the app's [language] (`pt`, `es`, `en`, `hi`...): its own when the site has it, English otherwise. */
    fun siteLanguage(language: String): String = when (language.trim().lowercase().substringBefore('-').substringBefore('_')) {
        "pt" -> "pt"
        "es" -> "es"
        "it" -> "it"
        "de" -> "de"
        "fr" -> "fr"
        "hi" -> "hi"
        "th" -> "th"
        // Android's Locale still says "in" for Indonesian (the language tag, and the folder of the site, are "id").
        "in", "id" -> "id"
        "ko" -> "ko"
        else -> "en"
    }

    /** The FAQ page, or its section [anchor] (the `id` of the question in the page). */
    fun faqUrl(language: String, anchor: String? = null): String =
        "${SITE}${siteLanguage(language)}/faq.html" + (anchor?.let { "#$it" } ?: "")

    /** The installation page, whose first video is the one of the first steps. */
    fun installUrl(language: String): String = "${SITE}${siteLanguage(language)}/install.html"
}
