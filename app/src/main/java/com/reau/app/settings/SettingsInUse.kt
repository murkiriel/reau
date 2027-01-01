package com.reau.app.settings

/**
 * The ride log said what the rider changed (`setting …: a -> b`) but not what was in use, so a log
 * could not say whether the info ring or the detailed log were on (it had to be
 * deduced from other lines). [line] is one line of the settings that change what a ride does, written when the app starts
 * and with each projection.
 *
 * Only a list of names allowed ([LOGGED]) is written, and only booleans, numbers and enum names: nothing with free text, a
 * path or a place. A setting that is not in either list fails SettingsInUseTest, so a new field has to be decided on.
 */
object SettingsInUse {
    /** Written, by the field's name in [REauSettings]. */
    internal val LOGGED = setOf(
        "density", "marginW", "marginH", "fit", "cropPercent",
        "videoPace", "fpsCeiling", "streamBitrateBps", "bitrateMode", "keyframeSec", "clockSlowPercent",
        "recordVideo", "recordSessions", "cardImage", "mapTheme", "drivingSideMode",
        "maneuverData", "maneuverFpsProfile", "speedFpsProfile", "navProfileMode",
        "autoJoinWifi", "detailedLog", "rideLog", "useLocation", "logKeepDays",
        "noDashStopMinutes",
        // The keys of the group "Avançado", then the video encoder (a line of its own, which keeps the lines under the limit).
        "resumeAfterKill", "quietReaction", "keyInsist", "tripperPod", "videoEncoder",
        "googleHeadUnit", "aaVehicle",
        // Only whether each motorcycle keeps its own pairing: nothing of one is ever in the log.
        "severalBikes",
        // The dash's trials, so a ride's log says what was being tried.
        "dashTrials", "noTimeTrial",
        // Only that the trips are recorded, which takes battery: nothing of a trip is ever in the log.
        "tripHistory", "tripHistoryAnswered", "parkedPlace",
        "answerCalls", "phoneTouch", "dashMusic", "dashCaller", "gemini",
        "joystickProfile", "actionEcho", "joystickLegend", "volumeCard", "callCard", "aaNewProtocol", "clearAaFocus", "dashMask", "spokenAlerts",
        "statsOverlay", "buttonOverlay", "fpsTestCard", "fpsTestCardFps",
        "dashPhoneStatus", "dashAlbumArt", "dashWeather", "infoRing", "infoRingData", "infoRingCarousel", "infoRingSeconds",
        "infoRingInPlace", "infoTitle",
        "maneuverRing", "webView", "webTouch", "webAudio",
        "videoFrame",
        "lockMode",
    )

    /** Left out on purpose: the fine placement of the picture and the numbers on it (said when they change), and the joystick's text. */
    internal val NOT_LOGGED = setOf(
        "cropX", "cropY", "moveX", "moveY", "menuFit", "menuFitKept", "navFit", "zoom", "cover", "statsX", "statsY", "statsSize",
        "buttonX", "buttonY", "buttonSize", "joystick",
        // The Tripper Pod's own density and size option are said by the pod's line of the video asked of Android Auto, not by the dash's line.
        "podDensity", "podResolution", "podOrientation", "podLandscapeSize",
        // Its unit is said by the pod's own line ([com.reau.app.dash.nav.NavUnits.podLine]).
        "podDistanceUnit",
        // The daily update check says itself in the log each time it runs ([com.reau.app.update.UpdateNotice.logLine]).
        "updateNotice",
        // The millisecond clock says itself in the log when it goes on or off (the compositor's line).
        "msClock", "msClockX", "msClockY", "msClockSize",
        // Not a setting: the line says it after the encoder (`videoEncoder=SOFTWARE (default: MediaTek)`).
        "videoEncoderMediaTekDefault",
    )

    fun line(settings: REauSettings): String {
        val fields = settings.fieldsOf(settings.toString())
        val said = fields.filterKeys { it in LOGGED }.entries.joinToString(" ") { (name, value) ->
            val shown = if (name == "cardImage") card(value) else value
            // The encoder that came from the default of a MediaTek phone says so, so a log never leaves the doubt of a choice.
            val note = if (name == "videoEncoder" && settings.videoEncoderMediaTekDefault) " (${MediaTekPhone.DEFAULT_NOTE})" else ""
            "$name=$shown$note"
        }
        return "settings in use: $said"
    }

    /** The picture sent while no map is there: which one is not said (it is a file of the rider's), only whether it is the built-in one. */
    internal fun card(value: String) = when (value) {
        "null" -> "none"
        REauSettings.DEFAULT_CARD -> "default"
        else -> "picked"
    }
}
