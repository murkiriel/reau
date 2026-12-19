package com.reau.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.reau.app.R
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.Terms
import com.reau.app.settings.Terms.Block
import com.reau.app.ui.components.CardAction
import com.reau.app.ui.components.GoldButton
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.PickSheet
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.SupportButton
import com.reau.app.ui.components.accentTint
import com.reau.app.ui.components.hairline
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The terms of use, in every language that has them ([Terms.TEXTS]). With [gate] set it is the screen the rider meets before anything
 * else until the current version is accepted: the text opens in the app's language (English where the terms have none), a line
 * "Read in another language" opens the list of the languages that have terms and changes the text, no way back to the app, the two
 * buttons at the foot ("Li e aceito" / "Não aceito", in the language of the text) and the system's back as a refusal. The two buttons only appear
 * once the text has been read to its end (scrolled there, or taken there by the one button the foot shows until then,
 * "Descer até o fim", which rolls the text on steadily in one second, [TermsScroll], and which a touch on the text
 * interrupts); a text that fits the screen counts as read. Without it, from the
 * settings, it is only a page to read, in the app's own language alone.
 */
@Composable
fun TermsScreen(gate: Boolean, onAccept: () -> Unit, onDecline: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val appLanguage = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val appText = Terms.languageOf(appLanguage)
    var picked by rememberSaveable { mutableStateOf(appText.name) }
    var choosing by remember { mutableStateOf(false) }
    // Before accepting the rider may read any of the languages; once accepted, only the app's own.
    val language = if (gate) AppLanguage.entries.firstOrNull { it.name == picked && it in Terms.TEXTS } ?: appText else appText
    val blocks = remember(language) { Terms.load(context, Terms.TEXTS.getValue(language).asset) }
    BackHandler(onBack = if (gate) onDecline else onBack)
    val scroll = rememberScrollState()
    // Once the end was reached it stays reached (the other language, a turn of the phone): the rider has read the terms.
    var readToEnd by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { snapshotFlow { !scroll.canScrollForward }.collect { if (it) readToEnd = true } }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            // The logo goes to the project's Instagram only after the terms are accepted (reading them again): on the gate nothing may take the rider away from the text before the choice.
            REauTopBar(onBack = if (gate) null else onBack, markBesideName = true, brandLink = !gate)
            Column(
                Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp).testTag("terms_text"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (gate) OtherLanguage(stringResource(R.string.terms_other_language)) { choosing = true }
                blocks.forEach { BlockView(it) }
            }
            if (gate) TermsFoot(readToEnd, Terms.TEXTS.getValue(language), scroll, onAccept, onDecline)
        }
        if (gate && choosing) {
            val offered = Terms.TEXTS.keys.toList()
            PickSheet(
                stringResource(R.string.terms_other_language),
                offered.map { stringResource(it.nameRes) to "terms_lang_${it.name.lowercase()}" }, offered.indexOf(language),
                { choosing = false; picked = offered[it].name }, { choosing = false }, tag = "terms_lang_sheet",
            )
        }
    }
}

/** The line that opens the list of the languages of the terms: its words in the app's language, a chevron down, 48 dp tall. */
@Composable
private fun OtherLanguage(label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp).testTag("terms_other_language"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = accentTint())
        MsIcon(R.drawable.ic_ms_expand_more, 20.dp, colors.onSurfaceVariant)
    }
}

/**
 * The roll is the point of the button (the rider must see the text go by), so it keeps its own pace even where the phone's
 * animation scales are off ("remove animations", scale 0), which would otherwise end it at once.
 */
private object FullSpeedClock : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/** The foot of the gate: "Descer até o fim" until the end is read, then "Não aceito" and "Li e aceito". */
@Composable
private fun TermsFoot(readToEnd: Boolean, words: Terms.TermsText, scroll: ScrollState, onAccept: () -> Unit, onDecline: () -> Unit) {
    val scope = rememberCoroutineScope()
    // True while the button is rolling the text by itself; a touch on the text cancels the roll and clears it.
    var autoScrolling by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // The buttons speak the language of the text being read, not the app's.
        if (readToEnd) {
            val decline = stringResource(words.decline)
            val accept = stringResource(words.accept)
            SupportButton(CardAction(decline, "terms_decline", onDecline), Modifier.weight(1f))
            GoldButton(CardAction(accept, "terms_accept", onAccept), Modifier.weight(1f))
        } else {
            val down = stringResource(words.scroll)
            val reading = stringResource(words.scrolling)
            val goToEnd: () -> Unit = {
                if (!autoScrolling) {
                    scope.launch {
                        autoScrolling = true
                        try {
                            // Nothing left to roll (the text fits): no animation, the end is already here; else always one second.
                            if (scroll.maxValue - scroll.value > 0) {
                                withContext(FullSpeedClock) {
                                    scroll.animateScrollTo(scroll.maxValue, tween<Float>(TermsScroll.DURATION_MS, easing = LinearEasing))
                                }
                            }
                        } finally {
                            // Also on a rider's drag, which cancels the roll: the button is "Descer até o fim" again.
                            autoScrolling = false
                        }
                    }
                }
            }
            val action = CardAction(if (autoScrolling) reading else down, "terms_scroll_end", goToEnd)
            GoldButton(action, Modifier.weight(1f), enabled = !autoScrolling)
        }
    }
}

@Composable
private fun BlockView(block: Block) {
    val colors = MaterialTheme.colorScheme
    when (block) {
        is Block.Title -> Text(
            block.text, style = MaterialTheme.typography.headlineSmall, color = colors.onSurface,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().semantics { heading() },
        )
        is Block.Heading -> Text(
            block.text, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.padding(top = 8.dp).semantics { heading() },
        )
        is Block.Paragraph -> Text(block.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface.copy(alpha = 0.86f))
        is Block.Bullet -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("•", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Text(block.text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface.copy(alpha = 0.86f))
        }
        is Block.Quote -> {
            val shape = MaterialTheme.shapes.small
            Text(
                block.text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.18f), shape).padding(12.dp),
            )
        }
    }
}
