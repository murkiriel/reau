@file:Suppress("TooManyFunctions") // one small function per group of the screen; splitting them would only scatter the same thing
package com.reau.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.R
import com.reau.app.card.CardPainter
import com.reau.app.card.WallpaperChanges
import com.reau.app.card.WallpaperGalleryState
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperNotice
import com.reau.app.card.WallpaperPreview
import com.reau.app.data.RideDiagnostics
import com.reau.app.video.DashGlass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.reau.app.phone.HelmetMic
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.AppLanguages
import com.reau.app.settings.MapTheme
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.InfoSheet
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.NowChip
import com.reau.app.ui.components.PickSheet
import com.reau.app.ui.components.PickerRow
import com.reau.app.ui.components.REauTopBar
import com.reau.app.ui.components.RowAction
import com.reau.app.ui.components.SegmentedRow
import com.reau.app.ui.components.SettingsGroup
import com.reau.app.ui.components.StatusKind
import com.reau.app.ui.components.StepperRow
import com.reau.app.ui.components.SwitchRow
import com.reau.app.ui.components.ActionsRow
import com.reau.app.ui.components.color
import com.reau.app.ui.components.hairline
import kotlinx.coroutines.launch

/**
 * The settings: the "NA HORA" strip, the groups of every day (the dash, Waze's map, what the dash shows, the joystick,
 * the card, Android Auto), "Depuração" folded, and the credits at the end. Each switch's long text of before is whole
 * behind its (i); the titles and lines are short. [pod] is the pod side ([PodLook.podSide]): the pod mode draws the groups and lines that serve the Tripper Pod ([Serves], [SettingsSection]),
 * the dash mode (the default) exactly what it always drew.
 */
@Composable
fun SettingsScreen(
    settings: REauSettings,
    actions: SettingsActions,
    onOpenJoystick: () -> Unit = {},
    projectionOn: Boolean = false,
    pod: Boolean = false,
) {
    val change: (REauSettings) -> Unit = { actions.onSettings(it.sanitized()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val say: (String) -> Unit = { scope.launch { snackbar.showSnackbar(it) } }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.settings_title), actions.onBack, titleTag = "settings_title") { HelpAction(HelpScreenId.SETTINGS, pod) }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    // The groups of the mode (the dash's, as they always were, or the pod's): [SettingsSection.of].
                    for (section in SettingsSection.of(pod)) {
                        key(section) {
                            when (section) {
                                SettingsSection.NOW_STRIP -> NowStrip(pod)
                                // The type of the panel on the motorcycle (the Tripper Dash or the Tripper Pod), the first group, above the experimental ones; only the Dev build has it (PanelChoice).
                                SettingsSection.PANEL_TYPE -> PanelTypeGroup(settings, change, projectionOn)
                                // The experimental settings, at the top so they are easy to find; only a debug build has any (a release has no such section, not even its title).
                                SettingsSection.EXPERIMENTAL -> ExperimentalGroup(settings, change, pod = pod)
                                // Then REau's lock mode and the video's encoder: the two most important settings together (the lock mode first since 0.4.1, an official feature now).
                                SettingsSection.SCREEN_KEEP -> ScreenKeepGroup(settings, change)
                                SettingsSection.LANGUAGE -> LanguageGroup(actions.onLanguage)
                                SettingsSection.MAP -> MapGroup(settings, change)
                                SettingsSection.ON_DASH -> OnDashGroup(settings, change, pod)
                                SettingsSection.JOYSTICK -> JoystickGroup(settings, change, onOpenJoystick)
                                SettingsSection.VOICE -> VoiceGroup(settings, change)
                                SettingsSection.VIDEO_PROFILES -> VideoProfilesGroup(settings, change)
                                SettingsSection.CARD -> CardGroup(settings, change, actions)
                                SettingsSection.ANDROID_AUTO -> AndroidAutoGroup(settings, change)
                                SettingsSection.DEBUG -> DebugGroup(settings, change, actions, say, pod)
                                SettingsSection.UPDATE -> UpdateGroup(settings, change)
                            }
                        }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                    Snackbar(it, Modifier.testTag("snackbar"), shape = MaterialTheme.shapes.small)
                }
            }
        }
    }
}

/**
 * The language of the app: one line with the language now in use, written in its own language (or "the phone's" in the app's);
 * a tap opens the list (the phone's own on top, then each language in its own), a tap on one applies it at once and closes it.
 */
