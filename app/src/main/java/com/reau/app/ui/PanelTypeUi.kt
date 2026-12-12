package com.reau.app.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.RowButton
import com.reau.app.ui.components.SettingRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.LocalREauDark
import com.reau.app.ui.theme.REauSpace

/**
 * What the screens draw for each panel type: its approved drawing (the owner's choice of 11/12/2026: strokes only, nothing behind them), its name and its one line. Pure, so the JVM tests
 * cover the choice of the drawing. The drawings come in two variants because the rider's theme ("Tema", by the sun or fixed) is the app's own, not the system's: a `drawable-night` folder
 * would follow the phone's setting, so the variant is chosen here by [LocalREauDark].
 */
internal object PanelArt {
    /** The drawing of [type]: the light strokes for the dark theme, the dark strokes for the light one. */
    @DrawableRes
    fun drawable(type: PanelType, dark: Boolean): Int = when (type) {
        PanelType.DASH -> if (dark) R.drawable.panel_dash_dark else R.drawable.panel_dash_light
        PanelType.POD -> if (dark) R.drawable.panel_pod_dark else R.drawable.panel_pod_light
    }

    /** The name of [type] ("Tripper Dash", "Tripper Pod"). */
    @StringRes
    fun name(type: PanelType): Int = if (type == PanelType.DASH) R.string.panel_dash_name else R.string.panel_pod_name

    /** The line that says what [type] is and where Android Auto appears. */
    @StringRes
    fun line(type: PanelType): Int = if (type == PanelType.DASH) R.string.panel_dash_line else R.string.panel_pod_line

    /** The tag of the tile of [type] (in the selector and in the question: the same ones, so a test reads either). */
    fun tag(type: PanelType): String = if (type == PanelType.DASH) "panel_type_dash" else "panel_type_pod"
}

/**
 * The selector of the panel's type, the first group of the settings (above "Experimental": the owner's request of 11/12/2026): a tile with the drawing and the name of each panel, the chosen one in gold.
 * It replaces the experimental switch "Tripper Pod instead of the dash". Only a build that has the choice draws it ([PanelChoice.enabled]: the Dev build for now); with the Pod chosen it carries the button of
 * the Pod's lab screen. While the projection is on ([projectionOn]) the tiles are dimmed and cannot be touched, with a line that says why ([PanelChoice.selectorEnabled]); stopped, the change counts at
 * once and the next Ligar uses it. A tile touched tells the screen with [onChosen] (the question of the first Ligar is then never asked), the one already chosen too.
 */
@Composable
internal fun PanelTypeGroup(
    s: REauSettings, change: (REauSettings) -> Unit, projectionOn: Boolean, onChosen: () -> Unit, debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
) {
    if (!PanelChoice.enabled(debugBuild)) return
    val context = LocalContext.current
    val chosen = PanelChoice.typeOf(s)
    val enabled = PanelChoice.selectorEnabled(projectionOn)
    SettingsGroup(
        R.drawable.ic_ms_directions_car, stringResource(R.string.group_panel_type),
        listOf({
            SettingRow(
                stringResource(R.string.panel_type_title), stringResource(R.string.panel_type_sub), false,
                Info(stringResource(R.string.panel_type_title), stringResource(R.string.panel_type_info)), null, "panel_type", Modifier, null,
                below = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            for (type in PanelType.entries) {
                                PanelTile(type, type == chosen, enabled, Modifier.weight(1f)) {
                                    if (type != chosen) change(PanelChoice.withType(s, type))
                                    onChosen()
                                }
                            }
                        }
                        if (!enabled) {
                            Text(
                                stringResource(R.string.panel_type_locked), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("panel_type_locked"),
                            )
                        }
                        if (PanelChoice.labShown(s, debugBuild)) {
                            RowButton(RowAction(stringResource(R.string.tripper_pod_open_lab), "tripper_pod_lab", R.drawable.ic_ms_construction) { PodLabEntry.open(context) })
                        }
                    }
                },
            )
        }),
        tag = "group_panel_type",
    )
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
 * The question of the first Ligar of a clean install (the owner's decision of 11/12/2026), full screen: "Which panel does your motorcycle have?", a card with the drawing, the name and a line for
 * each of the two, the Tripper Dash chosen at first, and the gold button that continues with the chosen one ([onChoose]). Back leaves it ([onDismiss]): nothing is turned on and the question
 * stays for the next Ligar; once answered it never comes back (it can be changed in the settings).
 */
@Composable
internal fun PanelChoiceDialog(onChoose: (PanelType) -> Unit, onDismiss: () -> Unit) {
    var picked by rememberSaveable { mutableStateOf(PanelType.DASH.name) }
    val type = PanelType.valueOf(picked)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize().countsAsTouch().testTag("panel_choice"), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp, vertical = 24.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        stringResource(R.string.panel_ask_title), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 8.dp).testTag("panel_choice_title"),
                    )
                    Text(stringResource(R.string.panel_ask_sub), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.size(4.dp))
                    for (option in PanelType.entries) PanelCard(option, option == type) { picked = option.name }
                }
                val continueLabel = stringResource(if (type == PanelType.DASH) R.string.panel_ask_continue_dash else R.string.panel_ask_continue_pod)
                Button(
                    { onChoose(type) }, Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("panel_choice_continue"), shape = MaterialTheme.shapes.large,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                ) { Text(continueLabel, style = MaterialTheme.typography.labelLarge.copy(fontSize = 18.sp)) }
            }
        }
    }
}

/** One option of the question: a card with the drawing at the left, the name and the line at the right; gold edge when it is the chosen one. */
@Composable
private fun PanelCard(type: PanelType, chosen: Boolean, onClick: () -> Unit) {
    val dark = LocalREauDark.current
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.extraLarge
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(BorderStroke(if (chosen) 2.dp else 1.dp, if (chosen) colors.primary else hairline(0.3f)), shape)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 20.dp).testTag(PanelArt.tag(type)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Image(painterResource(PanelArt.drawable(type, dark)), contentDescription = null, modifier = Modifier.size(88.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(PanelArt.name(type)), style = MaterialTheme.typography.titleLarge, color = colors.onSurface)
            Text(stringResource(PanelArt.line(type)), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}
