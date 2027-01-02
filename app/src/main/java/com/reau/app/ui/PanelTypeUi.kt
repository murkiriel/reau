package com.reau.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reau.app.R
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelType
import com.reau.app.settings.PodDistanceUnit
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.RowButton
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.video.PodLandscapeSize
import com.reau.app.video.PodOrientation
import com.reau.app.ui.components.SettingRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.REauSpace

/**
 * The panel's group, the first of the settings. With a motorcycle known and current ([moto]) it says which, with its panel, and a tap opens "Minhas motos": the panel comes with the motorcycle, and to change it is to change
 * motorcycle, which is done there alone (the owner's decision of 01/01/2027). Without one, the selector of the panel's type (the owner's request of 11/12/2026): a tile with the drawing and the name of each panel, the
 * chosen one in gold. Every build draws it ([PanelChoice.enabled]); with the Pod chosen it carries the Pod's own rows, and, in the Dev build only, the button of the Pod's lab screen. While the projection is on
 * ([projectionOn]) the tiles are dimmed and cannot be touched, with a line that says why ([PanelChoice.selectorEnabled]); stopped, the change counts at once and the next Ligar uses it. A tile touched, the one already
 * chosen too, answers the question of the first Ligar for good ([choosePanel]).
 */
@Composable
internal fun PanelTypeGroup(
    s: REauSettings, change: (REauSettings) -> Unit, projectionOn: Boolean, moto: PanelBike? = null, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    if (!PanelChoice.enabled(debugBuild)) return
    val enabled = PanelChoice.selectorEnabled(projectionOn)
    SettingsGroup(
        R.drawable.ic_ms_directions_car, stringResource(if (moto == null) R.string.group_panel_type else R.string.group_bike_panel),
        buildList<@Composable () -> Unit> {
            add { PanelRow(s, change, enabled, moto, debugBuild) }
            if (PanelChoice.podRowsShown(s)) {
                add { PodOrientationRow(s, change, locked = !enabled) }
                // The size of Android Auto's controls counts on its side (Normal, Large, Larger) and upright (only Large, a little, with a 1080p picture): the row is drawn in both, with the upright words when upright.
                add { PodLandscapeSizeRow(s, change) }
                add { PodDistanceUnitRow(s, change) }
            }
        },
        tag = "group_panel_type",
    )
}

/** The first row of [PanelTypeGroup]: the motorcycle's line or the tiles, and under either what is said of the Pod and its lab. */
@Composable
private fun PanelRow(s: REauSettings, change: (REauSettings) -> Unit, enabled: Boolean, moto: PanelBike?, debugBuild: Boolean) {
    val context = LocalContext.current
    val chosen = PanelChoice.typeOf(s)
    val below: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (moto == null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (type in PanelType.entries) {
                        PanelTile(type, type == chosen, enabled, Modifier.weight(1f)) { choosePanel(context, s, type, change) }
                    }
                }
                if (!enabled) {
                    Text(
                        stringResource(R.string.panel_type_locked), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("panel_type_locked"),
                    )
                }
            }
            if (PanelChoice.podRowsShown(s)) {
                Text(
                    stringResource(R.string.pod_no_map), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("pod_no_map"),
                )
            }
            if (PanelChoice.labShown(s, debugBuild)) {
                val lab = stringResource(R.string.tripper_pod_open_lab)
                RowButton(RowAction(lab, "tripper_pod_lab", R.drawable.ic_ms_construction) { PodLabEntry.open(context) })
            }
        }
    }
    if (moto == null) {
        SettingRow(
            stringResource(R.string.panel_type_title), stringResource(R.string.panel_type_sub), false,
            Info(stringResource(R.string.panel_type_title), stringResource(R.string.panel_type_info)), null, "panel_type", Modifier, "panel_type",
            below = below,
        )
    } else {
        Column(Modifier.fillMaxWidth()) {
            BikePanelLine(moto)
            if (PanelChoice.podRowsShown(s)) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) { below() }
        }
    }
}

/** One panel of the selector: its drawing over its name, in a tile that is gold when chosen (as the segments are), dimmed when it cannot be touched. */
@Composable
private fun PanelTile(type: PanelType, chosen: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val dark = LocalREauDark.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.alpha(if (enabled) 1f else 0.5f).heightIn(min = REauSpace.touch).clip(shape)
            .background(if (chosen) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .border(if (chosen && !dark) 2.dp else 1.5.dp, if (chosen) colors.primary else hairline(0.3f), shape)
            .selectable(selected = chosen, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 12.dp).testTag(PanelArt.tag(type)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(painterResource(PanelArt.drawable(type, dark)), contentDescription = null, modifier = Modifier.size(72.dp))
        Text(
            stringResource(PanelArt.name(type)), textAlign = TextAlign.Center, maxLines = 2,
            color = if (chosen && dark) colors.primary else colors.onSurface,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal),
        )
    }
}

