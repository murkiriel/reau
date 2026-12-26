package com.reau.app.settings

import com.reau.app.aa.AaConfig
import com.reau.app.aa.AaVehicle
import com.reau.app.aa.AaVideo
import com.reau.app.dash.BitrateMode
import com.reau.app.dash.DashConfig
import com.reau.app.dash.NavProfileMode
import com.reau.app.dash.NoTimeTrial
import com.reau.app.dash.video.VideoEncoder
import com.reau.app.video.AaMargins
import com.reau.app.video.ButtonOverlay
import com.reau.app.video.FrameFit
import com.reau.app.video.PodLandscapeSize
import com.reau.app.video.PodOrientation
import com.reau.app.video.PodVideoPlan
import com.reau.app.video.RectPx
import com.reau.app.video.MsClockOverlay
import com.reau.app.video.StatsOverlay

/**
 * The rider's settings, read when the projection starts. The defaults (AppDefaultsTest): Android Auto (always
 * 800×480, [com.reau.app.aa.AaVideo]) at density 180 with no margins, the apps cropped to 64%, the navigation to 75% and the app menu to 90%
 * in their own places (the owner's own phone, 28/10/2026), the dash's cards and the weather on (the info ring and the maneuver ring off), the joystick's
 * calls and Gemini on, Android Auto's server and the bike's Wi-Fi by themselves; the debug recordings and the detailed log on in a debug build and
 * off in a release. [cardImage] is the picture the card mode
 * sends: the rider's own, kept as a copy in the app's folder ([OWN_CARD]), or the default wallpaper built in ([DEFAULT_CARD], the road at dusk); null sends the legibility
 * card. (Up to 0.4.1 it was the content address the rider picked: it is carried over to a copy at the next opening, [com.reau.app.card.WallpaperMigration].)
 *
 * The video to the dash (it lagged at speed with more) is one fixed envelope, the same in a debug and in a release build, measured on this dash: the pace of [videoPace] ([fpsCeiling]: 4 frames a second by default, 6 in
 * REau's own pace; the reduced profile is 2 in the original pace and 4 in REau's), [streamBitrateBps] 400 kbps at a constant [bitrateMode], a keyframe every [keyframeSec] second, in the 528x304 frame (the profiles are in [com.reau.app.dash.DashConfig]).
 * None of it is a choice: [sanitized] sets it whatever an older build stored.
 */