@Composable
private fun LanguageGroup(onLanguage: (AppLanguage) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Held here, not read from the system at each draw: choosing the language the phone already speaks (Portuguese on a
    // Portuguese phone, or back to the phone's own from it) changes no configuration, so the system recreates nothing and
    // nothing would redraw the line. A real change recreates the screen and this starts again from the saved choice.
    var chosen by remember { mutableStateOf(AppLanguages.current(context)) }
    // Not saved with the screen: the system recreates it right after a choice, and the list must not come back open.
    var choosing by remember { mutableStateOf(false) }
    SettingsGroup(R.drawable.ic_ms_tune, stringResource(R.string.group_language), listOf(
        {
            PickerRow(
                stringResource(R.string.language_title), stringResource(chosen.nameRes), { choosing = true }, "language",
                sub = stringResource(R.string.language_sub), now = true,
            )
        },
    ), tag = "group_language")
    if (choosing) {
        val all = AppLanguage.entries
        PickSheet(
            stringResource(R.string.language_title), all.map { stringResource(it.nameRes) to "language_${it.name}" }, all.indexOf(chosen),
            {
                choosing = false
                chosen = all[it]
                onLanguage(chosen)
            },
            { choosing = false }, tag = "language_sheet",
        )
    }
}

/** The strip on top: the NA HORA chip and what it means; a tap (or its (i)) opens the whole text. */
@Composable
private fun NowStrip(pod: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val shape = MaterialTheme.shapes.small
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, hairline(0.3f), shape).clickable(role = Role.Button) { open = true }
            .padding(horizontal = 12.dp, vertical = 10.dp).testTag("applies_next_time"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NowChip()
        Text(
            stringResource(R.string.settings_now_strip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.size(28.dp).clip(CircleShape).clickable(role = Role.Button) { open = true }.testTag("applies_next_time_info"),
            contentAlignment = Alignment.Center,
        ) { MsIcon(R.drawable.ic_ms_info, 20.dp, MaterialTheme.colorScheme.onSurfaceVariant, description = stringResource(R.string.cd_info)) }
    }
    if (open) {
        val text = if (pod) R.string.applies_next_time_pod else R.string.applies_next_time
        InfoSheet(Info(stringResource(R.string.settings_now_title), stringResource(text))) { open = false }
    }
}

/**
 * Waze's map: its theme (taken at once) and, right under it, the location for the theme by the sun. The dash's Wi-Fi
 * is not here (it has its own screen, from the main screen); nor is the bubble's choice with no route, now always the
 * pin with the time.
 */
@Composable
private fun MapGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    val themeSub = when (s.mapTheme) {
        MapTheme.AUTO -> R.string.map_theme_sub_auto
        MapTheme.DAY -> R.string.map_theme_sub_day
        MapTheme.NIGHT -> R.string.map_theme_sub_night
    }
    val themeNames = mapOf(
        MapTheme.AUTO to R.string.theme_auto_short, MapTheme.DAY to R.string.theme_day, MapTheme.NIGHT to R.string.theme_night,
    )
    val rows = buildList<@Composable () -> Unit> {
        add {
            SegmentedRow(
                stringResource(R.string.map_theme_title), MapTheme.entries.map { stringResource(themeNames.getValue(it)) to "theme_${it.name}" },
                MapTheme.entries.indexOf(s.mapTheme), { change(s.copy(mapTheme = MapTheme.entries[it])) },
                sub = stringResource(themeSub), now = true, tag = "map_theme",
                info = Info(stringResource(R.string.map_theme_title), stringResource(R.string.theme_auto)),
            )
        }
        add {
            // REau uses the location only with this on (on by default) and the permission given; it reads nothing before that.
            SwitchRow(
                stringResource(R.string.use_location_title), s.useLocation, { change(s.copy(useLocation = it)) }, "use_location", now = true,
                sub = stringResource(R.string.use_location_sub),
                info = Info(stringResource(R.string.use_location_title), stringResource(R.string.use_location)),
            )
        }
    }
    SettingsGroup(R.drawable.ic_ms_map, stringResource(R.string.group_map), rows, tag = "group_map")
}

/**
 * What the dash shows besides the picture: the phone's state, who calls, the song and the album's picture. The
 * manoeuvre, the distance and the real route (time left, the turn after the next) are not here: they are always on.
 * In the pod mode ([pod]) the group is "No Pod" and keeps the three lines that serve the pod ([onDashRows]): who is calling, the side of the road and the spoken alerts.
 */
