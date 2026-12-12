package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard

/** The texts of the four first steps, in order; the card of the home screen and the Help page's sheet both read them from here. */
internal val FIRST_STEPS_TEXTS = listOf(R.string.first_steps_1, R.string.first_steps_2, R.string.first_steps_3, R.string.first_steps_4)

/**
 * The four first steps of the Tripper Pod mode, which has no dash: the pod and the Bluetooth are switched on, the PIN the pod shows is typed once (it comes right after Turn on), and Android Auto is the same as
 * ever (its head unit server, which REau dials on the phone itself, and the permissions, the battery and the route). Not the dash's "Connect to device" question, which is the
 * dash's Wi-Fi.
 */
internal val FIRST_STEPS_POD_TEXTS = listOf(R.string.first_steps_pod_1, R.string.first_steps_pod_2, R.string.first_steps_2, R.string.first_steps_4)

/** The steps for the dash, or for the pod side ([PodLook.podSide]). */
internal fun firstStepsTexts(pod: Boolean): List<Int> = if (pod) FIRST_STEPS_POD_TEXTS else FIRST_STEPS_TEXTS

/** Whether the "Watch the video" button is there: the video of the site's install page is the dash's, so the pod side has none. */
internal fun firstStepsVideoShown(pod: Boolean): Boolean = !pod

/**
 * The "First steps" card of the home screen ([com.reau.app.settings.FirstSteps] says when it is there): the four steps, "Watch the video" (the install page of the site, in the
 * app's language; not on the pod side, [firstStepsVideoShown]) and "Dismiss". Tags `first_steps_card`, `first_steps_card_text` (the first step), `first_steps_card_2` to `_4`, `first_steps_video` and `first_steps_dismiss`.
 */
@Composable
internal fun FirstStepsCard(onDismiss: () -> Unit, pod: Boolean = false) {
    val uri = LocalUriHandler.current
    val language = displayLocale().language
    val steps = firstStepsTexts(pod).mapIndexed { i, text -> "${i + 1}. ${stringResource(text)}" }
    WarningCard(
        StatusKind.IDLE, R.drawable.ic_ms_help, stringResource(R.string.first_steps_title), steps.first(),
        CardAction(stringResource(R.string.first_steps_video), "first_steps_video") { runCatching { uri.openUri(HelpLinks.installUrl(language)) } }
            .takeIf { firstStepsVideoShown(pod) },
        CardAction(stringResource(R.string.first_steps_dismiss), "first_steps_dismiss", onDismiss),
        tag = "first_steps_card",
        more = steps.drop(1).mapIndexed { i, text -> text to "first_steps_card_${i + 2}" },
    )
}
