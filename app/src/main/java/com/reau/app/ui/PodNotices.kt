package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.pod.PodRoute
import com.reau.app.pod.PodRouteNow
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideo
import com.reau.app.video.PodVideoNow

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
    WarningCard(
        StatusKind.CONNECTING, R.drawable.ic_ms_error, stringResource(R.string.pod_fallback_title), fallbackText(shown), null, null, tag = "pod_fallback_warning",
    )
}

/**
 * The notices over the full screen, at the top of the window, under the bar when it is there, so that Android Auto's own app bar stays in sight (none of them takes a touch from the picture but the card's own button): a position the system does not follow ([disobeyed]), the reserve
 * picture, each closed by the rider, and the route that waits for its distance, which goes away by itself.
 */
@Composable
internal fun BoxScope.PodScreenNotices(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads, disobeyed: Boolean) {
    val plan by PodVideoNow.video.collectAsStateWithLifecycle()
    val route by PodRouteNow.route.collectAsStateWithLifecycle()
    var rotationClosed by remember(disobeyed) { mutableStateOf(false) }
    var fallbackClosed by rememberSaveable { mutableStateOf(false) }
    val room = barRoom(edge, thickness, pads)
    Column(
        Modifier.align(Alignment.TopCenter)
            .padding(pictureGap(edge, room)).padding(GAP).widthIn(max = WIDTH),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (disobeyed && !rotationClosed) Notice(stringResource(R.string.pod_rotation_ignored), "pod_screen_rotation") { rotationClosed = true }
        plan?.takeIf { it.fallback && !fallbackClosed }?.let { Notice(fallbackText(it), "pod_screen_fallback") { fallbackClosed = true } }
        if (route == PodRoute.WAITING_DISTANCE) Notice(stringResource(R.string.headline_pod_waiting), "pod_screen_waiting", null)
    }
}

/** One notice: its words and, when the rider closes it ([onClose]), the button. Without one it takes no touch: a finger on it goes to the picture under it. */
@Composable
private fun Notice(text: String, tag: String, onClose: (() -> Unit)?) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClose != null) Modifier.countsAsTouch() else Modifier).padding(horizontal = 14.dp, vertical = 8.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.Center)
        if (onClose != null) TextButton(onClose, Modifier.testTag("${tag}_close")) { Text(stringResource(R.string.action_understood)) }
    }
}

private val GAP = 12.dp
private val WIDTH = 420.dp
