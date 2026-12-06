package com.reau.app.service

/**
 * Where the "Recover the dash's picture" tool ([com.reau.app.dash.PanelRecovery]) shows, and when the service takes its commands: a debug build only, with the
 * projection streaming to the dash. In a release none of these says yes: no button on the screen, no action in the notification, no question, and a command that
 * arrives anyway is ignored. Each takes the build as a parameter (the app's own is the default), so a JVM test asks about a release.
 */
internal object PanelRecoveryUi {
    /** The button on the main screen: the projection running and the dash ready ("Transmitindo"), the same moment the lock button has. */
    fun buttonShown(phase: Phase, dash: DashLink, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        debugBuild && phase == Phase.RUNNING && dash == DashLink.READY

    /** The action in the projection's notification: with the headline "Transmitindo" (the dash ready and the picture going to it), never in the card mode. */
    fun actionShown(headline: Headline, card: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        debugBuild && headline == Headline.STREAMING && !card

    /** Whether this build has the tool at all: a debug build. A release ignores every command of it. */
    fun enabled(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild

    /** Whether the service acts on a command of the tool: a debug build, the projection running. */
    fun commandApplies(phase: Phase, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && phase == Phase.RUNNING
}
