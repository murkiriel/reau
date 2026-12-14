package com.reau.app.settings

/**
 * When the microphone permission is asked and what a refusal does, for the assistant's voice switch (`gemini`), the same in the dash mode (Joystick's page) and in the pod mode (the Voice
 * group of the Settings): the screen that holds the switch has no part in it. Pure, so the JVM tests cover it; MainActivity asks Android and saves what [afterRefusal] says.
 */
object MicrophoneAsk {
    /** Whether the change from [before] to [after] must ask for the microphone: the switch went from off to on and the permission is not [granted]. */
    fun needed(before: REauSettings, after: REauSettings, granted: Boolean): Boolean = after.gemini && !before.gemini && !granted

    /** The settings after the rider refused the microphone: the switch goes back off (nothing else changes). */
    fun afterRefusal(settings: REauSettings): REauSettings = settings.copy(gemini = false)
}
