package com.reau.app.devtools

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.data.RideDiagnostics
import com.reau.app.devtools.FaultInjection.Fault
import com.reau.app.service.DashLink
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.ProjectionNotification
import com.reau.app.service.ProjectionService
import com.reau.app.service.RiderVoice
import com.reau.app.service.VoiceCue
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.RowAction

/**
 * Debug builds only: the rows at the end of Ajustes → Depuração that fire each warning of the app, to check its sound, its vibration and its
 * channel on the phone, and that arm the faults of [FaultInjection]. The release build has a [DebugTriggers] with no row (`src/release`), and
 * nothing here is in it. The texts are in `src/debug/res` (in every language of the app), so a release does not carry them; the rows are in four groups: test the
 * warnings, simulate failures, test the dash arrows, fake the phone's brand (the choice, and the card shown again). In the pod mode the groups have the Pod's own cases (the Pod lost, its PIN
 * refused, no PIN typed, no Pod found, [PodCase]) and the Pod's arrow test replaces the dash's ([PodArrowTrial]).
 */
@Suppress("TooManyFunctions") // the lists of each mode, the rows and their availability rules: each is small and they are read together
object DebugTriggers {
    /** The temperature the "phone hot" notice is fired with: above the 44 degrees that sets it off by itself. */
    internal const val HOT_TEMP_C = 45

    /** The notice fired by each action of the first row; the log says which, so a check on the phone can be matched to it. */
    internal fun firedLine(what: String) = "debug trigger fired: $what (debug build only)"

    /**
     * The Pod's cases, the same in "Test the warnings" (the notice of the case, in the alerts channel) and in "Simulate failures" ([PodFaultInjection], the state the machine is told): [tag] is the
     * end of the buttons' tags, [fireName] the name [fire] takes, and the words of the notice are the app's own for that state (the Pod lost, and what the screen's line says for each way of giving up).
     */
    internal enum class PodCase(val tag: String, val fireName: String, val title: Int, val text: Int, val label: Int, val fault: PodFaultInjection.Case) {
        LOST(
            "pod_lost", "pod lost", R.string.notif_title_pod_lost, R.string.notif_text_pod_lost, R.string.debug_pod_lost, PodFaultInjection.Case.LOST,
        ),
        PIN_REFUSED(
            "pod_pin_refused", "pod pin refused", R.string.notif_title_pod_gave_up, R.string.sub_pod_pin_refused, R.string.debug_pod_pin_refused,
            PodFaultInjection.Case.PIN_REFUSED,
        ),
        PIN_TIMEOUT(
            "pod_pin_timeout", "pod pin timeout", R.string.notif_title_pod_gave_up, R.string.sub_pod_pin_timeout, R.string.debug_pod_pin_timeout,
            PodFaultInjection.Case.PIN_TIMEOUT,
        ),
        NOT_FOUND(
            "pod_not_found", "pod not found", R.string.notif_title_pod_gave_up, R.string.sub_pod_not_found, R.string.debug_pod_not_found,
            PodFaultInjection.Case.NOT_FOUND,
        ),
    }

    /**
     * The buttons of "Test the warnings" for the mode where the pod side is [pod] (the owner's decision of 11/12/2026: the ones that are only the dash's are not drawn in the pod mode),
     * by tag, in order: the dash mode has the four it always had; the pod mode has the Pod's four cases ([PodCase]), "phone hot" and the alerts channel (the dash being stuck or gone is the dash's).
     */
    internal fun warningTags(pod: Boolean): List<String> =
        if (pod) PodCase.entries.map { "debug_fire_${it.tag}" } + listOf("debug_fire_phone_hot", "debug_alert_channel")
        else listOf("debug_fire_dash_stuck", "debug_fire_phone_hot", "debug_fire_no_dash", "debug_alert_channel")

    /** The buttons of "Simulate failures", by tag, in order: Android Auto's two in both modes (the Pod's full screen runs as the dash's picture does), and the Pod's four cases in the pod mode only. */
    internal fun faultTags(pod: Boolean): List<String> =
        listOf("debug_fault_decoder", "debug_fault_focus") + if (pod) PodCase.entries.map { "debug_fault_${it.tag}" } else emptyList()

    /** Whether the dash arrows' test is drawn: in the dash mode only (it sends arrows to the dash's maneuver bubble; the pod has its own, [podArrowTestShown]). */
    internal fun arrowTestShown(pod: Boolean): Boolean = !pod

    /** Whether the Pod's arrow test is drawn: in the pod mode only. */
    internal fun podArrowTestShown(pod: Boolean): Boolean = pod

