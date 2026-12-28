package com.reau.app.devtools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color as Argb
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.reau.app.R
import com.reau.app.ui.LocalUserTouch
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.countsAsTouch
import com.reau.app.video.FpsCardMirror
import com.reau.app.video.FpsTestCard
import com.reau.app.video.FpsTestCardInk

/**
 * The phone's counter of the FPS test card (the debug build only; `src/release` has an empty one): the same card the dash is being sent, drawn by the same code ([FpsTestCardInk]) with the
 * number of the frame the encoder was last handed ([FpsCardMirror]), for a film of the dash and the phone side by side.
 */
@Composable
fun FpsCounterRow(onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostButton(R.drawable.ic_ms_tune, stringResource(R.string.fps_counter_open), "fps_counter_open", onOpen)
        Text(stringResource(R.string.fps_counter_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun FpsCounterDialog(onClose: () -> Unit) {
    var live by remember { mutableStateOf(false) }
    var sooner by remember { mutableStateOf<Boolean?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Filming takes no touches, so the counter says the rider is there every few seconds ([FpsCounterView]): the idle lock does not come over it.
        val touch by rememberUpdatedState(LocalUserTouch.current)
        Column(
            Modifier.fillMaxSize().countsAsTouch().background(Color.Black).systemBarsPadding().padding(8.dp).testTag("fps_counter"),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AndroidView(
                factory = { context ->
                    FpsCounterView(context, onBeat = { touch() }) { running, trial ->
                        live = running
                        sooner = trial
                    }
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            if (!live) CounterLine(stringResource(R.string.fps_counter_waiting), "fps_counter_waiting")
            CounterLine(
                stringResource(
                    when (sooner) {
                        true -> R.string.fps_counter_sooner_on
                        false -> R.string.fps_counter_sooner_off
                        null -> R.string.fps_counter_sooner_none
                    },
                ),
                "fps_counter_sooner",
            )
            GhostButton(R.drawable.ic_ms_tune, stringResource(R.string.fps_counter_close), "fps_counter_close", onClose)
        }
    }
}

@Composable
private fun CounterLine(text: String, tag: String) {
    Text(text, Modifier.testTag(tag), color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
}

/**
 * The card on the phone. It looks at the mirror once a screen frame and draws only when the number changed; with no number of a running video it is black. While it is on a window the
 * screen stays on and the video publishes; taken off, both end. [onState] is told whether a number is shown and the trial of the video running.
 */
@SuppressLint("ViewConstructor")
internal class FpsCounterView(
    context: Context,
    private val onBeat: () -> Unit,
    private val onState: (live: Boolean, sooner: Boolean?) -> Unit,
) : View(context) {
    private val mirror = FpsCardMirror.shared
    private val ink = FpsTestCardInk()
    private val watch = FpsCardMirror.Watch()
    private val card = Rect()
    private var value = FpsCardMirror.NONE
    private var sooner: Boolean? = null
    private var beatAtMs = 0L

    private val look = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val seen = watch.look(mirror.shown, now)
            val trial = mirror.pictureSooner
            if (seen != value || trial != sooner) {
                value = seen
                sooner = trial
                invalidate()
                onState(seen != FpsCardMirror.NONE, trial)
            }
            if (now - beatAtMs >= BEAT_MS) {
                beatAtMs = now
                onBeat()
            }
            postOnAnimation(this)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        keepScreenOn = true
        mirror.open()
        postOnAnimation(look)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(look)
        mirror.close()
        keepScreenOn = false
        value = FpsCardMirror.NONE
        ink.release()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Argb.BLACK)
        if (value == FpsCardMirror.NONE || width == 0 || height == 0) return
        // The dash's frame shape, as big as the view takes, centred.
        val w = minOf(width, height * CARD_W / CARD_H).coerceAtLeast(1)
        val h = (w * CARD_H / CARD_W).coerceAtLeast(1)
        card.set((width - w) / 2, (height - h) / 2, (width - w) / 2 + w, (height - h) / 2 + h)
        val cells = FpsTestCard.cells(FpsCardMirror.frameOf(value), FpsCardMirror.rateOf(value))
        canvas.drawBitmap(ink.draw(cells, w, h), null, card, null)
    }

    private companion object {
        const val CARD_W = 526
        const val CARD_H = 300
        const val BEAT_MS = 5_000L
    }
}
