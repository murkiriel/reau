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
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.AppLanguages
import com.reau.app.settings.MapTheme
import com.reau.app.settings.REauSettings
import com.reau.app.ui.components.Info
import com.reau.app.ui.components.InfoSheet
import com.reau.app.ui.components.MsIcon
import com.reau.app.ui.components.NavRow
import com.reau.app.ui.components.NowChip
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
 * behind its (i); the titles and lines are short.
 */
@Composable
fun SettingsScreen(
    settings: REauSettings,
    actions: SettingsActions,
    onOpenJoystick: () -> Unit = {},
    projectionOn: Boolean = false,
) {
    val change: (REauSettings) -> Unit = { actions.onSettings(it.sanitized()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val say: (String) -> Unit = { scope.launch { snackbar.showSnackbar(it) } }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            REauTopBar(stringResource(R.string.settings_title), actions.onBack, titleTag = "settings_title") { HelpAction(HelpScreenId.SETTINGS) }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    NowStrip()
                    // The type of the panel on the motorcycle (the Tripper Dash or the Tripper Pod), the first group, above the experimental ones; only the Dev build has it (PanelChoice).
                    PanelTypeGroup(settings, change, projectionOn, actions.onPanelChosen)
                    // The experimental settings, at the top so they are easy to find; only a debug build has any (a release has no such section, not even its title).
                    ExperimentalGroup(settings, change)
                    // Then REau's lock mode and the video's encoder: the two most important settings together (the lock mode first since 0.4.1, an official feature now).
                    ScreenKeepGroup(settings, change)
                    LanguageGroup(actions.onLanguage)
                    MapGroup(settings, change)
                    OnDashGroup(settings, change)
                    JoystickGroup(settings, change, onOpenJoystick)
                    VideoProfilesGroup(settings, change)
                    CardGroup(settings, change, actions)
                    AndroidAutoGroup(settings, change)
                    DebugGroup(settings, change, actions, say)
                    UpdateGroup(settings, change)
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) {
                    Snackbar(it, Modifier.testTag("snackbar"), shape = MaterialTheme.shapes.small)
                }
            }
        }
    }
}

/** The language of the app: the phone's own, Portuguese, English, Spanish or Hindi; the screens are redrawn at once. */
@Composable
private fun LanguageGroup(onLanguage: (AppLanguage) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val names = mapOf(
        AppLanguage.AUTO to R.string.language_auto, AppLanguage.PT to R.string.language_pt, AppLanguage.EN to R.string.language_en,
        AppLanguage.ES to R.string.language_es, AppLanguage.HI to R.string.language_hi,
    )
    // Held here, not read from the system at each draw: choosing the language the phone already speaks (Portuguese on a
    // Portuguese phone, or back to Automatic from it) changes no configuration, so the system recreates nothing and
    // nothing would redraw the highlight. A real change recreates the screen and this starts again from the saved choice.
    var chosen by remember { mutableStateOf(AppLanguages.current(context)) }
    SettingsGroup(R.drawable.ic_ms_tune, stringResource(R.string.group_language), listOf(
        {
            SegmentedRow(
                stringResource(R.string.language_title), AppLanguage.entries.map { stringResource(names.getValue(it)) to "language_${it.name}" },
                AppLanguage.entries.indexOf(chosen), {
                    chosen = AppLanguage.entries[it]
                    onLanguage(chosen)
                },
                sub = stringResource(R.string.language_sub), now = true, tag = "language",
            )
        },
    ), tag = "group_language")
}

/** The strip on top: the NA HORA chip and what it means; a tap (or its (i)) opens the whole text. */
@Composable
private fun NowStrip() {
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
    if (open) InfoSheet(Info(stringResource(R.string.settings_now_title), stringResource(R.string.applies_next_time))) { open = false }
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
 */
@Composable
private fun OnDashGroup(s: REauSettings, change: (REauSettings) -> Unit) {
    SettingsGroup(R.drawable.ic_ms_speed, stringResource(R.string.group_on_dash), listOf<@Composable () -> Unit>(
        // The phone's real battery, GPS and signal.
        {
            SettingSwitch(
                R.string.phone_status_title, R.string.phone_status_sub, R.string.dash_phone_status, s.dashPhoneStatus, "dash_phone_status",
                now = true,
            ) {
                change(s.copy(dashPhoneStatus = it))
            }
        },
        // Android Auto is told at the next start. No (i) on "Quem está ligando": its line says all there is to say.
        {
            SwitchRow(
                stringResource(R.string.caller_title), s.dashCaller, { change(s.copy(dashCaller = it)) }, "dash_caller",
                sub = stringResource(R.string.caller_sub),
            )
        },
        {
            SwitchRow(
                stringResource(R.string.music_title), s.dashMusic, { change(s.copy(dashMusic = it)) }, "dash_music",
                sub = stringResource(R.string.music_sub),
                info = Info(stringResource(R.string.music_title), stringResource(R.string.dash_music)),
            )
        },
        {
            SettingSwitch(R.string.album_art_title, R.string.album_art_sub, R.string.dash_album_art, s.dashAlbumArt, "dash_album_art", now = true) {
                change(s.copy(dashAlbumArt = it))
            }
        },
        // The dash's own ring: hidden, the dash stops sending the map mode's buttons, but it is cleaner; off by default.
        {
            SettingSwitch(R.string.ring_title, R.string.ring_sub, R.string.dash_ring, s.maneuverRing, "dash_maneuver_ring", now = true) {
                change(s.copy(maneuverRing = it))
            }
        },
        // The volume card at the top of the dash's video: read at each volume change (LiveSides.volumeCard), the switch off takes the card away at once.
        {
            SettingSwitch(R.string.volume_card_title, R.string.volume_card_sub, R.string.volume_card, s.volumeCard, "dash_volume_card", now = true) {
                change(s.copy(volumeCard = it))
            }
        },
        // The call card at the top of the dash's video, in the place of the dash's own call screen: read at each change of the call (LiveSides), applied at once.
        {
            SettingSwitch(R.string.call_card_title, R.string.call_card_sub, R.string.call_card, s.callCard, "dash_call_card", now = true) {
                change(s.copy(callCard = it))
            }
        },
        // The side of the road, for the arrows Android Auto gives no direction or side to (a roundabout without one, a U-turn): automatic or chosen.
        { DrivingSideChoice(s, change) },
        { NoDashStop(s, change) },
        // The notices said in the headset: off by default; read at each phrase, so it counts at once.
        {
            SettingSwitch(R.string.spoken_alerts_title, R.string.spoken_alerts_sub, R.string.spoken_alerts, s.spokenAlerts, "spoken_alerts", now = true) {
                change(s.copy(spokenAlerts = it))
            }
        },
    ), tag = "group_on_dash")
}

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
