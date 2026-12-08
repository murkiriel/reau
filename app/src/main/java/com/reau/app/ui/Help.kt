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
 * `id` of its section in the site's FAQ page (`docs/<language>/faq.html`), when the long answer is there: the "Learn more" link opens that section.
 */
class HelpQuestion(val tag: String, @param:StringRes val title: Int, @param:StringRes val text: Int, val faq: String? = null)

/**
 * The help of the app, declared in one place: the questions of each screen. The "?" of a screen opens the sheet with its questions, and the Help page lists all of them, grouped by
 * screen, from this same list (a question is written once and shows in both). The app stays short: [MAX_PER_SCREEN] questions to a screen, one sentence each; what needs more goes to the
 * site's FAQ, with a "Learn more" link to its section.
 */
object Help {
    /** The most questions one screen's help has. */
    const val MAX_PER_SCREEN = 4

    val ALL: Map<HelpScreenId, List<HelpQuestion>> = mapOf(
        HelpScreenId.HOME to listOf(
            HelpQuestion("pocket", R.string.help_pocket_title, R.string.help_pocket_text, faq = "s6-q7"),
            HelpQuestion("one_app", R.string.help_one_app_title, R.string.help_one_app_text, faq = "s5-q6"),
            HelpQuestion("frozen", R.string.help_frozen_title, R.string.help_frozen_text, faq = "s5-q8"),
            HelpQuestion("helmet", R.string.help_helmet_title, R.string.help_helmet_text),
        ),
        HelpScreenId.AA_SCREEN to listOf(
            HelpQuestion("maps_not_waze", R.string.help_maps_not_waze_title, R.string.help_maps_not_waze_text, faq = "s6-q4"),
            // 26/11/2026: a rider tapped search and nothing happened: with the projection on, Android Auto blocks typing (its normal rule for a car).
            HelpQuestion("destination", R.string.help_destination_title, R.string.help_destination_text, faq = "s6-q11"),
            HelpQuestion("mask", R.string.help_mask_title, R.string.help_mask_text, faq = "s7-q4"),
            HelpQuestion("notifications", R.string.help_notifications_title, R.string.help_notifications_text),
        ),
        HelpScreenId.JOYSTICK to listOf(
            HelpQuestion("waze_zoom", R.string.help_waze_zoom_title, R.string.help_waze_zoom_text, faq = "s9-q8"),
            HelpQuestion("offline_route", R.string.help_offline_route_title, R.string.help_offline_route_text),
            HelpQuestion("fixed_buttons", R.string.help_fixed_buttons_title, R.string.help_fixed_buttons_text, faq = "s8-q1"),
            HelpQuestion("music", R.string.help_music_title, R.string.help_music_text, faq = "s8-q11"),
        ),
        HelpScreenId.LOCK to listOf(
            HelpQuestion("screen_off", R.string.help_screen_off_title, R.string.help_screen_off_text, faq = "s6-q7"),
            HelpQuestion("black_screen", R.string.help_black_screen_title, R.string.help_black_screen_text),
            HelpQuestion("unlock", R.string.help_unlock_title, R.string.help_unlock_text),
            HelpQuestion("power_button", R.string.help_power_button_title, R.string.help_power_button_text, faq = "s6-q7"),
        ),
        HelpScreenId.SETTINGS to listOf(
            HelpQuestion("profile", R.string.help_profile_title, R.string.help_profile_text, faq = "s9-q2"),
            HelpQuestion("fps", R.string.help_fps_title, R.string.help_fps_text, faq = "s9-q3"),
            HelpQuestion("no_dash_stop", R.string.help_no_dash_stop_title, R.string.help_no_dash_stop_text, faq = "s10-q6"),
            HelpQuestion("lock_mode", R.string.help_lock_mode_title, R.string.help_lock_mode_text, faq = "s6-q7"),
        ),
        HelpScreenId.PERMISSIONS to listOf(
            HelpQuestion("why_each", R.string.help_why_each_title, R.string.help_why_each_text, faq = "s3-q3"),
            HelpQuestion("battery", R.string.help_battery_title, R.string.help_battery_text, faq = "s10-q2"),
            HelpQuestion("brand_steps", R.string.help_brand_steps_title, R.string.help_brand_steps_text),
            HelpQuestion("closed", R.string.help_closed_title, R.string.help_closed_text, faq = "s6-q8"),
        ),
    )

    /** The questions of [screen], in order. */
    fun of(screen: HelpScreenId): List<HelpQuestion> = ALL.getValue(screen)
}

/**
 * The addresses the help leads to, on the project's site. The site has three languages (`pt`, `en`, `es`); Hindi, which the app has and the site has not, goes to the English
 * pages. Pure, so the JVM tests cover it.
 */
object HelpLinks {
    const val SITE = "https://murkiriel.github.io/reau/"

    /** The folder of the site for the app's [language] (`pt`, `es`, `en`, `hi`...): its own when the site has it, English otherwise. */
    fun siteLanguage(language: String): String = when (language.trim().lowercase().take(2)) {
        "pt" -> "pt"
        "es" -> "es"
        else -> "en"
    }

    /** The FAQ page, or its section [anchor] (the `id` of the question in the page). */
    fun faqUrl(language: String, anchor: String? = null): String =
        "${SITE}${siteLanguage(language)}/faq.html" + (anchor?.let { "#$it" } ?: "")

    /** The installation page, whose first video is the one of the first steps. */
    fun installUrl(language: String): String = "${SITE}${siteLanguage(language)}/install.html"
}
