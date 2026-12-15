package com.reau.app.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import com.reau.app.data.RideDiagnostics

/**
 * When the microphone permission is asked and what a refusal does, for the assistant's voice switch (`gemini`), the same in the dash mode (Joystick's page) and in the pod mode (the Voice
 * group of the Settings): the screen that holds the switch has no part in it. Pure, so the JVM tests cover it; MainActivity asks Android and saves what [afterRefusal] says.
 */
object MicrophoneAsk {
    /** Whether the change from [before] to [after] must ask for the microphone: the switch went from off to on and the permission is not [granted]. */
    fun needed(before: REauSettings, after: REauSettings, granted: Boolean): Boolean = after.gemini && !before.gemini && !granted

    /** Whether Ligar asks for the microphone: the Tripper Pod is the panel in use and the voice switch is on (see [StartAsks.permissions]). */
    fun podVoiceWanted(settings: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        settings.tripperPodInUse(debugBuild) && settings.gemini

    /**
     * [podVoiceWanted] for Ligar, which reads the settings ([load]) only where the Tripper Pod can be the panel ([PanelChoice.enabled]: a debug build): the dash mode and a release read nothing more
     * than they always did.
     */
    fun podVoiceWantedBy(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, load: () -> REauSettings): Boolean =
        PanelChoice.enabled(debugBuild) && podVoiceWanted(load(), debugBuild)

    /** [needed] with the permission as [context] has it now. */
    fun needed(before: REauSettings, after: REauSettings, context: Context): Boolean =
        needed(before, after, context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)

    /** The settings after Ligar's question about the microphone ([StartAsks.permissions]) was answered: [granted] changes nothing, a refusal puts the switch back off. */
    fun afterStartAnswer(settings: REauSettings, granted: Boolean): REauSettings = if (granted) settings else afterRefusal(settings)

    /** The settings after the rider refused the microphone: the switch goes back off (nothing else changes). */
    fun afterRefusal(settings: REauSettings): REauSettings = settings.copy(gemini = false)

    /** Ligar's question about the microphone was answered: a refusal is saved (the voice off, before the projection reads it) and told in the ride log. True when granted. */
    fun answeredAtStart(store: SettingsStore, granted: Boolean): Boolean {
        store.save(afterStartAnswer(store.load(), granted))
        if (!granted) RideDiagnostics.log("ui", "the microphone permission was refused at Ligar: the assistant's voice stays off")
        return granted
    }
}
