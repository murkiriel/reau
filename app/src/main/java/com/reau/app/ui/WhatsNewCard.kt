package com.reau.app.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.BuildConfig
import com.reau.app.R
import com.reau.app.dash.DashPairing
import com.reau.app.data.RideDiagnostics
import com.reau.app.settings.HomeCardsStore
import com.reau.app.settings.TermsStore
import com.reau.app.settings.WhatsNew
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.REauSheet
import com.reau.app.ui.components.SheetButton
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.WarningCard
import kotlinx.coroutines.Dispatchers

/**
 * The "What's new" card of the home screen ([WhatsNew.shown] says when it is there): "What's new in 0.5.0", "See" (the sheet with the lines) and "Dismiss". Seeing and dismissing both
 * keep the version, so it shows once per version. Tags `whats_new_card`, `whats_new_see` and `whats_new_dismiss`.
 */
@Composable
internal fun WhatsNewCard(onSee: () -> Unit, onDismiss: () -> Unit) {
    WarningCard(
        StatusKind.IDLE, R.drawable.ic_ms_info,
        stringResource(R.string.whats_new_title, WhatsNew.baseVersion(BuildConfig.VERSION_NAME)), stringResource(R.string.whats_new_card_text),
        CardAction(stringResource(R.string.whats_new_see), "whats_new_see", onSee),
        CardAction(stringResource(R.string.whats_new_dismiss), "whats_new_dismiss", onDismiss),
        tag = "whats_new_card",
    )
}

/**
 * The version's news as a sheet: its title and the short lines of the text in the app's language ([WhatsNew.load]), then "Got it". The card's "See" and the Help page's "See what's
 * new" open it. Tags `whats_new_sheet`, `whats_new_sheet_title`, `whats_new_line_<n>` (from 1) and `whats_new_sheet_ok`.
 */
@Composable
fun WhatsNewSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val language = displayLocale().language
    val text = remember(language) { WhatsNew.load(context, language) }
    REauSheet(onDismiss, "whats_new_sheet") {
        Column(
            Modifier.padding(start = 24.dp, end = 24.dp, bottom = 40.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.whats_new_title, WhatsNew.baseVersion(BuildConfig.VERSION_NAME)), style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.testTag("whats_new_sheet_title"),
            )
            text.lines.forEachIndexed { i, line ->
                Text(
                    "•  $line", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.5.sp, lineHeight = 22.sp),
                    modifier = Modifier.testTag("whats_new_line_${i + 1}"),
                )
            }
            SheetButton(stringResource(R.string.action_understood), "whats_new_sheet_ok", onDismiss)
        }
    }
}

/** What the home screen needs of the "What's new": whether its card is drawn, whether its sheet is open, and what the card's two buttons and the sheet's closing do. */
internal class WhatsNewState(
    val cardShown: Boolean,
    val sheetOpen: Boolean,
    val onSee: () -> Unit,
    val onDismiss: () -> Unit,
    val onCloseSheet: () -> Unit,
)

/**
 * The state of the "What's new" ([WhatsNew]): the version seen is read once as the app opens, off the main thread (B4, [WhatsNew.readFirstLook]), so the card may come a moment
 * after the opening and never before the read is in (a new install is held as up to date, and that is kept at once, before the terms of use are accepted, which are what would make
 * it look like an update); "See" and "Dismiss" keep this version; "See" opens the sheet, which stays up after the card has gone.
 */
@Composable
internal fun rememberWhatsNew(homeCards: HomeCardsStore, firstStepsShown: Boolean): WhatsNewState {
    val context = LocalContext.current
    val current = remember { WhatsNew.baseVersion(BuildConfig.VERSION_NAME) }
    val look by produceState<WhatsNew.FirstLook?>(null) {
        value = WhatsNew.readFirstLook(Dispatchers.IO, { initialLook(context, homeCards, current) }, { homeCards.setLastSeenVersion(it) })
    }
    var kept by remember { mutableStateOf<String?>(null) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val keep = { what: String ->
        RideDiagnostics.log("ui", "the rider $what the what's new of $current")
        homeCards.setLastSeenVersion(current)
        kept = current
    }
    return WhatsNewState(
        cardShown = WhatsNew.cardDrawn(look, kept, current, firstStepsShown), sheetOpen = sheetOpen,
        onSee = { keep("saw"); sheetOpen = true },
        onDismiss = { keep("dismissed") },
        onCloseSheet = { sheetOpen = false },
    )
}

private fun initialLook(context: Context, homeCards: HomeCardsStore, current: String): WhatsNew.FirstLook {
    val pairing = DashPairing.open(context)
    val had = WhatsNew.hadBefore(TermsStore.open(context).accepted(), pairing.ssid, pairing.joinedSsid)
    return WhatsNew.firstLook(homeCards.lastSeenVersion(), current, had)
}
