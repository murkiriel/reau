package com.reau.app.settings

import com.reau.app.data.RideDiagnostics

/**
 * Ligar and the phone permissions of "Atender ligação pelo joystick" (`answerCalls`, on from the factory). With the map on the screen, the joystick's answer, refuse and end keys act only when REau knows a call
 * is there, and that is read from the phone ([com.reau.app.phone.PhoneCalls.state]), which says "no call" without ANSWER_PHONE_CALLS and READ_PHONE_STATE; until now the permissions were asked only when the rider switched
 * the switch on by hand, so a rider with the switch on from the factory had keys that did nothing. Ligar now asks for them with its other questions ([StartAsks.permissions]). The decisions (15/12/2026):
 *  - Only the dash mode asks: the Tripper Pod has no joystick (its settings do not list the switch, [com.reau.app.ui.SettingsSection]) and the card mode shows no Android Auto, so neither reads a call.
 *  - The projection starts whatever the answer (as it always did): nothing here waits for it.
 *  - A refusal puts the switch back off ([afterStartAnswer], as the switch's own question does and as the microphone's at Ligar), so a rider who refused on purpose is not asked at every Ligar; turning the
 *    switch on again asks again. A Ligar that ran with REau off screen asks nothing and changes nothing.
 *  - The phone permissions are left out of the rule that opens the app's page after a refusal with no window ([StartAsks.openAppPageAfter]): the switch is optional and already off by then, so that page would
 *    only send the rider away from a thing they declined.
 * Pure, so the JVM tests cover it; MainActivity asks Android and saves what [afterStartAnswer] says.
 */
object PhoneAsk {
    /** Whether Ligar asks for the phone permissions: the dash mode is the panel in use and the switch is on (the card mode is left out by [StartAsks.permissions]). */
    fun wanted(settings: REauSettings, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean =
        settings.answerCalls && !settings.tripperPodInUse(debugBuild)

    /** [wanted] for Ligar, reading the settings ([load]) only outside the card mode, which never asks. */
    fun wantedBy(card: Boolean, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG, load: () -> REauSettings): Boolean = !card && wanted(load(), debugBuild)

    /** Whether Ligar's window answered the phone permissions ([answers] has them) and gave both: the rider's word, not a reading of Android. Null when they were not asked. */
    fun grantedIn(answers: Map<String, Boolean>): Boolean? = if (StartAsks.PHONE.any { it in answers }) StartAsks.PHONE.all { answers[it] == true } else null

    /** The settings after Ligar's question about the phone was answered: [granted] changes nothing, a refusal puts the switch back off. */
    fun afterStartAnswer(settings: REauSettings, granted: Boolean): REauSettings = if (granted) settings else settings.copy(answerCalls = false)

    /** Ligar's question about the phone was answered ([answers]): a refusal is saved and told in the ride log. True when the settings changed (the screen reads them again). */
    fun answeredAtStart(store: SettingsStore, answers: Map<String, Boolean>): Boolean {
        val granted = grantedIn(answers) ?: return false
        if (granted) return false
        store.save(afterStartAnswer(store.load(), granted))
        RideDiagnostics.log("ui", "the phone permissions were refused at Ligar: answering by the joystick stays off")
        return true
    }

    /** The ride log's line, at the start of a projection: only the state of the permissions and of the switch, nothing about any call. */
    fun line(answerCalls: Boolean, granted: Boolean): String =
        "phone permissions: " + when {
            granted -> "granted"
            answerCalls -> "missing (answer calls on: the joystick cannot answer or end a call)"
            else -> "missing (answer calls off)"
        }
}