@Composable
private fun OnDashGroup(s: REauSettings, change: (REauSettings) -> Unit, pod: Boolean) {
    val title = if (pod) R.string.group_on_pod else R.string.group_on_dash
    SettingsGroup(
        R.drawable.ic_ms_speed, stringResource(title), onDashRows(s, change, pod).map { it.content }, tag = if (pod) "group_on_pod" else "group_on_dash",
    )
}

/**
 * The lines of [OnDashGroup], each marked with the panel it is for, in the order they always had; [pod] picks the pod mode's (the others are not drawn there, [forMode]). Who is calling
 * feeds the pod's call notice too, so its line is the pod's as well, with a line of its own that does not say "on the dash"; the spoken alerts are the pod's with the words of the
 * two that happen without a dash. Tested on the JVM: [SettingsByPanelTest].
 */
internal fun onDashRows(s: REauSettings, change: (REauSettings) -> Unit, pod: Boolean): List<ModeRow> = listOf(
    // The phone's real battery, GPS and signal.
    ModeRow("dash_phone_status", Serves.DASH) {
        SettingSwitch(
            R.string.phone_status_title, R.string.phone_status_sub, R.string.dash_phone_status, s.dashPhoneStatus, "dash_phone_status",
            now = true,
        ) {
            change(s.copy(dashPhoneStatus = it))
        }
    },
    // Android Auto is told at the next start. No (i) on "Quem está ligando": its line says all there is to say.
    ModeRow("dash_caller", Serves.BOTH) {
        SwitchRow(
            stringResource(R.string.caller_title), s.dashCaller, { change(s.copy(dashCaller = it)) }, "dash_caller",
            sub = stringResource(if (pod) R.string.caller_sub_pod else R.string.caller_sub),
        )
    },
    ModeRow("dash_music", Serves.DASH) {
        SwitchRow(
            stringResource(R.string.music_title), s.dashMusic, { change(s.copy(dashMusic = it)) }, "dash_music",
            sub = stringResource(R.string.music_sub),
            info = Info(stringResource(R.string.music_title), stringResource(R.string.dash_music)),
        )
    },
    ModeRow("dash_album_art", Serves.DASH) {
        SettingSwitch(R.string.album_art_title, R.string.album_art_sub, R.string.dash_album_art, s.dashAlbumArt, "dash_album_art", now = true) {
            change(s.copy(dashAlbumArt = it))
        }
    },
    // The dash's own ring: hidden, the dash stops sending the map mode's buttons, but it is cleaner; off by default.
    ModeRow("dash_maneuver_ring", Serves.DASH) {
        SettingSwitch(R.string.ring_title, R.string.ring_sub, R.string.dash_ring, s.maneuverRing, "dash_maneuver_ring", now = true) {
            change(s.copy(maneuverRing = it))
        }
    },
    // The volume card at the top of the dash's video: read at each volume change (LiveSides.volumeCard), the switch off takes the card away at once.
    ModeRow("dash_volume_card", Serves.DASH) {
        SettingSwitch(R.string.volume_card_title, R.string.volume_card_sub, R.string.volume_card, s.volumeCard, "dash_volume_card", now = true) {
            change(s.copy(volumeCard = it))
        }
    },
    // The call card at the top of the dash's video, in the place of the dash's own call screen: read at each change of the call (LiveSides), applied at once.
    ModeRow("dash_call_card", Serves.DASH) {
        SettingSwitch(R.string.call_card_title, R.string.call_card_sub, R.string.call_card, s.callCard, "dash_call_card", now = true) {
            change(s.copy(callCard = it))
        }
    },
    // The side of the road, for the arrows Android Auto gives no direction or side to (a roundabout without one, a U-turn): automatic or chosen.
    ModeRow("driving_side", Serves.BOTH) { DrivingSideChoice(s, change) },
    ModeRow("no_dash_stop", Serves.DASH) { NoDashStop(s, change) },
    // The notices said in the headset: off by default; read at each phrase, so it counts at once.
    ModeRow("spoken_alerts", Serves.BOTH) {
        SettingSwitch(
            R.string.spoken_alerts_title, R.string.spoken_alerts_sub, if (pod) R.string.spoken_alerts_pod else R.string.spoken_alerts, s.spokenAlerts,
            "spoken_alerts", now = true,
        ) {
            change(s.copy(spokenAlerts = it))
        }
    },
).forMode(pod)

