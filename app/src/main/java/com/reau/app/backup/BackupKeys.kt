package com.reau.app.backup

import com.reau.app.dash.DashTrial
import com.reau.app.settings.Advanced

/**
 * Every setting that [com.reau.app.settings.SettingsStore] keeps, by the type of its value: [INTS], [FLAGS] and [TEXTS] go in a backup, and [STAYS] do not. A new setting is in one of the four, or BackupKeysTest fails.
 * With each go the marks of the store's once-only steps, which say how its value is to be read.
 */
internal object BackupKeys {
    private fun fit(name: String) = listOf("zoom", "cover_top", "cover_bottom", "cover_left", "cover_right").map { "${name}_$it" }

    private fun ownFit(name: String) = fit(name) + listOf("crop_percent", "crop_x", "crop_y", "move_x", "move_y").map { "${name}_$it" }

    private fun overlay(name: String) = listOf("x", "y", "size").map { "${name}_$it" }

    val INTS: Set<String> = setOf(
        "density", "pod_density", "pod_resolution", "pod_orientation", "margin_w", "margin_h",
        "crop_percent", "crop_x", "crop_y", "move_x", "move_y", "crop_center_x", "crop_center_y", "menu_crop_center_x", "menu_crop_center_y",
        "clock_slow_percent", "keyframe_sec", "no_dash_stop_minutes", "fps_test_card_fps", "info_ring_data", "info_ring_seconds",
    ) + fit("apps") + ownFit("menu") + ownFit("nav") + overlay("stats") + overlay("button") + overlay("ms_clock")

    val TEXTS: Set<String> = setOf(
        "pod_landscape_size", "pod_distance_unit", "fit", "menu_fit", "nav_fit", "bitrate_mode", "card_image", "map_theme", "driving_side_mode",
        "video_pace_mode",
        "nav_profile_mode", "video_encoder", "joystick", "joystickProfile", "web_audio", Advanced.NO_TIME, Advanced.VEHICLE,
    )

    val FLAGS: Set<String> = setOf(
        "fit_assistant_done_20261113", "nav_fit_left_hand_checked_20261216", "conservative_video_20261010", "info_ring_cards_20261112", "lock_mode_on_0_3_100",
        "video_encoder_chosen", "video_encoder_default_0_4_1", "joystick_one_tap", "menu_fit_on", "record_video", "record_sessions", "detailed_log", "ride_log",
        "maneuver_data", "maneuver_fps_profile", "speed_fps_profile", "auto_join_wifi", "use_location", "quiet_reaction_chosen",
        "trip_history", "trip_history_answered", "parked_place", "tripper_pod", "answer_calls", "phone_touch", "dash_music", "dash_caller", "gemini",
        "aa_new_protocol",
        "actionEcho", "joystickLegend", "volumeCard", "callCard", "clear_aa_focus", "dash_mask", "spoken_alerts", "stats_overlay",
        "button_overlay", "fps_test_card", "ms_clock",
        "dash_phone_status", "dash_album_art", "maneuver_ring", "dash_weather", "info_ring", "info_ring_carousel", "info_ring_in_place",
        "infoTitle", "web_touch",
        "lock_mode_on", "update_notice", Advanced.MAP_CROP, Advanced.GOOGLE_HEAD_UNIT, Advanced.RESUME_AFTER_KILL,
    ) + DashTrial.entries.map { it.key }

    /**
     * What is of one phone: what was asked of its Android; the browser's server, which is off at each start of REau and is not to be turned on by a file; and for how many days the logs and the recordings stay, since a
     * shorter time would take away what this phone has of them.
     */
    val STAYS: Set<String> = setOf("notifications_asked_20261124", "start_app_page_opened_20261124", "web_view", "log_keep_days")

    val ALL: Set<String> = INTS + TEXTS + FLAGS

    /** The Dev build's alone: they go from one Dev to another, and a release neither takes them nor gives them. */
    val DEV_ONLY: Set<String> = setOf(
        "stats_overlay", "button_overlay", "fps_test_card", "fps_test_card_fps", "ms_clock", "quiet_reaction_chosen",
        Advanced.RESUME_AFTER_KILL, Advanced.NO_TIME,
    ) + overlay("stats") + overlay("button") + overlay("ms_clock") + DashTrial.entries.map { it.key }

    /**
     * The ones that the two builds start with differently, with what the [dev] build, or a release, starts with. Every save writes every key, so such a value in a file of the other build tells no choice of the rider's:
     * only another one does.
     */
    fun byBuild(dev: Boolean): Map<String, Any> = mapOf(
        "record_video" to dev, "record_sessions" to dev, "detailed_log" to dev, Advanced.GOOGLE_HEAD_UNIT to dev,
    )

    /** With a fit go the places of its crop, also the one that is not there: that is a crop in the centre. */
    val PLACES: Map<String, Set<String>> = mapOf(
        "fit" to setOf("crop_x", "crop_y", "crop_center_x", "crop_center_y"),
        "menu_fit" to setOf("menu_crop_x", "menu_crop_y", "menu_crop_center_x", "menu_crop_center_y"),
        "nav_fit" to setOf("nav_crop_x", "nav_crop_y"),
    )

    const val CARD = "card_image"

    /** Whether [value] is of the type that the setting [name] has; false for one that is not of a backup. */
    fun fits(name: String, value: Any?): Boolean = when (value) {
        is Int -> name in INTS
        is Boolean -> name in FLAGS
        is String -> name in TEXTS
        else -> false
    }
}

/** What [BackupKeys] has and does not go for now, until the owner decides: this is the one place to change, and all of a backup asks it. */
internal object BackupTravel {
    /** The lock mode. Every save writes it, also when it was turned on by itself, so that nothing tells a choice of the rider's from it: it neither leaves nor is taken in. */
    private val STAY = setOf("lock_mode_on", "lock_mode_on_0_3_100")

    /** The video's encoder: on a phone with a MediaTek processor, where the default is Android's software one, what another phone uses may not work. It leaves every phone, and such a one does not take it in. */
    private val NOT_TO_MEDIATEK = setOf("video_encoder", "video_encoder_chosen", "video_encoder_default_0_4_1")

    fun leaves(name: String): Boolean = name !in STAY

    /** [mediaTek]: the phone that it comes to has such a processor. */
    fun comesIn(name: String, mediaTek: () -> Boolean): Boolean = name !in STAY && (name !in NOT_TO_MEDIATEK || !mediaTek())
}
