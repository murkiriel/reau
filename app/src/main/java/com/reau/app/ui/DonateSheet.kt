package com.reau.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.components.GoldButton
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.REauSheet
import com.reau.app.ui.components.RoundIcon
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.accentTint
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.REauMono
import kotlinx.coroutines.delay

/** One module of the QR drawable is this many dp: 37 modules (33 and a margin of 2 on each side) make 185 dp, which a scanner reads at arm's length. */
private const val QR_MODULE_DP = 5
private const val QR_MODULES = 37

/**
 * The donation heart in the main screen's bar, at its start: a full coral heart alone, 24 dp as the bar's other icons (the touch area is 48), which opens the
 * [DonateSheet]. The same sheet also opens by itself from time to time as the app is opened ([DonatePrompt]): it is taken up here ([DonateAutoOpen.raised]), so it stays open over a turn of the
 * phone as the heart's does, and the heart does not count for it. The heart beats softly ([HeartPulse]: a double beat of 0.6 s and a rest of 2 s), drawn in the layer and so with no recomposition and no change of layout, and also where
 * Android's animations are off, except while [beating] is false: something is over the main screen, which is composed but not seen (the lock mode's dark screen), and
 * a beat there would ask for frames all the ride with the phone in a pocket. Tags `open_donate` and, open, `donate_sheet`. It is in every build and in both modes (the dash's and the Tripper Pod's, whose friend is told of the Pod: [pod]), since it is in the main screen.
 */
@Composable
fun DonateAction(beating: Boolean = true, pod: Boolean = false) {
    var open by rememberSaveable { mutableStateOf(false) }
    val beat = rememberHeartScale(beating)
    val raised = DonateAutoOpen.raised.value
    LaunchedEffect(raised) {
        if (raised) {
            open = true
            DonateAutoOpen.raised.value = false
        }
    }
    IconButton({ open = true }, Modifier.size(48.dp).testTag("open_donate")) {
        // Only the heart, at the size of the bar's other icons (the lightbulb and the "?" are 24 dp in a 48 dp button too).
        Icon(
            painterResource(R.drawable.ic_donate_heart), stringResource(R.string.donate_title),
            Modifier.size(24.dp).graphicsLayer { scaleX = beat(); scaleY = beat() }, tint = Color.Unspecified,
        )
    }
    if (open) DonateSheet(onDismiss = { open = false }, share = if (pod) Donation::sharePod else Donation::share)
}

/**
 * The sheet that rises over the main screen: "Apoie o REau" with the heart, a few words, and two ways, in this order: Bitcoin (tag `donate_bitcoin`) and Ko-fi
 * (`donate_kofi`). Ko-fi opens [Donation.KOFI_URL] in the browser. Bitcoin shows, in the sheet itself, the QR code (`donate_qr`), the address in groups of four (`donate_address`),
 * "Copiar" (`donate_copy`), "Carteira" (`donate_wallet`, the wallet link) and, to go back, `donate_back`; `donate_hint` is the line about checking the address. No way
 * is marked as the preferred one. Under them, a row that is not a way to give, "Tell a friend" (`donate_share`): Android's share window with a picture, a message about REau and the
 * site's and Instagram's addresses ([FriendShare]), the picture in the colours of the app's theme; it counts nothing for the sheet's opening by itself ([DonatePrompt]). The system's Back leaves the Bitcoin way for the two ways (`BackHandler`), and closes the sheet from the two ways. [wallet], [copy], [notify] and [share] are what the buttons do (what a test puts in their place): [wallet] says whether a wallet opened,
 * [copy] returns the notice to show ([Donation.noticeAfterCopy]).
 */
@Composable
fun DonateSheet(
    onDismiss: () -> Unit,
    wallet: (Context) -> Boolean = Donation::openWallet,
    copy: (Context) -> Int? = Donation::copyAddress,
    notify: (Context, Int) -> Unit = Donation::say,
    share: (Context, Boolean, FriendTap) -> Unit = Donation::share,
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val friend = rememberFriend(share)
    var bitcoin by rememberSaveable { mutableStateOf(false) }
    REauSheet(onDismiss, "donate_sheet") {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 40.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (bitcoin) {
                // The system's Back (the gesture or the button) goes back to the two ways, as "Outras formas" does; on the first page it closes the sheet. The handler is only
                // in the composition while the Bitcoin way is shown, so it is registered after the sheet's own and takes the Back first.
                BackHandler { bitcoin = false }
                BitcoinWay(
                    onBack = { bitcoin = false },
                    onCopy = { copy(context)?.let { notify(context, it) } },
                    onWallet = { if (!wallet(context)) notify(context, R.string.donate_no_wallet) },
                )
            } else {
                Title()
                Text(
                    stringResource(R.string.donate_intro), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp), modifier = Modifier.testTag("donate_intro"),
                )
                for (way in Donation.ORDER) when (way) {
                    Donation.Way.BITCOIN -> WayRow(
                        "donate_bitcoin", R.drawable.ic_donate_bitcoin, stringResource(R.string.donate_bitcoin), stringResource(R.string.donate_bitcoin_sub),
                        R.drawable.ic_ms_chevron_right, true,
                    ) { bitcoin = true }
                    Donation.Way.KOFI -> WayRow(
                        "donate_kofi", R.drawable.ic_donate_kofi, stringResource(R.string.donate_kofi), stringResource(R.string.donate_kofi_sub),
                        R.drawable.ic_ms_open_in_new, false,
                    ) { runCatching { uri.openUri(Donation.KOFI_URL) } }
                }
                WayRow(
                    "donate_share", R.drawable.ic_ms_share, stringResource(R.string.donate_share), stringResource(R.string.donate_share_sub),
                    R.drawable.ic_ms_chevron_right, false, disc = true, busy = friend.waiting, onClick = friend.tell,
                )
            }
        }
    }
}

