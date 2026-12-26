package com.reau.app.service

import com.reau.app.settings.REauSettings

/**
 * What a running projection does when the rider changes a setting: every video setting
 * applies at once, with no switching off and on.
 */
object LiveTuning {
    enum class Step {
        /** The picture's place on the dash (fit, crop, move): the compositor takes it at its next frame. */
        REFIT,

        /**
         * What Android Auto was told when its session began (density, margins): that session is ended and
         * the next, dialled at once, is told the new values; the dash stays connected and keeps the last picture. The
         * fit goes with the new session, since the margins move the picture Android Auto draws.
         */
        NEW_ANDROID_AUTO_SESSION,

        /**
         * The stream's own settings (frame rate ceiling, video clock, the bitrate, its mode and the
         * keyframe): a new stream to the dash with them.
         */
        NEW_STREAM,

        /** The map theme and "Usar a localização" (the place for the sun): day or night asked again now instead of at the next minute. */
        NIGHT_NOW,

        /** The joystick page and the switches of the action echo and the legend, taken at the next tap. */
        JOYSTICK,

        /**
         * "Trocar o recorte automaticamente" on or off, or with it off the other crop chosen: the screen watch is pinned or set free and the picture's
         * looks stop or start ([com.reau.app.aa.AaScreenWatch.pin]). The new place of the picture, when it changes, is [REFIT]'s.
         */
        AUTO_CROP,

        /** "Reconhecer o mapa pela barra do Android Auto" on or off: the compositor's looks take the bar's word, or stop taking it, from the next look. */
        BAR_MAP,

        /** The stats text on the dash's video: on or off, its place and size, taken at the next frame. */
        STATS_OVERLAY,
        BUTTON_OVERLAY,

        /**
         * The debug build's FPS test card, on or off or at another pace: nothing to apply here, the video loop reads [REauSettings.fpsTestRate] from the live settings at each poll
         * (a quarter of a second), so the card and the pace change with the projection running and no new stream. The step only puts the change in the ride log.
         */
        FPS_TEST,

        /** The web server's two switches: the server up or down and the touch allowed or not, at once. */
        WEB,

        /**
         * What the dash shows besides the picture, read from the live settings at each beat or event: the phone's state, the album art,
         * the weather, the info ring, the dash's maneuver ring, the volume card and the call card. Nothing is redone: the service only has to be told (it takes the settings), and the
         * weather, when it is switched on, is fetched at once instead of at the next minute.
         */
        DASH_EXTRAS,
    }

    /**
     * What the new Android Auto session is told ([Step.NEW_ANDROID_AUTO_SESSION]): the running configuration with the density, the margins
     * and whether REau takes the sound (the web server's sinks) of [settings] as they are now. Leaving the sinks out of this was a defect
     * of the first try: the session came back as it was, with no audio channel, and the sound never reached the browser.
     */
    fun sessionConfig(running: com.reau.app.aa.AaConfig, settings: REauSettings): com.reau.app.aa.AaConfig = running.copy(
        density = settings.density,
        margins = com.reau.app.video.AaMargins(settings.marginW, settings.marginH),
        audio = settings.audioSinks,
    )

    /**
     * Whether a running projection has to be told of the change ([ProjectionService.refit]): what has a step, and what its sides or the service only read from the settings they were last given,
     * with nothing to redo: the lock mode, the unit of the Tripper Pod's distances, the side of the road and the reaction to a quiet dash.
     */
    fun reachesProjection(before: REauSettings, after: REauSettings): Boolean =
        steps(before, after).isNotEmpty() || before.lockMode != after.lockMode || before.podDistanceUnit != after.podDistanceUnit ||
            before.drivingSideMode != after.drivingSideMode || before.quietReaction != after.quietReaction || before.resumeAfterKill != after.resumeAfterKill