    /**
     * The rows of the tools, for the mode where the pod side is [pod] ([com.reau.app.ui.PodLook.podSide]): the dash mode has every row it always had; the pod mode has the warnings of [warningTags],
     * the failures of [faultTags] and the Pod's arrow test instead of the dash's ([arrowTestShown], [podArrowTestShown]). The two failures of Android Auto (the video decoder that stalls and the keyframe
     * asked by the focus cycle) are in both: the pod's full screen runs the same picture ([com.reau.app.aa.AaVideoSink], [com.reau.app.aa.AapTransport]).
     */
    @Composable
    fun rows(pod: Boolean = false): List<@Composable () -> Unit> {
        val context = LocalContext.current
        val faultLines = listOf(R.string.debug_fault_sub, R.string.debug_fault_decoder_what, R.string.debug_fault_keyframe_what)
            .plus(if (pod) listOf(R.string.debug_fault_pod_what) else emptyList())
            .map { stringResource(it) }.joinToString("\n")
        return listOfNotNull<@Composable () -> Unit>(
            {
                val buttons = warningTags(pod).map { tag ->
                    when (tag) {
                        "debug_fire_dash_stuck" -> button(R.string.debug_warn_dash_stuck, tag) { fire(context, "dash stuck") }
                        "debug_fire_phone_hot" -> button(R.string.debug_warn_phone_hot, tag) { fire(context, "phone hot") }
                        "debug_fire_no_dash" -> button(R.string.debug_warn_no_dash, tag) { fire(context, "no dash stop") }
                        "debug_alert_channel" -> button(R.string.debug_warn_channel, tag) { openAlertChannel(context) }
                        else -> PodCase.entries.first { "debug_fire_${it.tag}" == tag }.let { case ->
                            button(case.label, tag) { fire(context, case.fireName) }
                        }
                    }
                }
                val sub = stringResource(if (pod) R.string.debug_warn_pod_sub else R.string.debug_warn_sub)
                ActionsRow(stringResource(R.string.debug_warn_title), buttons, sub = sub, tag = "debug_fire")
            },
            {
                val buttons = faultTags(pod).map { tag ->
                    when (tag) {
                        "debug_fault_decoder" -> button(R.string.debug_fault_decoder, tag) { arm(Fault.DECODER_STALL) }
                        "debug_fault_focus" -> button(R.string.debug_fault_keyframe, tag) { arm(Fault.FOCUS_CYCLE) }
                        else -> PodCase.entries.first { "debug_fault_${it.tag}" == tag }.let { case ->
                            button(case.label, tag) { PodFaultInjection.arm(case.fault) }
                        }
                    }
                }
                // The group's line, then what each button does (the resources say it in the language of the app).
                ActionsRow(stringResource(R.string.debug_fault_title), buttons, sub = faultLines, tag = "debug_fault")
            },
            if (arrowTestShown(pod)) { { ArrowTestRow() } } else null,
            if (podArrowTestShown(pod)) { { PodArrowTestRow() } } else null,
            { BrandFakeRows.ChoiceRow() },
            { BrandFakeRows.CardAgainRow() },
        )
    }

    /** A button of these rows: its text from the debug resources, the tools' icon. */
    @Composable
    private fun button(@androidx.annotation.StringRes text: Int, tag: String, onClick: () -> Unit) =
        RowAction(stringResource(text), tag, R.drawable.ic_ms_construction, onClick = onClick)

    /** Whether the arrow test may run: a projection running with the dash connected. */
    internal fun arrowTestAvailable(phase: Phase, dash: DashLink): Boolean = phase == Phase.RUNNING && dash == DashLink.READY

    /** Whether the Pod's arrow test may run: a projection running in the pod mode with the Pod ready (the link is up and Android Auto's session is open to take the guidance's place). */
    internal fun podArrowTestAvailable(phase: Phase, podMode: Boolean, pod: PodLink): Boolean = phase == Phase.RUNNING && podMode && pod == PodLink.READY

    /**
     * The arrow test: with the dash connected, Previous and Next send the arrows of the test sequence, one at a time, to the maneuver bubble; the byte
     * and its expected name are written here for whoever photographs the panel; Stop (or leaving this screen, or the dash going) gives the real arrow back.
     * Without the dash connected the row exists as a line of text and nothing to press.
     */
    @Composable
    private fun ArrowTestRow() {
        val projection by ProjectionService.projection.collectAsState()
        val sent by ArrowTrial.now.collectAsState()
        val available = arrowTestAvailable(projection.phase, projection.dash)
        DisposableEffect(Unit) { onDispose { ArrowTrial.stop() } }
        LaunchedEffect(available) { if (!available) ArrowTrial.stop() }
        if (!available) {
            ActionsRow(stringResource(R.string.debug_arrow_title), emptyList(), sub = stringResource(R.string.debug_arrow_sub_off), tag = "debug_arrow_off")
            return
        }
        val words = ArrowTrial.LabelWords(stringResource(R.string.debug_arrow_hidden), stringResource(R.string.debug_arrow_unnamed))
        val language = LocalConfiguration.current.locales[0].language
        ActionsRow(
            stringResource(R.string.debug_arrow_title), listOf(
                button(R.string.debug_arrow_previous, "debug_arrow_previous") { ArrowTrial.previous() },
                button(R.string.debug_arrow_next, "debug_arrow_next") { ArrowTrial.next() },
                button(R.string.debug_arrow_stop, "debug_arrow_stop") { ArrowTrial.stop() },
            ),
            sub = sent?.let { stringResource(R.string.debug_arrow_sending, ArrowTrial.label(it, language, words)) }
                ?: stringResource(R.string.debug_arrow_sub_idle),
            tag = "debug_arrow",
        )
    }

