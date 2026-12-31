package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.aa.AaLinkState
import com.reau.app.pod.PodRoute
import com.reau.app.pod.PodRouteNow
import com.reau.app.service.Phase
import com.reau.app.service.PodLink
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionService
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard
import com.reau.app.ui.components.goldWord
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideo
import com.reau.app.video.PodVideoNow
import kotlinx.coroutines.delay

/** What to say of the reserve picture (the plan B, [com.reau.app.service.PodVideoFallback]): what happened and what to do; the advice to turn the phone on its side only where it was chosen upright. The cause is not known. */
@Composable
private fun fallbackText(plan: PodVideo): String {
    val said = stringResource(R.string.pod_fallback_text)
    return if (plan.orientation.landscape) said else said + " " + stringResource(R.string.pod_fallback_turn)
}

/** The main screen's card while the session shows the reserve picture. */
@Composable
internal fun PodFallbackWarning() {
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    val shown = plan?.takeIf { it.fallback } ?: return
    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        WarningCard(
            StatusKind.CONNECTING, R.drawable.ic_ms_error, stringResource(R.string.pod_fallback_title), fallbackText(shown), null, null,
            tag = "pod_fallback_warning",
        )
    }
}

/** Why the full screen has no picture, as the home screen says it: [text], after Android Auto's name when [named] (the words of its link alone do not say whose). */
internal data class PodBlack(val text: Int, val named: Boolean = false)

/** Android Auto has no session in a running Pod mode. It may be a reconnect of seconds: it is said only after [AA_GONE_AFTER_MS] ([podBlack]'s `gone`). */
internal fun podAaAway(p: Projection): Boolean = p.phase == Phase.RUNNING && p.podMode && p.androidAuto != AaLinkState.ACTIVE

/**
 * What to say of a black full screen, or null: Android Auto away for long enough ([gone]), or the home screen's "no picture" ([Projection.podNoVideoAlarm]). Frames that stop coming are no sign:
 * Android Auto sends none while its screen does not change.
 */
internal fun podBlack(p: Projection, gone: Boolean): PodBlack? = when {
    podAaAway(p) && gone && p.repairAlarm -> PodBlack(R.string.headline_android_auto_repair)
    podAaAway(p) && gone -> PodBlack(ScreenText.androidAuto(p.androidAuto), named = true)
    p.podNoVideoAlarm -> PodBlack(R.string.headline_android_auto_no_video)
    else -> null
}

/** [podBlack] now, with the wait of an Android Auto that is away counted here: it starts over each time the session comes back. */
@Composable
private fun rememberPodBlack(p: Projection): PodBlack? {
    val away = podAaAway(p)
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(away) {
        gone = false
        if (away) {
            delay(AA_GONE_AFTER_MS)
            gone = true
        }
    }
    return podBlack(p, gone)
}

/** The one notice over the full screen at a time, in the order of what matters: with room for one, a large font still keeps its button on the screen. */
internal enum class PodNotice { ROTATION, BLACK, FALLBACK, WAITING }

/**
 * Which notice is up: a position the system does not follow ([disobeyed]), then a picture that is gone ([black], which goes away by itself), then the reserve picture ([fallback]), each until the rider closes it, then the route that waits for its distance, which says
 * something only while the Pod is [PodLink.READY] (with it lost or asking for its PIN the Pod is not waiting for a distance) and goes away by itself.
 */
@Suppress("LongParameterList") // the two notices with their closing, the black picture, and the route with the Pod's link
internal fun podNotice(
    disobeyed: Boolean, rotationClosed: Boolean, fallback: Boolean, fallbackClosed: Boolean, route: PodRoute, pod: PodLink, black: Boolean = false,
): PodNotice? = when {
    disobeyed && !rotationClosed -> PodNotice.ROTATION
    black -> PodNotice.BLACK
    fallback && !fallbackClosed -> PodNotice.FALLBACK
    route == PodRoute.WAITING_DISTANCE && pod == PodLink.READY -> PodNotice.WAITING
    else -> null
}

/** A notice as it is drawn: its words, its tag and, when the rider closes it, what closing does. */
internal class PodNoticeShown(val text: String, val tag: String, val close: (() -> Unit)?)

/** The notice up now ([podNotice]), with what the rider closed kept; null with none. */
@Composable
internal fun rememberPodNotice(disobeyed: Boolean): PodNoticeShown? {
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    val route by PodRouteNow.route.collectAsStateWithLifecycle()
    val projection by ProjectionService.projection.collectAsStateWithLifecycle()
    var rotationClosed by remember(disobeyed) { mutableStateOf(false) }
    // Closed for this run only: the full screen may stay open over a Desligar and a new Ligar, whose reserve picture is said again.
    var fallbackClosed by rememberSaveable(projection.podRunAtMs) { mutableStateOf(false) }
    val black = rememberPodBlack(projection)
    return when (podNotice(disobeyed, rotationClosed, plan?.fallback == true, fallbackClosed, route, projection.pod, black != null)) {
        PodNotice.ROTATION -> PodNoticeShown(stringResource(R.string.pod_rotation_ignored), "pod_screen_rotation") { rotationClosed = true }
        PodNotice.BLACK -> black?.let {
            val said = stringResource(it.text)
            PodNoticeShown(if (it.named) "${stringResource(R.string.side_label_android_auto)}: $said" else said, "pod_screen_black", null)
        }
        PodNotice.FALLBACK -> plan?.let { PodNoticeShown(fallbackText(it), "pod_screen_fallback") { fallbackClosed = true } }
        PodNotice.WAITING -> PodNoticeShown(stringResource(R.string.headline_pod_waiting), "pod_screen_waiting", null)
        null -> null
    }
}

/**
 * The notice over the full screen, at the top of the window, under the bar when it is there, so that Android Auto's own app bar stays in sight. Only the closing button takes a touch: a finger
 * anywhere else on the notice goes to the picture under it (no pointer input on the card: no click, no scroll, no [countsAsTouch], which the screen's own box already has). Its words shrink to the room
 * there is (a large font, the phone on its side), so the button is always on the screen.
 */
@Composable
internal fun BoxScope.PodScreenNotices(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads, notice: PodNoticeShown?) {
    if (notice == null) return
    val room = barRoom(edge, thickness, pads)
    Column(
        Modifier.align(Alignment.TopCenter).padding(pictureGap(edge, room)).padding(GAP)
            .widthIn(max = if (edge.vertical) WIDTH_ON_SIDE else WIDTH)
            .clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(horizontal = 14.dp, vertical = 8.dp).testTag(notice.tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val style = MaterialTheme.typography.bodyMedium
        BasicText(
            notice.text, Modifier.weight(1f, fill = false),
            style = style.copy(color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center, lineHeight = 1.3.em),
            overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(minFontSize = SMALLEST, maxFontSize = style.fontSize),
        )
        notice.close?.let { close ->
            TextButton(close, Modifier.testTag("${notice.tag}_close")) { Text(stringResource(R.string.action_understood), color = goldWord()) }
        }
    }
}

/** How long Android Auto has to be away before the full screen says so: longer than the dial after a change of the USB (3 s of settling and the handshake). */
internal const val AA_GONE_AFTER_MS = 6_000L

private val GAP = 12.dp
private val WIDTH = 420.dp
private val WIDTH_ON_SIDE = 560.dp
private val SMALLEST = 8.sp
