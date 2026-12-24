package com.reau.app.ui

import kotlinx.coroutines.delay
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.settings.REauSettings
import com.reau.app.settings.WebAudioMode
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.components.GroupLabel
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.LockedRow
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.color
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauMono
import com.reau.app.web.WebAccess
import com.reau.app.web.WebAddress
import com.reau.app.web.WebSwitch
import java.net.InetAddress

/** The phone's own addresses, read each time the section draws; a test gives a fixed list. */
internal val LocalWebAddresses = staticCompositionLocalOf<() -> List<InetAddress>> { { WebAddress.phoneAddresses() } }

/**
 * The browser section, on the network server's screen: the switch that makes REau serve Android Auto on the local
 * network, the one that lets the browser touch, and, with the server up, the address, the PIN, how many browsers are
 * in and the way to drop them. Spaced as the fit's and the stats' cards (the screen's own constants). Turning the server on while the projection
 * runs or the dash is in use asks first ([WebOnDialog]), since it stops the dash; with [pod] (the pod side) it stops nothing, so it does not ask, and the texts say the pod's.
 * With only the [wallpaper] on the dash there is no Android Auto to show: the switch waits, locked, and says so.
 */
@Composable
@Suppress("LongParameterList") // the section's settings and the four facts of the projection it follows
internal fun WebSection(
    s: REauSettings, projectionOn: Boolean = true, wallpaper: Boolean = false, dashInUse: Boolean = false, pod: Boolean = false, change: (REauSettings) -> Unit,
) {
    // Turning the server on stops the dash: with the projection running (or the dash in use) the rider is asked first, and Cancelar leaves it off.
    var asking by rememberSaveable { mutableStateOf(false) }
    // Review of the plan 34, A4 (26/11/2026): the question belongs to a projection that runs. When it ends with the dialog open, the dialog goes with it (Ligar would write
    // the switch with the projection stopped, where the screen says the server is switched on after Ligar), and what Ligar writes is the settings of that moment, not the
    // copy this composition was made with (a setting changed while the dialog was open would be put back).
    val latest by rememberUpdatedState(s)
    val usable = projectionOn && !wallpaper
    LaunchedEffect(usable) { if (!usable) asking = false }
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(LABEL_GAP)) {
        GroupLabel(null, stringResource(R.string.section_web))
        if (asking) {
            WebOnDialog(
                onCancel = { asking = false },
                onTurnOn = {
                    asking = false
                    change(latest.copy(webView = true))
                },
            )
        }
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)) {
            if (usable && pod) {
                // The pod mode has no dash for the server to stop: no question, and the words are the pod's.
                SettingSwitch(
                    R.string.web_view_title, R.string.web_view_sub_pod, R.string.web_view_long_pod, s.webView, "web_view",
                ) { change(s.copy(webView = it)) }
            } else if (usable) {
                SettingSwitch(R.string.web_view_title, R.string.web_view_sub, R.string.web_view_long, s.webView, "web_view") {
                    if (WebSwitch.needsConfirmation(it, projectionOn, dashInUse)) asking = true else change(s.copy(webView = it))
                }
            } else {
                // The server is switched on after Ligar, never before (the switch is off at each start).
                LockedRow(
                    stringResource(R.string.web_view_title),
                    stringResource(if (projectionOn) R.string.server_network_off else R.string.web_view_wait_value), "web_view",
                    stringResource(if (projectionOn) R.string.web_view_wallpaper_sub else R.string.web_view_wait_sub),
                    Info(stringResource(R.string.web_view_title), stringResource(if (pod) R.string.web_view_long_pod else R.string.web_view_long)),
                )
            }
            // Under the switch, on or off and while it waits for Ligar: it is to be read before the server is switched on.
            WebNetworkNotice()
            if (s.webView) {
                HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                // The touch switch stays as the rider left it from one run to the next in both modes (only the server's own switch goes off at each start): the pod's words say it.
                SettingSwitch(
                    R.string.web_touch_title, if (pod) R.string.web_touch_sub_pod else R.string.web_touch_sub, R.string.web_touch_long, s.webTouch, "web_touch",
                ) { change(s.copy(webTouch = it)) }
                HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
                WebAccessBlock()
            }
        }
    }
}

