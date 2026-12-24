package com.reau.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.reau.app.R
import com.reau.app.aa.GhostSideWarning
import com.reau.app.aa.JoystickBindings
import com.reau.app.aa.JoystickBindings.Action
import com.reau.app.aa.JoystickBindings.Control
import com.reau.app.aa.JoystickBindings.Gesture
import com.reau.app.aa.JoystickBindings.Mode
import com.reau.app.aa.JoystickBindings.Slot
import com.reau.app.aa.JoystickProfile
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.BesideOrBelow
import com.reau.app.ui.components.BesideOrBelowRule
import com.reau.app.ui.components.DPadMap
import com.reau.app.ui.components.GhostButton
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.PickSheet
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.TabOption
import com.reau.app.ui.components.TabRail
import com.reau.app.ui.components.hairline
import com.reau.app.ui.theme.REauMono

/**
 * The joystick page: the profile on top (the preset the page was last set to, from the three of [JoystickProfile]; the page says when it was changed since), then the dash's two modes in tabs, the map mode first; the cross with what each control does; a
 * control picked, its one tap opens the list of actions. One tap only (no hold; held choices saved before stay in the
 * settings, unused as always). In the map mode, up and the centre are the dash's own and locked
 * ([JoystickBindings.LOCKED]); down is the info ring's by default and can be given another action. Every pick is handed over at once ([onSettings]); a running projection takes it at the
 * next tap.
 */
// One screen composed in a run (the pages, the call tab, the picker); cutting it would only pass state around.
@Suppress("LongMethod")
@Composable
fun JoystickScreen(settings: REauSettings, onSettings: (REauSettings) -> Unit, onBack: () -> Unit) {
    val page = JoystickBindings.decode(settings.joystick)
    var mode by rememberSaveable { mutableStateOf(Mode.MAP) }
    var selected by rememberSaveable { mutableStateOf(Control.LEFT) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var onCallTab by rememberSaveable { mutableStateOf(false) }
    var moment by rememberSaveable { mutableStateOf(CallMoment.RINGING) }
    var choosingProfile by rememberSaveable { mutableStateOf(false) }
    val slot = Slot(mode, selected, Gesture.ONCE)
    val locked = JoystickBindings.isLocked(slot)
    val profile = settings.joystickProfile
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val appliedText = stringResource(R.string.joystick_profile_applied)
    val profileNames = PROFILES.mapValues { stringResource(it.value.name) }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.joystick_title), onBack, titleTag = "joystick_title") { HelpAction(HelpScreenId.JOYSTICK) }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ProfileCard(profile, profileNames.getValue(profile), !profile.matches(settings.joystick)) { choosingProfile = true }
                    TabRail(
                        listOf(
                            TabOption(stringResource(R.string.joystick_mode_map), null, "joystick_mode_map"),
                            TabOption(stringResource(R.string.joystick_tab_media), null, "joystick_mode_media"),
                            TabOption(stringResource(R.string.joystick_mode_call), null, "joystick_mode_call"),
                        ),
                        if (onCallTab) 2 else if (mode == Mode.MAP) 0 else 1,
                        {
                            onCallTab = it == 2
                            if (it != 2) mode = if (it == 0) Mode.MAP else Mode.MEDIA
                        },
                    )
                    if (onCallTab) {
                        CallTab(moment, settings.callCard, { moment = it }, selected) { selected = it }
                    } else {
                        Text(
                            stringResource(R.string.joystick_intro),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            DPadMap(padLabels(page, mode), lockedOf(mode), selected, { selected = it })
                        }
                        SelectedCard(slot, page[slot], locked) { if (!locked) picking = true }
                        if (mode == Mode.MEDIA) {
                            Text(
                                stringResource(R.string.joystick_media_hint), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp).testTag("joystick_media_hint"),
                            )
                            MusicCardNotice(settings.dashMusic, page.mediaControls)
                        }
                        // "Reset to default" saves the preset of the profile in use again (the full profile's is the app's default page).
                        GhostButton(R.drawable.ic_ms_restart_alt, stringResource(R.string.joystick_reset), "reset_joystick", {
                            onSettings(settings.copy(joystick = profile.preset))
                        })
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                    Snackbar(it, Modifier.testTag("snackbar"), shape = MaterialTheme.shapes.small)
                }
            }
        }
        if (choosingProfile) {
            val all = JoystickProfile.entries
            PickSheet(
                stringResource(R.string.joystick_profile_title),
                all.map { profileNames.getValue(it) to "profile_${it.name}" }, all.indexOf(profile),
                {
                    choosingProfile = false
                    // Another profile's preset is saved as the page, whatever the rider had changed: a short notice says so. The profile in use only closes the list.
                    if (all[it].replaces(profile)) {
                        onSettings(settings.copy(joystick = all[it].preset, joystickProfile = all[it]))
                        scope.launch { snackbar.showSnackbar(appliedText.format(profileNames.getValue(all[it]))) }
                    }
                },
                { choosingProfile = false },
            )
        }
        if (picking && !locked) {
            val actions = Action.entries.filter { it.allowedAt(slot) }
            PickSheet(
                stringResource(R.string.joystick_pick_title, stringResource(CONTROLS.getValue(selected))),
                actions.map { stringResource(ACTIONS.getValue(it)) to "action_${it.name}" }, actions.indexOf(page[slot]),
                { picking = false; onSettings(settings.copy(joystick = page.with(slot, actions[it]).encode())) },
                { picking = false },
            )
        }
    }
}

