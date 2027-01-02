package com.reau.app.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Network
import android.os.PowerManager
import android.os.StatFs
import com.reau.app.R
import com.reau.app.aa.AaCommand
import com.reau.app.aa.AaConfig
import com.reau.app.aa.AaLinkState
import com.reau.app.aa.AaLog
import com.reau.app.aa.AaReceiver
import com.reau.app.aa.JoystickBindings
import com.reau.app.aa.JoystickMap
import com.reau.app.aa.NavGuidance
import com.reau.app.aa.VoiceSource
import com.reau.app.card.CardChoice
import com.reau.app.card.CardPainter
import com.reau.app.card.CardShow
import com.reau.app.card.RoadLook
import com.reau.app.card.RoadWallpaper
import com.reau.app.card.WallpaperChanges
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperFailure
import com.reau.app.card.WallpaperGallery
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperNotice
import com.reau.app.card.WallpaperNoticeEpisode
import com.reau.app.card.WallpaperOverlays
import com.reau.app.card.WallpaperProblem
import com.reau.app.card.WallpaperSlideLoop
import com.reau.app.card.WallpaperSlideshow
import com.reau.app.dash.ActionEchoText
import com.reau.app.dash.DashPairing
import com.reau.app.dash.DashPorts
import com.reau.app.dash.DashReadings
import com.reau.app.dash.DashSession
import com.reau.app.dash.DashSocket
import com.reau.app.dash.DashWifiManager
import com.reau.app.dash.DashWifiSuggestions
import com.reau.app.dash.ProtocolText
import com.reau.app.dash.nav.AaManeuvers
import com.reau.app.dash.nav.DrivingSide
import com.reau.app.dash.nav.DrivingSideSource
import com.reau.app.data.RideDiagnostics
import com.reau.app.phone.CallState
import com.reau.app.phone.PhoneCalls
import com.reau.app.phone.PhoneVoice
import com.reau.app.settings.REauSettings
import com.reau.app.settings.SettingsStore
import com.reau.app.stream.VideoLoop
import com.reau.app.video.AaMargins
import com.reau.app.video.DashCompositor
import com.reau.app.video.DashGlass
import com.reau.app.video.FrameFit
import com.reau.app.video.PhonePreview
import com.reau.app.video.RectPx
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The real sides of the projection, all inside the service:
 *
 *     Android Auto ──▶ AaReceiver (decoder) ──▶ DashCompositor ──▶ VideoLoop (encoder, RTP) ──▶ DashSession ──▶ dash
 *
 * The compositor is made once, with the sides, and lives as long as they do: Android Auto's decoder draws into it
 * whether or not a dash is there, and the video loop takes from it whether or not Android Auto is (it repeats the
 * last picture). So each side comes and goes on its own, as [ProjectionMachine] says.
 *
 * Both sides report to the machine through [report]: the receiver its [AaReceiver] states, the dash session its
 * states read by [ProjectionMachine.linkOf]. All the methods are called on the service's worker, one at a time.
 */
