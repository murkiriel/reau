package com.reau.app.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.reau.app.dash.DashTrial
import com.reau.app.dash.DashTrials
import com.reau.app.dash.NoTimeTrial
import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.video.FrameFit
import com.reau.app.video.PodLandscapeSize
import com.reau.app.video.PodOrientation
import com.reau.app.video.RectPx

/** The preferences of one own fit: its switch, mode, crop size, crop place (x, y), move (x, y), zoom and the four cover bands. */
@Suppress("LongParameterList") // the twelve preferences of one fit, named once
private class OwnFitKeys(
    val on: String, val fit: String, val crop: String, val x: String, val y: String, val moveX: String, val moveY: String,
    val zoom: String, val coverTop: String, val coverBottom: String, val coverLeft: String, val coverRight: String,
)

/** Keeps [REauSettings] in the app's preferences. What is saved and what is loaded is always sanitized. */
@Suppress("TooManyFunctions") // load, save and the small once-only conservative-video step; splitting them would only scatter the keys
class SettingsStore(
    private val prefs: SharedPreferences,
    /** Whether the phone is of the list of makers where REau's lock mode comes on from the factory ([com.reau.app.ui.KeepAliveGuide.lockListed]); a test passes its own. */
    private val lockListed: () -> Boolean = { runCatching { com.reau.app.ui.KeepAliveGuide.lockListed() }.getOrDefault(false) },
    /** Whether the phone's processor is a MediaTek one, where the video encoder's default is Android's software one ([MediaTekPhone.current]; the app passes [MediaTekPhone.currentKept], so the system's codec list is read once per build of Android); a test passes its own. */
    private val mediaTek: () -> Boolean = { MediaTekPhone.current },
    /** The build whose defaults a missing key reads and whose rules [REauSettings.sanitized] applies: the app's own ([com.reau.app.BuildConfig.DEBUG]); a test passes the other one (a release's keys of the group Avançado start off, the Dev build's on). */
    private val debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG,
    /** Whether there are trips on this phone: then the rider had turned their recording on before the notice of the trips was made ([tripHistoryOnce]); a test passes its own. */
    private val tripsKept: () -> Boolean = { false },
    /** Whether this is a new install with the terms accepted ([InstallStore.answeredByBirth]), which needs no answer to record its trips; asked only while none is stored. */
    private val answeredByBirth: () -> Boolean = { false },
) {

    fun load(): REauSettings {
        conservativeVideoOnce()
        ringCardsOnce()
        lockModeOnce()
        videoEncoderOnce()
        tripHistoryOnce()
        val loaded = loadAllButThePlaces()
        val content = loaded.content
        // The default place only while that fit was never saved; a crop saved centred has no place stored.
        val defaults = REauSettings.defaultsOf(debugBuild)
        val appsDefault = defaults.appsFit.takeUnless { prefs.contains(KEY_FIT) }
        val menuDefault = defaults.menuFit.takeUnless { prefs.contains(KEY_MENU_FIT) }
        val kept = loaded.menuFitKept.placed(content, KEY_MENU_CROP_X, KEY_MENU_CROP_Y, KEY_MENU_CROP_CENTER_X, KEY_MENU_CROP_CENTER_Y, menuDefault)
        return loaded.withAppsFit(loaded.appsFit.placed(content, KEY_CROP_X, KEY_CROP_Y, KEY_CROP_CENTER_X, KEY_CROP_CENTER_Y, appsDefault))
            .copy(
                menuFit = kept.takeIf { loaded.menuFit != null }, menuFitKept = kept,
                navFit = loaded.navFit.placedOwn(content, NAV_KEYS, defaults.navFit),
                tripHistoryAnswered = loaded.tripHistoryAnswered || answeredByBirth(),
            )
            .sanitized(debugBuild)
    }

    /**
     * A phone whose settings were saved by a version before the conservative video gets the conservative
     * video once (the defaults of [REauSettings]), with the newer protocol on;
     * the rest stays as it was. Everything saved from then on carries the mark, and is kept.
     */
    private fun conservativeVideoOnce() {
        if (prefs.contains(KEY_CONSERVATIVE_VIDEO) || newInstall()) return
        val d = REauSettings()
        prefs.edit {
            putVideo(d)
            putBoolean(KEY_AA_NEW_PROTOCOL, d.aaNewProtocol)
        }
    }

    /**
     * From 12/11/2026 to 21/11/2026 the info ring started with three cards (rain, wind and thunder),
     * and a phone saved before that with "every card" was moved to the three once. Since 21/11/2026 every card is the default again (the owner's
     * phone's settings made the defaults), so nothing is moved any more: the rider's cards are left as they are and only the mark is written, as
     * before, so the setting is never touched by this again.
     */
    private fun ringCardsOnce() {
        if (prefs.contains(KEY_RING_CARDS) || newInstall()) return
        prefs.edit { putBoolean(KEY_RING_CARDS, true) }
    }

    /**
     * The lock mode's default depends on the phone's maker since 0.4.1 ([REauSettings.lockModeDefault]: on for the makers of the list, off for the others). A phone
     * that already made its choice keeps it: the mark below is stored since 0.3.100 with every save, so wherever it is the stored value is the rider's, on or off.
     * A phone with settings stored and no mark never chose (every save writes every key, so a build before 0.3.100 left `lock_mode_on=false` there without asking, and
     * one before the function left nothing): it gets the maker's default once, and the mark. A new install (nothing stored) reads the maker's default until its first
     * save, which stores it with the mark.
     */
    private fun lockModeOnce() {
        if (prefs.contains(KEY_LOCK_MODE_0_3_100) || newInstall()) return
        prefs.edit {
            putBoolean(KEY_LOCK_MODE, REauSettings.lockModeDefault(lockListed()))
            putBoolean(KEY_LOCK_MODE_0_3_100, true)
        }
    }

    /**
     * The video encoder's default depends on the phone's processor since 0.4.1 ([MediaTekPhone.encoderDefault]: Android's software encoder on MediaTek, the phone's own on any other), and
     * it only counts while the rider never chose one: the mark [KEY_VIDEO_ENCODER_CHOSEN] says he did, and is written by [save] only when the encoder the rider hands it is not the one
     * in force (a save that changes something else leaves the encoder unchosen, even though it writes the key as it writes every key). A phone with settings stored and no
     * [KEY_VIDEO_ENCODER_0_4_1] is one of a build before this rule, which stored the encoder with every save: `SOFTWARE` there could only be the rider's choice (the default then was
     * the phone's own), so it is kept as chosen; `PHONE` or nothing is not a choice, and reads the default. The mark of the rule is written then, once. A new install (nothing stored)
     * reads the default until its first save, which writes the rule's mark and no choice.
     */
    private fun videoEncoderOnce() {
        if (prefs.contains(KEY_VIDEO_ENCODER_0_4_1) || newInstall()) return
        prefs.edit {
            if (prefs.getString(KEY_VIDEO_ENCODER, null) == VideoEncoder.SOFTWARE.name) putBoolean(KEY_VIDEO_ENCODER_CHOSEN, true)
            putBoolean(KEY_VIDEO_ENCODER_0_4_1, true)
        }
    }

    /**
     * The trips are on from the factory and nothing is recorded before the rider answers the notice of the trips ([KEY_TRIP_HISTORY_ANSWERED]). A phone with settings stored and no such mark is one of a build before the notice:
     * there every save wrote `trip_history`, so a `false` alone does not say that the rider turned it off; with no `trip_history` at all, trips on the phone were brought back from a file, which answers nothing. `true` is the rider's own turning on, and with trips on the phone a `false` is a turning off: both count as answered,
     * and stay as they are. Anything else is asked: the `false` that was never chosen goes, and the default is read. The public 0.5.0 never wrote the key.
     */
    private fun tripHistoryOnce() {
        if (prefs.contains(KEY_TRIP_HISTORY_ANSWERED) || newInstall()) return
        val answered = prefs.getBoolean(KEY_TRIP_HISTORY, false) || prefs.contains(KEY_TRIP_HISTORY) && tripsKept()
        prefs.edit {
            putBoolean(KEY_TRIP_HISTORY_ANSWERED, answered)
            if (!answered) remove(KEY_TRIP_HISTORY)
        }
    }

    /**
     * Whether nothing of the rider's settings is stored: an empty file, or one that holds only what [navFitLeftHandOnce] writes at the very first start (its mark and the crop's place), which
     * makes no install an old one for the once-only steps above.
     */
    private fun newInstall(): Boolean = prefs.all.keys.all { it in WRITTEN_BY_FIRST_START }

    /**
     * The one-time check of the navigation fit ([LeftHandNavFit]), made at the start of the app ([com.reau.app.REauApp]). Once the check has decided (the mark [KEY_NAV_LEFT_HAND_CHECKED])
     * it never runs again, and [side] is not even read. [side] is the side of the road when something says it (the rider's choice, the SIM's country, the mobile network's) and null when nothing
     * does: then nothing is decided and nothing is marked, so the next start tries again. [log] gets the verdict's line.
     *
     * On a factory fit (the new one, or the old one every phone that saved before has stored) the fit goes to [LeftHandNavFit.target]: in left-hand traffic 75% with the crop's place at 0 px,
     * in right-hand traffic (old factory fit only) the new factory fit; a fit of the rider's own and the new factory fit in right-hand traffic are not touched. Only the keys that differ are
     * written (the crop's size, its place), with the mark: the rest of the fit and of the settings stays, and the fit assistant's "never saved a fit" state is not changed by this (the fit's mode
     * is never written here). The factory fit is judged on what [load] gives. Returns whether the fit was changed.
     */
    fun navFitLeftHandOnce(side: () -> DrivingSide?, log: (String) -> Unit): Boolean {
        if (prefs.getBoolean(KEY_NAV_LEFT_HAND_CHECKED, false)) return false
        val current = load().navFit
        val verdict = LeftHandNavFit.verdict(current, side())
        log(verdict.line)
        if (!verdict.marked) return false
        val target = LeftHandNavFit.target(verdict)
        prefs.edit {
            if (target != null) {
                if (target.cropPercent != current.cropPercent) putInt(NAV_KEYS.crop, target.cropPercent)
                if (target.cropX != current.cropX) putPlace(NAV_KEYS.x, target.cropX)
                if (target.cropY != current.cropY) putPlace(NAV_KEYS.y, target.cropY)
            }
            putBoolean(KEY_NAV_LEFT_HAND_CHECKED, true)
        }
        return target != null
    }

    /** The encoder in force: the rider's when he chose one, else the phone's default ([MediaTekPhone.encoderDefault]). An unknown stored name is no choice either. */
    private fun encoderInForce(): VideoEncoder {
        val storedName = prefs.getString(KEY_VIDEO_ENCODER, null)
        val chosen = if (prefs.getBoolean(KEY_VIDEO_ENCODER_CHOSEN, false)) VideoEncoder.entries.firstOrNull { it.name == storedName } else null
        return chosen ?: MediaTekPhone.encoderDefault(mediaTek())
    }

    /**
     * Whether the encoder in force is the MediaTek phones' default and not a choice: no choice made, on a MediaTek phone. Read by the ride log, which then says `default: MediaTek`.
     * Nothing says it on any other phone, where the default is the phone's own as always.
     */
    private fun encoderIsMediaTekDefault(): Boolean = !prefs.getBoolean(KEY_VIDEO_ENCODER_CHOSEN, false) && mediaTek()

    /**
     * Whether the first-time fit assistant of the "Tela do Android Auto" opens by itself: only on a phone that never saved a fit. A phone that
     * already has one stored (every phone that saved any setting before 13/11/2026 has, the owner's own too) is never asked; a new install is, until
     * the assistant is finished or skipped ([fitAssistantSeen]) or a fit that is not the factory one is saved. Asking writes nothing.
     */
    fun fitAssistantPending(): Boolean = !fitAssistantDone(ownFit = false)

    /** The assistant was finished or skipped: it never opens by itself again (the rider can still open it by hand). */
    fun fitAssistantSeen() = prefs.edit { putBoolean(KEY_FIT_ASSISTANT, true) }

    /**
     * REau already asked Android for the notification permission (Ligar or the permissions page asked, or it was found granted): from then on a
     * blocked app is a refusal and the main screen's alert card says so; before it, on a clean install, nobody has refused anything and the card
     * stays away ([com.reau.app.ui.AlertRoute]). Asking writes nothing.
     */
    fun notificationsAsked(): Boolean = prefs.getBoolean(KEY_NOTIFICATIONS_ASKED, false)

    fun notificationsAskedNow() = prefs.edit { putBoolean(KEY_NOTIFICATIONS_ASKED, true) }

    /**
     * Ligar already opened the app's page in Android after a refusal with no window ([StartAsks.openAppPageAfter]): it does not open it again at
     * every Ligar of a rider who refused on purpose. Ligar erases the mark when it has nothing to ask, so a later refusal opens the page once more.
     */
    fun startAppPageOpened(): Boolean = prefs.getBoolean(KEY_START_APP_PAGE_OPENED, false)

    fun startAppPageOpenedNow() = prefs.edit { putBoolean(KEY_START_APP_PAGE_OPENED, true) }

    /** Erases the mark; writes nothing when it is not there. */
    fun startAppPageForget() {
        if (prefs.contains(KEY_START_APP_PAGE_OPENED)) prefs.edit { remove(KEY_START_APP_PAGE_OPENED) }
    }

    /** The mark once it is written; before it, whether a fit is stored. [ownFit]: a fit that is not the factory one is being saved. */
    private fun fitAssistantDone(ownFit: Boolean): Boolean = when {
        ownFit -> true
        prefs.contains(KEY_FIT_ASSISTANT) -> prefs.getBoolean(KEY_FIT_ASSISTANT, true)
        else -> FIT_KEYS.any { prefs.contains(it) }
    }

    /**
     * Whether [s] carries a fit of the rider's own: any of the three fits is not the factory one (the menu's kept fit follows the menu's while that is on). The navigation's factory fit
     * in left-hand traffic ([LeftHandNavFit.LEFT_HAND_FIT], which the first-start check puts there) is a factory fit too, so a save of anything else does not end the fit assistant.
     */
    private fun ownFit(s: REauSettings): Boolean {
        val factory = REauSettings()
        return s.appsFit != factory.appsFit || (s.navFit != factory.navFit && s.navFit != LeftHandNavFit.LEFT_HAND_FIT) || s.menuFit != factory.menuFit
    }

    /** The stream's own settings, with the mark that the conservative video was given. */
    private fun SharedPreferences.Editor.putVideo(s: REauSettings) {
        putInt(KEY_CLOCK, s.clockSlowPercent)
        putString(KEY_BITRATE_MODE, s.bitrateMode.name)
        putInt(KEY_KEYFRAME, s.keyframeSec)
        putBoolean(KEY_CONSERVATIVE_VIDEO, true)
    }

    /**
     * The crop's place in pixels; saved before as a percent of the slack (the old keys), it is brought to
     * the same pixel FrameFit.centerCrop took, so nothing moves.
     */
    @Suppress("LongParameterList") // the two keys, the two old ones and the default: one call per fit
    private fun FitParams.placed(content: RectPx, keyX: String, keyY: String, oldX: String, oldY: String, default: FitParams?): FitParams {
        val (w, h) = FrameFit.cropSize(content, cropPercent)
        return copy(cropX = place(keyX, oldX, content.w - w, default?.cropX), cropY = place(keyY, oldY, content.h - h, default?.cropY))
    }

    /** An own fit's place from its keys; with the fit never saved, the default's. */
    private fun FitParams.placedOwn(content: RectPx, keys: OwnFitKeys, default: FitParams): FitParams =
        placed(content, keys.x, keys.y, NO_KEY, NO_KEY, default.takeUnless { prefs.contains(keys.fit) })

    /** With nothing stored, the default place (AppDefaultsTest), not the centre. */
    private fun place(key: String, old: String, slack: Int, default: Int?): Int? = when {
        prefs.contains(key) -> prefs.getInt(key, 0)
        prefs.contains(old) -> slack * prefs.getInt(old, 0) / PERCENT
        else -> default
    }

    /** The navigation apps' own fit as stored (the place is read by [placed]); with nothing stored, [default]. */
    private fun ownFit(keys: OwnFitKeys, default: FitParams) = FitParams(
        fitOr(prefs.getString(keys.fit, null), default.fit), prefs.getInt(keys.crop, default.cropPercent), null, null,
        prefs.getInt(keys.moveX, default.moveX), prefs.getInt(keys.moveY, default.moveY),
        prefs.getInt(keys.zoom, default.zoom), coverOf(keys, default.cover),
    )

    private fun coverOf(keys: OwnFitKeys, default: FrameFit.Cover) = FrameFit.Cover(
        prefs.getInt(keys.coverTop, default.top), prefs.getInt(keys.coverBottom, default.bottom),
        prefs.getInt(keys.coverLeft, default.left), prefs.getInt(keys.coverRight, default.right),
    )

    private fun SharedPreferences.Editor.putZoomCover(zoom: Int, cover: FrameFit.Cover, keys: OwnFitKeys) {
        putInt(keys.zoom, zoom)
        putInt(keys.coverTop, cover.top)
        putInt(keys.coverBottom, cover.bottom)
        putInt(keys.coverLeft, cover.left)
        putInt(keys.coverRight, cover.right)
    }

    private fun SharedPreferences.Editor.putOwnFit(p: FitParams, keys: OwnFitKeys) {
        remove(keys.on)      // the switch of before: the navigation's own fit is the only one now
        putString(keys.fit, p.fit.name)
        putInt(keys.crop, p.cropPercent)
        putPlace(keys.x, p.cropX)
        putPlace(keys.y, p.cropY)
        putInt(keys.moveX, p.moveX)
        putInt(keys.moveY, p.moveY)
        putZoomCover(p.zoom, p.cover, keys)
    }

    /**
     * The app menu's own fit as stored; with nothing stored, [default] when [on]. With [on] null the switch is
     * not asked: the fit as it was kept, on or off.
     */
    private fun menuFitOr(default: FitParams, on: Boolean?): FitParams? =
        if (on != null && !prefs.getBoolean(KEY_MENU_FIT_ON, on)) null else FitParams(
            fitOr(prefs.getString(KEY_MENU_FIT, null), default.fit), prefs.getInt(KEY_MENU_CROP, default.cropPercent),
            null, null,
            prefs.getInt(KEY_MENU_MOVE_X, default.moveX), prefs.getInt(KEY_MENU_MOVE_Y, default.moveY),
            prefs.getInt(MENU_KEYS.zoom, default.zoom), coverOf(MENU_KEYS, default.cover),
        )



    @Suppress("LongMethod") // one line per setting, in the order of the class
    private fun loadAllButThePlaces(): REauSettings {
        val defaults = REauSettings.defaultsOf(debugBuild)
        return REauSettings(
            density = prefs.getInt(KEY_DENSITY, defaults.density),
            podDensity = prefs.getInt(KEY_POD_DENSITY, defaults.podDensity),
            podResolution = prefs.getInt(KEY_POD_RESOLUTION, defaults.podResolution),
            podOrientation = PodOrientation.ofDegrees(prefs.getInt(KEY_POD_ORIENTATION, defaults.podOrientation.degrees)),
            podLandscapeSize = enumOr(prefs.getString(KEY_POD_LANDSCAPE_SIZE, null), defaults.podLandscapeSize),
            podDistanceUnit = enumOr(prefs.getString(KEY_POD_DISTANCE_UNIT, null), defaults.podDistanceUnit),
            marginW = prefs.getInt(KEY_MARGIN_W, defaults.marginW),
            marginH = prefs.getInt(KEY_MARGIN_H, defaults.marginH),
            fit = fitOr(prefs.getString(KEY_FIT, null), defaults.fit),
            cropPercent = prefs.getInt(KEY_CROP, defaults.cropPercent),
            moveX = prefs.getInt(KEY_MOVE_X, defaults.moveX),
            moveY = prefs.getInt(KEY_MOVE_Y, defaults.moveY),
            zoom = prefs.getInt(APPS_KEYS.zoom, defaults.zoom),
            cover = coverOf(APPS_KEYS, defaults.cover),
            menuFit = menuFitOr(defaults.menuFit ?: defaults.appsFit, defaults.menuFit != null),
            menuFitKept = menuFitOr(defaults.menuFitKept, on = null) ?: defaults.menuFitKept,
            navFit = ownFit(NAV_KEYS, defaults.navFit),
            // The pace, the ceiling and the picture of the video are fixed ([REauSettings.sanitized]): the keys older builds stored (video_fps, video_cap_bps, video_frame,
            // video_profile, video_pace_fps, experiment_fps63, fps_ceiling, stream_bitrate) are neither read nor written, and are left in the file.
            // An unknown or missing name is REau's pace.
            videoPace = enumOr(prefs.getString(KEY_VIDEO_PACE, null), defaults.videoPace),
            bitrateMode = enumOr(prefs.getString(KEY_BITRATE_MODE, null), defaults.bitrateMode),
            keyframeSec = prefs.getInt(KEY_KEYFRAME, defaults.keyframeSec),
            clockSlowPercent = prefs.getInt(KEY_CLOCK, defaults.clockSlowPercent),
            recordVideo = prefs.getBoolean(KEY_RECORD_VIDEO, defaults.recordVideo),
            recordSessions = prefs.getBoolean(KEY_RECORD_SESSIONS, defaults.recordSessions),
            // Nothing stored is the built-in wallpaper; the legibility card chosen is stored as "".
            cardImage = if (!prefs.contains(KEY_CARD_IMAGE)) defaults.cardImage else prefs.getString(KEY_CARD_IMAGE, null)?.ifEmpty { null },
            mapTheme = enumOr(prefs.getString(KEY_MAP_THEME, null), defaults.mapTheme),
            drivingSideMode = enumOr(prefs.getString(KEY_DRIVING_SIDE, null), defaults.drivingSideMode),
            maneuverData = prefs.getBoolean(KEY_MANEUVER_DATA, defaults.maneuverData),
            maneuverFpsProfile = prefs.getBoolean(KEY_MANEUVER_FPS_PROFILE, defaults.maneuverFpsProfile),
            speedFpsProfile = prefs.getBoolean(KEY_SPEED_FPS_PROFILE, defaults.speedFpsProfile),
            navProfileMode = enumOr(prefs.getString(KEY_NAV_PROFILE_MODE, null), defaults.navProfileMode),
            autoJoinWifi = prefs.getBoolean(KEY_AUTO_JOIN_WIFI, defaults.autoJoinWifi),
            detailedLog = prefs.getBoolean(KEY_DETAILED_LOG, defaults.detailedLog),
            rideLog = prefs.getBoolean(KEY_RIDE_LOG, defaults.rideLog),
            useLocation = prefs.getBoolean(KEY_USE_LOCATION, defaults.useLocation),
            logKeepDays = prefs.getInt(KEY_LOG_KEEP_DAYS, defaults.logKeepDays),
            noDashStopMinutes = prefs.getInt(KEY_NO_DASH_STOP_MINUTES, defaults.noDashStopMinutes),
            resumeAfterKill = prefs.getBoolean(KEY_RESUME_AFTER_KILL, defaults.resumeAfterKill),
            quietReaction = prefs.getBoolean(KEY_QUIET_REACTION, defaults.quietReaction),
            googleHeadUnit = prefs.getBoolean(KEY_GOOGLE_HEAD_UNIT, defaults.googleHeadUnit),
            aaVehicle = enumOr(prefs.getString(KEY_AA_VEHICLE, null), defaults.aaVehicle),
            mapCropAlways = prefs.getBoolean(Advanced.MAP_CROP, defaults.mapCropAlways),
            tripperPod = prefs.getBoolean(KEY_TRIPPER_POD, defaults.tripperPod),
            // The rider's choice, or the phone's default while he never chose one (an unknown or missing name is no choice).
            videoEncoder = encoderInForce(),
            videoEncoderMediaTekDefault = encoderIsMediaTekDefault(),
            answerCalls = prefs.getBoolean(KEY_ANSWER_CALLS, defaults.answerCalls),
            phoneTouch = prefs.getBoolean(KEY_PHONE_TOUCH, defaults.phoneTouch),
            dashMusic = prefs.getBoolean(KEY_DASH_MUSIC, defaults.dashMusic),
            dashCaller = prefs.getBoolean(KEY_DASH_CALLER, defaults.dashCaller),
            gemini = prefs.getBoolean(KEY_GEMINI, defaults.gemini),
            aaNewProtocol = prefs.getBoolean(KEY_AA_NEW_PROTOCOL, defaults.aaNewProtocol),
            joystick = (prefs.getString(KEY_JOYSTICK, defaults.joystick) ?: defaults.joystick).let {
                // The map-mode choices saved before the one-tap joystick are forgotten, until the page is saved;
                // nothing saved is the default page, kept whole.
                val saved = prefs.contains(KEY_JOYSTICK)
                if (!saved || prefs.getBoolean(KEY_JOYSTICK_ONE_TAP, false)) it else com.reau.app.aa.JoystickBindings.withoutMapChoices(it)
            },
            // An absent or unknown name is the full profile: today's page.
            joystickProfile = com.reau.app.aa.JoystickProfile.of(prefs.getString(KEY_JOYSTICK_PROFILE, null)),
            actionEcho = prefs.getBoolean(KEY_ACTION_ECHO, defaults.actionEcho),
            joystickLegend = prefs.getBoolean(KEY_JOYSTICK_LEGEND, defaults.joystickLegend),
            volumeCard = prefs.getBoolean(KEY_VOLUME_CARD, defaults.volumeCard),
            callCard = prefs.getBoolean(KEY_CALL_CARD, defaults.callCard),
            clearAaFocus = prefs.getBoolean(KEY_CLEAR_AA_FOCUS, defaults.clearAaFocus),
            dashMask = prefs.getBoolean(KEY_DASH_MASK, defaults.dashMask),
            spokenAlerts = prefs.getBoolean(KEY_SPOKEN_ALERTS, defaults.spokenAlerts),
            statsOverlay = prefs.getBoolean(KEY_STATS_OVERLAY, defaults.statsOverlay),
            statsX = prefs.getInt(KEY_STATS_X, defaults.statsX),
            statsY = prefs.getInt(KEY_STATS_Y, defaults.statsY),
            statsSize = prefs.getInt(KEY_STATS_SIZE, defaults.statsSize),
            buttonOverlay = prefs.getBoolean(KEY_BUTTON_OVERLAY, defaults.buttonOverlay),
            buttonX = prefs.getInt(KEY_BUTTON_X, defaults.buttonX),
            buttonY = prefs.getInt(KEY_BUTTON_Y, defaults.buttonY),
            buttonSize = prefs.getInt(KEY_BUTTON_SIZE, defaults.buttonSize),
            fpsTestCard = prefs.getBoolean(KEY_FPS_TEST_CARD, defaults.fpsTestCard),
            fpsTestCardFps = prefs.getInt(KEY_FPS_TEST_CARD_FPS, defaults.fpsTestCardFps),
            msClock = prefs.getBoolean(KEY_MS_CLOCK, defaults.msClock),
            msClockX = prefs.getInt(KEY_MS_CLOCK_X, defaults.msClockX),
            msClockY = prefs.getInt(KEY_MS_CLOCK_Y, defaults.msClockY),
            msClockSize = prefs.getInt(KEY_MS_CLOCK_SIZE, defaults.msClockSize),
            dashPhoneStatus = prefs.getBoolean(KEY_DASH_PHONE_STATUS, defaults.dashPhoneStatus),
            dashAlbumArt = prefs.getBoolean(KEY_DASH_ALBUM_ART, defaults.dashAlbumArt),
            maneuverRing = prefs.getBoolean(KEY_MANEUVER_RING, defaults.maneuverRing),
            dashWeather = prefs.getBoolean(KEY_DASH_WEATHER, defaults.dashWeather),
            infoRing = prefs.getBoolean(KEY_INFO_RING, defaults.infoRing),
            infoRingData = prefs.getInt(KEY_INFO_RING_DATA, defaults.infoRingData).let {
                if (it == com.reau.app.weather.RingData.BEFORE_PHONE_CARDS) com.reau.app.weather.RingData.ALL else it
            },
            infoRingCarousel = prefs.getBoolean(KEY_INFO_RING_CAROUSEL, defaults.infoRingCarousel),
            infoRingSeconds = prefs.getInt(KEY_INFO_RING_SECONDS, defaults.infoRingSeconds),
            infoRingInPlace = prefs.getBoolean(KEY_INFO_RING_IN_PLACE, defaults.infoRingInPlace),
            infoTitle = prefs.getBoolean(KEY_INFO_TITLE, defaults.infoTitle),
            webView = prefs.getBoolean(KEY_WEB_VIEW, defaults.webView),
            webTouch = prefs.getBoolean(KEY_WEB_TOUCH, defaults.webTouch),
            webAudio = WebAudioMode.entries.firstOrNull { it.name == prefs.getString(KEY_WEB_AUDIO, null) } ?: defaults.webAudio,
            lockMode = if (prefs.contains(KEY_LOCK_MODE)) prefs.getBoolean(KEY_LOCK_MODE, false) else REauSettings.lockModeDefault(lockListed()),
            updateNotice = prefs.getBoolean(KEY_UPDATE_NOTICE, defaults.updateNotice),
            dashTrials = TrialSet(DashTrial.entries.filter { prefs.getBoolean(it.key, false) }.toSet()),
            noTimeTrial = prefs.getString(Advanced.NO_TIME, null).let { stored -> NoTimeTrial.entries.find { it.key == stored } ?: NoTimeTrial.AS_NOW },
            tripHistory = prefs.getBoolean(KEY_TRIP_HISTORY, defaults.tripHistory),
            tripHistoryAnswered = prefs.getBoolean(KEY_TRIP_HISTORY_ANSWERED, defaults.tripHistoryAnswered),
            parkedPlace = prefs.getBoolean(KEY_PARKED_PLACE, defaults.parkedPlace),
        ).sanitized(debugBuild)
    }

    @Suppress("LongMethod") // one straight run of setup/serialization; cutting it adds indirection and no clarity
    fun save(settings: REauSettings) {
        val s = settings.sanitized(debugBuild)
        // Read before the fit below is written: from then on a fit is always stored.
        val assistantDone = fitAssistantDone(ownFit(s))
        // The encoder the rider hands in is a choice when it is not the one already in force (every save writes the key, and the settings come back from the store as they were read), or when it
        // is the software one and no longer marked as the MediaTek default: the screen takes the mark away when the rider taps, so tapping "Software" while it was already in force by the default
        // is a choice too.
        val encoderChosen = prefs.getBoolean(KEY_VIDEO_ENCODER_CHOSEN, false) || s.videoEncoder != encoderInForce() ||
            (s.videoEncoder == VideoEncoder.SOFTWARE && !s.videoEncoderMediaTekDefault)
        prefs.edit {
            putBoolean(KEY_FIT_ASSISTANT, assistantDone)
            // The frame size and the cluster experiment are no longer kept.
            remove(OLD_KEY_RESOLUTION)
            remove(OLD_KEY_CLUSTER)
            // Discarding the start of a stream was taken out; what it saved goes.
            remove(OLD_KEY_DISCARD_START)
            remove(OLD_KEY_REDUCTION)
            // The slower Android Auto was taken out; what it saved goes.
            remove(OLD_KEY_AA_SLOW_PACE)
            remove(OLD_KEY_AA_SLOW_PACE_FPS)
            // The blurred background at the edges was taken out; what it saved goes.
            remove(OLD_KEY_BLURRED_FILL)
            remove(OLD_KEY_KEYFRAME_CAP)
            remove(OLD_KEY_LIGHTER_PROFILE_B)
            remove(OLD_KEY_ANALOG_STOPS_VIDEO)
            remove(OLD_KEY_STRONGER_VIDEO)
            remove(OLD_KEY_STRONGER_VIDEO_ON)
            remove(OLD_KEY_REACT_STALLED_OUTPUT)
            remove(OLD_KEY_RAISED_LIMITS)
            remove(OLD_KEY_CONTAIN_BIG_FRAMES)
            remove(OLD_KEY_TRIAL_COVER_TWICE)
            remove(OLD_KEY_BAR_MAP)
            remove(OLD_KEY_BAR_MAP_FIRST)
            remove(OLD_KEY_AUTO_CROP)
            remove(OLD_KEY_FIXED_CROP)
            remove(OLD_KEY_PACE_PACKETS)
            remove(OLD_KEY_SEND_ON_CHANGE)
            remove(OLD_KEY_LIGHT_VIDEO)
            remove(OLD_KEY_INSIST)
            // "Entrada rápida no modo mapa", "Aparecer como o emulador do Google" and "Anunciar como moto" became native, with no switch, on 16/12/2026; what they saved goes (with the keys of their own history).
            remove(OLD_KEY_FAST_NAV_ENTRY)
            remove(OLD_KEY_FAST_NAV_ENTRY_ON)
            remove(OLD_KEY_DHU_IDENTITY)
            remove(OLD_KEY_DHU_IDENTITY_0_5_0)
            remove(OLD_KEY_ANNOUNCE_MOTORCYCLE)
            // The Tripper Pod's two trial keys (where the finger lands, and the arrow with no distance as 0 m) were taken out on 17/12/2026: the touch is fixed (measured from the usable rectangle's corner) and a maneuver with no distance is not sent; what they saved goes.
            remove(OLD_KEY_POD_TOUCH_OFFSET)
            remove(OLD_KEY_POD_ZERO_METERS)
            putInt(KEY_DENSITY, s.density)
            putInt(KEY_POD_DENSITY, s.podDensity)
            putInt(KEY_POD_RESOLUTION, s.podResolution)
            putInt(KEY_POD_ORIENTATION, s.podOrientation.degrees)
            putString(KEY_POD_LANDSCAPE_SIZE, s.podLandscapeSize.name)
            putString(KEY_POD_DISTANCE_UNIT, s.podDistanceUnit.name)
            putInt(KEY_MARGIN_W, s.marginW)
            putInt(KEY_MARGIN_H, s.marginH)
            putString(KEY_FIT, s.fit.name)
            putInt(KEY_CROP, s.cropPercent)
            putPlace(KEY_CROP_X, s.cropX)
            putPlace(KEY_CROP_Y, s.cropY)
            // The percents of before are read once, at the first load after the update
            remove(KEY_CROP_CENTER_X)
            remove(KEY_CROP_CENTER_Y)
            remove(KEY_MENU_CROP_CENTER_X)
            remove(KEY_MENU_CROP_CENTER_Y)
            putInt(KEY_MOVE_X, s.moveX)
            putInt(KEY_MOVE_Y, s.moveY)
            putZoomCover(s.zoom, s.cover, APPS_KEYS)
            putBoolean(KEY_MENU_FIT_ON, s.menuFit != null)
            s.menuFitKept.let { m ->
                putString(KEY_MENU_FIT, m.fit.name)
                putInt(KEY_MENU_CROP, m.cropPercent)
                putPlace(KEY_MENU_CROP_X, m.cropX)
                putPlace(KEY_MENU_CROP_Y, m.cropY)
                putInt(KEY_MENU_MOVE_X, m.moveX)
                putInt(KEY_MENU_MOVE_Y, m.moveY)
                putZoomCover(m.zoom, m.cover, MENU_KEYS)
            }
            putOwnFit(s.navFit, NAV_KEYS)
            putVideo(s)
            putBoolean(KEY_RECORD_VIDEO, s.recordVideo)
            putBoolean(KEY_RECORD_SESSIONS, s.recordSessions)
            putString(KEY_CARD_IMAGE, s.cardImage.orEmpty())
            putString(KEY_MAP_THEME, s.mapTheme.name)
            putString(KEY_DRIVING_SIDE, s.drivingSideMode.name)
            putString(KEY_VIDEO_PACE, s.videoPace.name)
            putBoolean(KEY_MANEUVER_DATA, s.maneuverData)
            putBoolean(KEY_MANEUVER_FPS_PROFILE, s.maneuverFpsProfile)
            putBoolean(KEY_SPEED_FPS_PROFILE, s.speedFpsProfile)
            putString(KEY_NAV_PROFILE_MODE, s.navProfileMode.name)
            putBoolean(KEY_AUTO_JOIN_WIFI, s.autoJoinWifi)
            putBoolean(KEY_DETAILED_LOG, s.detailedLog)
            putBoolean(KEY_RIDE_LOG, s.rideLog)
            putBoolean(KEY_USE_LOCATION, s.useLocation)
            putInt(KEY_LOG_KEEP_DAYS, s.logKeepDays)
            putInt(KEY_NO_DASH_STOP_MINUTES, s.noDashStopMinutes)
            putBoolean(KEY_RESUME_AFTER_KILL, s.resumeAfterKill)
            putBoolean(KEY_QUIET_REACTION, s.quietReaction)
            remove(OLD_KEY_QUIET_REACTION)
            DashTrial.entries.forEach { putBoolean(it.key, it in s.dashTrials.on) }
            remove(OLD_KEY_PICTURE_SOONER)
            remove(OLD_KEY_PICTURE_SOONER_CHOICE)
            putString(Advanced.NO_TIME, s.noTimeTrial.key)
            putBoolean(KEY_TRIP_HISTORY, s.tripHistory)
            putBoolean(KEY_TRIP_HISTORY_ANSWERED, s.tripHistoryAnswered)
            putBoolean(KEY_PARKED_PLACE, s.parkedPlace)
            putBoolean(KEY_GOOGLE_HEAD_UNIT, s.googleHeadUnit)
            putString(KEY_AA_VEHICLE, s.aaVehicle.name)
            putBoolean(Advanced.MAP_CROP, s.mapCropAlways)
            putBoolean(KEY_TRIPPER_POD, s.tripperPod)
            putString(KEY_VIDEO_ENCODER, s.videoEncoder.name)
            putBoolean(KEY_VIDEO_ENCODER_CHOSEN, encoderChosen)
            putBoolean(KEY_VIDEO_ENCODER_0_4_1, true)
            putBoolean(KEY_ANSWER_CALLS, s.answerCalls)
            putBoolean(KEY_PHONE_TOUCH, s.phoneTouch)
            putBoolean(KEY_DASH_MUSIC, s.dashMusic)
            putBoolean(KEY_DASH_CALLER, s.dashCaller)
            putBoolean(KEY_GEMINI, s.gemini)
            putBoolean(KEY_AA_NEW_PROTOCOL, s.aaNewProtocol)
            putString(KEY_JOYSTICK, s.joystick)
            putBoolean(KEY_JOYSTICK_ONE_TAP, true)
            putString(KEY_JOYSTICK_PROFILE, s.joystickProfile.name)
            // The ring-hiding switches went (hiding the ring never worked on the dash); their old keys go with them.
            remove(KEY_HIDE_RING_MEDIA)
            remove(KEY_RING_ALWAYS_OFF)
            putBoolean(KEY_ACTION_ECHO, s.actionEcho)
            putBoolean(KEY_JOYSTICK_LEGEND, s.joystickLegend)
            putBoolean(KEY_VOLUME_CARD, s.volumeCard)
            putBoolean(KEY_CALL_CARD, s.callCard)
            putBoolean(KEY_CLEAR_AA_FOCUS, s.clearAaFocus)
            putBoolean(KEY_DASH_MASK, s.dashMask)
            putBoolean(KEY_SPOKEN_ALERTS, s.spokenAlerts)
            putBoolean(KEY_STATS_OVERLAY, s.statsOverlay)
            putInt(KEY_STATS_X, s.statsX)
            putInt(KEY_STATS_Y, s.statsY)
            putInt(KEY_STATS_SIZE, s.statsSize)
            putBoolean(KEY_BUTTON_OVERLAY, s.buttonOverlay)
            putInt(KEY_BUTTON_X, s.buttonX)
            putInt(KEY_BUTTON_Y, s.buttonY)
            putInt(KEY_BUTTON_SIZE, s.buttonSize)
            putBoolean(KEY_FPS_TEST_CARD, s.fpsTestCard)
            putInt(KEY_FPS_TEST_CARD_FPS, s.fpsTestCardFps)
            putBoolean(KEY_MS_CLOCK, s.msClock)
            putInt(KEY_MS_CLOCK_X, s.msClockX)
            putInt(KEY_MS_CLOCK_Y, s.msClockY)
            putInt(KEY_MS_CLOCK_SIZE, s.msClockSize)
            putBoolean(KEY_DASH_PHONE_STATUS, s.dashPhoneStatus)
            putBoolean(KEY_DASH_ALBUM_ART, s.dashAlbumArt)
            putBoolean(KEY_MANEUVER_RING, s.maneuverRing)
            putBoolean(KEY_DASH_WEATHER, s.dashWeather)
            putBoolean(KEY_INFO_RING, s.infoRing)
            putInt(KEY_INFO_RING_DATA, s.infoRingData)
            putBoolean(KEY_RING_CARDS, true)
            putBoolean(KEY_INFO_RING_CAROUSEL, s.infoRingCarousel)
            putInt(KEY_INFO_RING_SECONDS, s.infoRingSeconds)
            putBoolean(KEY_INFO_RING_IN_PLACE, s.infoRingInPlace)
            putBoolean(KEY_INFO_TITLE, s.infoTitle)
            putBoolean(KEY_WEB_VIEW, s.webView)
            putBoolean(KEY_WEB_TOUCH, s.webTouch)
            putString(KEY_WEB_AUDIO, s.webAudio.name)
            putBoolean(KEY_LOCK_MODE, s.lockMode)
            putBoolean(KEY_LOCK_MODE_0_3_100, true)
            putBoolean(KEY_UPDATE_NOTICE, s.updateNotice)
        }
        // Every change of a setting comes through here (the screen, with the projection on too): the dash's trials in force follow it. A release takes none ([DashTrials.apply]).
        DashTrials.apply(s.dashTrials.on, s.noTimeTrial, debugBuild)
    }

    /** A crop's place, or none when it is centred. */
    private fun SharedPreferences.Editor.putPlace(key: String, place: Int?) {
        if (place == null) remove(key) else putInt(key, place)
    }

    /** A saved fit; the "fill the dome" of before reads as the whole picture, the nearest left. */
    private fun fitOr(name: String?, default: Fit): Fit = if (name == "FILL_DOME") Fit.WHOLE_VISIBLE else enumOr(name, default)

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    companion object {
        const val FILE = "settings"
        private const val OLD_KEY_RESOLUTION = "resolution"
        private const val KEY_DENSITY = "density"
        private const val KEY_POD_DENSITY = "pod_density"
        private const val KEY_POD_RESOLUTION = "pod_resolution"
        private const val KEY_POD_ORIENTATION = "pod_orientation"
        private const val KEY_POD_LANDSCAPE_SIZE = "pod_landscape_size"
        private const val KEY_POD_DISTANCE_UNIT = "pod_distance_unit"
        private const val KEY_VIDEO_PACE = "video_pace_mode"
        private const val KEY_MARGIN_W = "margin_w"
        private const val KEY_MARGIN_H = "margin_h"
        private const val KEY_FIT = "fit"
        private const val KEY_CROP = "crop_percent"
        private const val KEY_CROP_CENTER_X = "crop_center_x"
        private const val KEY_CROP_CENTER_Y = "crop_center_y"
        private const val KEY_FIT_ASSISTANT = "fit_assistant_done_20261113"
        private const val KEY_NAV_LEFT_HAND_CHECKED = "nav_fit_left_hand_checked_20261216"
        private const val KEY_NOTIFICATIONS_ASKED = "notifications_asked_20261124"
        private const val KEY_START_APP_PAGE_OPENED = "start_app_page_opened_20261124"
        private const val KEY_MOVE_X = "move_x"
        private const val KEY_MOVE_Y = "move_y"
        /** The preferences of the navigation apps' own fit. */
        private val NAV_KEYS = ownKeys("nav")
        private val MENU_KEYS = ownKeys("menu")

        /** The apps' own fields' preferences for the zoom and the cover. */
        private val APPS_KEYS = ownKeys("apps")

        private fun ownKeys(name: String) =
            OwnFitKeys(
                "${name}_fit_on", "${name}_fit", "${name}_crop_percent", "${name}_crop_x", "${name}_crop_y", "${name}_move_x", "${name}_move_y",
                "${name}_zoom", "${name}_cover_top", "${name}_cover_bottom", "${name}_cover_left", "${name}_cover_right",
            )

        /** The preferences that say a fit was saved: the apps', the navigation apps' and the app menu's mode. */
        private val FIT_KEYS = listOf(KEY_FIT, NAV_KEYS.fit, MENU_KEYS.fit)

        /** What [navFitLeftHandOnce] can be the first to write in a new install. */
        private val WRITTEN_BY_FIRST_START = setOf(KEY_NAV_LEFT_HAND_CHECKED, NAV_KEYS.x)

        /** No key: a fit that never had old percent keys to read (the place is stored in pixels from the start). */
        private const val NO_KEY = ""
        private const val KEY_MENU_FIT_ON = "menu_fit_on"
        private const val KEY_MENU_FIT = "menu_fit"
        private const val KEY_MENU_CROP = "menu_crop_percent"
        private const val KEY_MENU_CROP_CENTER_X = "menu_crop_center_x"
        private const val KEY_MENU_CROP_CENTER_Y = "menu_crop_center_y"
        private const val KEY_CROP_X = "crop_x"
        private const val KEY_CROP_Y = "crop_y"
        private const val KEY_MENU_CROP_X = "menu_crop_x"
        private const val KEY_MENU_CROP_Y = "menu_crop_y"
        private const val PERCENT = 100
        private const val KEY_MENU_MOVE_X = "menu_move_x"
        private const val KEY_MENU_MOVE_Y = "menu_move_y"
        private const val KEY_BITRATE_MODE = "bitrate_mode"
        private const val KEY_KEYFRAME = "keyframe_sec"
        private const val OLD_KEY_REDUCTION = "reduction_filter"
        private const val OLD_KEY_DISCARD_START = "discard_start"
        private const val KEY_CONSERVATIVE_VIDEO = "conservative_video_20261010"
        private const val KEY_CLOCK = "clock_slow_percent"
        private const val KEY_RECORD_VIDEO = "record_video"
        private const val KEY_RECORD_SESSIONS = "record_sessions"
        private const val KEY_CARD_IMAGE = "card_image"
        private const val KEY_MAP_THEME = "map_theme"
        private const val KEY_DRIVING_SIDE = "driving_side_mode"
        private const val KEY_MANEUVER_DATA = "maneuver_data"
        private const val KEY_MANEUVER_FPS_PROFILE = "maneuver_fps_profile"
        private const val KEY_SPEED_FPS_PROFILE = "speed_fps_profile"
        private const val KEY_NAV_PROFILE_MODE = "nav_profile_mode"
        private const val KEY_AUTO_JOIN_WIFI = "auto_join_wifi"
        private const val KEY_DETAILED_LOG = "detailed_log"
        private const val KEY_RIDE_LOG = "ride_log"
        private const val KEY_USE_LOCATION = "use_location"
        private const val KEY_LOG_KEEP_DAYS = "log_keep_days"
        private const val KEY_NO_DASH_STOP_MINUTES = "no_dash_stop_minutes"
        /** The switches that became the app's fixed behaviour on 01/12/2026 (the keyframe's cap, the lighter profile B, the analog screen): what an older version stored is never read and is cleared at the next save. */
        private const val OLD_KEY_KEYFRAME_CAP = "keyframe_cap"
        private const val OLD_KEY_LIGHTER_PROFILE_B = "lighter_profile_b"
        private const val OLD_KEY_ANALOG_STOPS_VIDEO = "analog_stops_video"
        /** "Vídeo mais leve" (02/12/2026), a debug build's test the owner removed on 03/12/2026 ("não compensa"): what an older build stored is never read and is cleared at the next save. */
        private const val OLD_KEY_LIGHT_VIDEO = "light_video"
        /** "Insistir quando o painel não responde ao ligar", a debug build's switch until 01/01/2027: the app always insists now; what was stored is never read and is cleared at the next save. */
        private const val OLD_KEY_INSIST = "key_insist"
        /** The two switches that became the app's fixed behaviour on 02/12/2026 (the packets paced 2 ms apart, only what changed sent to the dash): what an older version stored is never read and is cleared at the next save. */
        private const val OLD_KEY_PACE_PACKETS = "pace_packets"
        private const val OLD_KEY_SEND_ON_CHANGE = "send_on_change"
        /** The switch of the small packet after each picture, taken out (31/12/2026: the app decides it, [com.reau.app.dash.PictureCloser]): never read, and the next save removes both names. */
        private const val OLD_KEY_PICTURE_SOONER = "trial_picture_sooner"
        private const val OLD_KEY_PICTURE_SOONER_CHOICE = "trial_picture_sooner_choice"
        private const val KEY_ANSWER_CALLS = "answer_calls"
        private const val KEY_PHONE_TOUCH = "phone_touch"
        private const val KEY_DASH_MUSIC = "dash_music"
        private const val KEY_DASH_CALLER = "dash_caller"
        private const val KEY_DASH_MASK = "dash_mask"
        private const val KEY_SPOKEN_ALERTS = "spoken_alerts"
        private const val KEY_STATS_OVERLAY = "stats_overlay"
        private const val KEY_STATS_X = "stats_x"
        private const val KEY_STATS_Y = "stats_y"
        private const val KEY_STATS_SIZE = "stats_size"
        private const val KEY_BUTTON_OVERLAY = "button_overlay"
        private const val KEY_BUTTON_X = "button_x"
        private const val KEY_BUTTON_Y = "button_y"
        private const val KEY_BUTTON_SIZE = "button_size"
        private const val KEY_FPS_TEST_CARD = "fps_test_card"
        private const val KEY_FPS_TEST_CARD_FPS = "fps_test_card_fps"
        private const val KEY_MS_CLOCK = "ms_clock"
        private const val KEY_MS_CLOCK_X = "ms_clock_x"
        private const val KEY_MS_CLOCK_Y = "ms_clock_y"
        private const val KEY_MS_CLOCK_SIZE = "ms_clock_size"
        private const val KEY_DASH_PHONE_STATUS = "dash_phone_status"
        private const val KEY_DASH_ALBUM_ART = "dash_album_art"
        private const val KEY_MANEUVER_RING = "maneuver_ring"
        /** The switch of "Trocar o recorte automaticamente" and the one crop of when it was off, taken out (the picture says the screen in every build): never read, and the next save removes both. */
        private const val OLD_KEY_AUTO_CROP = "autoCrop"
        private const val OLD_KEY_FIXED_CROP = "fixedCrop"
        /** The switch of "Reconhecer o mapa pela barra do Android Auto", taken out (the bar is read in every build): never read, and the next save removes both names it had. */
        private const val OLD_KEY_BAR_MAP = "barMapOn"
        private const val OLD_KEY_BAR_MAP_FIRST = "bar_map"
        private const val KEY_DASH_WEATHER = "dash_weather"
        private const val KEY_PARKED_PLACE = "parked_place"
        private const val KEY_INFO_RING = "info_ring"
        private const val KEY_INFO_RING_DATA = "info_ring_data"
        private const val KEY_RING_CARDS = "info_ring_cards_20261112"
        private const val KEY_INFO_RING_CAROUSEL = "info_ring_carousel"
        private const val KEY_INFO_RING_SECONDS = "info_ring_seconds"
        private const val KEY_INFO_RING_IN_PLACE = "info_ring_in_place"
        private const val KEY_INFO_TITLE = "infoTitle"
        private const val KEY_WEB_VIEW = "web_view"
        private const val KEY_WEB_TOUCH = "web_touch"
        private const val KEY_WEB_AUDIO = "web_audio"
        private const val KEY_GEMINI = "gemini"
        /** "Anunciar como moto" (20/11/2026 to 16/12/2026), gone: never read, and the next save removes it. Its successor has [KEY_AA_VEHICLE]: a new key, so nobody inherits what this one stored. */
        private const val OLD_KEY_ANNOUNCE_MOTORCYCLE = "announce_motorcycle"
        private const val OLD_KEY_POD_TOUCH_OFFSET = "pod_touch_offset"
        private const val OLD_KEY_POD_ZERO_METERS = "pod_zero_meters"
        // A new name in 0.3.96: the three choices of the lit screen became one switch that is off by default, and what the 0.3.9x builds saved with every other setting
        // (`screen_keep`, `screen_keep_on`, `screen_keep_lock_ui`, `screen_keep_mode`) must not hold it: they stay in the file unread.
        private const val KEY_LOCK_MODE = "lock_mode_on"
        /** The mark that the lock mode was turned on once for the phones that stored it off before it came on by default ([lockModeOnce]). */
        private const val KEY_LOCK_MODE_0_3_100 = "lock_mode_on_0_3_100"
        private const val KEY_UPDATE_NOTICE = "update_notice"
        private const val KEY_TRIP_HISTORY = "trip_history"
        private const val KEY_TRIP_HISTORY_ANSWERED = "trip_history_answered"
        private const val KEY_RESUME_AFTER_KILL = "resume_after_kill"
        /** A new key since the reaction starts off (30/12/2026): the old one, "quiet_reaction", was written on with every save, so it does not tell a choice from the default. */
        private const val KEY_QUIET_REACTION = "quiet_reaction_chosen"
        private const val OLD_KEY_QUIET_REACTION = "quiet_reaction"
        /** "Vídeo mais forte", native since 26/12/2026 (512 and 256 kbps, with no switch): the switch from 25/12/2026, on by default; never read, and the next save removes it. */
        private const val OLD_KEY_STRONGER_VIDEO_ON = "stronger_video_default_on"
        /** The key of that switch before 25/12/2026; the same. */
        private const val OLD_KEY_STRONGER_VIDEO = "stronger_video"
        /** The switch of "Entrada rápida no modo mapa" from 10/12/2026 to 16/12/2026, native now: never read, and the next save removes it. */
        private const val OLD_KEY_FAST_NAV_ENTRY_ON = "fast_nav_entry_on"
        /** The key of that switch before 10/12/2026; the same. */
        private const val OLD_KEY_FAST_NAV_ENTRY = "fast_nav_entry"
        /** "Aparecer como o emulador do Google" (10/12/2026 to 16/12/2026), gone: never read, and the next save removes it. Its successor, "Apresentar-se como Desktop Head Unit do Google", has [KEY_GOOGLE_HEAD_UNIT]: a new key, so nobody inherits what this one stored. */
        private const val OLD_KEY_DHU_IDENTITY = "dhu_identity"
        /** The mark that the identity was turned on once for the test builds ([OLD_KEY_DHU_IDENTITY]); the same. */
        private const val OLD_KEY_DHU_IDENTITY_0_5_0 = "dhu_identity_on_0_5_0"
        /** "Apresentar-se como Desktop Head Unit do Google" (18/12/2026), in the group "Avançado": on by default in the Dev build only (a file with no key reads the build's default), off in a release. */
        private const val KEY_GOOGLE_HEAD_UNIT = "present_as_google_head_unit"
        /** "Como o REau se apresenta ao Android Auto" (25/12/2026), `MOTORCYCLE` or `CAR`; no key, or an unknown name, is a motorcycle. */
        private const val KEY_AA_VEHICLE = "android_auto_vehicle"
        /** The switch of "Reagir à saída de vídeo parada" (15/12/2026 to 26/12/2026), taken out with the reaction: never read, and the next save removes it. */
        private const val OLD_KEY_REACT_STALLED_OUTPUT = "react_stalled_output"
        /** "Conter quadros grandes" (11/12 to 26/12/2026), gone: the containment is native; never read, and the next save removes it. */
        private const val OLD_KEY_CONTAIN_BIG_FRAMES = "contain_big_frames"
        /** The switch of "Aumentar os limites do painel" (25/12/2026 to 26/12/2026), taken out: never read, and the next save removes it. */
        private const val OLD_KEY_RAISED_LIMITS = "raised_dash_limits"
        /** The trial "Enviar a capa do álbum duas vezes" (25/12/2026 to 26/12/2026), taken out with the second send: never read, and the next save removes it. */
        private const val OLD_KEY_TRIAL_COVER_TWICE = "trial_cover_twice"
        /** "Tripper Pod em vez do painel" (11/12/2026), an experiment of the debug build only, off by default. */
        private const val KEY_TRIPPER_POD = "tripper_pod"
        private const val KEY_VIDEO_ENCODER = "video_encoder"
        /** The rider chose the video encoder (see [videoEncoderOnce]): only then is the stored name his, otherwise the phone's default counts. */
        private const val KEY_VIDEO_ENCODER_CHOSEN = "video_encoder_chosen"
        /** The mark that the rule of the encoder's default is in force for this file: set by every save, and once by [videoEncoderOnce] for a file of a build before it. */
        private const val KEY_VIDEO_ENCODER_0_4_1 = "video_encoder_default_0_4_1"
        private const val OLD_KEY_AA_SLOW_PACE = "aa_slow_pace"
        private const val OLD_KEY_AA_SLOW_PACE_FPS = "aa_slow_pace_fps"
        private const val KEY_AA_NEW_PROTOCOL = "aa_new_protocol"
        private const val KEY_JOYSTICK = "joystick"
        private const val KEY_JOYSTICK_ONE_TAP = "joystick_one_tap"
        private const val KEY_JOYSTICK_PROFILE = "joystickProfile"
        private const val OLD_KEY_CLUSTER = "cluster"
        private const val OLD_KEY_BLURRED_FILL = "blurred_fill"
        private const val KEY_HIDE_RING_MEDIA = "hide_ring_media"
        private const val KEY_RING_ALWAYS_OFF = "ring_always_off"
        private const val KEY_ACTION_ECHO = "actionEcho"
        private const val KEY_JOYSTICK_LEGEND = "joystickLegend"
        private const val KEY_VOLUME_CARD = "volumeCard"
        private const val KEY_CALL_CARD = "callCard"
        private const val KEY_CLEAR_AA_FOCUS = "clear_aa_focus"

        fun open(context: Context): SettingsStore {
            val app = context.applicationContext
            return over(app, app.getSharedPreferences(FILE, Context.MODE_PRIVATE))
        }

        /** The store as [open] gives it, reading and writing [prefs]: a backup is read over preferences in memory ([com.reau.app.backup.BackupSettings]), by the very rules of the settings. */
        internal fun over(app: Context, prefs: SharedPreferences): SettingsStore {
            val trips = { com.reau.app.trips.tripsKeptOn(app) }
            val born = { InstallStore.answeredByBirth(app) }
            return SettingsStore(prefs, mediaTek = { MediaTekPhone.currentKept(app) }, tripsKept = trips, answeredByBirth = born)
        }
    }
}
