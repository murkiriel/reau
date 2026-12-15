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
import com.reau.app.R
import com.reau.app.service.PodHintStore
import com.reau.app.ui.theme.Grafite
import com.reau.app.video.PodOrientation
import kotlinx.coroutines.delay

/**
 * The tip of the Tripper Pod's full screen (12/2026): Android Auto's keyboard has small keys, and the key with a box and an arrow at its top right opens the phone's own keyboard; the protocol does not say when
 * Android Auto's keyboard opens, so the tip shows for a few seconds in the first [PodHintStore.OPENINGS] openings of the screen. It is a small card of its own size beside the thin bar, at the end of the picture
 * where Android Auto's keyboard is not: nothing else lies over the picture, so a finger anywhere else goes to Android Auto as before, and the picture's own size is never touched (it is not part of [BarLayout]).
 * It goes by itself after [PodHintStore.SHOWN_MS], or on a tap on it (which opens the help on the keyboard's question); "Got it" turns it off for good.
 */
@Composable
internal fun BoxScope.PodKeyboardHint(edge: PodOrientation.BarEdge, thickness: Dp, pads: BarPads) {
    val context = LocalContext.current
    val store = remember { PodHintStore.open(context) }
    // Counted once for this opening of the screen (a turn of the phone that makes the composition again keeps the answer, and so does the tip's own timer's end).
    var show by rememberSaveable { mutableStateOf(store.takeTurn()) }
    var help by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (show) {
            delay(PodHintStore.SHOWN_MS)
            show = false
        }
    }
    if (show) {
        val room = barRoom(edge, thickness, pads) + GAP
        // Beside the bar, at the end of the picture away from Android Auto's keyboard (the keyboard rises from the picture's bottom, in the position the bar is at the top of).
        val place = when (edge) {
            PodOrientation.BarEdge.TOP -> Modifier.align(Alignment.TopCenter).padding(top = room)
            PodOrientation.BarEdge.BOTTOM -> Modifier.align(Alignment.BottomCenter).padding(bottom = room)
            PodOrientation.BarEdge.LEFT -> Modifier.align(Alignment.TopStart).padding(start = room, top = pads.top + GAP)
            PodOrientation.BarEdge.RIGHT -> Modifier.align(Alignment.TopEnd).padding(end = room, top = pads.top + GAP)
        }
        val card = place.widthIn(max = 320.dp).clip(RoundedCornerShape(14.dp)).background(Grafite.copy(alpha = 0.94f))
            .clickable(role = Role.Button) { show = false; help = true }.padding(start = 14.dp, end = 4.dp).testTag("pod_keyboard_hint")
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

private val GAP = 8.dp
private const val INK = 0xFFECE7DDL