// one small function per case; splitting them would only scatter the same thing; the class holds every side of one projection and its watches, splitting it is a refactor of its own
@Suppress("LargeClass", "TooManyFunctions")
internal class LiveSides(
    context: Context,
    private val report: (ProjectionEvent) -> Unit,
    private val setup: Setup,
) : ProjectionSides {
    /**
     * What differs between the phone and a test: [dashSocket] makes the dash session's socket (the real one sends to
     * 192.168.1.1), [linkUp] gets onto the bike's Wi-Fi.
     */
    data class Setup(
        val aaConfig: AaConfig = AaConfig(),
        val aaOptions: AaReceiver.Options = AaReceiver.Options(),
        val video: VideoLoop.Settings = VideoLoop.Settings(),
        val dashSocket: (Network?) -> DashSocket = { DashSocket(it) },
        /** The sockets on the phone's own address, for the one try when Android refuses to bind to the dash's network ([com.reau.app.dash.LocalAddressRetry]); the same pacing as [dashSocket]. */
        val localSocket: (java.net.InetAddress, Network?) -> DashSocket = { ip, _ -> DashSocket(null, localAddress = ip) },
        val linkUp: (Context, CoroutineScope) -> DashLinkUp,
        /** Which part of Android Auto's picture goes where on the dash; null keeps the compositor's own (fill the dome). */
        val mapping: FrameFit.Mapping? = null,
        /** The card mode's picture (null: Android Auto's mode), and the pictures tried one after another when it cannot be drawn or is too slow ([CardShow]). */
        val card: (() -> Bitmap)? = null,
        val cardFallbacks: List<() -> Bitmap> = emptyList(),
        /** Who holds the dash's port, if anyone; checked before every try to reach the dash (it waits for REau's own last link to let go of it). */
        val dashPort: () -> DashPorts.PortState = { DashPorts.receivePortState(say = { RideDiagnostics.log("projection", it) }) },
        /** Day or night for Android Auto's night sensor, asked every [nightCheckMs] while the sides live. */
        val night: () -> Boolean = { false },
        /** Whether the phone has a working network, for the lost-signal icon while recalculating. */
        val online: () -> Boolean = { true },
        val nightCheckMs: Long = NIGHT_CHECK_MS,
        /** The phone's thermal status (PowerManager's), for the video loop's hot ceiling. */
        val thermalStatus: () -> Int = { VideoLoop.THERMAL_UNKNOWN },
        /** The call as the joystick sees it, and answering or ending it (behind a switch). */
        val calls: Calls = Calls(),
        /** The phone's volume for the joystick's volume actions; none in a test (the actions then do nothing). */
        val volume: com.reau.app.phone.PhoneVolume? = null,
        /** The rider's settings these sides were built from: what a change while running is told apart from. */
        val settings: REauSettings? = null,
        /** How long after the joystick Android Auto's blue focus is touched away (shorter in a test). */
        val focusIdleMs: Long = com.reau.app.aa.FocusClearer.IDLE_MS,
        /** What the dash's info ring says now (null: no ring); asked every second, behind the rider's switch. */
        val infoRing: (com.reau.app.weather.InfoRingRotation) -> com.reau.app.weather.RingFrame? = { null },
        /** What the title of the dash's gold band can say in place of the ring ("Informações no título"), from the settings now; null: nothing. */
        val infoTitle: (REauSettings) -> com.reau.app.dash.TitleSource? = { null },
        /** The phone's own state for the dash's heartbeat (behind the switch "Mandar o estado do celular ao painel"). */
        val phoneStatus: () -> com.reau.app.dash.protocol.DashCommands.PhoneStatus? = { null },
        /** The weather for the dash's heartbeat (behind "Clima no painel"), and the refresh of it; none in a test. */
        val weather: () -> com.reau.app.dash.protocol.DashCommands.Weather? = { null },
        val refreshWeather: suspend () -> Unit = {},
        /** Where what the dash says is kept for the screen "Dados da moto"; null in a test. */
        val readings: com.reau.app.dash.DashReadingSink? = null,
        /** Where the step of the two rings' turns ([com.reau.app.dash.RingCycle]) is kept from one projection to the next; null in a test. */
        val ringStep: com.reau.app.dash.RingStepMemory? = null,
        /** Where the joystick's zoom is kept from one projection to the next; null in a test. */
        val zoomMemory: com.reau.app.video.ZoomMemory? = null,
        /** The installed Android Auto's version, what decides whether the side bar reads; a test says its own. */
        val aaVersion: (Context) -> String? = com.reau.app.aa.AndroidAuto::installedVersion,
    ) {
        class Calls(
            val state: () -> CallState = { CallState.IDLE },
            val answer: () -> Unit = {},
            val end: () -> Unit = {},
            val volume: (Int) -> com.reau.app.phone.VolumeChange? = { null },
            /** Whether [answer] and [end] can be asked by the joystick (its switch and the phone permissions); the call card offers them only for a call [state] tells of. */
            val byJoystick: () -> Boolean = { false },
        )

        companion object {
            /**
             * How many units of each stream the video recording keeps: about 15 min at the dash's 4 fps (2000, about
             * 10 min, once stopped a ride's recording 6 min before its end).
             */
            private const val RECORD_FRAMES = 3_000

            /** How often day and night are asked again: dusk moves a degree of the sun in about four minutes. */
            private const val NIGHT_CHECK_MS = 60_000L

            /**
             * On the phone, with the rider's saved settings ([SettingsStore]): the bike's Wi-Fi by [DashWifiManager],
             * the dash's name from [DashPairing], the optional recordings in the app's own internal folder (`video`,
             * `sessions`), which only a debug build's `adb shell run-as` reaches; a release shares them from the settings.
             */
            /** The rider's switch read at each press (it applies at once), the permissions and the call from [PhoneCalls]. */
            private fun phoneCalls(context: Context): Calls {
                val phone = PhoneCalls(context)
                val store = SettingsStore.open(context)
                return Calls(
                    state = { PhoneCalls.visibleState(store.load().answerCalls, phone.permitted(), phone.state()) },
                    answer = { phone.answer() },
                    end = { phone.end() },
                    volume = { phone.adjustCallVolume(it) },
                    byJoystick = { store.load().answerCalls && phone.permitted() },
                )
            }

            fun forPhone(context: Context): Setup {
                // The browser server is always off at the start of a run, whatever the last one left.
                com.reau.app.web.WebSwitch.atStart(SettingsStore.open(context)) { RideDiagnostics.log("projection", it) }
                val settings = SettingsStore.open(context).load()
                val folder: File? = context.filesDir // for privacy: internal storage (AppFolders)
                val recording = folder?.takeIf { settings.recordSessions }?.let {
                    // The ring is the build's (100 MB; in a debug build up to 768 MB), less when the phone has little free space.
                    val ring = com.reau.app.data.RecordingsSpace.ringBytes(runCatching { StatFs(it.path).availableBytes }.getOrDefault(0L))
                    AaReceiver.Recording(File(it, "sessions"), ring)
                }
                // Gemini (behind its switch): the voice from the headset or the phone.
                val voice: (() -> VoiceSource)? = { PhoneVoice(context) { RideDiagnostics.log("aa", it) } }
                    .takeIf { settings.gemini }
                val phoneLink = com.reau.app.dash.PhoneLinkProbe(context)
                return Setup(
                    // Always on the dash's network, never on the default one (a null network is no socket: [DashSocket.onNetwork]).
                    dashSocket = { DashSocket.onNetwork(it, phoneLink::dashRoutes) },
                    localSocket = { ip, network -> DashSocket.onLocalAddress(ip, network, phoneLink::dashRoutes) },
                    aaConfig = settings.aaConfig,
                    aaOptions = AaReceiver.Options(
                        // Android Auto 17.3 or older: it dials in, asked by a broadcast. With a newer one the receiver dials the
                        // developer server, which the rider switches on by hand.
                        callIn = if (com.reau.app.aa.AndroidAuto.dialsIn(com.reau.app.aa.AndroidAuto.installedVersion(context))) {
                            AaReceiver.CallIn { com.reau.app.aa.AaCallsIn.poke(context) { RideDiagnostics.log("aa", it) } }
                        } else {
                            null
                        },
                        recording = recording,
                        voice = voice,
                        // Only the first projection of this process: the exit Android keeps stays the newest until the
                        // next one, and a clean Desligar and Ligar a minute later was taken for a fresh install again.
                        quickUnresponsive = com.reau.app.aa.FirstOfProcess.projection.take() &&
                            com.reau.app.data.ExitReasons.leftAndroidAutoHanging(
                                com.reau.app.data.ExitHistory.newest(context), System.currentTimeMillis(),
                            ),
                    ),
                    video = VideoLoop.Settings(
                        recordFrames = if (settings.recordVideo && folder != null) RECORD_FRAMES else 0,
                        recordDir = folder?.let { File(it, "video") },
                        recordRolling = true,
                    ).withRider(settings),
                    linkUp = { ctx, scope -> phoneLinkUp(ctx, scope) },
                    mapping = settings.mappingFor(com.reau.app.aa.AaScreens.watch.crop.value),
                    online = { phoneOnline(context) },
                    // The theme read at each ask, so a change while running is followed.
                    night = { isNightNow(context, SettingsStore.open(context).load()) },
                    thermalStatus = { phoneThermalStatus(context) },
                    calls = phoneCalls(context),
                    volume = com.reau.app.phone.PhoneVolume(com.reau.app.phone.AudioVolume(context)),
                    settings = settings,
                    phoneStatus = PhoneStatusReader(context)::read,
                    weather = { com.reau.app.weather.WeatherKeeper.forDash() },
                    infoRing = { rotation ->
                        val now = SettingsStore.open(context).load()
                        InfoRingFeed.frame(context, rotation, now.useLocation, night = isNightNow(context, now), options = now.infoRingOptions)
                    },
                    infoTitle = { now -> InfoRingFeed.titleSource(context, now.useLocation, now.infoRingOptions) },
                    refreshWeather = { com.reau.app.weather.WeatherKeeper.refreshIfStale(context, respectBackoff = true) },
                    readings = com.reau.app.dash.DashReadings,
                    ringStep = PrefsRingStep(context),
                    zoomMemory = PrefsZoom(context),
                )
            }

            /** Day or night as the rider's map theme says: the place learned on the screen with "Usar a localização" on, else the time zone. */
            private fun isNightNow(context: Context, settings: REauSettings): Boolean =
                DayNight.isNightNow(settings.mapTheme, SunPlace.saved(context, settings.useLocation))

            private fun phoneThermalStatus(context: Context): Int =
                runCatching { context.getSystemService(PowerManager::class.java).currentThermalStatus }.getOrDefault(VideoLoop.THERMAL_UNKNOWN)

            /**
             * The card mode on the phone: as [forPhone], with the rider's own picture (the finished frame [WallpaperStore] keeps in the app's folder: no address, no permission, no
             * provider on the way), else the default grid, else the legibility card ([CardChoice.tries]); each is tried in its turn when the one before cannot be had or drawn.
             */
            fun forCard(context: Context): Setup {
                val pictures = cardPictures(context)
                return forPhone(context).copy(card = pictures.first(), cardFallbacks = pictures.drop(1))
            }

            /**
             * The pictures the card mode tries, in order, for the settings as they are now: read again at each call, so a picture changed while the card mode runs is the one drawn
             * ([redrawCard]). The rider's own is the gallery's picture [slide] (the first of the marked ones when none is said: where the slides begin).
             */
            fun cardPictures(context: Context, slide: String? = null, words: Context = context): List<() -> Bitmap> {
                val image = SettingsStore.open(context).load().cardImage
                val gallery = WallpaperImaging.galleryOf(context)
                val store = (slide ?: gallery.playlist().firstOrNull())?.let(gallery::store)
                return CardChoice.tries(image, store?.hasPicture() == true).map { cardTry ->
                    val make: () -> Bitmap = cardTry.kind?.let { kind -> { CardPainter.of(kind, context, store, words) } }
                        ?: { throw WallpaperFailure(cardTry.problem ?: WallpaperProblem.MISSING) }
                    make
                }
            }

            private fun phoneLinkUp(context: Context, scope: CoroutineScope): DashLinkUp {
                val pairing = DashPairing.open(context)
                val wifi = DashWifiManager(context, scope, pairing)
                return WifiDashLinkUp(
                    scope, wifi.state, { wifi.network },
                    { ssid, password, prefix -> wifi.connect(ssid, password, prefix) },
                    wifi::disconnect,
                    object : WifiDashLinkUp.Pairing {
                        override val ssid: String get() = pairing.ssid
                        override val ssidPrefix: String get() = pairing.ssidPrefix
                        override val password: String get() = pairing.password
                        override val joinedSsid: String get() = pairing.joinedSsid
                        override fun remember(ssid: String) {
                            pairing.ssid = ssid
                            DashWifiSuggestions.sync(context) // the suggestion follows the name learned
                        }

                        // The Wi-Fi list by the location permission alone, whatever the rider's switch "Usar a localização" says (LocationUse).
                        override fun discover(prefix: String): String? =
                            if (PhonePlace.mayScan(context)) wifi.findDashSsid(prefix) else null

                        override fun seenInScan(wanted: String, isPrefix: Boolean): Boolean =
                            PhonePlace.mayScan(context) && wifi.seenInLastScan(wanted, isPrefix)

                        override fun freshenScan() {
                            if (PhonePlace.mayScan(context)) com.reau.app.dash.ScanPace.ask(context, onlyIfDue = true)
                        }

                        override val scanReadable: Boolean get() = PhonePlace.listComes(context)

                        override val enteredName: String get() = com.reau.app.dash.DashSighting.enteredName
                    },
                    // With the phone's Wi-Fi radio off no request for the dash's network is made (WifiDashLinkUp.start).
                    radioOn = { wifi.isWifiEnabled() },
                ).apply {
                    onBindResult = wifi::bindResult
                    windowNotices = { wifi.onWindowMayBeUp = it }
                    awayNotices = { wifi.onDashAway = it }
                    wifi.onNetworkAvailable = { bikeNetworkAvailable() }
                    // The dash's network is gone: the session's sockets, bound to it, send nothing more ([DashSocket.networkLost]).
                    wifi.onNetworkLost = { lost -> bikeNetworkLost(lost) }
                    // A dash that stays in the scan and refuses every join (its Wi-Fi hung): the rider is told what clears it.
                    // The notice is a sound on the phone, which a helmet and a jacket may muffle: three beeps also go to the phone's output (the headset).
                    wifi.onDashStuck = { stuck ->
                        if (stuck) {
                            ProjectionNotification.showDashStuck(context)
                            com.reau.app.aa.StuckDashTone.play(scope, log = { RideDiagnostics.log("audio", it) })
                            // And, if the rider asked for it, said in words in the headset (RiderVoice: off by default).
                            RiderVoice.speak(VoiceCue.DASH_GONE)
                        } else {
                            ProjectionNotification.clearDashStuck(context)
                        }
                    }
                    // Android refusing the dash's network again and again: the rider is told what to look at.
                    wifi.onBindRefused = { refused ->
                        if (refused) ProjectionNotification.showBindRefused(context) else ProjectionNotification.clearBindRefused(context)
                    }
                    // A reconnection the manager has under way is joined, not replaced.
                    joining = WifiDashLinkUp.Joining(
                        { wifi.reconnectUnderWay() }, worthWaiting = { wifi.worthWaiting() }, log = { RideDiagnostics.log("wifi", it) },
                        tapPending = { wifi.tapPending() },
                    )
                    // A quiet dash is given time to restart itself: the request for its network is let go for the wait and made again at its end.
                    stepAsideFor = wifi::stepAsideForQuietDash
                }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // For the words drawn on the dash, and nothing else: the service's own context, whose resources are in the language the rider chose, also one changed while this runs
    // (ProjectionService.getResources). The application's context keeps the phone's language on Android 10 to 12.
    private val textContext = context

    // The wallpaper mode: a still picture and nothing over it but the low battery's pill ([WallpaperOverlays]); the dash's maneuver ring is not sent either ([DashSession.wallpaperMode]).
    private val wallpaper = setup.card != null

    // When the joystick last went to Android Auto, to touch its blue focus away a minute later.
    private val focus = com.reau.app.aa.FocusClearer(setup.focusIdleMs)
    private val compositor = DashCompositor { RideDiagnostics.log("compositor", it) }

    // The stats text of the dash's video and of the preview: Android Auto's own numbers ("app") until the
    // dash is connected, then the stream's to it (labelled "dash"); it reaches the compositor and the preview screen.
    // Its few words come from the service's resources: the language the rider chose.
    private val statsFeed = com.reau.app.video.StatsFeed({
        com.reau.app.video.StatsWords(
            panel = textContext.getString(R.string.stats_dash), defaultMode = textContext.getString(R.string.stats_default_mode),
            frameUnit = textContext.getString(R.string.stats_frame_unit), keyframe = textContext.getString(R.string.stats_keyframe),
        )
    }) {
        com.reau.app.video.StatsOverlay.latest = it
        compositor.setOverlayText(it)
    }
    private val receiver: AaReceiver?

    // The joystick's "switch map and music": the key for the destination is chosen at the tap, by the screen the watch settled on ([com.reau.app.aa.SwapMapMusic]).
    private val swapMapMusic = com.reau.app.aa.SwapMapMusic(
        screen = { com.reau.app.aa.AaScreens.watch.screen.value },
        app = { com.reau.app.aa.AaScreens.watch.app.value },
        log = { RideDiagnostics.log("dash", it) },
    )

    // The phone's real state in the heartbeat while the rider's switch is on; `tuned` is read at each beat.
    private val session = DashSession(
        scope, socketFactory = setup.dashSocket, localSocketFactory = setup.localSocket, linkProbe = com.reau.app.dash.PhoneLinkProbe(context)::read,
        channelScan = com.reau.app.dash.PhoneLinkProbe(context)::readScan,
        networkFacts = com.reau.app.dash.PhoneLinkProbe(context)::localFacts,
        phoneStatusProvider = {
            if (tuned?.dashPhoneStatus == true) setup.phoneStatus()?.let { PhoneStatusReader.withLocationRule(it, tuned?.useLocation == true) } else null
        },
        weatherProvider = { if (tuned?.dashWeather == true) setup.weather() else null },
        readings = setup.readings,
        // The speed the navigation gives, beside the changes of the dash's 09 08 in the ride log.
        speedProvider = { navSpeed.kmhAt(android.os.SystemClock.elapsedRealtime()) },
        // The phone's network to the dash still known to Android (a lost one has no capabilities): what tells a silent dash from a gone one (SilentDash).
        networkUp = { network ->
            network != null && runCatching {
                appContext.getSystemService(android.net.ConnectivityManager::class.java)?.getNetworkCapabilities(network) != null
            }.getOrDefault(false)
        },
    )
    // The listener of the dash's sighting is this one's own, so the release gives back only what this instance took (a next one may hold it by then).
    private val sightingListener: () -> Unit = { report(ProjectionEvent.DashSighted) }

    // The same for the phone's Wi-Fi radio, as Android's broadcast tells it (SystemEvents): the radio on again tries the dash at once.
    private val radioListener: (Boolean) -> Unit = { on -> report(ProjectionEvent.WifiRadio(on)) }
    private val linkUp = setup.linkUp(context, scope).also { up ->
        up.onBikeNetwork {
            // The dash's Wi-Fi back as another Android network: the session's sockets are bound to the one that went, so the session is lost
            // first (NetworkSwitch) and the machine, told of the Wi-Fi as always, opens the next one on the new network.
            session.networkNow(up.bikeNetwork)
            report(ProjectionEvent.BikeNetworkAvailable)
        }
        // The dash's Wi-Fi gone: the sockets bound to it go quiet at once, before the machine knows (nothing of theirs may leave by the Wi-Fi the phone joins next).
        up.onBikeNetworkLost { lost -> session.networkLost(lost) }
        com.reau.app.dash.DashSighting.listener = sightingListener
        WifiRadio.listener = radioListener
        up.onWifiRadio(radioListener)
        up.onFirstJoin { report(ProjectionEvent.DashFirstJoin(it, later = up.windowLater)) }
        up.onAskSpent { report(ProjectionEvent.DashAskSpent(it)) }
        up.onNameUnseen { report(ProjectionEvent.DashNameUnseen(it)) }
        up.onWindowMayBeUp { report(ProjectionEvent.DashWindow(it)) }
        up.onDashAway { report(ProjectionEvent.DashAway(it)) }
        session.onBindResult = { network, refused -> up.onBindResult?.invoke(network, refused) }
    }

    // The rider's "Try again": taken by the link only when it has nothing left to ask, and then the dash is tried now, not when the wait ends.
    private val askAgainListener: () -> Unit = { if (linkUp.askAgain()) report(ProjectionEvent.DashSighted) }
    // The album's picture for the dash's music card (behind its switch), converted once per picture.
    private val albumArt = com.reau.app.dash.AlbumArt()

    // The running video loop, behind the rule of who may put one there: a new pace comes from another thread than the panel's session (LoopSlot).
    private val loops = LoopSlot<VideoLoop> { it.stop() }

    // The nudge for Android Auto's frozen map, also a debug build's: none in a release ([com.reau.app.aa.AaNudge]); a new projection is a new trip, with its three nudges.
    private val aaNudge = com.reau.app.aa.AaNudge.forBuild(nudge = { receiver?.nudgeVideoFocus() })

    // The dash's analog screen (its 09 07; [AnalogHold], in every build since 01/12/2026): while the dash shows only its instruments the video
    // loop is stopped and Android Auto's video focus is taken away. [analogSignal] has what is wanted done by one coroutine, one thing at a time: the dash's reading comes on the thread that reads it.
    private val analogSignal = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private val analogHold = AnalogHold(
        log = { RideDiagnostics.log("projection", it) },
        changed = { analogSignal.trySend(Unit) },
    )

    // The quick keyframe when the video focus comes back to Android Auto ([com.reau.app.stream.FocusReturnKeyframe], in every build since 01/12/2026).
    private val focusReturn = com.reau.app.stream.FocusReturnKeyframe(
        after = { delayMs, action -> scope.launch { delay(delayMs); action() } },
        ask = { loops.loop?.requestKeyframe("video focus back") == true },
        held = { analogHold.holding },
        nowMs = { android.os.SystemClock.elapsedRealtime() },
        // The transition of the picture's return begins at once (R01), 400 ms before the keyframe: the ramp and the codec's floor or gradual refresh are in force when it is made.
        early = { loops.loop?.beginBlackScreenReturn() },
    )

    // The numbers of the video's packets from one loop to the next on the same link ([com.reau.app.dash.DashTrial.VIDEO_NUMBERS]). Declared before what makes a loop.
    private val rtpContinuity = com.reau.app.dash.video.RtpContinuity()

    private val analogActuator = object : AnalogHold.Actuator {
        override fun setFocusHeld(held: Boolean) {
            receiver?.holdVideoFocus(held)
            // No watch of the session or of the picture counts the missing video a fault while it is held.
            session.videoWithheldByPanel(held)
            com.reau.app.dash.ImageGap.clock.analogHold(held)
            // The time held is the rider's choice, not the app's wait: the time to the first picture does not count it.
            com.reau.app.dash.TimeToPicture.marks.analogHold(held, com.reau.app.util.MonotonicClock.nowMs())
            if (held) focusReturn.forget()
        }

        override fun videoRunning() = loops.loop != null
        override fun videoMayStart() = videoRestarts(session.projectionPaused, started, session.state.value)

        override fun stopLoop() {
            loops.stop()
            RideDiagnostics.log("projection", "video to the dash stopped: the dash shows its analog screen (the encoder is let go)")
        }

        override fun startLoop() {
            RideDiagnostics.log("projection", "video to the dash starts again: the dash is digital (a new stream, a keyframe first)")
            // The loop built now is the return from the analog screen (R01): it opens with small keyframes that climb and its opening is contained.
            live.analogReturnNext = true
            try {
                loops.start { live.newLoop(it) }
            } finally {
                live.analogReturnNext = false
            }
        }
    }
    private val appContext = context.applicationContext

    // The bike's speed for the stream's log, from Android Auto's route.
    private val navSpeed = com.reau.app.stream.NavSpeed()

    // What the one badge on the dash's video may say: the picture is stuck (watchAppVideo) or Android Auto is gone (watchWaiting). Waiting wins.
    @Volatile private var badgeStale = false
    @Volatile private var badgeWaiting = false

    private fun showBadge() {
        val text = when {
            badgeWaiting -> textContext.getString(R.string.waiting_badge)
            badgeStale -> textContext.getString(R.string.stale_badge)
            else -> null
        }
        compositor.setStaleBadge(text, leavesWithPicture = badgeWaiting)
    }

    // The distances to the dash in miles and feet or in metres: what the dash says it is set to, else the country of the phone's own locales (not the app's language); said in the log when it changes.
    private var navImperialSaid: Boolean? = null
    private fun navImperial(): Boolean {
        val panel = DashReadings.settings.value.distance
        val region = com.reau.app.dash.nav.NavUnits.phoneRegion(appContext)
        val imperial = com.reau.app.dash.nav.NavUnits.imperial(panel, region)
        if (imperial != navImperialSaid) {
            navImperialSaid = imperial
            RideDiagnostics.log("dash", com.reau.app.dash.nav.NavUnits.line(imperial, panel, region))
        }
        return imperial
    }

    // The side of the road for the roundabouts Android Auto gives no direction to: the rider's choice or, in automatic, the country of the mobile network
    // (else the SIM's), read when the projection starts and again every ten minutes while guidance goes on; the log says the side and where it came from, never the country.
    private val drivingSide = DrivingSideSource(
        clockMs = { android.os.SystemClock.elapsedRealtime() },
        networkCountry = { appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.networkCountryIso },
        simCountry = { appContext.getSystemService(android.telephony.TelephonyManager::class.java)?.simCountryIso },
        log = { RideDiagnostics.log("dash", it) },
        mode = { tuned?.drivingSideMode ?: com.reau.app.settings.DrivingSideMode.AUTO },
    )

    // The latest guidance snapshot, for the maneuver distance (navSpeed above already reads the same feed).
    @Volatile private var guidanceNow: NavGuidance = NavGuidance.INACTIVE
    private val started: Boolean

    // What changes while running (retune): all on the service's worker thread, except
    // the pending fit, which the receiver's thread takes when Android Auto's new session is up.
    @Volatile private var tuned: REauSettings? = setup.settings
    @Volatile private var aaConfig: AaConfig = setup.aaConfig
    @Volatile private var videoSettings: VideoLoop.Settings = ofThisMode(setup.video)

    /** [video] as this projection's mode takes it: the wallpaper has no Android Auto ([VideoLoop.Settings.withoutAndroidAuto]). */
    private fun ofThisMode(video: VideoLoop.Settings) = if (wallpaper) video.withoutAndroidAuto() else video

    // The rider's video settings, and what a moving wallpaper marked changes of them ([followMotion]): the stream of a moving picture.
    @Volatile private var riderVideo: VideoLoop.Settings = ofThisMode(setup.video)
    @Volatile private var motionMarked = false

    // Whether Android Auto's version lets the side bar and its net read this session. Declared before the init block, which follows the bar.
    private val barChoice = com.reau.app.video.BarChoice { setup.aaVersion(context) }

    /** Whether the side bar reads the picture now, for the instrumented test of the wiring. */
    internal val barReads: Boolean get() = compositor.barJudge.on

    /** Whether the two nets read with no bar now, for the same test. */
    internal val bothNetsRead: Boolean get() = compositor.barJudge.both

    /**
     * The area the stream really runs in when it is not the one the settings ask for: no encoder took the 528x304 and the loop fell back to the dash's 526x300
     * ([VideoLoop.frame]). The fits are then made for it, as the dash's own are ([fitOf]); null while the stream runs in the area of the settings.
     */
    @Volatile private var fallbackArea: com.reau.app.dash.DashConfig.FrameSize? = null

    /** [settings] for the area the stream really runs in ([fallbackArea]): the area decides the fit. */
    private fun inStreamArea(settings: REauSettings): REauSettings = fallbackArea?.let { settings.copy(videoFrame = it.id) } ?: settings

    /** The fit [settings] ask for [screen], made for the area the stream really runs in. */
    private fun fitOf(settings: REauSettings, screen: com.reau.app.aa.AaScreen = com.reau.app.aa.AaScreens.watch.crop.value): FrameFit.Mapping =
        inStreamArea(settings).mappingFor(screen)
    private val live = Live()

    /** A finger on the preview screen, scaled into the video and sent to Android Auto as a touch. */
    private val stroke = com.reau.app.aa.PhoneTouch.Stroke()
    private val touchTarget: (com.reau.app.aa.PhoneTouch, PhonePreview.Shown?) -> Unit = { touch, shown ->
        val (w, h) = com.reau.app.aa.AaVideo.WIDTH to com.reau.app.aa.AaVideo.HEIGHT
        val viewport = shown?.let { com.reau.app.video.CompositorMath.previewViewport(w, h, it.width, it.height) }
        val sent = viewport?.let { stroke.next(touch, it, w, h) }
        if (sent != null) receiver?.sendInput(AaCommand.Touch(sent.action, sent.x, sent.y))
    }

    /** What the preview screen shows goes to the compositor (or leaves it). */
    private val previewTarget: (PhonePreview.Shown?) -> Unit = { shown ->
        val surface = shown?.surface as? android.view.Surface
        if (shown == null || surface == null) compositor.clearPreview() else compositor.setPreview(surface, shown.width, shown.height)
    }

    // The joystick of the running projection, for a page changed while it runs. Declared BEFORE the init
    // block that sets it: Kotlin runs initializers in the order of the text, so below it the `= null` could run after
    // the init and clear the map, and a page changed while the projection runs would be dropped.
    @Volatile private var joystick: JoystickMap? = null

    // The joystick's legend on the dash's video ([com.reau.app.dash.ActionLegend]): 3 s, then the compositor takes it off. Declared before the init
    // block too, which sets the switch and shows it.
    private val legend: com.reau.app.dash.TimedShow<com.reau.app.dash.LegendCard> = com.reau.app.dash.TimedShow(
        com.reau.app.dash.ActionLegend.SHOW_MS,
        schedule = { delayMs, action ->
            val job = scope.launch {
                delay(delayMs)
                action()
            }
            ({ job.cancel() })
        },
        changed = ::legendChanged,
    )

    /** What the legend shows changed (a card came, or its time ran out): the compositor draws it or takes it off. */
    private fun legendChanged() {
        compositor.setLegend(WallpaperOverlays.drawn(wallpaper, legend.current()))
        // The phone lock's notice waits for the legend to go (BatteryPill).
        batteryPill.legendChanged(WallpaperOverlays.drawn(wallpaper, legend.current()) != null)
    }

    // The volume card on the dash's video ([com.reau.app.dash.VolumeCards]): 2 s after the last step, then the compositor takes it off. Declared before the
    // init block too, which sets the switch and starts the watch.
    private val volumeCard: com.reau.app.dash.TimedShow<com.reau.app.dash.VolumeNotice> = com.reau.app.dash.TimedShow<com.reau.app.dash.VolumeNotice>(
        com.reau.app.dash.VolumeCards.SHOW_MS,
        schedule = { delayMs, action ->
            val job = scope.launch {
                delay(delayMs)
                action()
            }
            ({ job.cancel() })
        },
        changed = ::volumeCardChanged,
    ).also { it.enabled = false } // off until the settings say so: with none (a test) there is no card and the title keeps its echo

    /** What the volume card shows changed (a step came, or its time ran out): the compositor draws it or takes it off, at once even with the map still. */
    private fun volumeCardChanged() {
        val showing = WallpaperOverlays.drawn(wallpaper, volumeCard.current())
        compositor.setVolumeCard(showing)
        // The low battery's pill waits for the volume card to go (BatteryPill).
        batteryPill.volumeChanged(showing != null)
    }

    /** The system's volume broadcast, listened to while this projection runs (started in the init block, given back in [release]). */
    private val volumeWatch = VolumeWatch(context, ::volumeStepHeard)

    /** The Bluetooth sound's lines for the ride log (devices that come and go, where the sound goes), listened to while this projection runs (started in the init block, given back in [release]). Only observes. */
    private val audioDeviceWatch = AudioDeviceWatch(context)

    /** The phone's volume moved ([step]), from wherever: the card says it, and the log says the level (no song, no name). Nothing when the card is off. */
    private fun volumeStepHeard(step: com.reau.app.dash.VolumeCards.Step) = showVolumeCard(step, log = true)

    /**
     * Shows the card of [step] for as long as [com.reau.app.dash.VolumeCards.showMs] says with the joystick's lock as it is now: 2 s, or until the lock's end when the
     * joystick holds it (the lock's clock is the card's, so they end together). The same card again changes nothing on the video, only the time.
     */
    private fun showVolumeCard(step: com.reau.app.dash.VolumeCards.Step, log: Boolean) {
        val left = joystick?.volumeLock?.leftMs(com.reau.app.util.MonotonicClock.nowMs()) ?: 0L
        val text = com.reau.app.dash.ActionEchoText.volumeCard(textContext, step.card)
        val shown = volumeCard.show(com.reau.app.dash.VolumeNotice(step.card, text), com.reau.app.dash.VolumeCards.showMs(left))
        if (shown && log) RideDiagnostics.log("dash", step.logLine())
    }

    // The notice of the phone's own lock ([com.reau.app.dash.LockPill]): what goes under the pill below. Declared before it. Its gate reads the eligibility again before it shows.
    private val lockPill: com.reau.app.dash.LockPill =
        com.reau.app.dash.LockPill(log = { RideDiagnostics.log("lock-pill", it) }, ask = { lockGate.confirm() })
    private val lockGate: com.reau.app.dash.LockPillGate = com.reau.app.dash.LockPillGate(
        lockPill, wallpaper,
        words = {
            com.reau.app.dash.CallCards.lockNotice(textContext.getString(R.string.lock_pill_title), textContext.getString(R.string.lock_pill_hint))
        },
        later = { action -> scope.launch { action() } },
        changed = { batteryPill.underChanged() },
    )

    // The pill of the low battery ([com.reau.app.dash.BatteryPill], 26/11/2026): it takes the call card's place on the dash's video, a minute on and a minute out for as long as the
    // service asks for it (the owner's decision of 26/11/2026; it was 5 s once), and gives way to a call card and to the volume card. It sits between the call card's feed and the compositor, so what the feed says reaches the compositor through it. Declared before
    // the call card's feed, which is given its callback, and before the init block.
    private val batteryPill = com.reau.app.dash.BatteryPill(
        show = compositor::setCallCard,
        under = lockPill,
        schedule = { delayMs, action ->
            val job = scope.launch {
                delay(delayMs)
                action()
            }
            ({ job.cancel() })
        },
    )

    override fun showBatteryLow(pct: Int, plugged: Boolean): Boolean = batteryPill.request(
        com.reau.app.dash.CallCards.batteryNotice(
            textContext.getString(R.string.battery_pill_level, pct),
            textContext.getString(if (plugged) R.string.battery_pill_hint_plugged else R.string.battery_pill_hint),
        ),
    )

    override fun stopBatteryLow() = batteryPill.stop()

    override fun lockPill(ineligible: () -> String?) = lockGate.look(ineligible)

    override fun endLockPill() = lockGate.end()

    // The call card on the dash's video ([com.reau.app.dash.CallCards], [CallCardFeed]): follows Android Auto's word of the calls whatever the switch says; the switch only
    // decides whether it is drawn and whether the dash is still sent the call.
    private val callCard = CallCardFeed(
        scope, ::callCardShown, { com.reau.app.dash.ActionEchoText.callWords(textContext) }, { RideDiagnostics.log("dash", it) },
        seenCall = { setup.calls.state() },
        byJoystick = { setup.calls.byJoystick() },
    )

    /** What the call card's feed wants on the glass: nothing in the wallpaper mode, else it goes through the pill ([WallpaperOverlays]). */
    private fun callCardShown(notice: com.reau.app.dash.CallNotice?) = batteryPill.callChanged(WallpaperOverlays.drawn(wallpaper, notice))

    /** The switch of the call card ([com.reau.app.settings.REauSettings.callCard]): the session stops sending the dash the call (and clears what it sent), the joystick has the call's keys for it. */
    private fun callCardSwitch(on: Boolean) {
        if (!callCard.switch(on)) return
        session.callCardOn = on
        joystick?.callCard = on
    }

    // The map's zoom from the joystick, over the fit last asked for (every remap goes through it); each change is kept and the next
    // projection starts from it.
    private val liveZoom = com.reau.app.video.LiveZoom(setup.zoomMemory)

    /** The screen the crop, the rings and the joystick's zoom go by now (with the maneuver ring hidden the dash sends no button of the map mode, so no zoom): the one read, or the map's for every one with "Sempre recortar o mapa" ([REauSettings.cropScreen]). */
    private fun cropNow(): com.reau.app.aa.AaScreen = com.reau.app.aa.AaScreens.watch.crop.value.let { tuned?.cropScreen(it) ?: it }
    private val shown = ShownFit(liveZoom, { cropNow() }) {
        if (!compositor.setMapping(it)) RideDiagnostics.warn("projection", "the new fit was refused, the picture stays as it was: $it")
    }

    // The web server and what it needs: declared before the init block for the same reason as above.
    @Volatile private var web: com.reau.app.web.WebBridge? = null
    private val webDelayer = com.reau.app.web.ExecutorDelayer()
    @Volatile private var audioPlayer: com.reau.app.aa.AaAudioPlayer? = null
    private val soundHeard = java.util.concurrent.ConcurrentHashMap.newKeySet<com.reau.app.aa.AaAudioFeed.Stream>()

    /** The phone's own speaker for Android Auto's sound, made with the first sound that is to play on it. */
    private fun phoneSpeaker(): com.reau.app.aa.AaAudioPlayer = audioPlayer ?: synchronized(this) {
        audioPlayer ?: com.reau.app.aa.AaAudioPlayer { RideDiagnostics.log("audio", it) }.also { audioPlayer = it }
    }
    private val webPage by lazy { com.reau.app.web.WebPage.load(appContext) }

    /** Where the call's sound goes, one line at each change: read off the Android Auto link's loop, which never waits for the audio service. */
    private val callRouteLine = CallRouteLine(scope, { com.reau.app.phone.CallAudioRoute.describe(appContext) }) { RideDiagnostics.log("call", it) }

    // What the coroutines launched by the init block read, declared before it: below it they could still be null when a coroutine got there.
    // The machine's state and when these sides were built, for how long the dash has been away ([ScreenKeepPanel.absentNowMs]). Until it is given: no absence.
    @Volatile private var projectionState: () -> Projection = { Projection() }
    private val bornMs = com.reau.app.util.MonotonicClock.nowMs()
    // The thermal status the video loop's ceiling follows: Android's own (the battery's heat as a second source was tried behind a switch and never acted).
    private val thermalStatus: () -> Int = { setup.thermalStatus() }

    /** The bike's speed (from the route) and Wi-Fi now, for the stream's 5 s line. */
    private val linkSample: () -> com.reau.app.stream.LinkSample = {
        val wifi = DeviceStateReader.bikeWifi(appContext, linkUp.bikeNetwork)
        com.reau.app.stream.LinkSample(navSpeed.kmhAt(android.os.SystemClock.elapsedRealtime()), wifi?.dbm, wifi?.mbps)
    }

    /** The maneuver distance and the route's own speed now, for [com.reau.app.stream.StreamGovernor]'s
     *  live override — both null together without an active route (same feed as [linkSample]'s speed). */
    private val navSample: () -> com.reau.app.stream.StreamGovernor.NavSample = {
        val s = tuned
        val g = guidanceNow
        com.reau.app.stream.StreamGovernor.NavSample(
            maneuverProfileEnabled = s?.maneuverFpsProfile == true,
            speedProfileEnabled = s?.speedFpsProfile == true,
            distanceToManeuverMeters = g.distanceToManeuverMeters.takeIf { g.active && it >= 0 },
            // The route's own estimate (the GPS speed as a source was tried behind a switch and never ran with a route).
            speedKmh = navSpeed.kmhAt(android.os.SystemClock.elapsedRealtime()),
            mode = s?.navProfileMode ?: com.reau.app.dash.NavProfileMode.PESSIMISTA,
        )
    }

    /** What the maneuver ring last did (see [DashSession.onRingChange]); written under every text of the last button. */
    @Volatile private var ringNote = ""

    init {
        // Before anything of the dash runs: the wallpaper mode never sends the dash's maneuver ring.
        session.wallpaperMode = wallpaper
        AaLog.sink = { RideDiagnostics.log("aa", it) }
        AaLog.phoneNow = { com.reau.app.data.PhoneNow.text() }
        com.reau.app.dash.DashAskAgain.listener = askAgainListener
        val card = setup.card
        if (card != null) {
            // The card is drawn at the dash's own size and goes to it pixel for pixel, at the top left of the stream's area.
            started = compositor.start(DashGlass.FRAME_W, DashGlass.FRAME_H, setup.video.frame) && compositor.setMapping(WHOLE_FRAME)
            receiver = null
        } else {
            started = compositor.start(com.reau.app.aa.AaVideo.WIDTH, com.reau.app.aa.AaVideo.HEIGHT, setup.video.frame)
            val surface = compositor.inputSurface.takeIf { started }
            setup.mapping?.let {
                shown.startedWith(it)
                if (started && !compositor.setMapping(it)) RideDiagnostics.warn("projection", "the saved fit was refused, the dome is filled: $it")
            }
            drivingSide.refresh()
            // Behind the switch: Android Auto's guidance goes to the dash's own nav bubble.
            // The route also gives the speed for the stream's log.
            val noNetwork = NoNetworkWatch(clockMs = { android.os.SystemClock.elapsedRealtime() }, online = setup.online)
            val show: (com.reau.app.aa.NavGuidance) -> Unit = {
                guidanceNow = it
                navSpeed.onGuidance(it, android.os.SystemClock.elapsedRealtime())
                session.showGuidance(it, noNetwork = noNetwork.without(), imperial = navImperial(), drivingSide = drivingSide.side())
            }
            val guidance: (com.reau.app.aa.NavGuidance) -> Unit = show
            var options = setup.aaOptions
            if (setup.aaConfig.navigation) options = options.copy(onNavigation = guidance, onDistanceSettled = session::onDistanceSettled)
            // Its own path: a repeated "no route" is no new guidance, and only the maneuver ring asks for it.
            options = options.copy(onNoRoute = session::onNoRoute)
            // Behind their switches: the song and the ringing call go to the dash's own cards.
            if (setup.aaConfig.media) {
                options = options.copy(onNowPlaying = { session.showNowPlayingCard(it, if (tuned?.dashAlbumArt == true) albumArt else null) })
            }
            // Each change of the call also says where its sound goes (the phone, the speaker, a Bluetooth headset),
            // for testing a helmet communicator.
            if (setup.aaConfig.phone) {
                options = options.copy(onCaller = { caller ->
                    session.showCallerCard(caller, ProtocolText.context(context).getString(R.string.caller_private))
                    callCard.heard(caller, context.getString(R.string.caller_private))
                    callRouteLine.onChange()
                })
            }
            // The web server's sound: with the media and guidance sinks announced, Android Auto sends REau its sound;
            // it goes on the phone (both) and/or to the browser, as the mode says.
            // Always listening, since the switch can be turned on while running (a new session then announces the sinks): sound only comes
            // when they are announced, and the phone's speaker is only made with the first sound that is to play on it.
            // Android Auto's session open with no picture: the screen and the notification say so (the dash is black).
            options = options.copy(onVideoSilent = { silent -> report(ProjectionEvent.AndroidAutoVideo(silent)) })
            // Two negotiations in a row left unanswered after a USB change: the rider is asked to stop and start Android Auto's server by hand (GuidedRepair).
            options = options.copy(onRepair = { needed -> report(ProjectionEvent.AndroidAutoRepair(needed)) })
            // The decoder draws into the compositor: when the compositor is the one stuck, the decoder's silence is not its own fault.
            options = options.copy(downstreamBusyMs = compositor::busyMs)
            // Android Auto in high resolution (the Dev build's switch, read at each session): the compositor is told the size the decoder finds, to draw the 800x480 inside it.
            val pictureSeen = setup.aaOptions.onVideoSize
            options = options.copy(
                highRes = { com.reau.app.dash.DashTrials.on(com.reau.app.dash.DashTrial.AA_HIGH_RES) },
                onVideoSize = { width, height ->
                    compositor.pictureSize(width, height)
                    pictureSeen?.invoke(width, height)
                },
            )
            options = options.copy(onAudio = { pcm ->
                if (soundHeard.add(pcm.stream)) RideDiagnostics.log("audio", "the first sound of ${pcm.stream} arrived: ${pcm.data.size} bytes")
                val now = tuned
                if (now?.soundOnPhoneViaReau == true) phoneSpeaker().play(pcm)
                if (now?.audioSinks == true) web?.audio(pcm)
            })
            receiver = surface?.let {
                AaReceiver(context, setup.aaConfig, it, { state ->
                    // A change of the link is a session ending or beginning: the swap's memory is the old session's.
                    swapMapMusic.forgetTap()
                    if (state == AaLinkState.ACTIVE) {
                        live.applyPendingFit()
                        barSession()
                    }
                    report(ProjectionEvent.AndroidAutoChanged(state))
                    web?.androidAutoChanged(state == AaLinkState.ACTIVE)
                }, options)
            }
            receiver?.let { live.watchNight(it) }
            // The web server, behind its switch: Android Auto's picture and touch for a browser on the local network.
            if (started && receiver != null) {
                web = com.reau.app.web.WebBridge(
                    com.reau.app.web.WebBridge.Env(
                        page = { webPage },
                        video = { out ->
                            com.reau.app.web.WebVideoOutput(compositor, out) { RideDiagnostics.log("web", it) }
                        },
                        sendTouch = { receiver?.sendInput(AaCommand.Touch(it.action, it.x, it.y)) },
                        delayer = webDelayer,
                        log = { RideDiagnostics.log("web", it) },
                    ),
                ).also { bridge -> setup.settings?.let { bridge.apply(it.webView, it.webTouch, it.webAudio) } }
            }
            // The screen "Tela do Android Auto" shows the picture while this runs.
            if (started) PhonePreview.attach(previewTarget)
            // Behind the switch: a finger on that screen touches Android Auto.
            if (started && setup.aaConfig.touch) PhonePreview.attachTouch(touchTarget)
        }
        if (!started) RideDiagnostics.error("projection", "the compositor did not start: no picture, no video")
        setup.settings?.let {
            if (started) {
                compositor.setOverlay(it.overlay)
                compositor.setButtonOverlay(it.buttonLook)
            }
        }
        if (started && receiver != null) {
            scope.launch { watchAppVideo() }
            scope.launch { watchWaiting() }
            // The volume card listens only while this projection runs, and only in the real app (a test has no settings).
            if (setup.settings != null && !volumeWatch.start()) RideDiagnostics.warn("projection", "the volume card cannot listen to the phone's volume")
            // The Bluetooth sound is told to the ride log while this projection runs, in the real app only: it only watches, it changes no route.
            if (setup.settings != null) audioDeviceWatch.start()
            if (setup.settings != null) MainThreadWatch.begin()
        }
        session.tellLinks(scope) { report(ProjectionEvent.DashChanged(it)) }
        // The rider's exit from the navigation on the dash stops the video, and a new guidance starts it again.
        session.onProjectionPaused = ::projectionPaused
        // The dash spoke again after a silence in which the video was held: the stream starts again on the running encoder, a small keyframe first (SilenceHold).
        session.onVideoHold = { loops.loop?.holdVideo() }
        session.onVideoResume = {
            loops.loop?.resumeAfterSilence("the dash spoke again")?.let { RideDiagnostics.log("stream", "video held: $it frames dropped, whole ones") }
        }
        session.quietReaction = { tuned?.quietReactionInUse() == true }
        // The wait for a quiet dash to restart itself is part of the same reaction: off, there is none.
        com.reau.app.dash.QuietGrace.shared.reactionOn = { tuned?.quietReactionInUse() == true }
        com.reau.app.dash.QuietGrace.shared.onBegan = { remaining -> quietWaitBegan(remaining) }
        // The dash's analog screen holds the video and Android Auto's focus; what is wanted is done one thing at a time.
        session.onPanelScreen = analogHold::onScreen
        receiver?.onVideoFocusBack = { why -> focusReturn.focusBack(why) }
        scope.launch {
            analogSignal.consumeEach {
                // The screen and the notification say the dash is analog; the last word of the hold, so a quick switch is not told twice.
                report(ProjectionEvent.DashAnalog(analogHold.holding))
                runCatching { analogHold.reconcile(analogActuator) }.onFailure { RideDiagnostics.warn("projection", "the analog screen's hold failed: $it") }
            }
        }
        // The weather for the dash: looked at every minute, fetched at most every ten minutes (each fetch after a current place asked of Android, PlaceNow), and after a failure with a growing wait (WeatherBackoff).
        scope.launch {
            while (isActive) {
                if (tuned?.weatherWanted == true) runCatching { setup.refreshWeather() }
                delay(WEATHER_POLL_MS)
            }
        }
        // The info ring on the dash's video, behind its switch and shown or hidden by the turns of the two rings ([DashSession.infoVisible]):
        // that is looked at twenty times a second (a press of the dash's down button moves the turns), what it says once a second; the
        // compositor draws it only when it changes.
        scope.launch {
            val rotation = com.reau.app.weather.InfoRingRotation()
            val ring = InfoRingFeed.Loop(RING_TICKS_PER_LOOK, stopGps = { GpsWatch.stop(GpsOwner.RING) }, warn = { RideDiagnostics.warn("ring", it) })
            var inPlace = false
            val posts = InfoRingFeed.Posts()
            while (isActive) {
                val place = tuned?.infoRingInPlace == true
                if (place != inPlace) {
                    inPlace = place
                    compositor.setInfoRingPlace(place)
                }
                // With "Informações no título" the pages are in the dash's title and the ring is not drawn (one or the other).
                val ringWanted = WallpaperOverlays.infoRing(wallpaper, InfoRingFeed.ringDrawn(tuned?.infoRing == true, tuned?.infoTitle == true))
                // With the dash away for long nobody sees the ring: it counts as not shown, and its GPS is given back.
                val seen = InfoRingPanel.sees(ScreenKeepPanel.absentNowMs(projectionState(), com.reau.app.util.MonotonicClock.nowMs() - bornMs))
                val frame = ring.step(started && seen && InfoRingFeed.shown(ringWanted, session.infoVisible)) { setup.infoRing(rotation) }
                if (posts.changed(frame)) compositor.setInfoRing(frame)
                delay(InfoRingFeed.pollMs(ringWanted))
            }
        }
        // The app menu's own fit, as Android Auto changes screen (the first value is the screen now)
        val follower = FitFollower({ tuned?.let(::inStreamArea) }, ::remap) { RideDiagnostics.log("projection", it) }
        if (setup.card == null) scope.launch {
            com.reau.app.aa.AaScreens.watch.crop.drop(1).collect {
                follower.on(it)
                // With the map's crop always, the ring is everywhere and only the rider's button takes it away: the menu or an app opened does not bring it back over itself, the map does.
                if (tuned?.mapCropAlways != true || it == com.reau.app.aa.AaScreen.NAV) session.ringFollowsScreen(cropNow())
            }
        }
        // The dash's joystick drives Android Auto (keys and the wheel); every button is logged, known or not.
        // Gemini only where its microphone was given (the switch "Gemini pelo joystick").
        // The rider's joystick page, one tap one action; the calls on the same sides.
        val joystick = JoystickMap(
            bindings = JoystickBindings.decode(setup.settings?.joystick.orEmpty()),
            assistant = setup.aaOptions.voice != null,
            callState = setup.calls.state,
        ).also { this.joystick = it }
        // The info ring's switch on the dash's down button is the session's, and runs before the press reaches the map: under the volume lock it asks the map first.
        session.pressDropped = { code ->
            joystick.wouldDrop(com.reau.app.dash.protocol.DashButtonEvent.fromByte(code.toByte()), com.reau.app.util.MonotonicClock.nowMs())
        }
        // With the call card on, the presses of a ringing or going call are the call's: the session moves no ring for them.
        session.callOwnsPress = joystick::callOwnsPress
        if (setup.settings != null) {
            session.zoomLabel = joystick.bindings.zoomControls
            session.musicCardAllowed = joystick.bindings.mediaControls
            session.infoRingPress = joystick.bindings.infoRingControl
            session.actionEcho = setup.settings.actionEcho
            legend.enabled = setup.settings.joystickLegend
            volumeCard.enabled = setup.settings.volumeCard
            joystick.volumeLock.enabled = setup.settings.volumeCard
            callCardSwitch(setup.settings.callCard)
            session.maneuverCircleEnabled = setup.settings.maneuverRing
            session.ringCycleOn = setup.settings.infoRing
            session.infoInPlace = setup.settings.infoRingInPlace
            session.infoTitle.source = { tuned?.let(setup.infoTitle) }
            session.infoTitle.enabled = setup.settings.infoRing && setup.settings.infoTitle
            session.ringStepMemory = setup.ringStep
            session.ringStep = setup.ringStep?.step ?: 0
            // Before the rings are told the screen: the bar's word, or none, is in the crop first.
            followPicture()
            session.ringFollowsScreen(cropNow())
            // The screen may have been taken just now, before the follower's first look at it: the kept zoom counts from the start.
            if (started && card == null) shown.again()
        }
        // The music mode (Spotify in front and playing): fed by every change of the screen, the app and the media status, so the moment the music
        // stopped is exact; the joystick asks it at each press. Its switching on and off go to the ride log, with the reason.
        val music = com.reau.app.aa.MusicMode { RideDiagnostics.log("dash", it) }
        joystick.musicActive = music::active
        var musicExpiry: Job? = null
        scope.launch {
            combine(
                com.reau.app.aa.AaScreens.watch.screen,
                com.reau.app.aa.AaScreens.watch.app,
                com.reau.app.aa.AaMedia.watch.now,
                com.reau.app.aa.AaScreens.watch.appsPending,
            ) { screen, app, media, pending ->
                music.update(screen, app, media, com.reau.app.util.MonotonicClock.nowMs(), pending)
            }.collect {
                // Spotify in front and playing, or paused for less than 5 s: the music card goes whatever the page says, with the song (the buttons are the song's).
                session.musicModePlaying = music.cardOn(com.reau.app.util.MonotonicClock.nowMs())
                // The end of a pause is told to the log when it comes, not at the next press.
                musicExpiry?.cancel()
                music.expiresAtMs()?.let { at ->
                    musicExpiry = launch {
                        delay(at - com.reau.app.util.MonotonicClock.nowMs())
                        music.active(com.reau.app.util.MonotonicClock.nowMs())
                        // The 5 s are over: the card goes away now, not at the next change of the screen.
                        session.musicModePlaying = music.cardOn(com.reau.app.util.MonotonicClock.nowMs())
                    }
                }
            }
        }
        // A screen that changes by itself, or the map read again, ends what the swap remembers.
        scope.launch {
            combine(com.reau.app.aa.AaScreens.watch.screen, com.reau.app.aa.AaScreens.watch.app, com.reau.app.aa.SwapMapMusic::seen)
                .distinctUntilChanged()
                .collect { swapMapMusic.screenChanged(it) }
        }
        // What the joystick asked for: the call to the phone, the rest to Android Auto.
        val send: (List<AaCommand>) -> Unit = { commands ->
            commands.forEach { command ->
                // Any other button ends what the swap remembers of its last tap.
                if (command != AaCommand.SwapMapMusic) swapMapMusic.forgetTap()
                when (command) {
                    AaCommand.AnswerCall, AaCommand.EndCall -> {
                        // The tap that ends a ringing call declines it: that is no missed call for the card.
                        if (command == AaCommand.EndCall) callCard.declinedByRider()
                        callByKeys(command, receiver, setup.calls)
                    }
                    // A step at the end of the range moves nothing and the system tells nothing: the card is shown again from the step itself, with its log line.
                    is AaCommand.CallVolume -> setup.calls.volume(command.step)
                        ?.let { com.reau.app.dash.VolumeCards.atTheEnd(it) }?.let { showVolumeCard(it, log = true) }
                    is AaCommand.PanelZoom -> panelZoom(command.step)
                    AaCommand.PanelZoomUndo -> panelZoomUndo()
                    is AaCommand.Volume -> volumeStep(command.step, context)
                    // The destination is chosen now, by the screen shown; the key then goes as any other (its echo is read right after, see [swapMapMusic]).
                    AaCommand.SwapMapMusic -> receiver?.sendInput(swapMapMusic.resolve())
                    // The song is about to change: the dash waits for its name to say it in the title ([DashSession.songChangeAsked]), before the key goes so that the metadata cannot come first.
                    is AaCommand.Key -> {
                        if (JoystickMap.isSongKey(command.keycode)) session.songChangeAsked()
                        receiver?.sendInput(command)
                    }
                    else -> receiver?.sendInput(command)
                }
            }
        }
        // Debug only: the maneuver ring going away or coming back is told on the dash's video, under the last button.
        session.onRingChange = { note ->
            ringNote = note
            showButton(com.reau.app.video.ButtonOverlay.latest ?: com.reau.app.video.ButtonText("--", "no button yet"))
        }
        // The music mode's side is held 250 ms ([JoystickMap.HELD_SIDE_MS]): a job waits for it and sends it unless the centre dropped it. One job at a
        // time, started by the press that holds a side.
        var heldJob: Job? = null
        @Suppress("LoopWithTooManyJumpStatements") // the held side's wait: nothing held ends it, a side not yet due waits again
        val releaseHeldSide: () -> Unit = {
            heldJob?.cancel()
            if (joystick.heldDueMs() != null) {
                heldJob = scope.launch {
                    while (true) {
                        val due = joystick.heldDueMs() ?: break
                        val wait = due - com.reau.app.util.MonotonicClock.nowMs()
                        if (wait > 0) {
                            delay(wait)
                        } else {
                            val press = joystick.release(com.reau.app.util.MonotonicClock.nowMs()) ?: continue
                            send(press.sent)
                            if (com.reau.app.aa.FocusClearer.toAndroidAuto(press.sent)) focus.inputSent(android.os.SystemClock.elapsedRealtime())
                            RideDiagnostics.log("dash", "button held side -> ${press.lines.joinToString("; ")}")
                        }
                    }
                }
            }
        }
        session.onButton = { event ->
            // On the dash's receive thread (DashSession): sent first, the log line after.
            val press = joystick.press(event, com.reau.app.util.MonotonicClock.nowMs())
            volumeEcho = null
            send(press.sent)
            // What the tap did, said on the dash after it was sent: its name in the title of the gold band (a volume step says the level it reached instead), and the legend of the mode when the mode is new.
            echoAndLegend(press, joystick, context, volumeEcho)
            if (com.reau.app.aa.FocusClearer.toAndroidAuto(press.sent)) focus.inputSent(android.os.SystemClock.elapsedRealtime())
            releaseHeldSide()
            val call = runCatching { joystick.callForLog().name }.getOrDefault("?")
            if (!JoystickMap.knowsCode(event)) com.reau.app.data.ProjectionSummary.current.unknownButton(event.code)
            RideDiagnostics.log("dash", JoystickMap.logLine(event::class.simpleName.orEmpty(), event.code, press.lines, call))
            // Debug only, behind its switch: the code stays on the dash's video until the next press.
            showButton(com.reau.app.video.ButtonOverlay.textFor(event, press.lines.firstOrNull() ?: "nothing"))
        }
        // Behind its switch, and only with Android Auto told of a touch screen.
        if (setup.card == null && setup.aaConfig.touch && setup.settings?.clearAaFocus == true) {
            // On the map only: anywhere else the touch would fall on anything.
            val onNavigation = { com.reau.app.aa.AaScreens.watch.screen.value == com.reau.app.aa.AaScreen.NAV }
            clearFocusWhenIdle(scope, focus, setup.focusIdleMs, onNavigation) { receiver?.sendInput(it) }
        }
    }

    /** The picture is read with a listener of its looks, and the bar's word is what the version last read says. */
    private fun followPicture() {
        followBarMap()
        compositor.onLook = pictureLooks()
    }

    /** An Android Auto session is up: its version is read again, as it updates itself, and the ride log says which net reads. */
    private fun barSession() {
        barChoice.read()
        followBarMap(say = true)
    }

    /**
     * The map recognised by Android Auto's side bar: nothing of it acts with an Android Auto under
     * 18.3 ([com.reau.app.video.BarChoice]), whose picture the two nets read. [say]: the ride log gets the session's line.
     */
    private fun followBarMap(say: Boolean = false) = barChoice.follow(
        judge = { compositor.barJudge.on = it },
        both = { compositor.barJudge.both = it },
        barOff = { com.reau.app.aa.AaScreens.watch.barOff() },
        say = { line: String -> RideDiagnostics.log("aa-screen", line) }.takeIf { say },
    )

    /** What the picture looks like says the screen where the displays did not (a select that opened Waze, say). */
    private fun pictureLooks(): (com.reau.app.video.PictureLook.Kind) -> Unit = { look ->
        val now = android.os.SystemClock.elapsedRealtime()
        compositor.barJudge.tell(com.reau.app.aa.AaScreens.watch, look, now, com.reau.app.aa.AaApp.of(compositor.lookedScreen))
    }

    /** The ride log's line of the automatic crop, at the start of each projection. */
    private fun sayAutoCrop() = RideDiagnostics.log("aa-screen", "aa-screen: automatic crop on, the picture says the screen")

    /**
     * The name of what [press] did goes to the title of the dash's gold band ([DashSession.echoAction]), and, when the tap is the first of a
     * mode, the legend of that mode to the video ([legend]). Each says a line in the diagnostic log when it shows, with no text of the rider's.
     */
    private fun echoAndLegend(press: JoystickMap.Press, map: JoystickMap, words: Context, volumeText: String? = null) {
        press.echo?.let { named ->
            // The swap's title is the destination ("Music" or "Map"), known only now that the tap chose it ([swapMapMusic]).
            val label = com.reau.app.aa.SwapMapMusic.echoFor(named, swapMapMusic.lastTarget)
            val text = volumeText ?: com.reau.app.dash.ActionEchoText.text(ProtocolText.context(words), label)
            // A song change keeps its name in the title until the new song's name comes (up to the end of the wait).
            val taken = if (label.changesSong) session.echoSongAction(text) else session.echoAction(text)
            if (taken) RideDiagnostics.log("dash", "action echo: ${label.name}")
        }
        press.legend?.let { mode ->
            val card = com.reau.app.dash.ActionLegend.card(map.legend(mode)) { com.reau.app.dash.ActionEchoText.text(words, it) }
            if (legend.show(card)) {
                val acting = card.rows.count { it.text != null }
                RideDiagnostics.log("dash", "joystick legend: ${mode.name.lowercase()} mode, $acting of ${card.rows.size} directions act")
            }
        }
    }

    /** The title's words for the volume step just taken ("Volume 12/30"), set by [volumeStep] while the tap is sent and read right after by its echo. */
    @Volatile private var volumeEcho: String? = null

    /**
     * The joystick's volume action, one step: the phone's music volume, or the call's during a call ([com.reau.app.phone.PhoneVolume]), with no system panel. The
     * dash's status goes at once, so its volume bar moves now and not at the next second; the title says the level reached. The log says the stream and the levels.
     */
    private fun volumeStep(step: Int, words: Context) {
        val change = setup.volume?.step(step, setup.calls.state())
        if (change == null) {
            RideDiagnostics.log("projection", "joystick volume ${if (step > 0) "up" else "down"}: the phone did not take it")
            return
        }
        RideDiagnostics.log("projection", change.logLine(step))
        // A step on the call's stream means a call is on (a voice app's call, which the joystick's call state does not see, too): no lock then, the call's keys must work.
        if (change.stream == com.reau.app.phone.VolumeStream.CALL) joystick?.volumeLock?.clear()
        // The card shows at once, from the step itself: the system's broadcast (heard by [volumeWatch]) says the same a moment later, and a step at the end of the
        // range moves nothing and sends none, yet the lock was renewed and the card must last as long as it. The broadcast logs the step; this one only when it moved nothing.
        showVolumeCard(com.reau.app.dash.VolumeCards.stepOf(change), log = change.before == change.after)
        // With the volume card on, the card says the level and the title does not.
        volumeEcho = com.reau.app.dash.VolumeCards.titleEcho(volumeCard.enabled) { ActionEchoText.volume(ProtocolText.context(words), change) }
        session.sendStatusNow()
    }

    private fun showButton(text: com.reau.app.video.ButtonText) {
        val shown = text.copy(note = ringNote)
        com.reau.app.video.ButtonOverlay.latest = shown
        compositor.setButtonText(shown)
    }

    // This projection's number at AaDialNow: its end never clears the dial of a newer one.
    private var dialNumber = 0

    override fun startAndroidAuto() {
        val card = setup.card
        if (card != null) return showCard(card)
        val running = receiver ?: return
        dialNumber = AaDialNow.started { running.dialSoon() }
        // Before the first look: an Android Auto updated since the last projection changes what reads it.
        barChoice.read()
        followBarMap()
        // The first moments of the screen watch count from this projection's first picture, not from a look at the old one the compositor still holds:
        // the gate is shut and the watch forgotten before Android Auto's decoder can draw (in this order, and both before start).
        compositor.awaitNewPicture()
        com.reau.app.aa.AaScreens.projectionStarting()
        running.start()
        if (tuned != null) sayAutoCrop()
    }

    override fun stopAndroidAuto() {
        val running = receiver ?: return
        com.reau.app.aa.AaScreens.projection(false)
        running.stop()
        AaDialNow.stopped(dialNumber)
    }

    /** The picture's fit changed in the settings; the compositor takes a new mapping while running. */
    override val bikeNetwork: Network? get() = linkUp.bikeNetwork

    override fun freezeRecording(mark: Int): Boolean = receiver?.freezeRecording(mark) ?: false

    // ── "Recover the dash's picture", a debug build's tool ([com.reau.app.dash.PanelRecovery]): none in a release, where nothing of it is built ────────────

    private val recovery = com.reau.app.dash.PanelRecovery.forBuild(RecoveryIo(), { kotlinx.coroutines.delay(it) }, com.reau.app.util.MonotonicClock::nowMs)

    /** The dash, the video and the rider's notification, as the tool's sequence asks for them. */
    private inner class RecoveryIo : com.reau.app.dash.PanelRecovery.Io {
        // Not while the dash shows its analog screen with the video held: the tool would start a stream the dash does not show.
        override fun ready() = session.recoveryReady() && !analogHold.holding
        override fun releaseExit() = session.recoveryReleaseExit()
        override fun navigating() = session.recoveryNavigating()
        override fun videoState() = loops.loop?.videoState() ?: "no video loop running"
        override fun wallClock(): String = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())

        // The loop is stopped, not held: its encoder is let go and the new one opens the new stream with SPS, PPS and a keyframe, as after any pause ([projectionPaused]).
        override fun pauseVideo() = loops.stop()
        override fun projectionOff() = session.recoveryProjectionOff()
        override fun exitHolds() = session.recoveryExitHeld()
        override fun navigationOff() = session.recoveryNavigationOff()
        override fun projectionOn() = session.recoveryProjectionOn()
        override fun navigationOn() = session.recoveryNavigationOn()
        override fun routeCard() = session.recoveryRouteCard()
        override fun resumeVideo() {
            if (videoRestarts(session.projectionPaused, started, session.state.value, analogHold.holding)) loops.start { live.newLoop(it) }
        }
        override fun release() = session.recoveryEnd()
        override fun ask() = ProjectionNotification.showPictureQuestion(textContext)
        override fun dismissQuestion() = ProjectionNotification.cancelPictureQuestion(appContext)
    }

    override fun recoverPanelPicture(): Boolean {
        val tool = recovery ?: return false
        scope.launch {
            try {
                tool.press()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                RideDiagnostics.warn("recover", "the picture recovery failed: $e")
            }
        }
        return true
    }

    override fun answerPanelPicture(returned: Boolean) {
        recovery?.answer(returned)
    }

    override val dashVisible: Boolean get() = linkUp.dashVisible
    override val dashTapPending: Boolean get() = linkUp.tapPending

    // The card mode has no Android Auto to hold.
    override fun dashMayAsk(): Boolean = setup.card == null && linkUp.mayAsk

    /**
     * Every video setting applies while running, with no switching off ([LiveTuning]).
     * Without the settings these sides were built from (a test's), only the fit.
     */
    override fun retune(settings: REauSettings) = live.retune(settings)

    override fun remap(mapping: FrameFit.Mapping) {
        if (setup.card != null || !started) return
        shown.remap(mapping)
    }

    /** The joystick's zoom is for the navigation apps, and for every screen that has their crop ([cropNow]): on another, or with the wallpaper, a step is not taken (the log says so). */
    private fun zoomHere(what: String): Boolean {
        if (setup.card != null) {
            RideDiagnostics.log("projection", "joystick zoom $what ignored: Android Auto is not on the dash")
            return false
        }
        val screen = cropNow()
        if (com.reau.app.video.LiveZoom.appliesTo(screen)) return true
        RideDiagnostics.log("projection", "joystick zoom $what ignored: the screen is $screen, the zoom is for the navigation apps")
        return false
    }

    /** The step of the joystick's zoom taken back (a side that came with the press of the centre). */
    private fun panelZoomUndo() {
        if (!zoomHere("undo")) return
        val changed = liveZoom.undoLast()
        val why = "it came with a press of the centre"
        RideDiagnostics.log("projection", "joystick zoom ${liveZoom.percent}% (" + (if (changed) "the step taken back: $why" else "nothing to take back") + ")")
        if (changed) shown.again()
    }

    /** The joystick's zoom, one step: the picture sent to the dash a step nearer or farther, its bottom edge kept. */
    private fun panelZoom(step: Int) {
        if (!zoomHere("step")) return
        val changed = liveZoom.step(step)
        RideDiagnostics.log("projection", "joystick zoom ${liveZoom.percent}%" + if (changed) "" else " (the end, no change)")
        if (changed) shown.again()
    }

    /**
     * Draws the card once into the compositor's input, which keeps repeating it to the dash; then the picture side
     * counts as up. The compositor's input has no other producer in the card mode.
     */
    private fun showCard(card: () -> Bitmap) {
        val surface = compositor.inputSurface.takeIf { started }
        if (surface == null) {
            cardFailed(R.string.problem_compositor, "the card has no surface to be drawn on")
            return
        }
        movie.stop()
        followMotion()
        // Read before the drawing: a road that changes in between (or could not be told) is drawn again at the next look, never missed.
        val road = runCatching { roadNow() }.getOrNull()
        when (val shown = drawCardTries(surface, card, setup.cardFallbacks)) {
            is CardShow.Result.Drawn -> {
                // The first picture is on: with two or more marked, the slides go on from it. A picture that came after others says why they did not (and the clock does not say it again
                // when it comes round to this slide); what was told before stays until the rider dismisses it or chooses the picture again.
                synchronized(slideLock) {
                    val slide = currentSlide()
                    drawnSlide = slide.id
                    drawnRoad = road
                    raiseNoted(slide, shown.problem)
                }
                followMovie(drawnSlide, shown.index)
                report(ProjectionEvent.AndroidAutoChanged(AaLinkState.ACTIVE))
                startSlides()
            }
            is CardShow.Result.NothingDrawn -> cardFailed(R.string.problem_card_draw, "no picture of the card could be drawn: ${shown.problem}")
        }
    }

    // Picture after picture until one is drawn, each waited for no longer than CARD_TRY_MS: whatever goes wrong the dash gets a picture, or the rider is told that it cannot.
    private fun drawCardTries(surface: android.view.Surface, card: () -> Bitmap, fallbacks: List<() -> Bitmap>): CardShow.Result {
        val tries = (listOf(card) + fallbacks).map { make -> { turn: CardShow.Turn -> drawCard(surface, make(), turn) } }
        return CardShow.run(tries, CARD_TRY_MS) { index, problem, error ->
            val why = error?.let { com.reau.app.util.FailureText.of(it) } ?: "too slow"
            RideDiagnostics.warn("projection", "the card's picture $index could not be drawn: $problem ($why)")
        }
    }

    /**
     * The wallpaper's picture changed with the card mode running: the settings and the kept frame are read again and drawn once more on the compositor's input, which goes on repeating the
     * last picture, so the session, the dash and the video are not touched. If nothing can be drawn the picture on the dash stays (the projection does not end for it).
     */
    override fun redrawCard(): Boolean {
        if (!wallpaper) return false
        val surface = compositor.inputSurface.takeIf { started } ?: return false
        followMotion()
        return synchronized(slideLock) {
            val moving = movie.stop()
            val now = currentSlide()
            val slide = now.id
            val road = runCatching { roadNow() }.getOrNull()
            val pictures = Setup.cardPictures(appContext, slide, textContext)
            when (val shown = drawCardTries(surface, pictures.first(), pictures.drop(1))) {
                is CardShow.Result.Drawn -> true.also {
                    drawnSlide = slide
                    drawnRoad = road
                    raiseNoted(now, shown.problem)
                    followMovie(slide, shown.index)
                }
                is CardShow.Result.NothingDrawn -> {
                    moving?.let(movie::play)
                    RideDiagnostics.warn("projection", "the wallpaper's new picture could not be drawn: ${shown.problem}")
                    false
                }
            }
        }.also { startSlides() }
    }

    // The slides of the wallpaper: which picture of the gallery is on the dash ([WallpaperSlideshow]), and the one drawn last, both under one lock (a change of the rider's and the clock's own
    // never draw at the same time, and the last to draw is the one the clock knows).
    private val slideshow = WallpaperSlideshow()
    private val slideLock = Any()
    private var drawnSlide: String? = null

    /** The default road drawn last ([RoadWallpaper]), under [slideLock]; null when the picture is another. */
    private var drawnRoad: RoadLook? = null
    private var slideJob: Job? = null
    private val slideNotice = WallpaperNoticeEpisode()
    private val slideFailures = WallpaperSlideLoop.Failures()

    /** The gallery's picture that is on the dash now, with the marked ones in their order and the interval, as the gallery says now; the clock walks only while the video goes out. */
    private fun currentSlide(): Slides {
        val state = WallpaperImaging.galleryOf(appContext).state()
        val ids = state.playlist(WallpaperExamples.entryIds)
        val now = android.os.SystemClock.elapsedRealtime()
        val id = slideshow.tick(ids, state.interval.ms, now, showing = loops.loop != null, lapMs = movie::lapMs)
        return Slides(id, ids).also { slides -> slides.waitMs = id?.let(movie::lapMs)?.let { slideshow.leftMs(ids, state.interval.ms, it) } }
    }

    /** The default road the dash is to have now; null when a picture is marked or the card is the legibility one. */
    private fun roadNow(): RoadLook? {
        val another = WallpaperImaging.galleryOf(appContext).playlist().isNotEmpty() || SettingsStore.open(appContext).load().cardImage == null
        return if (another) null else RoadWallpaper.now(appContext)
    }

    /**
     * The problem of a picture drawn for the rider's own act (the first picture, or the redraw after a change of theirs) is told at once, as it was, and noted for its slide: when the clock comes round to that
     * slide with the same problem it is not told a second time ([WallpaperNoticeEpisode.noted]).
     */
    private fun raiseNoted(slide: Slides, problem: WallpaperProblem?) {
        slide.id?.let { slideNotice.noted(it, problem, slide.ids) }
        problem?.let(WallpaperNotice::raise)
    }

    /** The picture on the dash (null: none marked) among the marked ones, in the order they come. */
    private class Slides(val id: String?, val ids: List<String>) {
        /** The default road the dash is to have ([roadNow]), null when it is not what the dash shows. */
        var road: RoadLook? = null

        /** How long the clock sleeps before its next look: less than a tick when a moving picture's last round ends before it. */
        var waitMs: Long? = null
    }

    /** The clock of the slides begins, once for this projection: it looks at the clock every second while two or more pictures are marked, and sleeps until the gallery changes while not. */
    private fun startSlides() {
        if (slideJob?.isActive == true) return
        slideJob = scope.launch { runSlides() }
    }

    private suspend fun runSlides() {
        val gallery = WallpaperImaging.galleryOf(appContext)
        while (currentCoroutineContext().isActive) {
            val seen = WallpaperChanges.version.value
            // Whatever goes wrong in a step is said in the ride log and the clock goes on: the slides must never end the app.
            // A round that keeps failing fails every second: the same failure is said once, until a round goes well ([WallpaperSlideLoop.Failures]).
            val now = runCatching { slideStep(gallery) }.onFailure {
                val told = slideFailures.told(com.reau.app.util.FailureText.of(it))
                if (told != null) RideDiagnostics.warn("projection", "a step of the wallpaper's slides failed: $told")
            }.onSuccess { slideFailures.recovered() }.getOrNull()
            when (WallpaperSlideLoop.pauseAfter(now?.ids?.size, road = now?.road != null)) {
                WallpaperSlideLoop.Pause.ROAD_TICK -> withTimeoutOrNull(ROAD_TICK_MS) { WallpaperChanges.version.first { it != seen } }
                WallpaperSlideLoop.Pause.UNTIL_GALLERY_CHANGES -> WallpaperChanges.version.first { it != seen }
                WallpaperSlideLoop.Pause.ONE_TICK -> delay(now?.waitMs?.coerceIn(SLIDE_LAP_MIN_MS, SLIDE_TICK_MS) ?: SLIDE_TICK_MS)
            }
        }
    }

    private fun slideStep(gallery: WallpaperGallery): Slides {
        var changed = false
        val now = synchronized(slideLock) {
            currentSlide().also {
                if (it.id != null && WallpaperSlideLoop.needsDraw(it.id, drawnSlide)) changed = changeSlide(it.id, it.ids)
                it.road = roadNow()
                // A road that could not be drawn is not noted: the picture on the dash stays and the next look tries again.
                val redrawn = WallpaperSlideLoop.needsDraw(it.road, drawnRoad) && changeRoad()
                if (redrawn || it.road == null) drawnRoad = it.road
                changed = changed || redrawn
            }
        }
        // The whole new picture goes out as a keyframe (09/12/2026): left to the encoder it came out as a P frame of a median 28 kB and up to 78 kB (the keyframe of this wallpaper is a median 17.7 kB),
        // and past the cap that only the keyframes are measured against. Asked after the draw, so the frame that answers is the new picture; the same asking as a restart's or the focus's
        // ([VideoLoop.requestKeyframe]), so the pace's own count starts from it and never asks on top. Only this change of slide: the rider's own edit ([redrawCard]) asks for none.
        if (changed) loops.loop?.requestKeyframe(SLIDE_KEYFRAME_REASON)
        // The next one is made ready before its time comes: its frame is read and kept in memory, so the change is the one drawing.
        slideshow.upcoming(now.ids)?.let { next -> runCatching { CardPainter.own(gallery.store(next)) } }
        return now
    }

    /** The dash is given the gallery's picture [id], dry (the next frame is the new picture, nothing between); a slide that cannot be drawn is said once and the one on the dash stays. True when it was drawn. */
    private fun changeSlide(id: String, ids: List<String>): Boolean {
        val surface = compositor.inputSurface.takeIf { started } ?: return false
        drawnSlide = id
        // Before the new picture is drawn: nothing of the one before goes over it.
        val moving = movie.stop()
        val pictures = Setup.cardPictures(appContext, id, textContext)
        return when (val shown = drawCardTries(surface, pictures.first(), pictures.drop(1))) {
            is CardShow.Result.Drawn -> {
                RideDiagnostics.log("projection", "the wallpaper's slide changed (${ids.indexOf(id) + 1} of ${ids.size})")
                // Once for as long as that slide keeps failing: the clock meets the same broken picture at every round (a good slide between does not end it), and the rider is not told again until that slide draws well.
                slideNotice.after(id, shown.problem, ids)?.let(WallpaperNotice::raise)
                followMovie(id, shown.index)
                true
            }
            is CardShow.Result.NothingDrawn -> {
                RideDiagnostics.warn("projection", "the wallpaper's next slide could not be drawn: ${shown.problem}")
                moving?.let(movie::play)
                false
            }
        }
    }

    /**
     * The default road changed with the sun, the hour or the weather: drawn as a change of slide is, or the picture on the dash stays (the legibility card, the last of the tries, never takes the place
     * of a road that is up). The log says only a failure, never the change nor which road it is: with the time, the sun would tell where the phone is.
     */
    private fun changeRoad(): Boolean {
        val surface = compositor.inputSurface.takeIf { started } ?: return false
        movie.stop()
        val pictures = Setup.cardPictures(appContext, words = textContext)
        return when (val shown = drawCardTries(surface, pictures.first(), pictures.drop(1).dropLast(1))) {
            is CardShow.Result.Drawn -> true
            is CardShow.Result.NothingDrawn -> {
                RideDiagnostics.warn("projection", "the default wallpaper's next picture could not be drawn: ${shown.problem}")
                false
            }
        }
    }

    // One picture at a time on the compositor's input, and only from a try that was not given up ([CardShow.drawIfCurrent]).
    private val cardDrawLock = Any()

    /** One picture of the card on the compositor's input; whatever goes wrong goes to [CardShow]. */
    private fun drawCard(surface: android.view.Surface, picture: Bitmap, turn: CardShow.Turn) = CardShow.drawIfCurrent(cardDrawLock, turn) {
        val canvas = surface.lockCanvas(null)
        try {
            // A moving picture is the video's size and goes at its own; anything else is the dash's frame, at the top left, with black past it on the larger input.
            val video = com.reau.app.dash.DashConfig.VIDEO_FRAME
            val moving = picture.width == video.width && picture.height == video.height
            if (!moving && canvas.width > DashGlass.FRAME_W) canvas.drawColor(android.graphics.Color.BLACK)
            canvas.drawBitmap(picture, null, Rect(0, 0, if (moving) video.width else DashGlass.FRAME_W, if (moving) video.height else DashGlass.FRAME_H), null)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    // The movement of a moving picture of the wallpaper: it walks only while the video goes to the dash, and draws the way the slides do.
    private val movie = WallpaperMovie<Bitmap>(
        scope,
        source = { id -> WallpaperImaging.galleryOf(appContext).store(id).motionFrames() },
        showing = { loops.loop != null },
        decode = WallpaperImaging::decodeMotionPicture,
        draw = { picture, turn -> compositor.inputSurface.takeIf { started }?.let { drawCard(it, picture, turn) } },
        still = { id, turn ->
            val picture = CardPainter.own(WallpaperImaging.galleryOf(appContext).store(id))
            compositor.inputSurface.takeIf { started }?.let { drawCard(it, picture, turn) }
        },
        streamFps = { loops.loop?.fullPaceFps },
        log = { RideDiagnostics.log("projection", it) },
        warn = { RideDiagnostics.warn("projection", it) },
        clockMs = { android.os.SystemClock.elapsedRealtime() },
    )

    /** The picture [id] just drawn (by the try at [tryIndex]: only the first is the rider's own) begins to move, if it does. A still one costs nothing. */
    private fun followMovie(id: String?, tryIndex: Int) {
        if (id == null || tryIndex != 0 || SettingsStore.open(appContext).load().cardImage != REauSettings.OWN_CARD) return
        if (!WallpaperImaging.galleryOf(appContext).store(id).hasMotion()) return
        movie.play(id)
        // It begins at its first picture, so its time among the slides does too.
        slideshow.restart()
    }

    /**
     * With a moving picture marked, the stream to the dash is the moving wallpaper's ([VideoLoop.Settings.forMovingWallpaper]); with none, the
     * pace is the rider's again. A running stream starts again when that changes; with no moving picture ever marked nothing is touched.
     */
    private fun followMotion() {
        if (!wallpaper) return
        val moving = runCatching { motionIsMarked() }.getOrDefault(false)
        if (moving == motionMarked) return
        motionMarked = moving
        followCardInput()
        val next = riderVideo.forMovingWallpaper(moving)
        if (next == videoSettings) return
        videoSettings = next
        val told = if (moving) "the video asks ${next.ceilingFps} fps" else "none now, the video is back to ${next.ceilingFps} fps"
        RideDiagnostics.log(
            "projection",
            "moving wallpaper marked: $told; a running stream starts again with it",
        )
        loops.replace { live.newLoop(it) }
    }

    /**
     * A moving picture's pictures are the video's own size ([DashConfig.VIDEO_FRAME]), so with one marked the compositor's input is that size and they go 1:1; with none it is the dash's frame, as
     * it always was, so a still wallpaper is what it was to the pixel. Only the compositor's input changes: the stream's size is never touched.
     */
    private fun followCardInput() {
        val input = if (motionMarked) setup.video.frame else com.reau.app.dash.DashConfig.FULL_FRAME
        compositor.setSource(input.width, input.height)
        fitCardInput(fallbackArea ?: setup.video.frame)
    }

    // In the dash's own area (the fall back, or a moving picture gone) the input's top left 526×300 is what is shown: cut, never stretched.
    private fun fitCardInput(area: com.reau.app.dash.DashConfig.FrameSize) {
        val whole = if (motionMarked && area == com.reau.app.dash.DashConfig.VIDEO_FRAME) WHOLE_VIDEO else WHOLE_FRAME
        if (!compositor.setMapping(whole)) RideDiagnostics.warn("projection", "the wallpaper's fit was refused: $whole")
    }

    private fun motionIsMarked(): Boolean {
        if (SettingsStore.open(appContext).load().cardImage != REauSettings.OWN_CARD) return false
        val gallery = WallpaperImaging.galleryOf(appContext)
        return gallery.playlist().any { gallery.store(it).motionPace() != null }
    }

    /** The card cannot be shown at all: said in the ride log and on the screen, and the projection ends there (it would wait for ever for a picture that does not come). */
    private fun cardFailed(reason: Int, logLine: String) {
        RideDiagnostics.error("projection", logLine)
        report(ProjectionEvent.CardFailed(textContext.getString(reason)))
    }

    // The one who looks after the wait for a quiet dash: it steps aside when the wait begins and puts everything back when it ends, by whatever way (quietWaitEnded is idempotent).
    private var quietKeeper: kotlinx.coroutines.Job? = null

    /**
     * The wait for a quiet dash to restart itself begins ([com.reau.app.dash.QuietGrace]): the request for its network is let go and the phone's auto-join suggestion taken away
     * until it ends, and a coroutine looks at the wait every [com.reau.app.dash.QuietGrace.POLL_MS] to put them back, with the line of how it went in the ride log.
     */
    private fun quietWaitBegan(remainingMs: Long) {
        quietKeeper?.cancel()
        quietKeeper = scope.launch {
            linkUp.stepAside()
            DashWifiSuggestions.hold(appContext, true)
            var left = remainingMs
            while (left > 0L) {
                delay(minOf(left, com.reau.app.dash.QuietGrace.POLL_MS))
                left = com.reau.app.dash.QuietGrace.shared.remainingMs()
            }
            quietWaitEnded()
        }
    }

    /** The wait is over, whichever way: the suggestion is put back and, once, the ride log says how long it lasted and how many associations began meanwhile. */
    private fun quietWaitEnded() {
        DashWifiSuggestions.hold(appContext, false)
        com.reau.app.dash.QuietGrace.shared.takeEnded()?.let {
            RideDiagnostics.log(
                "projection",
                if (it.byStop) com.reau.app.dash.QuietGrace.stoppedLine(it.waitedMs) else com.reau.app.dash.QuietGrace.endLine(it.waitedMs),
            )
            RideDiagnostics.log("projection", com.reau.app.dash.QuietGrace.joinsLine(it.joins))
        }
    }

    /** The projection's end (the rider's Desligar) with a wait on: the keeper stops, the wait is cleared, and the ride log still says how it went (the end line and the associations). */
    private fun quietWaitStopped() {
        quietKeeper?.cancel()
        com.reau.app.dash.QuietGrace.shared.clear()
        quietWaitEnded()
    }

    override fun startDash() {
        // A dash that went quiet and was lost is given time to restart itself: no connection, no burst of authentication, no request for its Wi-Fi, until the wait is over
        // (QuietGrace). The machine is told it dropped, so it tries again when the wait ends (its retry waits at least as long).
        val grace = com.reau.app.dash.QuietGrace.shared.remainingMs()
        if (grace > 0L) {
            RideDiagnostics.log("projection", com.reau.app.dash.QuietGrace.heldLine("the connection", grace))
            report(ProjectionEvent.DashHeld)
            return
        }
        // Another app holding the dash's port (another dash app, streaming): both would get the dash's packets. Not
        // even the bike's Wi-Fi is asked for; the machine tries again later. REau's own last link still letting go of it is not another app: it is waited for
        // ([DashPorts.receivePortState]), and if it is still held the try fails as any other, with no notice to the rider.
        when (setup.dashPort()) {
            DashPorts.PortState.TAKEN -> {
                RideDiagnostics.warn("projection", "the dash's port ${DashPorts.DASH_RX_PORT} is held by another app: not connecting")
                report(ProjectionEvent.DashChanged(DashLink.TAKEN))
            }
            DashPorts.PortState.OWN -> {
                RideDiagnostics.warn(
                    "projection",
                    "the dash's port ${DashPorts.DASH_RX_PORT} is still held by REau's own last link: not connecting now, tried again later",
                )
                report(ProjectionEvent.DashChanged(DashLink.DROPPED))
            }
            DashPorts.PortState.FREE -> linkUp.start(
                { ssid, network -> session.connect(ssid, network) },
                { why ->
                    RideDiagnostics.warn("projection", "no way to the dash: $why")
                    report(ProjectionEvent.DashChanged(WifiDashLinkUp.linkAfterFailure(why)))
                },
            )
        }
    }

    override fun stopDash() {
        session.disconnect()
        linkUp.stop()
    }

    /** The service refuses to start with no compositor (ProjectionService's prepare). */
    override val videoReady: Boolean get() = started

    override fun watchProjection(state: () -> Projection) {
        projectionState = state
    }

    override fun startVideo() {
        if (!started) {
            // No compositor, so no video can go out. Returning with the dash session left READY would leave the
            // machine reading "streaming" for good (no 4 Hz projection packet, no watchdog). The session is
            // closed instead: the machine sees the dash drop and says so, and tries again on its own pace.
            RideDiagnostics.log("projection", "video not started: no compositor; the dash session is closed so the projection does not read as streaming")
            session.disconnect()
            return
        }
        session.startStreaming()
        // The rider left the navigation on the dash and no new guidance has come: this link has no video either (the session says so in the log).
        // The dash shows its analog screen: no video either (the hold starts the stream when the dash is digital again).
        if (!videoWanted(session.projectionPaused, analogHold.holding)) return loops.stop()
        // Any loop left over is stopped before the new one is built (the slot never holds two).
        loops.start { live.newLoop(it) }
        // The dash may have gone analog while the loop was being built: the hold looks again.
        analogSignal.trySend(Unit)
    }

    /**
     * The projection to the dash stopped by the rider's exit from the navigation ([paused]) or opened again by a new guidance: the video loop is STOPPED, its encoder
     * let go (not left running with its output thrown away: a stopped loop spends no encoder, no processor and no battery for a picture nobody sees, for as long as the
     * rider leaves it so), and a new loop is started when it opens again, which is a new stream: SPS, PPS and a keyframe first, as the dash needs after any pause. The
     * compositor and Android Auto's session are not touched, so the picture is there for the new encoder at once. A loop is only started with the dash streaming.
     */
    private fun projectionPaused(paused: Boolean) {
        if (paused) {
            loops.stop()
            RideDiagnostics.log("projection", "video to the dash stopped: the rider left the navigation on the dash (the encoder is let go)")
        } else if (videoRestarts(paused, started, session.state.value, analogHold.holding)) {
            RideDiagnostics.log("projection", "video to the dash starts again: a new guidance (a new stream, a keyframe first)")
            // Off the thread that brought the guidance (Android Auto's): building an encoder takes a moment. If the rider left the navigation again meanwhile, the loop
            // that was built is stopped (the session lets no video through then anyway).
            scope.launch(Dispatchers.IO) {
                if (session.projectionPaused || analogHold.holding) return@launch
                loops.start { live.newLoop(it) }
                if (session.projectionPaused) loops.stop()
                analogSignal.trySend(Unit)
            }
        }
    }

    override fun stopVideo() = loops.stop()

    /** Every second, the pictures and bytes Android Auto sent the phone in it: the "app" numbers of the stats text. */
    private suspend fun kotlinx.coroutines.CoroutineScope.watchAppVideo() {
        var units = com.reau.app.aa.AaVideoMeter.units.get()
        var bytes = com.reau.app.aa.AaVideoMeter.bytes.get()
        var at = android.os.SystemClock.elapsedRealtime()
        statsFeed.app(null)
        val stale = com.reau.app.aa.StaleImage()
        while (isActive) {
            delay(com.reau.app.stream.StreamGovernor.STATS_MS)
            val nowUnits = com.reau.app.aa.AaVideoMeter.units.get()
            val nowBytes = com.reau.app.aa.AaVideoMeter.bytes.get()
            val now = android.os.SystemClock.elapsedRealtime()
            statsFeed.app(com.reau.app.video.StatsOverlay.reading(nowUnits - units, nowBytes - bytes, now - at))
            statsFeed.speed(navSpeed.displayKmhAt(now))
            // A picture that looks alive and is not: the bike moves on the route's speed and Android Auto sends nothing new.
            val kmh = navSpeed.kmhAt(now)
            // The dash shows its analog screen and Android Auto was told to draw nothing: a picture that does not move is no stuck picture, and no nudge is made (nor waited for).
            if (analogHold.holding) {
                if (stale.pause()) {
                    RideDiagnostics.log("projection", "Android Auto's picture is no longer watched: the dash shows its analog screen")
                    badgeStale = false
                    showBadge()
                    report(ProjectionEvent.AndroidAutoImageStale(false))
                }
                aaNudge?.pause()
                units = nowUnits
                bytes = nowBytes
                at = now
                continue
            }
            stale.check(now, nowUnits, kmh)?.let { isStale ->
                val staleFor = com.reau.app.aa.StaleImage.STALE_AFTER_MS / 1000
                RideDiagnostics.log(
                    "projection",
                    if (isStale) "Android Auto's picture is stuck: no new picture for $staleFor s with the bike moving"
                    else "Android Auto's picture is alive again",
                )
                badgeStale = isStale
                showBadge()
                report(ProjectionEvent.AndroidAutoImageStale(isStale))
            }
            // A debug build's nudge for the frozen map, with the maneuvers still advancing (none in a release: it is not built).
            aaNudge?.tick(now, stale.isStale, kmh, navSpeed.advancedWithin(now, com.reau.app.aa.AaNudge.ADVANCING_MS), nowUnits)
            units = nowUnits
            bytes = nowBytes
            at = now
        }
    }

    /**
     * A few times a second: Android Auto's session gone for 5 s while the dash is still showing the video puts the "waiting for Android Auto"
     * notice on it, and the first new picture takes it off ([com.reau.app.aa.WaitingForAndroidAuto]; the compositor drops it with that picture
     * and this loop only tells the log and the state). A shorter drop leaves the last picture on the dash, as before. While the dash shows its analog screen and Android
     * Auto's link is up the missing picture is expected (the focus is held away) and nothing is counted ([AnalogHold.analogScreen]).
     */
    private suspend fun kotlinx.coroutines.CoroutineScope.watchWaiting() {
        val waiting = com.reau.app.aa.WaitingForAndroidAuto()
        while (isActive) {
            delay(WAITING_POLL_MS)
            val dashShowing = ProjectionMachine.linkOf(session.state.value) == DashLink.READY
            val change = waiting.check(
                android.os.SystemClock.elapsedRealtime(), receiver?.state == AaLinkState.ACTIVE, dashShowing, com.reau.app.aa.AaVideoMeter.units.get(),
                analogHold.analogScreen,
            ) ?: continue
            RideDiagnostics.log(
                "projection",
                when {
                    change ->
                        "Android Auto's session has been gone for ${com.reau.app.aa.WaitingForAndroidAuto.AFTER_MS / 1000} s with the dash connected: " +
                            "the dash says it is waiting for Android Auto"
                    dashShowing && analogHold.analogScreen -> "Android Auto answers and the dash shows its analog screen: the dash's waiting notice is off"
                    dashShowing -> "Android Auto's picture is back: the dash's waiting notice is off"
                    else -> "the dash is gone: the waiting notice is off"
                },
            )
            badgeWaiting = change
            showBadge()
        }
    }

    override fun release() {
        // Every step on its own: one that throws (the web server, the receiver) must not leave the compositor's EGL context and thread,
        // the dash session or the Wi-Fi watch held.
        val failed = ReleaseSteps.runAll(
            listOf<Pair<String, () -> Unit>>(
                "stats" to {
                    com.reau.app.video.StatsOverlay.latest =
                        com.reau.app.video.StatsText(com.reau.app.video.StatsOverlay.UNKNOWN, com.reau.app.video.StatsOverlay.APP)
                },
                "button" to { com.reau.app.video.ButtonOverlay.latest = null },
                // The info ring's GPS (a process-wide listener at 1 Hz): the ring's loop dies with the scope in its delay and never stops it
                // (26/10/2026 review: the GPS stayed on after Desligar until the process died).
                "gps" to { GpsWatch.stop() },
                "preview" to { PhonePreview.detach(previewTarget) },
                "touch" to { PhonePreview.detachTouch(touchTarget) },
                "web" to { web?.release() },
                "audio" to { audioPlayer?.release() },
                "delayer" to { webDelayer.shutdown() },
                "wallpaper movie" to { movie.stop() },
                "video" to { stopVideo() },
                "receiver" to { receiver?.stop() },
                "dash session" to { session.disconnect() },
                "link up" to { linkUp.stop() },
                // The wait for a quiet dash ends with the projection: the suggestion comes back (the retries and the Wi-Fi request die with the scope).
                "quiet dash wait" to { quietWaitStopped() },
                "volume watch" to { volumeWatch.stop() },
                "audio devices watch" to { audioDeviceWatch.stop() },
                "main thread watch" to { MainThreadWatch.end() },
                "sighting" to { com.reau.app.dash.DashSighting.release(sightingListener) },
                "wifi radio" to { WifiRadio.release(radioListener) },
                "try again" to { com.reau.app.dash.DashAskAgain.release(askAgainListener) },
                "image gap" to { com.reau.app.dash.ImageGap.clock.forget() },
                "time to picture" to { com.reau.app.dash.TimeToPicture.marks.forget() },
                "battery pill" to { batteryPill.drop() },
                // A question of the debug build's recovery tool still open ends here as "no answer" (before the scope is cancelled).
                "recovery" to { recovery?.projectionEnded() },
                "call route line" to { callRouteLine.close() },
                "scope" to { scope.cancel() },
                "compositor" to { compositor.release() },
            ),
        ) { name, e -> RideDiagnostics.warn("projection", "release: $name failed: ${com.reau.app.util.FailureText.of(e)}") }
        if (failed > 0) RideDiagnostics.warn("projection", "release: $failed step(s) failed, the others were carried out")
    }

    /** The settings changed while running, and the video loop made with the latest of them. */
    private inner class Live {
        // The new sessions asked for by the settings wait for the burst of changes to end.
        private val sessionSettle = SessionSettle { delayMs, action ->
            val job = scope.launch {
                delay(delayMs)
                action()
            }
            ({ job.cancel() })
        }

        private val nightSaid = NightSaid { RideDiagnostics.log("projection", it) }

        private fun tellNight(receiver: AaReceiver) {
            val night = setup.night()
            receiver.setNight(night)
            nightSaid.told(night, tuned?.mapTheme)
        }

        /** Asks day or night now and then for as long as the sides live; the receiver passes on only a change. */
        fun watchNight(receiver: AaReceiver) = scope.launch {
            while (isActive) {
                runCatching { tellNight(receiver) }.onFailure { RideDiagnostics.warn("projection", "day/night not known: $it") }
                delay(setup.nightCheckMs)
            }
        }

        @Suppress("CyclomaticComplexMethod") // one branch per field or case of the format it reads or writes
        fun retune(settings: REauSettings) {
            val before = tuned
            if (!started || before == null) return remap(fitOf(settings))
            // The wallpaper mode takes the settings too: with the old ones, the weather or the phone's state switched on or off changed nothing on the dash until the next start.
            tuned = settings
            val steps = LiveTuning.steps(before, settings, wallpaper)
            if (steps.isNotEmpty()) RideDiagnostics.log("projection", "settings changed while running: ${steps.joinToString()}")
            if (LiveTuning.Step.REFIT in steps) shown.changed(fitOf(settings))
            if (before.mapCropAlways != settings.mapCropAlways) session.ringFollowsScreen(cropNow())
            // A burst of changes opens one session, [SessionSettle.IN_USE_MS] after the last, with its values.
            if (LiveTuning.Step.NEW_ANDROID_AUTO_SESSION in steps) {
                sessionSettle.offer {
                    RideDiagnostics.log("projection", "a new Android Auto session for the settings, after ${SessionSettle.inUseMs} ms with no other change")
                    newAndroidAutoSession(settings)
                }
            }
            if (LiveTuning.Step.NEW_STREAM in steps) {
                if (before.videoPace != settings.videoPace) RideDiagnostics.log("stream", settings.videoPace.logLine())
                newStream(settings)
            }
            // The side of the road is read at each guidance update from `tuned`, so the next card has it; the choice is said in the log now.
            if (before.drivingSideMode != settings.drivingSideMode) drivingSide.refresh()
            if (LiveTuning.Step.NIGHT_NOW in steps) receiver?.let { r -> scope.launch { runCatching { tellNight(r) } } }
            if (LiveTuning.Step.JOYSTICK in steps) {
                val page = JoystickBindings.decode(settings.joystick)
                joystick?.bindings = page
                session.zoomLabel = page.zoomControls
                session.musicCardAllowed = page.mediaControls
                session.infoRingPress = page.infoRingControl
                session.actionEcho = settings.actionEcho
                legend.enabled = settings.joystickLegend
            }
            if (LiveTuning.Step.STATS_OVERLAY in steps) compositor.setOverlay(settings.overlay)
            if (LiveTuning.Step.BUTTON_OVERLAY in steps) compositor.setButtonOverlay(settings.buttonLook)
            // `tuned` (set above) is what the beat, the music card and the route read; the weather, just switched on, is fetched now.
            if (LiveTuning.Step.DASH_EXTRAS in steps) {
                session.maneuverCircleEnabled = settings.maneuverRing
                volumeCard.enabled = settings.volumeCard
                joystick?.volumeLock?.enabled = settings.volumeCard
                callCardSwitch(settings.callCard)
                session.ringCycleOn = settings.infoRing
                session.infoInPlace = settings.infoRingInPlace
                session.infoTitle.enabled = settings.infoRing && settings.infoTitle
                session.ringFollowsScreen(cropNow())
            }
            if (LiveTuning.Step.DASH_EXTRAS in steps && settings.weatherWanted && !before.weatherWanted) {
                scope.launch { runCatching { setup.refreshWeather() } }
            }
            if (LiveTuning.Step.WEB in steps) {
                web?.apply(settings.webView, settings.webTouch, settings.webAudio)
                // With the network server on the dash is not looked for; off, it is again.
                if (before.webView != settings.webView) report(ProjectionEvent.NetworkServer(settings.webView))
            }
        }

        /** What Android Auto is told when a session begins: a new session, told the new values; the fit waits for it. */
        fun newAndroidAutoSession(settings: REauSettings) {
            val config = LiveTuning.sessionConfig(aaConfig, settings)
            soundHeard.clear()
            aaConfig = config
            // From the settings of now: the switch or the tab may have changed while the session settled.
            shown.await(fitOf(tuned ?: settings))
            receiver?.reconfigure(config)
        }

        /** Set while the loop being built is the return from the dash's analog screen ([analogActuator]'s start of the loop), so [newLoop] says so to the stream. */
        @Volatile var analogReturnNext = false

        /** Android Auto's new session is up: the compositor takes its picture's size and the fit made for it. */
        fun applyPendingFit() {
            val mapping = shown.takeAwaited() ?: return
            compositor.setSource(com.reau.app.aa.AaVideo.WIDTH, com.reau.app.aa.AaVideo.HEIGHT)
            if (setup.card == null && started) shown.arrived(mapping)
        }

        /** The pace: the stream to the dash starts again with it (a keyframe first), the dash staying connected. */
        fun newStream(settings: REauSettings) {
            riderVideo = ofThisMode(riderVideo.withRider(settings))
            videoSettings = riderVideo.forMovingWallpaper(motionMarked)
            // Only while a loop runs (the panel is there and streaming): a panel that dropped just now is not given a loop again, and a loop built while it dropped is stopped.
            loops.replace { newLoop(it) }
        }

        /**
         * A stream started in [used], which is not the area of the settings when no encoder took it (the loop fell back to 526x300): the picture is fitted for the area it
         * really runs in ([fitOf]), as a release build's is, and again for the settings' area when a later stream is back in it.
         */
        fun followFallback(used: com.reau.app.dash.DashConfig.FrameSize) {
            val fallback = used.takeIf { it != videoSettings.frame }
            if (fallback != fallbackArea) {
                fallbackArea = fallback
                val s = tuned
                if (setup.card != null && started && motionMarked) fitCardInput(used)
                if (s != null && setup.card == null && started) {
                    RideDiagnostics.log("projection", "the stream runs in ${used.id}: the picture is fitted for it")
                    remap(fitOf(s))
                }
            }
        }

        /**
         * A video loop started on the dash session, or null when it could not start (no encoder). A loop that did
         * not start would leave the session streaming projection packets with no video behind them, which only
         * the dash's first-ack watchdog would end 15 s later; the session is closed at once instead, so the machine
         * sees a dropped dash and tries again (a new session, a new encoder) on its own pace. [turn] is its number, from the slot.
         */
        fun newLoop(turn: Long): VideoLoop? {
            val built = session.generation
            val dash = object : VideoLoop.Dash {
                override fun sendRtp(packet: ByteArray) = session.sendRtp(packet)
                override fun sendRtp(packet: ByteArray, extraGapNs: Long) = session.sendRtp(packet, extraGapNs)
                // The link is the session this loop was built for: a new one numbers its video afresh.
                override fun rtpStart(carryOn: Boolean) = rtpContinuity.start(built, carryOn)
                override fun keyframeSent(bytes: Int, packets: Int) = session.keyframeSent(bytes, packets)
                override fun keyframeStarting() = session.keyframeStarting()
                override fun frameSent(bytes: Int, packets: Int, key: Boolean, maxGapNs: Long) = session.frameSent(bytes, packets, key, maxGapNs)
                override val firstFrameConfirmed: Boolean get() = session.firstFrameConfirmed
                override val decodedFrameCount: Long get() = session.decodedFrameCount
            }
            // The first loop of a reconnection (the dash was already shown a picture in this projection) opens with small keyframes that climb (KeyframeCap.startRamp); the loops built again for a change of pace, of the navigation or of the analog screen do not.
            val loopSettings = if (session.takeRestream()) videoSettings.copy(rampKeyframes = true) else videoSettings
            val fresh = VideoLoop(compositor, dash, loopSettings, thermalStatus, link = linkSample, navSample = navSample,
                // The wallpaper has no screen of Android Auto: what the compositor's looks say of its own picture is no light screen.
                lightScreen = { !wallpaper && com.reau.app.stream.LightScreen.wanted(com.reau.app.aa.AaScreens.watch.screen.value) },
                stats = statsFeed,
                // The debug build's FPS test card, read from the live settings at each poll of the loop: on, off or another pace takes effect at once, with no new stream.
                fpsTest = { tuned?.fpsTestRate },
                // The first keyframe that goes to the dash after the video focus came back says its time ([com.reau.app.stream.FocusReturnKeyframe]; every build).
                onKeyframeOut = { focusReturn.keyframeOut(android.os.SystemClock.elapsedRealtime()) },
                turn = turn,
            )
            // The loop built for the dash's return from its analog screen says so before it starts (R01): its opening is contained and its first keyframes start small.
            if (analogReturnNext) fresh.returningFromAnalog()
            if (fresh.start()) {
                followFallback(fresh.frame)
                return fresh
            }
            RideDiagnostics.error("projection", "the video loop did not start; the dash session is closed to be tried again")
            session.disconnect()
            return null
        }
    }

    internal companion object {
        private val WHOLE_FRAME = RectPx(0, 0, DashGlass.FRAME_W, DashGlass.FRAME_H).let { FrameFit.Mapping(it, it) }
        private val WHOLE_VIDEO = com.reau.app.dash.DashConfig.VIDEO_FRAME.let { RectPx(0, 0, it.width, it.height) }.let { FrameFit.Mapping(it, it) }

        /** Whether a link that starts to stream gets a video loop: not while the projection is stopped by the rider's exit from the navigation. */
        internal fun videoWanted(projectionPaused: Boolean, analogHeld: Boolean = false): Boolean = !projectionPaused && !analogHeld

        /**
         * Whether the end of the pause starts a video loop: only with a compositor ([started]) and the dash streaming (with no link the next one starts its own), and not while the
         * dash shows its analog screen with the video held ([analogHeld]).
         */
        internal fun videoRestarts(paused: Boolean, started: Boolean, state: com.reau.app.dash.DashState, analogHeld: Boolean = false): Boolean =
            !paused && !analogHeld && started && state == com.reau.app.dash.DashState.STREAMING
    }
}

/**
 * The quiet spell after the joystick is checked a few times per [idleMs] (at most every second); once it passed,
 * and the screen shown is the navigation's ([onNavigation]: the one the picture's net and the other readings agree on), the touch
 * ([com.reau.app.aa.FocusClearer.TAP]) goes to Android Auto through [send], one log line each time.
 */
private fun clearFocusWhenIdle(
    scope: CoroutineScope,
    focus: com.reau.app.aa.FocusClearer,
    idleMs: Long,
    onNavigation: () -> Boolean,
    send: (AaCommand) -> Unit,
) {
    val tick = (idleMs / FOCUS_CHECKS).coerceIn(FOCUS_TICK_MIN_MS, FOCUS_TICK_MAX_MS)
    scope.launch {
        while (isActive) {
            delay(tick)
            if (focus.tapDue(android.os.SystemClock.elapsedRealtime(), onNavigation())) {
                com.reau.app.aa.FocusClearer.TAP.forEach(send)
                RideDiagnostics.log("aa", "focus: a touch cancelled at once, ${idleMs / FOCUS_LOG_S} s after the joystick")
            }
        }
    }
}

/** How often the weather is looked at (the fetch itself waits [com.reau.app.weather.WeatherKeeper.REFRESH_MS]). */
private const val WEATHER_POLL_MS = 60_000L

/** How often the "waiting for Android Auto" notice is looked at: the 5 s are counted to within this. */
private const val WAITING_POLL_MS = 250L

/** The ring's switch and the dash's ring are looked at every [InfoRingFeed.POLL_MS]; what it says every [RING_TICKS_PER_LOOK] looks (a second): pages turn every few seconds (seven by default, five to thirty). */
private const val RING_TICKS_PER_LOOK = 20

/** The longest the card mode waits for one picture to be made and drawn before it goes on to the next ([CardShow]): the frame is a file of the app's own, so it is a fraction of this. */
private const val CARD_TRY_MS = 4_000L

/** How often the clock of the wallpaper's slides is looked at while there are two or more of them. */
private const val SLIDE_TICK_MS = 1_000L

/** The least the slides' clock sleeps for the end of a moving picture's round. */
private const val SLIDE_LAP_MIN_MS = 10L

/** How often the default road is looked at: the sun and the weather move slowly, and half a minute late is not seen. */
private const val ROAD_TICK_MS = 30_000L

/** The reason a change of slide gives for its keyframe, in the ride log and in the window's list of who asked. */
private const val SLIDE_KEYFRAME_REASON = "slide change"
private const val FOCUS_CHECKS = 4
private const val FOCUS_TICK_MIN_MS = 50L
private const val FOCUS_TICK_MAX_MS = 1_000L
private const val FOCUS_LOG_S = 1_000

/** Android Auto's song on the dash's own music card; none stops repeating it. */
private fun DashSession.showNowPlayingCard(playing: com.reau.app.aa.AaNowPlaying?, art: com.reau.app.dash.AlbumArt?) {
    if (playing == null) {
        clearNowPlaying()
    } else {
        updateNowPlaying(playing.song, playing.album, playing.artist, playing.playing, art?.forDash(playing.art))
    }
}

/** The ringing call on the dash's own call card (a call with no name and no number shows [privateName]); none clears it. */
private fun DashSession.showCallerCard(caller: com.reau.app.aa.AaCaller?, privateName: String) {
    if (caller == null) clearCaller() else showCaller(caller.name.ifEmpty { privateName }, caller.inCall)
}

/** Whether the phone's default network works (validated, with the internet): the lost-signal icon asks. */
private fun phoneOnline(context: Context): Boolean = runCatching {
    val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}.getOrDefault(true)

/** Android Auto's guidance on the dash's own nav bubble; none hides the bubble again. */
private fun DashSession.showGuidance(guidance: NavGuidance, noNetwork: Boolean, imperial: Boolean, drivingSide: DrivingSide) {
    val nav = AaManeuvers.toDash(guidance, noNetwork, imperial = imperial, drivingSide = drivingSide)
    // Asked at every guidance, the ones with no route too: a new maneuver comes before its distance, and the card before stays until it does.
    val keepMs = keepCardMs(guidance)
    ringFollowsRoute(guidance)
    // For the projection's resumo: the numbers Android Auto sent that no glyph answers (a rerouting shows the compass whatever the number is).
    if (guidance.active) {
        val summary = com.reau.app.data.ProjectionSummary.current
        summary.maneuver(0, guidance.maneuverType, guidance.rerouting || AaManeuvers.knowsType(guidance.maneuverType))
        summary.maneuver(1, guidance.nextManeuverType, AaManeuvers.knowsType(guidance.nextManeuverType))
    }
    if (nav == null) {
        clearNavInfo()
    } else {
        routePlace(guidance.destination, guidance.currentRoad)
        updateNavInfo(
            nav.maneuver, nav.primaryDist, nav.primaryUnit, nav.totalDist, nav.totalUnit, nav.eta, nav.road,
            // Seconds from Android Auto go as they are; without them the session takes the time left from the arrival it shows.
            guidance.timeToArrivalSeconds.takeIf { it >= 0 } ?: com.reau.app.dash.protocol.DashCommands.REMAINING_OMIT, nav.next,
            clock = java.time.LocalTime.now(),
            keepMs = keepMs,
            primaryMeters = nav.primaryMeters,
        )
    }
}

/**
 * A call answered or ended by the joystick goes to Android Auto as the car's phone key first (it answers the voice
 * apps' calls too, on its own call card), then to the system's Telecom as before (which answers the phone's).
 */
private fun callByKeys(command: AaCommand, running: AaReceiver?, calls: LiveSides.Setup.Calls) {
    val keys = com.reau.app.aa.AaCallKeys.toAndroidAuto(command, running?.state == AaLinkState.ACTIVE)
    keys.forEach { key -> running?.sendInput(key) }
    val what = if (command == AaCommand.AnswerCall) "answer" else "end"
    val how = keys.firstOrNull()?.let { "key ${(it as AaCommand.Key).keycode} to Android Auto, then Telecom" } ?: "no Android Auto session, Telecom only"
    RideDiagnostics.log("call", "$what: $how")
    if (command == AaCommand.AnswerCall) calls.answer() else calls.end()
}