/**
 * The rule for the network server, said next to the switch that starts it: the server is plain HTTP, so the PIN, the picture and the touches
 * go in the clear, and anyone on the network can read the PIN. Only on a network of the rider's own (home, the phone's own hotspot), never
 * on a public or someone else's Wi-Fi. Text only: what the server does does not change.
 */
@Composable
private fun WebNetworkNotice() {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp).semantics(mergeDescendants = true) {}.testTag("web_network_notice"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MsIcon(R.drawable.ic_ms_error, 18.dp, StatusKind.CONNECTING.color())
        Text(stringResource(R.string.web_network_notice), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}

/**
 * Where Android Auto's sound goes (a section of its own on the server screen): on the phone only (as always), in the
 * browser only, or in both. Always there: with the sinks announced REau plays the phone's sound itself, browser switch
 * on or not, and a mode left on Navegador or Os dois must be seen to be changed back.
 */
@Composable
internal fun AudioSection(s: REauSettings, change: (REauSettings) -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(verticalArrangement = Arrangement.spacedBy(LABEL_GAP)) {
        GroupLabel(null, stringResource(R.string.server_group_sound))
        Column(Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, hairline(0.18f), shape)) {
            WebAudioChoice(s, change)
        }
    }
}

@Composable
private fun WebAudioChoice(s: REauSettings, change: (REauSettings) -> Unit) {
    val modes = WebAudioMode.entries
    SegmentedRow(
        stringResource(R.string.web_audio_title),
        listOf(
            stringResource(R.string.web_audio_phone) to "web_audio_phone",
            stringResource(R.string.web_audio_browser) to "web_audio_browser",
            stringResource(R.string.web_audio_both) to "web_audio_both",
        ),
        modes.indexOf(s.webAudio), { change(s.copy(webAudio = modes[it])) },
        info = Info(stringResource(R.string.web_audio_title), stringResource(R.string.web_audio_long)),
        tag = "web_audio",
    )
}

/** The warning, then the PIN and the address (or why there is none yet), the count and the way to drop the browsers. */
@Composable
private fun WebAccessBlock() {
    val access by WebAccess.state.collectAsStateWithLifecycle()
    val addresses = LocalWebAddresses.current
    val networkTick = rememberNetworkTick()
    Column(Modifier.fillMaxWidth().padding(CARD_PADDING).testTag("web_access"), verticalArrangement = Arrangement.spacedBy(CARD_GAP)) {
        Text(
            stringResource(R.string.web_warning), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("web_warning"),
        )
        val now = access
        if (now == null) {
            Text(stringResource(R.string.web_waiting), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("web_waiting"))
        } else {
            PinRow(now.pin)
            val urls = remember(now.port, now.viewers, networkTick) { WebAddress.urls(addresses(), now.port) }
            if (urls.isEmpty()) {
                Text(stringResource(R.string.web_no_address), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("web_no_address"))
            }
            urls.forEachIndexed { i, url -> AddressRow(url, "web_address_$i") }
            Text(
                stringResource(WebAddress.viewersText(now.viewers), now.viewers), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("web_viewers"),
            )
            if (now.viewers > 0) GhostButton(R.drawable.ic_ms_block, stringResource(R.string.web_kick_all), "web_kick", { WebAccess.kickAll() })
        }
    }
}

/** The PIN the browser asks for, big and in mono, so it is read and typed at a glance. */
@Composable
private fun PinRow(pin: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(R.string.web_pin_label), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            pin, style = REauMono.copy(fontSize = 28.sp, fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag("web_pin"),
        )
    }
}

/** How long the copy button says "Copied". */
private const val COPIED_SHOWN_MS = 2_000L

/** One address in mono, selectable, with the button that copies it (the button says so for a moment). */
@Composable
private fun AddressRow(url: String, tag: String) {
    val context = LocalContext.current
    var copied by remember(url) { mutableStateOf(false) }
    // "Copied" for a moment, as the words above say: it stayed for good.
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_SHOWN_MS)
            copied = false
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer(Modifier.weight(1f)) {
            Text(url, style = REauMono.copy(fontSize = 12.sp), color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag(tag))
        }
        GhostButton(
            R.drawable.ic_ms_content_copy, stringResource(if (copied) R.string.web_copied else R.string.web_copy), "${tag}_copy",
            {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("REau", url))
                copied = true
            },
        )
    }
}
