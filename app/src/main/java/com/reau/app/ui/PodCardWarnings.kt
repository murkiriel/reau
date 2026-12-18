package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.reau.app.R
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard

// The cards of the main screen that have the pod side's words ([PodCardsLook]), apart from the others in MainParts.kt (that file is at the most functions detekt allows).

/** The battery saver card: the dash mode's words, or the pod side's ([pod], [PodCardsLook.batterySaver]); its button opens Android's battery saver. */
@Composable
internal fun BatterySaverWarning(pod: Boolean, onOpenBatterySaver: () -> Unit) {
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_battery_alert, stringResource(R.string.warn_battery_saver_title),
        stringResource(PodCardsLook.batterySaver(pod)),
        null, CardAction(stringResource(R.string.action_battery_saver), "open_battery_saver", onOpenBatterySaver),
        tag = "battery_saver",
    )
}

/** The card for Android's Location switch off: the dash mode's words, or the pod side's, which know the Android of the phone ([PodCardsLook.location]). */
@Composable
internal fun LocationWarning(pod: Boolean) {
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_error, stringResource(R.string.warn_location_title),
        stringResource(PodCardsLook.location(pod, android.os.Build.VERSION.SDK_INT)), null, null, tag = "location_warning",
    )
}

/** The pod side's "Android Auto has no picture" ([Projection.podNoVideoAlarm][com.reau.app.service.Projection.podNoVideoAlarm]): it names the Android Auto screen, not the dash, and says the Pod goes on by its arrows. */
@Composable
internal fun PodNoVideoWarning() {
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_error, stringResource(R.string.warn_no_video_title),
        stringResource(R.string.aa_no_video_warning_pod), null, null, tag = "pod_no_video_warning",
    )
}

/** The pod side's card for the nearby devices permission not given: what to allow, and the button that asks for it (or opens the app's page in Android once Android asks no more). */
@Composable
internal fun PodPermissionWarning(onAllow: () -> Unit) {
    WarningCard(
        StatusKind.ERROR, R.drawable.ic_ms_error, stringResource(R.string.warn_pod_permission_title), stringResource(R.string.pod_permission_warning),
        null, CardAction(stringResource(R.string.action_pod_permission), "allow_pod_permission", onAllow), tag = "pod_permission_warning",
    )
}