    @Suppress("CyclomaticComplexMethod") // one line per step, each a plain comparison
    fun steps(before: REauSettings, after: REauSettings): Set<Step> = buildSet {
        // What Android Auto was told when its session began: the density, the margins and whether REau takes its sound.
        val session = before.density != after.density ||
            before.marginW != after.marginW || before.marginH != after.marginH ||
            before.audioSinks != after.audioSinks
        if (session) add(Step.NEW_ANDROID_AUTO_SESSION) else if (before.refitNeeded(after)) add(Step.REFIT)
        if (before.autoCrop != after.autoCrop || !after.autoCrop && before.fixedCrop != after.fixedCrop) add(Step.AUTO_CROP)
        if (before.barMap != after.barMap) add(Step.BAR_MAP)
        if (before.stream != after.stream) add(Step.NEW_STREAM)
        if (before.mapTheme != after.mapTheme || before.useLocation != after.useLocation) add(Step.NIGHT_NOW)
        if (before.joystick != after.joystick || before.actionEcho != after.actionEcho || before.joystickLegend != after.joystickLegend) add(Step.JOYSTICK)
        if (before.overlay != after.overlay) add(Step.STATS_OVERLAY)
        if (before.buttonLook != after.buttonLook) add(Step.BUTTON_OVERLAY)
        if (before.fpsTestRate != after.fpsTestRate) add(Step.FPS_TEST)
        if (webChanged(before, after)) add(Step.WEB)
        if (dashExtrasChanged(before, after)) add(Step.DASH_EXTRAS)
    }

    /**
     * What the wallpaper mode takes of a change: what the dash shows besides the picture (the phone's state, the weather, the pages in the title), the joystick's page and the two texts over
     * the picture. The rest is Android Auto's (its session, the fit, the crop, day and night), the stream's or the browser's, and is read when the next projection starts. The one exception is
     * "Aumentar os limites do painel": a change of it is a new stream at once here too, as its chip says (the movement's pace is kept, [com.reau.app.stream.VideoLoop.Settings.forMovingWallpaper]).
     */
    private val WALLPAPER = setOf(Step.JOYSTICK, Step.STATS_OVERLAY, Step.BUTTON_OVERLAY, Step.DASH_EXTRAS)

    /** [steps] of a running projection: all of them with Android Auto, the ones of [WALLPAPER] with the wallpaper on the dash ([wallpaper]), and [Step.NEW_STREAM] for the raised limits there. */
    fun steps(before: REauSettings, after: REauSettings, wallpaper: Boolean): Set<Step> {
        val all = steps(before, after)
        if (!wallpaper) return all
        val raisedChanged = before.raisedLimitsInUse() != after.raisedLimitsInUse()
        return all intersect if (raisedChanged) WALLPAPER + Step.NEW_STREAM else WALLPAPER
    }

    private fun webChanged(before: REauSettings, after: REauSettings) =
        before.webView != after.webView || before.webTouch != after.webTouch || before.webAudio != after.webAudio

    private fun dashExtrasChanged(before: REauSettings, after: REauSettings) =
        before.dashPhoneStatus != after.dashPhoneStatus || before.dashAlbumArt != after.dashAlbumArt ||
            before.dashWeather != after.dashWeather || before.infoRing != after.infoRing ||
            before.infoRingData != after.infoRingData || before.infoRingCarousel != after.infoRingCarousel ||
            before.infoRingSeconds != after.infoRingSeconds || before.infoRingInPlace != after.infoRingInPlace ||
            before.infoTitle != after.infoTitle ||
            before.maneuverRing != after.maneuverRing || before.volumeCard != after.volumeCard || before.callCard != after.callCard

    /**
     * What a stream to the dash is made with. [frameSize] is the encoder's picture: it is fixed for the whole stream (a change of size needs a
     * new encoder, SPS and PPS and a clean keyframe, never in the middle of one), so a pace with another picture is a new stream like any other.
     */
    private val REauSettings.stream get() = listOf(
        videoPace, fpsCeiling, frameSize, clockSlowPercent, streamBitrateBps, bitrateMode, keyframeSec, strongerVideoInUse(), raisedLimitsInUse(),
    )
}