/** The joystick: its page, answering calls and Gemini. */
@Composable
private fun JoystickGroup(s: REauSettings, change: (REauSettings) -> Unit, onOpenJoystick: () -> Unit) {
    SettingsGroup(R.drawable.ic_ms_gamepad, stringResource(R.string.group_joystick), listOf(
        { NavRow(stringResource(R.string.joystick_nav_title), onOpenJoystick, "open_joystick", sub = stringResource(R.string.joystick_nav_sub)) },
        {
            // Read at each press of the joystick (LiveSides.phoneCalls).
            SettingSwitch(R.string.answer_title, R.string.by_joystick_sub, R.string.answer_calls, s.answerCalls, "answer_calls", now = true) {
                change(s.copy(answerCalls = it))
            }
        },
        { SettingSwitch(R.string.gemini_title, R.string.by_joystick_sub, R.string.gemini, s.gemini, "gemini") { change(s.copy(gemini = it)) } },
        {
            // Read at each tap of the joystick (DashSession.actionEcho, LiveTuning.Step.JOYSTICK).
            SettingSwitch(R.string.action_echo_title, R.string.action_echo_sub, R.string.action_echo, s.actionEcho, "actionEcho", now = true) {
                change(s.copy(actionEcho = it))
            }
        },
        {
            // Read at each tap of the joystick (LiveSides.legend, LiveTuning.Step.JOYSTICK).
            SettingSwitch(
                R.string.joystick_legend_title, R.string.joystick_legend_sub, R.string.joystick_legend, s.joystickLegend, "joystickLegend", now = true,
            ) {
                change(s.copy(joystickLegend = it))
            }
        },
    ), tag = "group_joystick")
}

/**
 * The voice of Android Auto for the pod mode (the owner's decision of 11/12/2026, D2): the same setting that the dash mode has in the joystick's group as "Gemini" (`gemini`), in a group
 * of its own, with no "by the joystick" (the pod has none). Drawn in the pod mode only ([Serves.POD], [SettingsSection.VOICE]): the pod's session passes the voice to Android Auto behind this switch
 * (PodSides), as the dash's session does. The dash mode keeps its line where and as it was.
 */
@Composable
private fun VoiceGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    val rows = voiceRows(s, change, rememberHelmetMic(), rememberMicrophoneGranted())
    SettingsGroup(R.drawable.ic_ms_smartphone, stringResource(R.string.group_voice), rows.map { it.content }, tag = "group_voice")
}

/**
 * The lines of [VoiceGroup]: one, the pod's. Its words under the switch say what is wrong, in this order: the microphone permission is missing ([microphoneGranted] false, with the switch on),
 * or no helmet headset is known to be there ([helmet], the wind's notice: the phone's microphone listens). Words, not a card or a sound: the rider reads them at the bench, and the ride log says
 * the wind at each listening. The defaults say nothing is known: no notice.
 */
internal fun voiceRows(
    s: REauSettings, change: (REauSettings) -> Unit, helmet: HelmetMic.Presence = HelmetMic.Presence.UNKNOWN, microphoneGranted: Boolean = true,
): List<ModeRow> = listOf(
    ModeRow("gemini", Serves.POD) {
        SettingSwitch(R.string.voice_gemini_title, voiceSub(s.gemini, helmet, microphoneGranted), R.string.voice_gemini_info,
            s.gemini, "gemini") { change(s.copy(gemini = it)) }
    },
)

/**
 * The video's pace first (REau or Original, [VideoPaceChoice]: the one choice), then the two profiles, each by its name and one short line, the navigation
 * profiles that choose between them, then the rate control mode and the keyframe's interval, always in sight. Everything but the pace is shown and locked.
 */
@Composable
private fun VideoProfilesGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingsGroup(R.drawable.ic_ms_tune, stringResource(R.string.group_video_profiles), listOf(
        { VideoPaceChoice(s, change) },
        { ProfileNameRow(R.string.profile_a_title, R.string.profile_a_sub, "profile_a") },
        { ProfileNameRow(R.string.profile_b_title, R.string.profile_b_sub, "profile_b") },
        { NavProfileRows() },
        { BitrateModeRow() },
        { KeyframeRow(s) },
    ), tag = "group_video_profiles")
}

/**
 * The card mode's picture: the picture of the gallery the rider is looking at, as the dash is sent it (the finished frame the app keeps), the gallery of small pictures (the rider's own and
 * the examples: one marked is the fixed wallpaper, two or more are the slides, with their interval), the problem with it if there is one, picking another, back to the test picture.
 */