@Suppress("TooManyFunctions") // one small reading per derived value of the settings; splitting them would only scatter the same data
data class REauSettings(
    val density: Int = DEFAULT_DENSITY,
    /**
     * The density announced to Android Auto in the Tripper Pod mode ([com.reau.app.video.PodVideoPlan]), in dots per inch: 0 (the default), the one that the phone's own size gives
     * (the negotiated frame's diagonal over the phone's, 1.1 times, from 110 to 190 upright and 240 on its side, lowered so that the usable picture is 730 dp wide); a number from [POD_DENSITY_MIN] to [POD_DENSITY_MAX], the rider's own for the legibility test: it is used as it is, and ignores the 110 to 190 limits of the automatic one.
     * Apart from [density], which is the dash's and which this one never touches. A change counts from the next connection. The pod mode is a debug build's, so there is no row for it yet: it is read from the file.
     */
    val podDensity: Int = POD_DENSITY_AUTO,
    /**
     * The picture's resolution in the Tripper Pod mode ([com.reau.app.video.PodVideoPlan]): 0 (the default), worked out from the phone's screen and its decoder (the ladder of the open-source head units: a 1080
     * frame for a screen whose short side is above 720 pixels, else 720; a decoder that does not sustain 1080p keeps it at 720); 720 or 1080, the rider's own override, used as it is. Like [podDensity] a manual override with no row
     * in the settings: it is read from the file. A change counts from the next connection.
     */
    val podResolution: Int = PodVideoPlan.RESOLUTION_AUTO,
    /**
     * Where the phone is held for the Tripper Pod's full-screen picture of Android Auto ([PodOrientation]): upright (the default), on its side, upright upside down or on its other side. A fixed
     * choice (the owner's decision of 12/12/2026) that counts from the next Ligar and is this screen's alone.
     */
    val podOrientation: PodOrientation = PodOrientation.DEFAULT,
    /**
     * The size of Android Auto's controls in the Tripper Pod's full screen ([PodLandscapeSize]): normal (the default, the worked out density), large or larger (on its side the density 280 or 320; upright only large (16 % over, the app bar whole) and
     * larger (20 % over, fewer apps in the bar) count, with the 1080 frame, [PodLandscapeSize.uprightLarge]). It counts from the next Ligar; a [podDensity] of the rider's own wins over it. Apart from [density].
     */
    val podLandscapeSize: PodLandscapeSize = PodLandscapeSize.DEFAULT,
    /** The unit of the distances on the Tripper Pod ([PodDistanceUnit]); read at each screen of the pod, so a change counts at once. The dash has its own, which it tells. */
    val podDistanceUnit: PodDistanceUnit = PodDistanceUnit.AUTO,
    val marginW: Int = 0,
    val marginH: Int = 0,
    val fit: Fit = Fit.WHOLE_VISIBLE,
    val cropPercent: Int = DEFAULT_APPS_CROP,
    /**
     * Which part of Android Auto's frame the crop takes, in pixels: the window's top left pixel in the picture, past
     * its edges by all the window but a pixel; null, centred.
     */
    val cropX: Int? = -34,
    val cropY: Int? = 54,
    val moveX: Int = 0,
    val moveY: Int = 0,
    /** The apps' zoom in % (100: as the fit gives it; [FrameFit.ZOOM]). */
    val zoom: Int = 100,
    /** The apps' black bands over the dash's frame ([FrameFit.Cover]). */
    val cover: FrameFit.Cover = FrameFit.Cover.NONE,
    /**
     * "Trocar o recorte automaticamente": the picture says which screen Android Auto shows (the little neural net, [com.reau.app.video.PictureLook]) and each
     * kind takes its own crop. On by default. Off, nothing reads the picture, [fixedCrop] is every screen's crop and the rest takes the map; both crops are kept. Taken at once with
     * the projection on ([com.reau.app.service.LiveTuning.Step.AUTO_CROP]).
     */
    val autoCrop: Boolean = true,
    /**
     * "Reconhecer o mapa pela barra do Android Auto": with [autoCrop] on, the colour of Android Auto's side bar says map or not map when it is recognised
     * ([com.reau.app.video.BarLook]), and a net made for it reads where it says not a map ([com.reau.app.video.BarJudge]). In the group "Avançado" ([Advanced]), shown and
     * on in every build; it acts only with Android Auto 18.3 or newer ([com.reau.app.video.BarChoice]).
     */
    val barMap: Boolean = true,
    /** The one crop with [autoCrop] off: the tab marked on the fit. */
    val fixedCrop: FixedCrop = FixedCrop.NAV,
    /**
     * The video's pace, the rider's only choice about it ([VideoPace]): Original (A 4 fps / B 2, the factory pace, [DEFAULT_VIDEO_PACE]) or REau (A 6 / B 3, the smoother one). A normal
     * setting in a debug and in a release build, taken at once with the projection on ([com.reau.app.service.LiveTuning.Step.NEW_STREAM]). Only the default is Original
     * (21/11/2026: the dash froze on the bike right after a burst of keyframes, probably from the load on it, and there is no definitive fix yet); whoever saved a pace keeps it.
     */
    val videoPace: VideoPace = DEFAULT_VIDEO_PACE,
    /** The pace of profile A, always [VideoPace.fullFps] of [videoPace] ([sanitized]); nothing else sets it, whatever an older build stored. */
    val fpsCeiling: Int = DEFAULT_VIDEO_PACE.fullFps,
    /** The bitrate ceiling: always [DashConfig.PROFILE_FULL_BPS] ([sanitized]); no choice, whatever an older build stored. */
    val streamBitrateBps: Int = DEFAULT_STREAM_BITRATE,
    val bitrateMode: BitrateMode = BitrateMode.CBR,
    /** 1 or 2 s. A stored 0 ("chosen by the stream itself", which is no more) is still read: [sanitized] makes it 1 s, and the stream would take it as 1 s too. */
    val keyframeSec: Int = DEFAULT_KEYFRAME_SEC,
    val clockSlowPercent: Int = 0,
    /**
     * Optional recordings (28/10/2026), on the phone only: the video sent to the dash and the Android Auto sessions (a recording keeps the
     * session decrypted). Off by default in a release, on in a debug build; the rider switches them in Settings > Debug in both builds, and
     * [sanitized] keeps what was stored in both.
     */
    val recordVideo: Boolean = com.reau.app.BuildConfig.DEBUG,
    val recordSessions: Boolean = com.reau.app.BuildConfig.DEBUG,
    val cardImage: String? = DEFAULT_CARD,
    val mapTheme: MapTheme = MapTheme.AUTO,
    /** The side of the road for the maneuvers Android Auto gives no side or direction to ([DrivingSideMode]); read at each guidance update, so a change counts at once. */
    val drivingSideMode: DrivingSideMode = DrivingSideMode.AUTO,
    val maneuverData: Boolean = true,
    /**
     * The maneuver profile: near a maneuver (< 1000 m) the configured
     * [fpsCeiling]/[streamBitrateBps] apply in full; far, with a 200 m hysteresis, they halve. Needs [maneuverData]
     * on too (it is what feeds the maneuver distance from Android Auto's route); on by default, and fixed on ([sanitized]).
     */
    val maneuverFpsProfile: Boolean = true,
    /**
     * The speed profile, a refinement of [maneuverFpsProfile] — slower (the route's own derived
     * speed, no GPS, [com.reau.app.stream.NavSpeed]) keeps the fuller profile even far from a maneuver; faster drops
     * it. Only has data in the same window as [maneuverFpsProfile] (same feed); when both are on and disagree,
     * [navProfileMode] decides. The km/h band is an estimate. On by default, and fixed on ([sanitized]).
     */
    val speedFpsProfile: Boolean = true,
    /**
     * With [maneuverFpsProfile] and [speedFpsProfile] both on and disagreeing, Otimista
     * takes whichever says the fuller profile (the profiles' own behaviour before this switch existed), Pessimista
     * whichever says the reduced one. Does nothing with zero or one of them on. Pessimista, and fixed so ([sanitized]).
     */
    val navProfileMode: NavProfileMode = NavProfileMode.PESSIMISTA,
    /** Android joins the bike's Wi-Fi by itself (a network suggestion), on by default. */
    val autoJoinWifi: Boolean = true,
    /** Dash packets and Android Auto messages go to the ride log: on by default in a debug build; in a release it starts off and the rider can switch it on. */
    val detailedLog: Boolean = com.reau.app.BuildConfig.DEBUG,
    /** The ride log (and the logcat copy) can be switched off on the screen; on by default. */
    val rideLog: Boolean = true,
    /**
     * REau may use the phone's location (night mode, the dash's Wi-Fi name); on by default, but it only reads anything once the
     * location permission is given, and starts as soon as it is (the place is learned at each return to the screen).
     */
    val useLocation: Boolean = true,
    /** Privacy: logs and recordings older than these days go by themselves; 0 is never ([defaultLogKeepDays]: never in a debug build, 30 in a release). */
    val logKeepDays: Int = defaultLogKeepDays(),
    /**
     * The projection turns itself off after the dash has been gone for this many minutes (the bike switched off and forgotten):
     * one of [NO_DASH_STOP_MINUTES]; 0 is never. 20 by default. Read when a retry comes due, so a change counts from the next one. In the Tripper Pod mode the same time counts for a
     * Pod that is gone with no sign of the rider ([com.reau.app.service.PodAway]), read at each look; a Pod on its clock (no route) is given at least 60 minutes.
     */
    val noDashStopMinutes: Int = DEFAULT_NO_DASH_STOP_MINUTES,
    /**
     * If the phone's system ends REau's process in the middle of a ride (a maker's battery manager) and starts the projection's service again, the projection
     * comes back by itself, as if the rider had tapped Ligar ([com.reau.app.service.ProjectionResume]: at most 3 times in 30 minutes, and never after
     * the rider's Desligar). It cannot come back from a force stop, which no app survives. On by default; read when the system restarts the service,
     * so a change counts from the next kill. In the group "Avançado" ([Advanced]): on by default in the Dev build, hidden in a release (the owner's decisions of 03/12 and 18/12/2026), where what is used is [resumeAfterKillInUse],
     * off whatever is stored here, so a release never resumes by itself.
     */
    val resumeAfterKill: Boolean = Advanced.onByDefault(),
    /**
     * The reaction to a dash that goes quiet with its Wi-Fi joined (ride of 04/12/2026): the video is held from 2 s of silence (whole frames, the heartbeat and the state going on),
     * sent again with a small keyframe when the dash speaks, and the session redone only after 10 s of silence ([com.reau.app.dash.SilenceHold]). Read at each beat of the
     * session, so a change counts at once. In the group "Avançado" ([Advanced]): on by default in the Dev build, hidden in a release (the owner's decisions of 04/12 and 18/12/2026), where what is used is
     * [quietReactionInUse], off whatever is stored here, so a release keeps the old reaction (the session redone after 4 s, the video going on).
     */
    val quietReaction: Boolean = Advanced.onByDefault(),
    /**
     * "Vídeo mais forte" (R86, the owner's request of 06/12/2026; a bitrate alone since 16/12/2026): profile A at 512 kbps and profile B at 256 kbps, where they are 400 and 200 kbps (see [VideoProfiles]), in the two video paces, whose
     * frames a second it never changes; The app's own since 25/12/2026 (the owner's decision): on by default in every build, for whoever updates too, and stored under a new key ([SettingsStore]). In the group "Avançado" ([Advanced]), in every build, for the rider who needs to go back to 400 and 200 kbps; what is used is [strongerVideoInUse], the rider's choice. A change counts at once: it is a
     * new stream to the dash with the new bitrates ([com.reau.app.service.LiveTuning.Step.NEW_STREAM], as a change of the video pace is: the picture's size does not change, so the dash's decoder is
     * not touched by it).
     */
    val strongerVideo: Boolean = true,
    /**
     * "Conter quadros grandes" (the owner's decision of 11/12/2026, after the rides of 05 and 10/12): the contained transitions of R01 reach the moments it left alone and every frame that comes out too big. On: the
     * opening of a stream starts its keyframes small and climbing, as a reconnection and the return from the analog screen already do; a P frame (any frame that is not a keyframe of the cap's) over
     * [com.reau.app.dash.video.BigFrames.CEILING_BYTES] lowers the bitrate asked of the codec for a few seconds, and any frame over it, a keyframe too, leaves its packets further apart than the usual 2 ms (the whole frame
     * in 130 ms at the most). The keyframes keep the cap of always. Nothing of the stream's bytes is dropped or changed. In the group "Avançado"
     * ([Advanced]), in every build and marked experimental: off by default in a release, on in the Dev build; what is used is [containBigFramesInUse], the rider's choice, and with it off a release is exactly as it was (the owner's decision of
     * 18/12/2026). Read when a stream starts, so a change counts from the next stream (no "now" chip).
     */
    val containBigFrames: Boolean = Advanced.onByDefault(),
    /**
     * "Aumentar os limites do painel" (the owner's request of 25/12/2026, on trial): one profile for everything, [com.reau.app.stream.RaisedLimits] (12 fps, 1024 kbps, a 32 kB keyframe cap), with the big frames
     * contained; nothing lowers it but the heat. "Vídeo mais forte" and the video's pace are kept and count for nothing while it is on. Off as it comes in every build; who is offered it is
     * [Advanced.raisedLimitsOffered]. The picture's size never changes. A change counts at once, as a new stream to the dash.
     */
    val raisedLimits: Boolean = false,
    /**
     * "Reagir à saída de vídeo parada" (the owner's authorization of 15/12/2026, after the hole of 14/12): when the thread that sends the video has been inside one send for 5 s with the compositor drawing and the dash alive,
     * the dash session is ended as a lost link (its sockets closed, which lets go of a stuck send) and the app's own reconnection makes it again; at most once in 60 s, and not when the thread is in the recording's write
     * ([com.reau.app.stream.OutputWatch.StallReaction]). In the group "Avançado" ([Advanced]): on by default in the Dev build, hidden in a release, where what is used is [stalledOutputReactionInUse], off whatever is stored here, so a release only
     * writes the stall in the ride log, as before. Read when a stream starts, so a change counts from the next stream (no "now" chip).
     */
    val reactToStalledOutput: Boolean = Advanced.onByDefault(),
    /**
     * "Apresentar-se como Desktop Head Unit do Google" (the owner's decision of 18/12/2026): what REau tells Android Auto it is. Off (the default of a release), REau announces itself as REau, as the 0.4.1 release did; on (the default of the
     * Dev build), as the head unit emulator that Google ships, "Google" "Desktop Head Unit" ([AaConfig.googleHeadUnit]), under a vehicle id of its own. In the group "Avançado" ([Advanced]), in every build, the rider's choice whatever
     * the build. Android Auto is told once, when a session begins, so a change counts from the next time the rider turns on (no "now" chip). Stored under its own new key; the two keys of the
     * switch of 10 to 16/12/2026 are never read and every save removes them ([SettingsStore]).
     */
    val googleHeadUnit: Boolean = Advanced.onByDefault(),
    /**
     * "Como o REau se apresenta ao Android Auto" (the owner's request of 25/12/2026): a motorcycle (the default of every build) or a car, for the rider who wants car routes ([AaConfig.vehicle]), under vehicle ids of its own. In the group
     * "Avançado" ([Advanced]), in every build, for both panels. Told once, when a session begins, so a change counts from the next time the rider turns on (no "now" chip). Stored under a new key: what the "Anunciar como moto" of 0.4.1
     * stored is never read ([SettingsStore]).
     */
    val aaVehicle: AaVehicle = AaVehicle.MOTORCYCLE,
    /**
     * The type of the panel on the motorcycle: `false` is the Tripper Dash (the round panel with the map, the default), `true` the Tripper Pod (the small round display of turn arrows, over Bluetooth, with
     * Android Auto's picture thrown away). It was the experimental switch "Tripper Pod instead of the dash" (the owner's request of 11/12/2026) and is now the choice of the panel's type
     * ([PanelChoice]): asked right after the terms of a clean install and changed in the settings, in every build (the Pod is a normal feature of the published app, the owner's decision of 18/12/2026; its lab
     * screen is the Dev build's only). What is in force is [tripperPodInUse]. It counts from the next Ligar (no "now" chip). The pairing of each panel is kept apart and never touched by this value.
     */
    val tripperPod: Boolean = false,
    /**
     * The choice of the video's encoder (a test of the debug build from 26/11/2026; an option of every build since 03/12/2026, the owner's decision, in Settings under the lock mode):
     * [VideoEncoder.PHONE], the encoder the phone's own list puts first (the hardware one, as always), or [VideoEncoder.SOFTWARE], the one Android ships (on the MediaTek phone measured it used about the same processor and made keyframes of similar size,
     * and the dash's picture stopped freezing; on a phone with another processor (03/12/2026) it made keyframes 2 to 3 times larger, with a similar processor); the phone's own when it lists none. Read when the video opens, so a change counts from the next stream,
     * never live. A release uses the stored choice as a debug build does. The phone's own by default, except on a MediaTek phone, where the default is the software one (03/12/2026: [MediaTekPhone]); it only counts while the rider never chose, which the store knows ([SettingsStore]) and a plain class does not: the class's own default stays the phone's own.
     */
    val videoEncoder: VideoEncoder = VideoEncoder.PHONE,
    /**
     * Not a setting, a fact the store reads (never stored): [videoEncoder] is the default of a MediaTek phone ([MediaTekPhone]: Android's software encoder, since 03/12/2026, because
     * the dash's picture froze with the phone's own there) and the rider never chose one. Only the ride log reads it ([SettingsInUse.line] and the line of the encoder in use say `default: MediaTek`); every place that sets
     * [videoEncoder] by the rider's hand sets it false with it, and a plain class has it false.
     */
    val videoEncoderMediaTekDefault: Boolean = false,
    /**
     * The joystick answers and ends calls; on by default, but it does nothing until the phone permissions are given (they are asked
     * on the permissions page, or when the rider switches it on again after turning it off).
     */
    val answerCalls: Boolean = true,
    /** Touch Android Auto from the phone's "Tela do Android Auto" (announced next start). */
    val phoneTouch: Boolean = true,
    /** The song on the dash's own music card, on by default; it is sent only with a music control on the joystick's media mode ([com.reau.app.aa.JoystickBindings.mediaControls]). */
    val dashMusic: Boolean = true,
    /** Who is calling on the dash's own call card, on by default. */
    val dashCaller: Boolean = true,
    /** Announce Android Auto's protocol 1.7 instead of 1.2, for the route's total; fixed on ([sanitized]). */
    val aaNewProtocol: Boolean = true,
    /**
     * "Down" in the media mode calls Gemini, and Android Auto may open the microphone; on by default, but the microphone is refused
     * to Android Auto until its permission is given (asked on the permissions page, or when the rider switches it on again).
     */
    val gemini: Boolean = true,
    /** The joystick page's choices, as [com.reau.app.aa.JoystickBindings.encode] writes them; a new install starts with [DEFAULT_JOYSTICK]. */
    val joystick: String = DEFAULT_JOYSTICK,
    /**
     * The profile whose preset the joystick page was last set to ([com.reau.app.aa.JoystickProfile]); absent or unknown is [com.reau.app.aa.JoystickProfile.FULL], so an install
     * from before the profiles reads as it did. The page itself is [joystick]: the profile only names the preset the page is compared with and "Reset to default" saves again.
     */
    val joystickProfile: com.reau.app.aa.JoystickProfile = com.reau.app.aa.JoystickProfile.FULL,
    /**
     * Each joystick tap that does something shows the action's short name for 1.5 s as the title of the dash's gold band
     * ([com.reau.app.dash.ActionEcho]), so the rider sees what the imprecise joystick really did. On by default; read at each tap, so a change counts at once.
     */
    val actionEcho: Boolean = true,
    /**
     * When the dash's mode changes between its map and its media (and with the first tap of the projection), a card on the dash's video says for
     * 3 s what each direction of the joystick does in that mode, by the rider's page ([com.reau.app.dash.ActionLegend]). Off by default (21/11/2026, the
     * owner's phone's settings made the defaults); read at each tap.
     */
    val joystickLegend: Boolean = false,
    /**
     * A card of REau's own at the top of the dash's video says the phone's music or call volume ("Música 7/15", "Chamada 4/7", "Mudo") for 2 s whenever
     * it changes, from whichever side ([com.reau.app.dash.VolumeCards]); with it on, the volume echo in the title of the gold band is not said any more.
     * On by default; read at each change of the volume.
     */
    val volumeCard: Boolean = true,
    /**
     * A pill of REau's own at the top of the dash's video says who is calling, and the call's hints, for the whole call and 2 s after it
     * ([com.reau.app.dash.CallCards]); with it on, REau no longer sends the dash the state of the call and the caller's name, so the dash does not open its own call
     * screen (which covers almost all of the video), and the joystick's sides do nothing on a call. On by default; read at each change of the call and of the settings.
     */
    val callCard: Boolean = true,
    /**
     * A minute after the joystick, one touch takes Android Auto's blue focus
     * away ([com.reau.app.aa.FocusClearer]); on by default. Taken at the next start.
     */
    val clearAaFocus: Boolean = true,
    /** The dash's mask over the "Tela do Android Auto" (video/DashMask). On by default. */
    val dashMask: Boolean = true,

    /**
     * The important notices are also spoken, by Android's own voice, in the rider's headset ([com.reau.app.service.RiderVoice]): the dash gone or stuck and
     * back, the phone hot, the phone's Wi-Fi off. Off by default; with it off nothing is spoken. Read at each phrase, so a change counts at once.
     */
    val spokenAlerts: Boolean = false,

    /** The app menu's own fit; null, the apps'. */
    val menuFit: FitParams? = DEFAULT_MENU_FIT,
    /**
     * The menu's own fit as it was last set, kept while [menuFit] is off: switching it on again (a stray tap, say)
     * gives this back, never a copy of the apps' fit that happens to be on the screen. Follows [menuFit] while that is on
     * ([sanitized]); the default menu fit until one was ever set.
     */
    val menuFitKept: FitParams = DEFAULT_MENU_FIT,
    /** The navigation apps' (Waze, Google Maps) own fit, always theirs and never the apps' (the apps' default until one was set). */
    val navFit: FitParams = DEFAULT_NAV_FIT,
    /**
     * The stream's FPS and bitrate written in red, with a black border, on the dash's
     * video ([StatsOverlay]); off by default, and offered on a debug build only. Its place and size (in the dash frame's pixels)
     * are set on the "Tela do Android Auto", and only offered there while this is on.
     */
    val statsOverlay: Boolean = false,
    val statsX: Int = StatsOverlay.DEFAULT_X,
    val statsY: Int = StatsOverlay.DEFAULT_Y,
    val statsSize: Int = StatsOverlay.DEFAULT_SIZE,
    val buttonOverlay: Boolean = false,
    val buttonX: Int = ButtonOverlay.DEFAULT_X,
    val buttonY: Int = ButtonOverlay.DEFAULT_Y,
    val buttonSize: Int = ButtonOverlay.DEFAULT_SIZE,
    /**
     * The FPS test card ([com.reau.app.video.FpsTestCard]): the picture sent to the dash is only a numbered test card, at the pace of [fpsTestCardFps]
     * whatever Android Auto sends, to film the dash and count the frames. Off by default and a debug build's only, like the two texts above.
     */
    val fpsTestCard: Boolean = false,
    /** The pace of the test card while it is on, one of [FPS_TEST_CARD_RATES] ([sanitized] brings it to the nearest); it does not touch the pace of the normal video. */
    val fpsTestCardFps: Int = DEFAULT_FPS_TEST_CARD_FPS,
    /** The millisecond clock on the dash's video and on the phone, to measure the delay ([com.reau.app.video.MsClock]); off by default, a debug build's only ([msClockInUse]). Its place and size as the two texts above. */
    val msClock: Boolean = false,
    val msClockX: Int = MsClockOverlay.DEFAULT_X,
    val msClockY: Int = MsClockOverlay.DEFAULT_Y,
    val msClockSize: Int = MsClockOverlay.DEFAULT_SIZE,
    /**
     * The dash's heartbeat carries the phone's real battery, charging, GPS
     * and cell signal ([com.reau.app.service.PhoneStatusReader]) instead of the capture's 62 % and always-on GPS and
     * signal. On by default; the switch is there to go back if the joystick or the video ever act up with it.
     */
    val dashPhoneStatus: Boolean = true,
    /**
     * The album's picture on the dash's music card (JPEG 75x75, in slices), when Android
     * Auto hands it over. On by default (with the music card, which needs a music control on the joystick's media mode).
     */
    val dashAlbumArt: Boolean = true,
    /**
     * The dash's own maneuver ring: off by default (the dash is cleaner). Off, REau sends the code that hides it (0xFF) while guiding and
     * with no route ([com.reau.app.dash.DashSession.maneuverCircleEnabled]), except in Waze and Google Maps; with the ring hidden the dash
     * stops passing the map mode's buttons on ([com.reau.app.dash.DashIdleCard]). Whatever this says, the ring is always shown while the dash is on its analog
     * screen (its `09 07`, measured in the dash's behaviour): there is no video then and the ring is the rider's only guide.
     */
    val maneuverRing: Boolean = false,
    /**
     * "Clima no painel", screen "Dados da moto": on, REau asks Open-Meteo (no key, no
     * account; the rounded place of "Usar a localização") for the weather and tells the dash the temperature (`06 10`) and
     * the icon (`06 08`). On by default (28/10/2026), but it fetches nothing until the location is known (the permission given): it is the
     * one thing REau sends to the internet. Off, the dash gets neither (no made-up temperature).
     */
    val dashWeather: Boolean = true,
    /**
     * The info ring on the dash's video, on the right where the dash draws nothing (rain, wind, storms, UV, air quality, the sun and
     * the day's temperatures, [com.reau.app.weather.InfoRing]). On by default since 21/11/2026 (the owner's phone's settings made the defaults),
     * written in the title ([infoTitle]) so the video is left alone; from 30/10/2026 it was the rider's to switch on, because drawn on the video
     * it covers Waze's speed limit and speed (it was on from 28/10/2026). Its weather is that of "Clima no painel" ([dashWeather]): with that off, or
     * until the location is known, it has only the phone's own cards (battery, signal, GPS) to show.
     */
    val infoRing: Boolean = true,
    /**
     * With the info ring: which of its data it may say (bits of [com.reau.app.weather.RingData]). All of them by default since 21/11/2026 (the owner's
     * phone's settings made the defaults); from 12/11/2026 it was only the rain, the wind and the thunder.
     */
    val infoRingData: Int = com.reau.app.weather.RingData.ALL,
    /** With the info ring: it turns from one page to the next every [infoRingSeconds] (on), or stays on the most urgent one (off). */
    val infoRingCarousel: Boolean = true,
    val infoRingSeconds: Int = com.reau.app.weather.RingOptions.DEFAULT_SECONDS,
    /** With the info ring: it sits in the place of the dash's maneuver ring (on the left) instead of on the right; the two take turns ([com.reau.app.dash.RingCycle]). */
    val infoRingInPlace: Boolean = false,
    /**
     * With the info ring on (P31 Título, 18/11/2026): its pages are written in the title of the dash's gold band, turning with the street (or
     * "REau"), and the ring is not drawn on the video: one or the other. On by default since 21/11/2026 (the owner's phone's settings made the defaults).
     */
    val infoTitle: Boolean = true,
    /**
     * A server on the local network that shows Android Auto in a
     * browser ([com.reau.app.web.WebBridge]). Off by default, and only up while the projection runs.
     */
    val webView: Boolean = false,
    /** With [webView], the browser may also touch Android Auto. Off by default: the browser only looks. */
    val webTouch: Boolean = false,
    /**
     * Where Android Auto's sound goes while the browser switch is on: the phone only (as always: the navigation
     * voice reaches the rider's headset), the browser only, or both. Anything but the phone only needs the media and guidance sinks
     * announced to Android Auto ([audioSinks]).
     */
    val webAudio: WebAudioMode = WebAudioMode.PHONE,
    /**
     * The picture size of the stream, by its id: no choice and not stored (the old `video_frame` key is ignored), [sanitized] sets it to [DashConfig.VIDEO_FRAME] (528x304) in every build.
     * It is the AREA the fit is made for ([mapping]) and the video is composed in, 1:1. Kept as a field so that the fall back to 526x300 when no encoder takes 528x304
     * ([com.reau.app.service.LiveSides]) can say so, and the log lists it.
     */
    val videoFrame: String = DashConfig.VIDEO_FRAME.id,
    /**
     * "Modo de bloqueio do REau", an official feature since 0.4.1 (it was a test of the 0.3.9x builds): one switch for the whole function. Its default depends on the phone's
     * maker since 0.4.1 ([lockModeDefault]: on for the makers of the list, off for the others; 0.3.100 had it on for all), which the store applies when nothing was chosen
     * ([SettingsStore]); the value here is the one of a phone that is not of the list. On, it shows the main screen's button
     * "Bloquear a tela", turns the screen on again, for 10 s, when the display goes off during the projection (so that the phone's own task killer, realme or Xiaomi, never
     * finds "screen off and app in the background", [com.reau.app.service.ScreenKeeper]) and shows REau's own screen over the lock screen when it lights ([com.reau.app.ui.LockOverHost],
     * only if REau was in front). A phone that stored it off before 0.3.100 gets it on once ([SettingsStore]). Read at each screen-off and at each look at the main screen, so a change counts at once.
     */
    val lockMode: Boolean = false,
    /**
     * Once a day, with the internet on, REau asks GitHub (the same single request as the "Check now" button, [com.reau.app.update.ReleaseCheck]) whether a newer version is
     * published, and posts one notification per version ([com.reau.app.update.UpdateNotice]). REau downloads and installs nothing itself. On by default; off cancels the daily job.
     */
    val updateNotice: Boolean = true,
    /**
     * The trials of the dash, one switch each, marked experimental, in the group "Avançado" of the debug build only ([com.reau.app.dash.DashTrial]): all off until the rider turns one on, in the Dev build too (unlike its other
     * experiments, which start on there). A release reads, logs and stores them off. What is in force is [com.reau.app.dash.DashTrials], told at the start of the process and at each save.
     */
    val dashTrials: TrialSet = TrialSet(),
    /** The trial of the arrival with no time ([com.reau.app.dash.NoTimeTrial]), as [dashTrials]: "as now" until the rider picks another, and always in a release. */
    val noTimeTrial: NoTimeTrial = NoTimeTrial.AS_NOW,
) {
    /** The size the stream's encoder is built for: [videoFrame] after [sanitized] (528x304; the dash's own 526x300 only after the fall back, when no encoder takes 528x304). */
    val frameSize: DashConfig.FrameSize
        get() = if (videoFrame == DashConfig.VIDEO_FRAME.id) DashConfig.VIDEO_FRAME else DashConfig.FULL_FRAME

    /** Whether the rider lets the side bar have its say ([barMap]), in every build; Android Auto's version has the last word ([com.reau.app.video.BarChoice]). */
    fun barMapInUse(): Boolean = barMap

    /**
     * Whether the projection resumes by itself after the system ended the app: the rider's choice ([resumeAfterKill]) in a debug build, where the row is (the group "Avançado");
     * never in a release, whatever an older build left stored (the owner's decision of 03/12/2026).
     */
    fun resumeAfterKillInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && resumeAfterKill

    /** Whether the new reaction to a quiet dash is in force: the rider's choice ([quietReaction]) in a debug build, where the row is; never in a release (the owner's decision of 04/12/2026). */
    fun quietReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && quietReaction

    /** Whether "Vídeo mais forte" is in force: the rider's choice ([strongerVideo]), in every build (it was the debug build's alone until the owner's decision of 18/12/2026); off, the video is the one of always. */
    fun strongerVideoInUse(): Boolean = strongerVideo

    /** Whether "Reagir à saída de vídeo parada" is in force: the rider's choice ([reactToStalledOutput]) in a debug build, where the row is; never in a release (the owner's authorization of 15/12/2026). */
    fun stalledOutputReactionInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && reactToStalledOutput

    /** Whether "Conter quadros grandes" is in force: the rider's choice ([containBigFrames]), in every build (it was the debug build's alone until the owner's decision of 18/12/2026); off, a stream is exactly as it was. */
    fun containBigFramesInUse(): Boolean = containBigFrames

    /** Whether the Tripper Pod is the panel in force: the rider's choice ([tripperPod]) in a build that has the choice of the panel ([PanelChoice.enabled]: every build since 18/12/2026; the Dash until the rider chooses the Pod). */
    fun tripperPodInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = PanelChoice.enabled(debugBuild) && tripperPod

    /** The numbers of the two video profiles in force: the rider's pace, with the debug build's "Vídeo mais forte" when it is on ([VideoProfiles]). */
    fun videoProfiles(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): VideoProfiles =
        VideoProfiles.of(videoPace, strongerVideoInUse(), raisedLimitsInUse(debugBuild))

    /** Whether "Aumentar os limites do painel" is in force: the rider's choice where the build offers it ([Advanced.raisedLimitsOffered]). */
    fun raisedLimitsInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = Advanced.raisedLimitsOffered(debugBuild) && raisedLimits

    /** The stats text as the compositor takes it: never on a release build, whatever a phone saved (its switch is a debug build's only). */
    val overlay: StatsOverlay get() = StatsOverlay(
        statsOverlay && com.reau.app.BuildConfig.DEBUG, statsX, statsY, statsSize,
        clock = MsClockOverlay(msClockInUse(), msClockX, msClockY, msClockSize),
    )

    /** Whether the millisecond clock is drawn: never in a release, whatever a file stored. */
    fun msClockInUse(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Boolean = debugBuild && msClock

    /** The last-button text on the dash's video: debug builds only, like [overlay]. */
    val buttonLook: ButtonOverlay get() = ButtonOverlay(buttonOverlay && com.reau.app.BuildConfig.DEBUG, buttonX, buttonY, buttonSize)

    /** The pace the test card forces on the stream, or null (the normal pace): only with the card on in a debug build, like [overlay]. */
    val fpsTestRate: Int? get() = if (fpsTestCard && com.reau.app.BuildConfig.DEBUG) nearestFpsTestRate(fpsTestCardFps) else null

    /** The apps' fit (Waze, Google Maps, Spotify...), the fields of before. */
    val appsFit: FitParams get() = FitParams(fit, cropPercent, cropX, cropY, moveX, moveY, zoom, cover)

    fun withAppsFit(p: FitParams): REauSettings =
        copy(
            fit = p.fit, cropPercent = p.cropPercent, cropX = p.cropX, cropY = p.cropY, moveX = p.moveX, moveY = p.moveY,
            zoom = p.zoom, cover = p.cover,
        )

    /** The part of Android Auto's frame left by the margins, where the fit takes the picture from. */
    val content: RectPx get() = AaMargins(marginW, marginH).contentRect(AaVideo.WIDTH, AaVideo.HEIGHT)


    /** The weather is fetched, kept and used only with "Clima no painel" ([dashWeather]), the one switch of all of it: the dash, the info ring and the default wallpaper (the owner, 23/12/2026). */
    val weatherWanted: Boolean get() = dashWeather

    /** The rider's choices for the info ring, in the form its rules take. */
    val infoRingOptions: com.reau.app.weather.RingOptions
        get() = com.reau.app.weather.RingOptions(infoRingData, infoRingCarousel, infoRingSeconds, weather = weatherWanted)

    /** The navigation apps' mapping: their own fit. */
    val navMapping: FrameFit.Mapping get() = mappingOf(navFit)

    /**
     * The mapping for the screen Android Auto shows (com.reau.app.aa.AaScreens): two crops only, the navigation apps' (Waze, Google Maps)
     * and the rest's (the app menu and every other app, and a screen not known yet). With the automatic crop off ([autoCrop]) the screen does not
     * count for the crop: the rider's one ([fixedCrop]) is every screen's.
     */
    fun mappingFor(screen: com.reau.app.aa.AaScreen): FrameFit.Mapping = when (cropScreen(screen)) {
        com.reau.app.aa.AaScreen.NAV -> navMapping
        else -> mapping
    }

    /** The screen everything but the crop takes Android Auto for with the automatic crop off ([autoCrop]): the map, so the ring, the joystick and the rest work as there; null with it on. */
    val pinnedScreen: com.reau.app.aa.AaScreen? get() = if (autoCrop) null else com.reau.app.aa.AaScreen.NAV

    /** The screen whose crop is shown while the watch says [seen]: the chosen one ([fixedCrop]) with the automatic crop off. The crop, the mask and the fit's tab only. */
    fun cropScreen(seen: com.reau.app.aa.AaScreen): com.reau.app.aa.AaScreen = if (autoCrop) seen else fixedCrop.screen

    /** Whether the touch that takes Android Auto's focus away may go with the watch saying [seen]: on the map, and never with the automatic crop off, when the map is only assumed. */
    fun clearsFocusOn(seen: com.reau.app.aa.AaScreen): Boolean = autoCrop && seen == com.reau.app.aa.AaScreen.NAV

    /**
     * Whether Android Auto is told REau takes its sound: with any mode that is not the phone only, whatever the browser switch says. The
     * switch left out of this on purpose: the sinks are only told when a session begins, so tying them to the switch
     * took a new Android Auto session each time the switch went on or off.
     */
    val audioSinks: Boolean get() = webAudio != WebAudioMode.PHONE

    /**
     * With the sinks announced Android Auto no longer plays the sound itself, so REau plays it on the phone, unless the browser alone is to
     * have it (switch on): with the switch off nobody in a browser would hear it, and the phone must not go mute.
     */
    val soundOnPhoneViaReau: Boolean get() = audioSinks && (webAudio == WebAudioMode.BOTH || !webView)

    /**
     * What Android Auto is told about this head unit's settings. The announcement is a motorcycle unless the rider chose a car ([aaVehicle]); its identity is REau's own, as in 0.4.1, unless the rider
     * turned on [googleHeadUnit] (the owner's decision of 18/12/2026; the "Entrada rápida no modo mapa" switch of before is gone).
     */
    val aaConfig: AaConfig get() = AaConfig(
        density, AaMargins(marginW, marginH), navigation = maneuverData, touch = phoneTouch, audio = audioSinks,
        media = dashMusic, phone = dashCaller, googleHeadUnit = googleHeadUnit, vehicle = aaVehicle,
        protocolMinor = if (aaNewProtocol) com.reau.app.aa.Messages.MINOR_NEWER else com.reau.app.aa.Messages.MINOR_DEFAULT,
    )

    /**
     * Which part of Android Auto's frame goes where on the dash's frame: the fit, then the picture moved by
     * [moveX] (right) and [moveY] (down) dash pixels, negative for left and up.
     */
    val mapping: FrameFit.Mapping get() = mappingOf(appsFit)

    private fun mappingOf(p: FitParams): FrameFit.Mapping {
        val fitted = when (p.fit) {
            Fit.WHOLE_VISIBLE -> FrameFit.wholeVisible(content, frameSize)
            Fit.CROP -> FrameFit.cropAt(content, p.cropPercent, p.cropX, p.cropY, frameSize)
        }
        return FrameFit.zoomed(FrameFit.moved(fitted, p.moveX, p.moveY, frameSize), p.zoom).copy(cover = p.cover)
    }

    /** Whether a running projection must be given a new [mapping] after these settings became [other]: the fit
     *  and everything that places the picture (to adjust it while looking at the dash). */
    fun refitNeeded(other: REauSettings): Boolean = com.reau.app.aa.AaScreen.entries.any { mappingFor(it) != other.mappingFor(it) }

    /**
     * What changed from these settings to [other], one "name: old -> new" per field (the log says which
     * setting the rider changed, from what to what). Read from the data class's own text, so a new field is covered
     * without a list to keep up to date. No setting holds a place or a route; the one that holds a file's address (the picture) is said
     * only as none, default or picked.
     */
    fun changesTo(other: REauSettings): List<String> =
        changes(fieldsOf(toString()) - NOT_A_CHANGE, fieldsOf(other.toString()) - NOT_A_CHANGE, "")

    /** A field that holds another data class on both sides (the menu's [FitParams]) is said field by field, as
     *  `menuFit.cropX`; a side with none (null) is said whole. */
    private fun changes(mine: Map<String, String>, theirs: Map<String, String>, prefix: String): List<String> =
        theirs.flatMap { (name, value) ->
            val old = mine[name]
            when {
                old == null || old == value -> emptyList()
                nested(old) && nested(value) -> changes(fieldsOf(old), fieldsOf(value), "$prefix$name.")
                // The picture is a file of the rider's: its address (a folder, a file name) is not written, as in the settings line.
                name == "cardImage" -> listOf("$prefix$name: ${SettingsInUse.card(old)} -> ${SettingsInUse.card(value)}")
                else -> listOf("$prefix$name: $old -> $value")
            }
        }

    private fun nested(value: String) = value.firstOrNull()?.isUpperCase() == true && value.endsWith(")") && '(' in value

    /** The fields of a data class's text, split at the commas outside any inner one's parentheses. */
    internal fun fieldsOf(text: String): Map<String, String> {
        val body = text.substringAfter('(').removeSuffix(")")
        val parts = mutableListOf<String>()
        var depth = 0
        var start = 0
        body.forEachIndexed { i, c ->
            if (c == '(') depth++
            if (c == ')') depth--
            if (depth == 0 && body.startsWith(", ", i)) {
                parts += body.substring(start, i)
                start = i + 2
            }
        }
        parts += body.substring(start)
        return parts.mapNotNull { part ->
            part.indexOf('=').takeIf { it > 0 }?.let { part.substring(0, it) to part.substring(it + 1) }
        }.toMap()
    }

    /**
     * Every value brought into what is offered. Two are no longer choices: the
     * video clock runs at 0% slower and touching Android Auto from the phone is native (the frame size and the
     * instrument cluster experiment went from the code itself); the newer protocol and the focus clearing are fixed on. The two texts over
     * the dash's video are kept only when [debugBuild] is true (the recordings are kept as stored in both builds). Five more are fixed, in a debug and in a release build alike, the stream's
     * rate ceiling, bitrate, picture, bitrate mode and keyframe: profile A is 4 fps (6 in REau's pace) / 400 kbps / constant / 1 s in 528x304 and profile B,
     * 2 fps (4 in REau's pace) (the navigation profiles choose between them, [DashConfig.PROFILE_FULL_FPS]); whatever an older build stored for the pace, the ceiling or the
     * picture (`video_fps`, `video_cap_bps`, `video_frame`, `video_profile`, `video_pace_fps`, `experiment_fps63`, `fps_ceiling`, `stream_bitrate`) is ignored. The
     * maneuver data and the two navigation profiles (by maneuver, by speed) are always on, the pessimistic one winning when they disagree
     * ([navProfileMode]).
     */
    fun sanitized(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): REauSettings {
        // The video is fixed (plan 32, 20/11/2026): whatever an older build stored for the pace, the ceiling or the picture is ignored, in a debug and in a release build.
        val framed = copy(
            // The two texts over the dash's video are a debug build's: a value left on by one build must not draw in the other.
            statsOverlay = statsOverlay && debugBuild,
            buttonOverlay = buttonOverlay && debugBuild,
            // The test card is a debug build's too, and its pace is one of the offered.
            fpsTestCard = fpsTestCard && debugBuild,
            fpsTestCardFps = nearestFpsTestRate(fpsTestCardFps),
            msClock = msClockInUse(debugBuild),
            // "Retomar sozinho" belongs to the debug build only: a release reads, logs and stores it off.
            resumeAfterKill = resumeAfterKillInUse(debugBuild),
            // The reaction to a quiet dash is a debug build's too: a release reads, logs and stores it off.
            quietReaction = quietReactionInUse(debugBuild),
            // "Reagir à saída de vídeo parada" is a debug build's too: a release reads, logs and stores it off.
            reactToStalledOutput = stalledOutputReactionInUse(debugBuild),
            // "Vídeo mais forte", "Conter quadros grandes" and the Google head unit identity follow the rider's choice in every build.
            // The panel's type follows the rider's choice in every build (PanelChoice).
            tripperPod = tripperPodInUse(debugBuild),
            raisedLimits = raisedLimitsInUse(debugBuild),
            // The dash's trials are a debug build's: a release reads, logs and stores none.
            dashTrials = if (debugBuild) dashTrials else TrialSet(),
            noTimeTrial = if (debugBuild) noTimeTrial else NoTimeTrial.AS_NOW,
            videoFrame = DashConfig.VIDEO_FRAME.id,
            clockSlowPercent = 0,
            phoneTouch = true,
            density = allowedDensity(density),
            podDensity = allowedPodDensity(podDensity),
            podResolution = podResolution.takeIf { it in PodVideoPlan.RESOLUTIONS } ?: PodVideoPlan.RESOLUTION_AUTO,
            marginW = marginW.coerceIn(0, AaVideo.WIDTH - MIN_PICTURE),
            marginH = marginH.coerceIn(0, AaVideo.HEIGHT - MIN_PICTURE),
            navProfileMode = NavProfileMode.PESSIMISTA,
            maneuverData = true,
            clearAaFocus = true,
            aaNewProtocol = true,
            maneuverFpsProfile = true,
            speedFpsProfile = true,
            fpsCeiling = videoProfiles(debugBuild).fullFps,
            streamBitrateBps = videoProfiles(debugBuild).fullBps,
            bitrateMode = BitrateMode.CBR,
            keyframeSec = DashConfig.PROFILE_KEYFRAME_SEC,
            logKeepDays = logKeepDays.takeIf { it in LOG_KEEP_DAYS } ?: defaultLogKeepDays(debugBuild),
            noDashStopMinutes = noDashStopMinutes.takeIf { it in NO_DASH_STOP_MINUTES } ?: DEFAULT_NO_DASH_STOP_MINUTES,
            statsX = statsX.coerceIn(StatsOverlay.X),
            statsY = statsY.coerceIn(StatsOverlay.Y),
            statsSize = statsSize.coerceIn(StatsOverlay.SIZE),
            msClockX = msClockX.coerceIn(MsClockOverlay.X),
            msClockY = msClockY.coerceIn(MsClockOverlay.Y),
            msClockSize = msClockSize.coerceIn(MsClockOverlay.SIZE),
            buttonX = buttonX.coerceIn(ButtonOverlay.X),
            buttonY = buttonY.coerceIn(ButtonOverlay.Y),
            buttonSize = buttonSize.coerceIn(ButtonOverlay.SIZE),
            infoRingData = infoRingData and com.reau.app.weather.RingData.ALL,
            infoRingSeconds = infoRingSeconds.coerceIn(com.reau.app.weather.RingOptions.SECONDS),
        )
        val content = framed.content
        val area = framed.frameSize
        val menu = framed.menuFit?.within(content, area)
        return framed.withAppsFit(appsFit.within(content, area)).copy(
            menuFit = menu, menuFitKept = menu ?: framed.menuFitKept.within(content, area),
            navFit = framed.navFit.within(content, area),
        )
    }

    /** A fit's values brought into what is offered; the crop's place within FrameFit.cropRange. */
    private fun FitParams.within(content: RectPx, area: DashConfig.FrameSize): FitParams {
        val percent = cropPercent.coerceIn(CROP)
        val (rangeX, rangeY) = FrameFit.cropRange(content, percent, area)
        return copy(
            cropPercent = percent,
            cropX = cropX?.coerceIn(rangeX),
            cropY = cropY?.coerceIn(rangeY),
            moveX = moveX.coerceIn(MOVE),
            moveY = moveY.coerceIn(MOVE),
            zoom = zoom.coerceIn(FrameFit.ZOOM),
            cover = cover.clamped(),
        )
    }

    companion object {
        /**
         * The settings a build starts with, as a missing key reads them: the five keys of the group "Avançado" that depend on the build ([Advanced.onByDefault])
         * are all on in the Dev build and all off in a release; the rest is the same in both. `REauSettings()` is this for the build the code runs in.
         */
        fun defaultsOf(debugBuild: Boolean): REauSettings = Advanced.onByDefault(debugBuild).let { on ->
            REauSettings(
                resumeAfterKill = on, quietReaction = on, containBigFrames = on, reactToStalledOutput = on, googleHeadUnit = on,
            )
        }

        /**
         * The lock mode's default by the phone's maker (the owner's decision of 28/11/2026): on when the phone is of the list of makers whose system closes an app with
         * the screen off ([listed], [com.reau.app.ui.KeepAliveGuide.lockListed]), off on any other (Samsung, Google, Motorola...).
         */
        fun lockModeDefault(listed: Boolean): Boolean = listed

        /**
         * The pace a fresh install starts with: Original (A 4 fps / B 2). On 21/11/2026 the dash froze on the bike right after a burst of keyframes; the cause is probably the load on the
         * dash and there is no definitive fix yet, so the factory pace is the lighter one while REau's (6/3) stays one tap away. Only the default: a pace the rider saved is kept.
         */
        val DEFAULT_VIDEO_PACE: VideoPace = VideoPace.ORIGINAL

        /**
         * While Android Auto's app menu or another app is in front, the pace to the dash goes up to [VideoPace.lightScreenFps], profile A's pace of [pace] (6 fps in
         * REau, 4 in Original; never above 6, and profile B's pace on the navigation, which alone follows the profiles), so a joystick touch shows sooner: always, in a debug build and in a
         * release (28/10/2026: it was a debug switch, now it has none). Tried on the bike in a debug build on 28/10/2026.
         */
        fun lightScreenFps(pace: VideoPace = DEFAULT_VIDEO_PACE): Int = pace.lightScreenFps

        /** Privacy: the days offered for the logs, and 0 (never). */
        val LOG_KEEP_DAYS = listOf(7, 14, 30, 0)

        /** What the rider can pick for [noDashStopMinutes]: 5, 10 or 20 minutes, or 0 (never). */
        val NO_DASH_STOP_MINUTES = listOf(5, 10, 20, 0)
        private const val DEFAULT_NO_DASH_STOP_MINUTES = 20
        private const val DEFAULT_LOG_KEEP_DAYS = 30

        /** The days the logs are kept on a new install: never (0) in a debug build, made to be read after a long test, 30 in a release. */
        fun defaultLogKeepDays(debugBuild: Boolean = com.reau.app.BuildConfig.DEBUG): Int = if (debugBuild) 0 else DEFAULT_LOG_KEEP_DAYS

        /** The Android Auto DPIs the rider can pick (plan 32, 20/11/2026); 180 is the default. */
        val DENSITIES = listOf(180, 200, 220)

        /** [value] when it is one of [DENSITIES]; anything else goes back to the default, 180 (it is not rounded to a neighbour). */
        fun allowedDensity(value: Int): Int = if (value in DENSITIES) value else DEFAULT_DENSITY

        /** The pod's density: 0 for automatic, or [value] when it is from [POD_DENSITY_MIN] to [POD_DENSITY_MAX]; anything else is automatic again. */
        fun allowedPodDensity(value: Int): Int = if (value in POD_DENSITY_MIN..POD_DENSITY_MAX) value else POD_DENSITY_AUTO

        const val POD_DENSITY_AUTO = 0
        const val POD_DENSITY_MIN = 100
        const val POD_DENSITY_MAX = 320

        /**
         * The paces the FPS test card is offered at: the ones the video runs at (Original 4 and 2 fps, REau 6 and 4 fps; 3, REau's profile B until 16/12/2026, is kept as an offer), never above 6
         * (the project's rule since 20/11/2026: the dash failed above it on the bike; the 8, 10 and 12 of the first card went on 25/11/2026).
         */
        val FPS_TEST_CARD_RATES = listOf(2, 3, 4, 6)

        /** The offered pace nearest to [value]; the lower one on a tie (5 gives 4, 7 gives 6, 0 gives 2, 13 gives 6). */
        fun nearestFpsTestRate(value: Int): Int = FPS_TEST_CARD_RATES.minBy { kotlin.math.abs(it.toLong() - value) }

        const val DEFAULT_FPS_TEST_CARD_FPS = 6

        val FPS = 4..30
        val CROP = 20..100

        // The crop and the move go one by one, for the finest fit. The crop's place in
        // pixels, one by one and ten by ten.
        const val STEP_CROP_POS = 1
        const val STEP_CROP_POS_BIG = 10
        const val STEP_CROP = 1

        /** How far the picture can be moved on the dash, each way, in dash pixels (the frame is 526×300). */
        val MOVE = -150..150
        val CLOCK = listOf(0, 3, 5, 8)
        const val STEP_MARGIN = 10
        const val STEP_MOVE = 1
        private const val DEFAULT_DENSITY = 180
        private const val DEFAULT_CROP = 75
        private const val DEFAULT_APPS_CROP = 64

        private const val DEFAULT_STREAM_BITRATE = DashConfig.STRONG_FULL_BPS
        private const val DEFAULT_KEYFRAME_SEC = DashConfig.PROFILE_KEYFRAME_SEC

        /**
         * The default joystick page, the owner's own (28/10/2026): in the media mode the sides move the focus and the centre confirms (the
         * page's own defaults, not written here), up is the app menu and down Gemini; in the map mode the sides zoom out and in, and down is
         * the info ring's switch (also not written). No music control in the media mode: the dash gets no music card until one is put there.
         */
        const val DEFAULT_JOYSTICK = "media.up.once=HOME;media.down.once=ASSISTANT;map.left.once=ZOOM_OUT;map.right.once=ZOOM_IN"

        /**
         * The default card, built in (res/drawable-nodpi): since 17/12/2026 the owner's chosen REau wallpaper, a road at dusk under the brand (526×300, already
         * cut to the dash's glass); it was the measuring grid before, kept outside the app for tests (reau_docs). The resource keeps the grid's old name, so the
         * address the settings keep stays the same and no rider's choice needs carrying over. The package in it is the full edition's: a card shown reads the
         * app's own (LiveSides.cardPicture).
         */
        const val DEFAULT_CARD = "android.resource://com.reau.app/drawable/grade_medicao"

        /** The rider's own wallpaper picture: the copy [com.reau.app.card.WallpaperStore] keeps (a name, not an address: nothing of the rider's is in the settings). */
        const val OWN_CARD = "reau:wallpaper"

        /** The field of the menu fit kept while off: not said in the change lines, [menuFit] is. */
        private const val KEPT_MENU_FIT = "menuFitKept"

        /** What a change is not said of: the kept menu fit (a copy of the fit) and the fact that the encoder is the default ([videoEncoderMediaTekDefault]; the change of [videoEncoder] says it). */
        private val NOT_A_CHANGE = setOf(KEPT_MENU_FIT, "videoEncoderMediaTekDefault")

        /**
         * The navigation apps' default fit: where Waze's and Google Maps' own fit starts (the owner's phone's: 25/10/2026, and 30/10/2026 with the
         * window's left at 90, which is what the phone ended up with after the rider's own adjusting; read from its settings, not from this code). Since 16/12/2026 it is 75% with the window's left
         * at 96 px: the 704 px window then ends at the picture's right edge (800) and keeps clear of Android Auto 18.3's floating bar at the left (10 to 90 px). In left-hand traffic the bar is on the
         * right (from 710 px) and the first start puts the window's left at 0 ([LeftHandNavFit]).
         */
        val DEFAULT_NAV_FIT = FitParams(Fit.CROP, DEFAULT_CROP, 96, 62, 0, 0)

        /** The default app menu fit (the owner's phone's, 25/10/2026). */
        val DEFAULT_MENU_FIT = FitParams(Fit.WHOLE_VISIBLE, 90, 32, 20, 20, 0)

        /** The least picture margins may leave on an axis. */
        private const val MIN_PICTURE = 16
    }
}

/** The menu's own fit switched [on] (the one kept, never a copy of the apps') or off (the apps' are used). */
fun REauSettings.withMenuFitOwn(on: Boolean): REauSettings = copy(menuFit = if (on) menuFitKept else null)

/** The menu tab's "restore": the menu's default fit, also as the one kept while its own fit is off. */
fun REauSettings.withMenuFitReset(): REauSettings =
    copy(menuFit = menuFit?.let { REauSettings.DEFAULT_MENU_FIT }, menuFitKept = REauSettings.DEFAULT_MENU_FIT)