/**
 * The question of the panel's type (the owner's decisions of 11/12 and 17/12/2026: right after the terms of a clean install, and at a Ligar while it is still missing), full screen: "Which panel does your motorcycle have?", a card with the drawing, the name and a line for
 * each of the two, the Tripper Dash chosen at first, and the gold button that continues with the chosen one ([onChoose]). Back leaves it ([onDismiss]): nothing is turned on and the question
 * stays for the next opening or Ligar; once answered it never comes back (it can be changed in the settings).
 *
 * [other]: of a motorcycle that is being added ([bikeAdd]), at each one. It asks about that one, and says nothing of a choice made once.
 */
@Composable
internal fun PanelChoiceDialog(onChoose: (PanelType) -> Unit, asScreen: Boolean = false, other: Boolean = false, onDismiss: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf(PanelType.DASH.name) }
    val type = PanelType.valueOf(picked)
    // [asScreen]: the question of the opening is the screen's own content (no window, no entrance animation of one, and the main screen not drawn); back leaves it as the window's does.
    if (asScreen) BackHandler(onBack = onDismiss)
    // Nor is there the top bar of the other screens under the status bar then: the question's own page is, so the bar's icons follow the theme ([SystemBars.darkStatusIconsOnPage]), as the terms' screen set them for its dark bar.
    if (asScreen) SystemBarIcons(LocalREauDark.current, pageUnderStatusBar = true)
    PanelChoiceWindow(asScreen, onDismiss) {
        Surface(Modifier.fillMaxSize().testTag("panel_choice"), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp, vertical = 24.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        stringResource(if (other) R.string.panel_ask_other else R.string.panel_ask_title), style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 8.dp).testTag("panel_choice_title"),
                    )
                    if (!other) Text(
                        stringResource(R.string.panel_ask_sub), style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.size(4.dp))
                    for (option in PanelType.entries) PanelCard(option, option == type) { picked = option.name }
                }
                val continueLabel = stringResource(if (type == PanelType.DASH) R.string.panel_ask_continue_dash else R.string.panel_ask_continue_pod)
                Button(
                    { onChoose(type) }, Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("panel_choice_continue"),
                    shape = MaterialTheme.shapes.large,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) { Text(continueLabel, style = MaterialTheme.typography.labelLarge.copy(fontSize = 18.sp)) }
            }
        }
    }
}

/** The question's window ([Dialog]), or, [asScreen], the content as it is: the same drawing either way. */
@Composable
private fun PanelChoiceWindow(asScreen: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    if (asScreen) Box(Modifier.fillMaxSize().countsAsTouch()) { content() }
    else Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().countsAsTouch()) { content() }
    }
}