@Composable
private fun CardGroup(s: REauSettings, change: (REauSettings) -> Unit, settingsActions: SettingsActions) {
    val context = LocalContext.current
    val gallery = remember { WallpaperImaging.galleryOf(context) }
    val state = rememberGalleryState(gallery).value
    val looked = state?.focus
    val actions = listOfNotNull(
        RowAction(stringResource(R.string.action_card_pick), "card_pick", R.drawable.ic_ms_add_photo_alternate, onClick = settingsActions.onPickCardImage),
        // The editor works on the kept copy of the picture the rider is looking at (a photo he chose, or an example): the built-in grid has no photo to adjust.
        RowAction(stringResource(R.string.action_wallpaper_adjust), "card_adjust", R.drawable.ic_ms_crop, onClick = settingsActions.onAdjustCard)
            .takeIf { looked != null },
        // Only a picture of the rider's own is removed; the examples are the app's.
        RowAction(stringResource(R.string.action_wallpaper_remove), "card_remove", R.drawable.ic_ms_delete, danger = true) {
            settingsActions.onGalleryDelete(looked!!)
        }
            .takeIf { looked != null && WallpaperGalleryState.isUserId(looked) },
        // "Voltar ao padrão": back to our own test picture, which stays until a picture is marked. Always there: the
        // wallpaper is for the rider's own pictures and for the test picture on the dash.
        RowAction(stringResource(R.string.action_card_legibility), "card_legibility", R.drawable.ic_ms_restart_alt) {
            change(s.copy(cardImage = REauSettings.DEFAULT_CARD))
            settingsActions.onCardReset()
        },
    )
    val problem = WallpaperNotice.problem.collectAsStateWithLifecycle().value
    val rows = listOfNotNull<@Composable () -> Unit>(
        {
            ActionsRow(
                stringResource(R.string.card_title), actions, tag = "card_now",
                info = Info(stringResource(R.string.card_title), stringResource(R.string.card_info)),
            )
        },
        { CardPreview(s.cardImage) },
        state?.let { shown -> { WallpaperGalleryRow(shown, gallery, settingsActions.onGalleryLook, settingsActions.onGalleryMark) } },
        state?.takeIf { it.marked.size >= 2 }?.let { shown -> { SlideIntervalRow(shown.interval, settingsActions.onSlideInterval) } },
        problem?.let { found ->
            {
                ActionsRow(
                    stringResource(R.string.warn_wallpaper_title),
                    listOf(RowAction(stringResource(R.string.action_understood), "card_problem_dismiss", null) { WallpaperNotice.clear() }),
                    sub = stringResource(WallpaperProblemText.of(found)), tag = "card_problem",
                )
            }
        },
    )
    SettingsGroup(R.drawable.ic_ms_image, stringResource(R.string.group_card), rows, tag = "group_card")
}

/**
 * The picture as the dash will be sent it: the real frame the app keeps of the gallery's picture being looked at ([CardPainter.preview]), read off the main thread; it is read again as soon as
 * anything of the wallpaper changes ([WallpaperChanges]: the observed number, not the file's date read while composing, which nothing made the screen look at again).
 */
@Composable
private fun CardPreview(image: String?) {
    val context = LocalContext.current
    val gallery = remember { WallpaperImaging.galleryOf(context) }
    val version = WallpaperChanges.version.collectAsStateWithLifecycle().value
    val preview by produceState<WallpaperPreview<ImageBitmap>?>(null, image, version) {
        value = withContext(Dispatchers.IO) {
            WallpaperPreview.of({ RideDiagnostics.log("wallpaper", "the preview could not be made (${it.javaClass.simpleName})") }) {
                CardPainter.preview(context, gallery, image)?.asImageBitmap()
            }
        }
    }
    // The old picture stays only while the new one is being made; once it was not made, it is the words that are there, not the picture before it.
    if (preview == WallpaperPreview.Unavailable) {
        Text(
            stringResource(R.string.card_preview_unavailable), Modifier.fillMaxWidth().padding(16.dp).testTag("card_preview_unavailable"),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    (preview as? WallpaperPreview.Ready)?.picture?.let {
        Image(
            it, stringResource(R.string.card_preview_description),
            Modifier.fillMaxWidth().padding(16.dp).aspectRatio(DashGlass.FRAME_W.toFloat() / DashGlass.FRAME_H)
                .clip(MaterialTheme.shapes.small).testTag("card_preview"),
        )
    }
}
