package com.reau.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.goldWord
import com.reau.app.ui.components.textColor
import com.reau.app.ui.theme.REauSpace

/** "Salvar" and "Compartilhar", always in sight; while a video is being made, how far it is and the way to give it up take their place. */
@Composable
internal fun OutBar(ui: TripShareUi, actions: TripShareActions) {
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp)) {
            val small = MaterialTheme.typography.bodySmall
            val soft = MaterialTheme.colorScheme.onSurfaceVariant
            val making = ui.making
            if (making != null) {
                Text(stringResource(R.string.trip_video_making, making), Modifier.testTag("trip_video_making"), style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator({ making / WHOLE }, Modifier.fillMaxWidth())
                val tap = Modifier.heightIn(min = REauSpace.touch).testTag("trip_video_cancel")
                TextButton(actions.onCancel, tap) { Text(stringResource(R.string.action_cancel), color = goldWord()) }
                return@Column
            }
            ui.smaller?.takeIf { ui.kind == TripFile.VIDEO }?.let {
                val said = stringResource(R.string.trip_video_smaller, it)
                Text(said, Modifier.testTag("trip_video_smaller"), style = small, color = StatusKind.CONNECTING.textColor())
            }
            // What the buttons wait for is said; with nothing left to be seen, the page says so above.
            if (!ui.ready && !ui.nothing) Text(stringResource(R.string.headline_preparing), Modifier.testTag("trip_share_busy"), style = small, color = soft)
            OutButtons(ui.kind, ui.ready, actions)
        }
    }
}

/** The two ways out of [file], one over the other where the letters are too large for the longer word beside the other button. */
@Composable
private fun OutButtons(file: TripFile, ready: Boolean, actions: TripShareActions) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (outStacked(maxWidth.value, LocalDensity.current.fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SendButton(file, ready, actions, Modifier.fillMaxWidth())
                SaveButton(file, ready, actions, Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
                SaveButton(file, ready, actions, Modifier.fillMaxHeight().weight(1f))
                SendButton(file, ready, actions, Modifier.fillMaxHeight().weight(SHARE_WIDER))
            }
        }
    }
}

/** Whether the buttons of a bar [widthDp] wide go one over the other, with letters [fontScale] times theirs. */
internal fun outStacked(widthDp: Float, fontScale: Float): Boolean = widthDp < OUT_BESIDE * fontScale

@Composable
private fun SaveButton(file: TripFile, ready: Boolean, actions: TripShareActions, modifier: Modifier) = OutlinedButton(
    { actions.onSave(file) }, modifier.heightIn(min = BUTTON).testTag("${file.tag}_save"), enabled = ready, shape = MaterialTheme.shapes.medium,
    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
) { Text(stringResource(R.string.wallpaper_save), textAlign = TextAlign.Center) }

@Composable
private fun SendButton(file: TripFile, ready: Boolean, actions: TripShareActions, modifier: Modifier) =
    Button({ actions.onSend(file) }, modifier.heightIn(min = BUTTON).testTag("${file.tag}_send"), enabled = ready, shape = MaterialTheme.shapes.medium) {
        MsIcon(R.drawable.ic_ms_share, 20.dp, LocalContentColor.current)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.share_title), textAlign = TextAlign.Center)
    }

/** The narrowest bar, in dp, that has the two buttons side by side with the letters at their own size. */
private const val OUT_BESIDE = 250f

private val BUTTON = 52.dp
private const val SHARE_WIDER = 1.5f
private const val WHOLE = 100f
