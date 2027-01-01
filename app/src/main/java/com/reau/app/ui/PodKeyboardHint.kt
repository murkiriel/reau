package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.reau.app.R
import com.reau.app.service.PodHintStore
import com.reau.app.ui.theme.Grafite
import com.reau.app.video.PodOrientation
import kotlinx.coroutines.delay

/**
 * The tip of the Tripper Pod's full screen (12/2026): Android Auto's keyboard has small keys, and the key with a box and an arrow at its top right opens the phone's own keyboard; the protocol does not say when
 * Android Auto's keyboard opens, so the tip shows for a few seconds in the first [PodHintStore.OPENINGS] openings of the screen in which it was seen (on screen for [PodHintStore.SEEN_MS] with REau in front, or tapped). It is a small card of its own size beside the thin bar, at the top centre of the picture (where Android Auto's keyboard is not, and away from its gear and clock in the top corners): nothing else lies over the picture, so a finger anywhere else goes to Android Auto as before, and the picture's own size is never touched (it is not part of [BarLayout]).
 * It goes by itself after [PodHintStore.SHOWN_MS], or on a tap on it (which opens the help on the keyboard's question); "Got it" turns it off for good.
 */
@Composable
internal fun BoxScope.PodKeyboardHint(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads, waits: Boolean) {
    val context = LocalContext.current
    val store = remember { PodHintStore.open(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Shown while it has turns left (a read only: nothing is written while composing). A turn of the phone that makes the composition again keeps these answers.
    var show by rememberSaveable { mutableStateOf(!store.over) }
    var counted by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    // The opening counts once, and only when the tip was seen: on screen for [PodHintStore.SEEN_MS] with REau in front (resumed: the phone's screen is on and the rider is in it), or at the tap on it.
    // A screen opened and left at once, or left open behind a screen that went off, spends no turn.
    val seen = {
        if (!counted) {
            counted = true
            store.count()
        }
    }
    // With a notice on the screen ([waits]) the tip is not drawn and neither of its times runs: no turn is spent on it.
    val up = podHintUp(show, waits)
    LaunchedEffect(up, counted) {
        if (up && !counted) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(PodHintStore.SEEN_MS)
            seen()
        }
    }
    LaunchedEffect(up) {
        if (up) {
            delay(PodHintStore.SHOWN_MS)
            show = false
        }
    }
    if (up) {
        val room = barRoom(edge, thickness, pads) + GAP
        // At the top of the picture whatever the edge: Android Auto's keyboard rises from the picture's bottom (with the bar at the bottom too, in the upside-down position), so the top is the end it never covers.
        // At the top edge the tip is under the bar; at the bottom edge it is under the system's top bar, if one shows. With the phone on its side (the bar at the left or the right) it is at the top CENTRE of
        // the picture, not in the corner by the bar: Android Auto puts its settings gear and its clock in the top corners, and a card over them for [PodHintStore.SHOWN_MS] hides what the rider may want.
        // The padding on the bar's side shifts the centred card by half the bar's room, so it sits at the centre of the picture's width, give or take half the system bar's room and the gap.
        val place = when (edge) {
            PodOrientation.BarEdge.TOP -> Modifier.align(Alignment.TopCenter).padding(top = room)
            PodOrientation.BarEdge.BOTTOM -> Modifier.align(Alignment.TopCenter).padding(top = pads.top + GAP)
            PodOrientation.BarEdge.LEFT -> Modifier.align(Alignment.TopCenter).padding(start = room, top = pads.top + GAP)
            PodOrientation.BarEdge.RIGHT -> Modifier.align(Alignment.TopCenter).padding(end = room, top = pads.top + GAP)
        }
        // The margin at each side comes before the width's limit: on a narrow phone (360 dp) the card does not touch the screen's edges;
        // on a wide one the limit is reached first.
        val card = place.padding(horizontal = SIDE_MARGIN).widthIn(max = 320.dp).clip(RoundedCornerShape(14.dp)).background(Grafite.copy(alpha = 0.94f))
            .clickable(role = Role.Button) { seen(); show = false; help = true }.padding(start = 14.dp, end = 4.dp).testTag("pod_keyboard_hint")
        Row(card, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.pod_hint_text), color = Color(INK), fontSize = 13.sp, lineHeight = 17.sp,
                modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp),
            )
            TextButton({ store.turnOff(); show = false }, Modifier.testTag("pod_keyboard_hint_ok")) {
                Text(stringResource(R.string.action_understood), color = Color(INK))
            }
        }
    }
    if (help) HelpSheet(HelpScreenId.AA_SCREEN, pod = true, only = "destination_pod") { help = false }
}

/** Whether the tip is on the screen: it has its turn ([show]) and no notice is up ([waits]). */
internal fun podHintUp(show: Boolean, waits: Boolean): Boolean = show && !waits

private val GAP = 8.dp
private val SIDE_MARGIN = 28.dp
private const val INK = 0xFFECE7DDL