    /**
     * The Pod's arrow test: with the Pod ready, Previous and Next send the steps of [PodArrowTrial] one at a time, by the path Android Auto's own arrows take to the Pod, with the icon byte, its
     * expected name and the distance written here for whoever photographs the Pod; Stop (or leaving this screen, or the Pod going) gives the real guidance back. Without the Pod ready the row
     * is a line of text and nothing to press.
     */
    @Composable
    private fun PodArrowTestRow() {
        val projection by ProjectionService.projection.collectAsState()
        val sent by PodArrowTrial.now.collectAsState()
        val available = podArrowTestAvailable(projection.phase, projection.podMode, projection.pod)
        DisposableEffect(Unit) { onDispose { PodArrowTrial.stop() } }
        LaunchedEffect(available) { if (!available) PodArrowTrial.stop() }
        if (!available) {
            ActionsRow(
                stringResource(R.string.debug_pod_arrow_title), emptyList(),
                sub = stringResource(R.string.debug_pod_arrow_sub_off), tag = "debug_pod_arrow_off",
            )
            return
        }
        val words = ArrowTrial.LabelWords(stringResource(R.string.debug_arrow_hidden), stringResource(R.string.debug_arrow_unnamed))
        val language = LocalConfiguration.current.locales[0].language
        ActionsRow(
            stringResource(R.string.debug_pod_arrow_title), listOf(
                button(R.string.debug_arrow_previous, "debug_pod_arrow_previous") { PodArrowTrial.previous() },
                button(R.string.debug_arrow_next, "debug_pod_arrow_next") { PodArrowTrial.next() },
                button(R.string.debug_arrow_stop, "debug_pod_arrow_stop") { PodArrowTrial.stop() },
            ),
            sub = sent?.let { stringResource(R.string.debug_arrow_sending, PodArrowTrial.label(it, language, words)) }
                ?: stringResource(R.string.debug_pod_arrow_sub_idle),
            tag = "debug_pod_arrow",
        )
    }

    private fun arm(fault: Fault) = FaultInjection.arm(fault)

    /** The real notices [fire] posts (the Pod's four cases are one); a JVM test puts its own in their place, since posting one needs a phone. */
    internal interface Notices {
        fun dashStuck(context: Context)
        fun phoneHot(context: Context, tempC: Int)
        fun stoppedNoDash(context: Context, minutes: Int)

        /** The notice of one of the Pod's cases, in the alerts channel. */
        fun podCase(context: Context, case: PodCase)
    }

    private object RealNotices : Notices {
        override fun dashStuck(context: Context) = ProjectionNotification.showDashStuck(context)
        override fun phoneHot(context: Context, tempC: Int) = ProjectionNotification.showPhoneHot(context, tempC)
        override fun stoppedNoDash(context: Context, minutes: Int) = ProjectionNotification.showStoppedNoDash(context, minutes)

        override fun podCase(context: Context, case: PodCase) {
            ProjectionNotification.showAlert(context, ID_POD_CASE, case.title, case.text)
            // The Pod lost is also a phrase of the voice, said as it would be (only with the spoken alerts on and a projection running).
            if (case == PodCase.LOST) RiderVoice.speak(VoiceCue.POD_LOST)
        }
    }

    /** The id of the notice of the Pod's cases: after the app's own (5301 to 5311), one for all four, the last pressed replacing the one before. */
    private const val ID_POD_CASE = 5390

    /** Posts the notice named [what] (through [notices]); false for a name that is none of them, which posts nothing and writes no line. */
    internal fun fire(context: Context, what: String, notices: Notices = RealNotices): Boolean {
        when (what) {
            "dash stuck" -> notices.dashStuck(context)
            "phone hot" -> notices.phoneHot(context, HOT_TEMP_C)
            "no dash stop" -> notices.stoppedNoDash(context, 1)
            else -> notices.podCase(context, PodCase.entries.firstOrNull { it.fireName == what } ?: return false)
        }
        RideDiagnostics.log("debug", firedLine(what))
        return true
    }

    private fun openAlertChannel(context: Context) {
        ProjectionNotification.createAlertChannel(context)
        val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, ProjectionNotification.ALERT_CHANNEL_ID)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { RideDiagnostics.log("debug", "the alert channel's page did not open: ${it.javaClass.simpleName}") }
    }
}