/**
 * The heart's scale as a function, read in the icon's layer (the draw step): each frame of the beat redraws the heart and recomposes nothing. The loop lives in the composition of the
 * bar: it leaves with it, and while the window is stopped (the app is not on the screen) the frames do not come, so nothing runs.
 */
@Composable
internal fun rememberHeartScale(beating: Boolean): () -> Float {
    val scale = remember { mutableFloatStateOf(1f) }
    // Keyed by [beating]: when something covers the screen the loop is cancelled (no frame is asked), the heart stands at 1, and it starts again when the cover goes.
    LaunchedEffect(beating) {
        if (beating) HeartPulse.run({ scale.floatValue = it }, ::nextFrameMs, { delay(it) }) else scale.floatValue = 1f
    }
    return remember { { scale.floatValue } }
}

/** The sheet's title: the coral heart and "Apoie o REau". */
@Composable
private fun Title() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.ic_donate_heart), null, Modifier.size(24.dp))
        Text(
            stringResource(R.string.donate_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }.testTag("donate_title"),
        )
    }
}

/**
 * One way to give: the [badge], its [name] and the line under it, and an arrow at the end ([trailing]: forward, or out to the browser). [gold] gives it the
 * golden border (the Bitcoin's); it says nothing else, no word, no chip. With [disc] the badge is an icon in the theme's round outline ([RoundIcon]) and not a mark drawn in its own colours.
 * [busy]: what was asked of it is on its way; it takes no tap and a small wheel stands where the arrow was (a screen reader hears it as disabled and in progress).
 */
@Composable
private fun WayRow(
    tag: String, @DrawableRes badge: Int, name: String, sub: String, @DrawableRes trailing: Int, gold: Boolean,
    disc: Boolean = false, busy: Boolean = false, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val border = if (gold) (if (LocalREauDark.current) colors.primary else colors.secondary) else hairline(0.22f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(shape).background(colors.surface).border(if (gold) 1.5.dp else 1.dp, border, shape)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick).padding(14.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (disc) {
            RoundIcon(badge)
        } else {
            Image(painterResource(badge), null, Modifier.size(40.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (busy) {
            CircularProgressIndicator(Modifier.size(22.dp).testTag("donate_share_wait"), color = accentTint(), strokeWidth = 2.dp)
        } else {
            MsIcon(trailing, 22.dp, accentTint())
        }
    }
}

/** The Bitcoin way, in the sheet: the way back, the QR code, the address in groups of four, the two buttons and the line about checking the address. */
@Composable
private fun ColumnScope.BitcoinWay(onBack: () -> Unit, onCopy: () -> Unit, onWallet: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    GhostButton(R.drawable.ic_ms_keyboard_arrow_left, stringResource(R.string.donate_back), "donate_back", onBack)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.ic_donate_bitcoin), null, Modifier.size(34.dp))
        Text(
            stringResource(R.string.donate_bitcoin), style = MaterialTheme.typography.titleLarge, color = colors.onSurface,
            modifier = Modifier.semantics { heading() }.testTag("donate_bitcoin_title"),
        )
    }
    // The code is always dark on Marfim, in both themes (a scanner wants that), on a Marfim plate that adds its own margin to the drawable's two modules.
    Box(Modifier.align(Alignment.CenterHorizontally).background(Marfim, RoundedCornerShape(14.dp)).padding(6.dp)) {
        Image(
            painterResource(R.drawable.donate_qr), stringResource(R.string.donate_qr_description),
            Modifier.size((QR_MODULES * QR_MODULE_DP).dp).testTag("donate_qr"),
        )
    }
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(colors.background)
            .border(1.dp, hairline(0.22f), MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            Donation.grouped(), style = REauMono.copy(fontSize = 14.sp, lineHeight = 22.sp), color = colors.onSurface, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("donate_address"),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GoldButton(CardAction(stringResource(R.string.donate_copy), "donate_copy", onCopy), Modifier.weight(1f))
        SupportButton(CardAction(stringResource(R.string.donate_wallet), "donate_wallet", onWallet), Modifier.weight(1f))
    }
    Text(
        stringResource(R.string.donate_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().testTag("donate_hint"),
    )
}