/** The profile as the page shows it: its name (with "(changed)" when the page is no longer its preset), and one line of what it is. Taps open the list of the three. */
@Composable
private fun ProfileCard(profile: JoystickProfile, name: String, changed: Boolean, onPick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.18f), shape)
            .clickable(role = Role.Button, onClick = onPick).padding(horizontal = 16.dp, vertical = 14.dp).testTag("joystick_profile"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(R.string.joystick_profile_title), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            val shown = if (changed) "$name ${stringResource(R.string.joystick_profile_changed)}" else name
            Text(shown, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.testTag("joystick_profile_name"))
            Text(
                stringResource(PROFILES.getValue(profile).about), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface.copy(alpha = 0.74f), modifier = Modifier.testTag("joystick_profile_about"),
            )
        }
        MsIcon(R.drawable.ic_ms_expand_more, 22.dp, colors.onSurfaceVariant)
    }
}

/** Whether the dash shows the song, said under the media mode's cross: the card needs its switch and a music control on this page. */
@Composable
private fun MusicCardNotice(switchOn: Boolean, controls: Boolean) {
    val text = when {
        !switchOn -> R.string.joystick_music_switch_off
        controls -> R.string.joystick_music_on
        else -> R.string.joystick_music_off
    }
    Text(
        stringResource(text), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f), modifier = Modifier.padding(horizontal = 4.dp).testTag("joystick_music"),
    )
}

/** The short words on each button of the cross: its action, or why it is locked. */
@Composable
private fun padLabels(page: JoystickBindings, mode: Mode): Map<Control, String> = Control.entries.associateWith { control ->
    val slot = Slot(mode, control, Gesture.ONCE)
    when {
        !JoystickBindings.isLocked(slot) -> stringResource(padLabelOf(page[slot]))
        control == Control.CENTER -> stringResource(R.string.joystick_locked_center_short)
        else -> stringResource(R.string.joystick_locked_up_short)
    }
}

/**
 * The words on an action's button of the cross: the action's name ([ACTIONS]), except the assistant's, whose name ("Gemini (com a chave ligada)") is too long for a button of
 * 76 dp in two languages and has a shorter text of its own ([R.string.joystick_pad_assistant]); the picker and the card under the cross say it whole.
 */
internal fun padLabelOf(action: Action): Int =
    if (action == Action.ASSISTANT) R.string.joystick_pad_assistant else ACTIONS.getValue(action)

private fun lockedOf(mode: Mode): Set<Control> = Control.entries.filter { JoystickBindings.isLocked(Slot(mode, it, Gesture.ONCE)) }.toSet()

/**
 * The picked control: its name in Fraunces and the mode, then its one tap with the action ([onPick] opens the list); a
 * locked one says what the dash does with it, with no list.
 */
@Composable
private fun SelectedCard(slot: Slot, action: Action, locked: Boolean, onPick: () -> Unit) {
    val (what, note) = when {
        !locked -> stringResource(ACTIONS.getValue(action)) to stringResource(R.string.joystick_info_ring_note).takeIf { action == Action.INFO_RING }
        slot.control == Control.CENTER -> stringResource(R.string.joystick_locked_center) to stringResource(R.string.joystick_locked_center_note)
        else -> stringResource(R.string.joystick_locked_up) to stringResource(R.string.joystick_locked_up_note)
    }
    // The dash's right side sometimes comes just before the centre: the actions that cost something say so under the action (the pick is not stopped).
    val warning = if (!locked && GhostSideWarning.warns(slot, action)) stringResource(R.string.joystick_ghost_side) else null
    ControlCard(
        stringResource(CONTROLS.getValue(slot.control)),
        stringResource(if (slot.mode == Mode.MAP) R.string.joystick_mode_map else R.string.joystick_mode_media),
        stringResource(R.string.joystick_one_tap), what, note, locked, onPick, warning,
    )
}