/** One option of the question: a card with the drawing at the left, the name and the line at the right; gold edge when it is the chosen one. */
@Composable
private fun PanelCard(type: PanelType, chosen: Boolean, onClick: () -> Unit) {
    val dark = LocalREauDark.current
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer)
            .border(BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else hairline(0.3f)), shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 20.dp).testTag(PanelArt.tag(type)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(PanelArt.drawable(type, dark)), contentDescription = null, modifier = Modifier.size(88.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(PanelArt.name(type)), style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            Text(stringResource(PanelArt.line(type)), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

/**
 * The question over whatever is on screen while [PanelAsk.asking] is up and the terms are accepted ([termsAccepted]: never before them); the theme is the rider's own, like every screen's. The answer is kept
 * ([PanelAsk.choose]) and [then] goes on, told whether a Ligar was waiting (it starts in the chosen mode); back closes it, with nothing kept, and [then] goes on with no Ligar. The question of the opening
 * is looked for here, as the terms are accepted and at each opening ([PanelAsk.atOpening]).
 */
@Composable
internal fun PanelAskHost(termsAccepted: Boolean, then: (startLigar: Boolean) -> Unit) {
    // The question belongs to this screen's composition: when the activity is destroyed (or recreated) it goes with it, so a "Continuar" can only come from a tap of this activity, never start the
    // projection for a screen that is no longer there ([PanelAsk.asking] outlives the activity: it is a process-wide state). [PanelAsk.closedUnanswered] goes too: a warm reopening (back out of the app, in again, same process) must find
    // the Wi-Fi search waiting for the question again before the new activity's onResume decides it, not after atOpening runs.
    DisposableEffect(Unit) { onDispose { PanelAsk.asking.value = false; PanelAsk.ligarWaits = false; PanelAsk.closedUnanswered = false } }
    val context = LocalContext.current
    LaunchedEffect(termsAccepted) { PanelAsk.atOpening(context, termsAccepted) }
    // While the terms are on the screen, what the accepting of them will need is read ([PanelDirect.readOpeningDue]): the question then goes up in the very frame in which they go.
    LaunchedEffect(termsAccepted) { if (!termsAccepted) PanelDirect.readOpeningDue(context) }
    DisposableEffect(Unit) { onDispose { PanelDirect.forgetOpening() } }
    if (!PanelAsk.asking.value || !termsAccepted) return
    // Its answer changes the settings: not under a backup that is putting others in place.
    if (LigarHold.asks()) return
    com.reau.app.ui.theme.REauTheme(dark = com.reau.app.ui.theme.LocalREauNight.current) {
        PanelChoiceDialog({ PanelAsk.choose(context, it, then) }, asScreen = PanelDirect.coversScreen(termsAccepted)) { PanelAsk.dismiss(); then(false) }
    }
}

/**
 * The Pod's full-screen orientation, four fixed positions (the owner's decision of 12/12/2026): 0 degrees upright (the default), 90 on its side with the top of the phone to the left, 180 upside down, 270 on its
 * side with the top to the right. It counts from the next Ligar and is the Android Auto screen's alone; the other screens stay as they are. With the projection on it is [locked], as the panel's type is.
 */
@Composable
private fun PodOrientationRow(s: REauSettings, change: (REauSettings) -> Unit, locked: Boolean) {
    val subs = mapOf(
        PodOrientation.DEG_0 to R.string.pod_orientation_sub_0, PodOrientation.DEG_90 to R.string.pod_orientation_sub_90,
        PodOrientation.DEG_180 to R.string.pod_orientation_sub_180, PodOrientation.DEG_270 to R.string.pod_orientation_sub_270,
    )
    SegmentedRow(
        stringResource(R.string.pod_orientation_title), PodOrientation.entries.map { "${it.degrees}\u00B0" to "pod_orientation_${it.degrees}" },
        PodOrientation.entries.indexOf(s.podOrientation), { change(s.copy(podOrientation = PodOrientation.entries[it])) },
        sub = stringResource(subs.getValue(s.podOrientation)) + "\n" +
            stringResource(if (locked) R.string.pod_orientation_locked else R.string.pod_orientation_next),
        tag = "pod_orientation", enabled = !locked,
        info = Info(stringResource(R.string.pod_orientation_title), stringResource(R.string.pod_orientation_info)),
    )
}

/**
 * The size of Android Auto's keys and buttons ([PodLandscapeSize]): normal (the automatic one), large or larger, three buttons as the orientation's. Drawn in every position; upright the words under it say what it does
 * there (a little larger for Large, as far as the app bar allows, and Larger the same as Large). It counts from the next Ligar.
 */
@Composable
private fun PodLandscapeSizeRow(s: REauSettings, change: (REauSettings) -> Unit) {
    val names = mapOf(
        PodLandscapeSize.NORMAL to R.string.pod_landscape_size_normal, PodLandscapeSize.LARGE to R.string.pod_landscape_size_large,
        PodLandscapeSize.LARGER to R.string.pod_landscape_size_larger,
    )
    val subs = mapOf(
        PodLandscapeSize.NORMAL to R.string.pod_landscape_size_sub_normal, PodLandscapeSize.LARGE to R.string.pod_landscape_size_sub_large,
        PodLandscapeSize.LARGER to R.string.pod_landscape_size_sub_larger,
    )
    val upright = !s.podOrientation.landscape
    val uprightSubs = mapOf(
        PodLandscapeSize.LARGE to R.string.pod_landscape_size_sub_large_upright, PodLandscapeSize.LARGER to R.string.pod_landscape_size_sub_larger_upright,
    )
    val sizes = PodLandscapeSize.entries
    SegmentedRow(
        stringResource(R.string.pod_landscape_size_title), sizes.map { stringResource(names.getValue(it)) to "pod_landscape_size_${it.name.lowercase()}" },
        sizes.indexOf(s.podLandscapeSize), { change(s.copy(podLandscapeSize = sizes[it])) },
        sub = stringResource(uprightSubs.takeIf { upright }?.get(s.podLandscapeSize) ?: subs.getValue(s.podLandscapeSize)), tag = "pod_landscape_size",
        info = Info(stringResource(R.string.pod_landscape_size_title), stringResource(R.string.pod_landscape_size_info)),
    )
}

/** The unit of the distances on the Pod ([PodDistanceUnit]): by the phone's region, kilometres or miles, as three segments. Taken at once with the projection on. */
@Composable
private fun PodDistanceUnitRow(s: REauSettings, change: (REauSettings) -> Unit) {
    val names = mapOf(
        PodDistanceUnit.AUTO to R.string.pod_unit_auto, PodDistanceUnit.KILOMETERS to R.string.bike_km, PodDistanceUnit.MILES to R.string.bike_miles,
    )
    val units = PodDistanceUnit.entries
    SegmentedRow(
        stringResource(R.string.pod_unit_title), units.map { stringResource(names.getValue(it)) to "pod_unit_${it.name.lowercase()}" },
        units.indexOf(s.podDistanceUnit), { change(s.copy(podDistanceUnit = units[it])) },
        sub = stringResource(R.string.pod_unit_sub), now = true, tag = "pod_unit",
        info = Info(stringResource(R.string.pod_unit_title), stringResource(R.string.pod_unit_info)),
    )
}