/** The card of a control: its name and where it is, then the caption with what it does (and why it cannot change). */
@Composable
private fun ControlCard(
    title: String, badge: String, caption: String, what: String, note: String?, locked: Boolean, onPick: () -> Unit, warning: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer).border(1.dp, hairline(0.18f), shape)
            .semantics(mergeDescendants = true) {}.testTag("joystick_selected"),
    ) {
        // The name and the badge side by side while the name's longest word fits beside the badge; else the badge goes under the name (no word broken in the
        // middle at a big system font: "Pra / esquer / da", the banca of 02/12/2026).
        BesideOrBelow(
            BesideOrBelowRule.Split.END_NATURAL, 8.dp,
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            stackGap = 4.dp, verticalAlignment = Alignment.Bottom,
            start = { Text(title, style = MaterialTheme.typography.titleLarge, color = colors.onSurface) },
            end = { Text(badge.uppercase(), style = REauMono.copy(fontWeight = FontWeight.Medium), color = colors.onSurfaceVariant) },
        )
        HorizontalDivider(thickness = 1.dp, color = hairline(0.14f, 0.6f))
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !locked, role = Role.Button, onClick = onPick)
                .padding(horizontal = 16.dp, vertical = 14.dp).testTag("joystick_action_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The padlock says "Locked" to a screen reader (the cross's own padlocks do); the touch icon is decoration.
            MsIcon(
                if (locked) R.drawable.ic_ms_lock else R.drawable.ic_ms_touch_app, 22.dp, colors.onSurfaceVariant,
                description = if (locked) stringResource(R.string.cd_locked) else null,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(caption, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(what, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurface.copy(alpha = 0.74f)) }
                warning?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = colors.onSurface.copy(alpha = 0.74f),
                        modifier = Modifier.testTag("joystick_ghost_warning"),
                    )
                }
            }
            if (!locked) MsIcon(R.drawable.ic_ms_expand_more, 22.dp, colors.onSurfaceVariant)
        }
    }
}

/**
 * The "Chamada" tab, to read only: a rail for the moment of the call, the cross with what each control does then (all
 * of them fixed, drawn locked), and the card of the control picked, with no list to open. What it says is
 * [CallPage]'s, which JoystickMap's tests hold to.
 */
@Composable
private fun CallTab(moment: CallMoment, callCard: Boolean, onMoment: (CallMoment) -> Unit, selected: Control, onSelect: (Control) -> Unit) {
    TabRail(
        listOf(
            TabOption(stringResource(R.string.joystick_call_ringing), null, "joystick_call_ringing"),
            TabOption(stringResource(R.string.joystick_call_in_call), null, "joystick_call_in_call"),
        ),
        moment.ordinal, { onMoment(CallMoment.entries[it]) },
    )
    Text(stringResource(R.string.joystick_call_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val labels = Control.entries.associateWith { stringResource(CallPage.effect(moment, it, callCard).short) }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        DPadMap(labels, Control.entries.toSet(), selected, onSelect, tag = "call_dpad")
    }
    val effect = CallPage.effect(moment, selected, callCard)
    val momentName = stringResource(if (moment == CallMoment.RINGING) R.string.joystick_call_ringing else R.string.joystick_call_in_call)
    ControlCard(
        stringResource(CONTROLS.getValue(selected)), "${stringResource(R.string.joystick_mode_call)} · $momentName",
        stringResource(R.string.joystick_call_fixed), stringResource(effect.what), stringResource(effect.note), true, {},
    )
}

/** A profile's name and its line, as the strings hold them. */
private class ProfileText(val name: Int, val about: Int)

private val PROFILES = mapOf(
    JoystickProfile.FULL to ProfileText(R.string.joystick_profile_full, R.string.joystick_profile_full_about),
    JoystickProfile.MAP_AND_MUSIC to ProfileText(R.string.joystick_profile_map_music, R.string.joystick_profile_map_music_about),
    JoystickProfile.MAP_ONLY_MEDIA to ProfileText(R.string.joystick_profile_map_only, R.string.joystick_profile_map_only_about),
)

private val CONTROLS = mapOf(
    Control.LEFT to R.string.joystick_control_left,
    Control.RIGHT to R.string.joystick_control_right,
    Control.UP to R.string.joystick_control_up,
    Control.DOWN to R.string.joystick_control_down,
    Control.CENTER to R.string.joystick_control_center,
)

private val ACTIONS = mapOf(
    Action.NOTHING to R.string.joystick_action_nothing,
    Action.WHEEL_PREVIOUS to R.string.joystick_action_wheel_previous,
    Action.WHEEL_NEXT to R.string.joystick_action_wheel_next,
    Action.CONFIRM to R.string.joystick_action_confirm,
    Action.BACK to R.string.joystick_action_back,
    Action.HOME to R.string.joystick_action_home,
    Action.PLAY_PAUSE to R.string.joystick_action_play_pause,
    Action.NEXT_SONG to R.string.joystick_action_next_song,
    Action.PREVIOUS_SONG to R.string.joystick_action_previous_song,
    Action.VOLUME_UP to R.string.joystick_action_volume_up,
    Action.VOLUME_DOWN to R.string.joystick_action_volume_down,
    Action.ASSISTANT to R.string.joystick_action_assistant,
    Action.ZOOM_IN to R.string.joystick_action_zoom_in,
    Action.ZOOM_OUT to R.string.joystick_action_zoom_out,
    Action.SWAP_MAP_MUSIC to R.string.joystick_action_swap_map_music,
    Action.OPEN_NAVIGATION to R.string.joystick_action_open_map,
    Action.OPEN_MUSIC to R.string.joystick_action_open_music,
    Action.INFO_RING to R.string.joystick_action_info_ring,
)
