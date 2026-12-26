package com.reau.app.aa

import com.reau.app.video.PictureLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which of Android Auto's screens is shown: its app menu, a navigation app (Waze, Google Maps), any other app (Spotify, the phone…), or
 * not known. Each of the first three has its own crop. REau tells them by the picture alone ([AaScreenWatch.look], the little net of
 * [PictureLook]); the keys and taps it sends to Android Auto ([AaScreens]) only say what the picture is about to show.
 */
enum class AaScreen { MENU, NAV, APPS, UNKNOWN }

/** The one watcher of the process, fed by the picture's looks and by the inputs sent to Android Auto, and read by the projection. */
object AaScreens {
    /**
     * The automatic crop was switched on again and the picture has not said the screen yet: the screen whose crop is shown meanwhile, the last one read
     * in this session ([watch]); null otherwise.
     */
    val cropHeld = MutableStateFlow<AaScreen?>(null)

    // Once the watch reads the picture again, a hold set by the switch is for the last screen read in this Android Auto session; with none read there is
    // no hold, so the crop is the one a session starts with.
    val watch = AaScreenWatch(
        onUnpinned = { last -> if (cropHeld.value != null) cropHeld.value = last.takeUnless { it == AaScreen.UNKNOWN } },
    ) { com.reau.app.data.RideDiagnostics.log("aa-screen", it) }

    /** The last of the MEDIA and NAVIGATION keys sent to Android Auto, by any path, since it started; null before one ([SwapMapMusic]). */
    @Volatile var lastAppKey: Int? = null
        private set

    /** The screen whose crop is on the glass: the one shown, or, while it is not known yet, the one held ([cropHeld]). */
    fun cropScreen(): AaScreen = watch.crop.value.let { if (it == AaScreen.UNKNOWN) cropHeld.value ?: it else it }

    /** An input was sent to Android Auto (AaReceiver.sendInput). */
    fun inputSent() {
        com.reau.app.stream.InputLatency.keySent()
        com.reau.app.stream.InputBurst.sent(android.os.SystemClock.uptimeMillis())
    }

    /** The joystick's select (KEY_ENTER) was sent to Android Auto (AaReceiver.sendInput); see [AaScreenWatch.selectSent]. */
    fun selectSent() {
        watch.selectSent(android.os.SystemClock.elapsedRealtime())
    }

    /**
     * A tap on the phone's screen reached Android Auto at ([x], [y]) of its video (AaReceiver.sendInput): a select when the menu is shown, and on the
     * side bar's shortcuts the same wait with an app shown ([AaScreenWatch.selectSent] with a rail slot). The bar is at the side the picture last showed
     * it ([AaScreenWatch.barAtRight]); at the left while it has not.
     */
    fun tapSent(x: Int, y: Int, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        AaRail.slot(x, y, atRight = watch.barAtRight == true)?.let { watch.selectSent(nowMs, rail = it) }
        watch.selectSent(nowMs)
    }

    /** The Home key (KEY_HOME) was sent to Android Auto (AaReceiver.sendInput); see [AaScreenWatch.homeSent]. */
    fun homeSent() {
        watch.homeSent(android.os.SystemClock.elapsedRealtime())
    }

    /** The NAVIGATION key (KEY_NAVIGATION) was sent to Android Auto (AaReceiver.sendInput); see [AaScreenWatch.navSent]. */
    fun navSent(nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        watch.navSent(nowMs)
    }

    /**
     * The MEDIA or PHONE key ([what]: "Media" or "Phone") was sent to Android Auto (AaReceiver.sendInput); see [AaScreenWatch.appSent].
     */
    fun appSent(what: String, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        watch.appSent(nowMs, what)
    }

    /**
     * A key was sent to Android Auto (AaReceiver.sendInput): the ones that change its screen with no window event after them tell the watch
     * (select, Home, Navigation, Media, Phone).
     */
    fun keySent(keycode: Int, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        if (keycode == ServiceDiscoveryResponse.KEY_MEDIA || keycode == ServiceDiscoveryResponse.KEY_NAVIGATION) lastAppKey = keycode
        when (keycode) {
            ServiceDiscoveryResponse.KEY_ENTER -> selectSent()
            ServiceDiscoveryResponse.KEY_HOME -> homeSent()
            ServiceDiscoveryResponse.KEY_NAVIGATION -> navSent(nowMs)
            ServiceDiscoveryResponse.KEY_MEDIA -> appSent("Media", nowMs)
            ServiceDiscoveryResponse.KEY_TEL -> appSent("Phone", nowMs)
        }
    }

    /** Android Auto's side of the projection stopped (LiveSides); [projectionStarting] is the start. */
    fun projection(on: Boolean) {
        // The one screen of the automatic crop off is the projection's: the next start says it again, from the settings of then.
        if (!on) watch.pin(null)
        if (!on) cropHeld.value = null
        if (!on) watch.forget()
        // The next session starts from nothing: a screen left over from this one (the menu, say) must not shape its first moments.
        if (!on) watch.reset()
    }

    /**
     * Android Auto's side of a projection is about to start (LiveSides), after the compositor's looks were held ([com.reau.app.video.LookGate]):
     * forgets again what the watch took in since the last projection ended. The compositor outlives the sessions and goes on looking at its old
     * picture, and a look of it marks the start of the first moments (`FIRST_LOOKS_MS`): the next projection's 3 s shrank to 0 to 1.3 s.
     */
    fun projectionStarting() {
        lastAppKey = null
        cropHeld.value = null
        watch.forget()
        watch.reset()
    }
}

/**
 * The screen shown, said by the picture ([look]) and by the keys sent ([homeSent], [selectSent]); an unsure look keeps the last screen. Each
 * change is said once through [say], for the ride log.
 *
 * With the automatic crop off ([pin]) there is one screen for everything, the map's: no look and no key changes it until it is on again.
 *
 * The app in front ([app]: Spotify, another app, none for the map and the menu, or unknown) is said by the same looks, with the same waits, on the side: the screen
 * never reads it (Spotify and the other apps are both [AaScreen.APPS], with the same crop), and it only appears in the ride log.
 *
 * [screen], [app] and [appsPending] are the net's and the keys' alone, and whatever the joystick, the music mode and the focus clearer decide goes by them. The
 * picture on the glass goes by [crop]: the same as [screen], unless the side bar has a say ([com.reau.app.video.BarLook]); then a second watch, fed the same keys
 * and the looks as the bar left them, says it.
 */
@Suppress("TooManyFunctions") // one entry per input and per look, the same for the screen and, while the side bar has a say, for the crop's watch
class AaScreenWatch(private val onUnpinned: (lastRead: AaScreen) -> Unit = {}, private val say: (String) -> Unit) {
    private val current = MutableStateFlow(AaScreen.UNKNOWN)
    val screen: StateFlow<AaScreen> = current.asStateFlow()

    private val cropped = MutableStateFlow(AaScreen.UNKNOWN)

    /** The screen whose crop, rings and zoom are on the glass: [screen], or what the side bar's watch says while it has a say. */
    val crop: StateFlow<AaScreen> = cropped.asStateFlow()

    /** Whether the side bar is at the right of the picture, as the last look that recognised it saw ([com.reau.app.video.BarLook]); null while none has. */
    @Volatile var barAtRight: Boolean? = null
        private set

    /**
     * [screen], or, while it is not known, the last one it was in this Android Auto session ([forget]); unknown with none. What the pace of the video goes by ([com.reau.app.stream.LightScreen]), so a
     * screen not recognised right after the menu or an app keeps theirs.
     */
    @Volatile var lastKnown = AaScreen.UNKNOWN
        private set

    // The last crop the picture or the keys said in this Android Auto session, never the one screen of the automatic crop off ([pin]); [forget].
    private var lastRead = AaScreen.UNKNOWN

    // The watch of the crop while the side bar has a say (null otherwise): a copy of this one, made at the bar's first word.
    private var byBar: AaScreenWatch? = null

    // When the net last called the picture the menu (or the Home key opened it): how long the bar's watch holds the menu against an app of the bar's word.
    private var menuSeenMs = 0L

    // Which app is in front, said by the same looks and the same waits as the screen (it changes nothing in the screen): [AaApp].
    private val currentApp = MutableStateFlow(AaApp.UNKNOWN)
    val app: StateFlow<AaApp> = currentApp.asStateFlow()
    private val appLooks = AppGate()

    // The apps' screen taken from a select or a tap on the side bar's shortcuts, which no look of the picture has confirmed yet: what opened is a guess until then.
    private val pendingApps = MutableStateFlow(false)

    /**
     * Whether the apps' screen is still waiting for the picture to confirm it after a select in the menu or a tap on the side bar's shortcuts ([selectSent]): the
     * app that opened is not known yet, and what plays in the background says nothing of it ([spotifyInFront]). It ends when a look confirms the apps' screen
     * ("apps confirmed by the picture"), or when the screen is no longer the apps' (the picture said a map, the Home key, a new session).
     */
    val appsPending: StateFlow<Boolean> = pendingApps.asStateFlow()

    // What the picture says ([look]) once its first moments have passed, and the settle waits that a select or the Home key start.
    private val picture = PictureGate()

    // What the last look of the picture was: the media shortcut of the side bar goes by it ([selectSent])
    private var lastKind: PictureLook.Kind? = null
    private var firstLookMs = 0L
    private var listening = false

    // The MEDIA or PHONE key waiting for its app's picture: when it was sent and which key it was (APP_KEY_NONE: none waits). See [appKeyWait].
    private var appKeyMs = APP_KEY_NONE
    private var appKeyWhat = ""

    // The one screen of the automatic crop off ([pin]); null: the picture and the keys say the screen.
    private var pinned: AaScreen? = null

    /**
     * Counts the turns of [pin]. A listener of the picture's looks keeps the count it was made with and hands it to [look], so a look that was being
     * read when the automatic crop was switched off (and maybe on again) is dropped.
     */
    @Volatile var epoch = 0
        private set

    /**
     * The automatic crop off ([screen], the map's in the app, taken for everything) or on again (null). Either way what was seen and waited for is
     * forgotten; on again the screen is not known until the picture says it, with no wait for a session's first moments (the picture is a live one).
     * Off, the app in front is none for the map and another app for the rest: never Spotify, which only the picture tells.
     */
    @Synchronized
    fun pin(screen: AaScreen?) {
        if (screen == pinned) return
        byBar = null
        pinned = screen
        epoch++
        reset()
        listening = screen == null
        if (screen == null) onUnpinned(lastRead)
    }

    /** The Android Auto session is over, or a new one starts: no screen of it has been read. */
    @Synchronized
    fun forget() {
        lastRead = AaScreen.UNKNOWN
        lastKnown = AaScreen.UNKNOWN
    }

    /** Forgets the screen shown and everything waiting: the projection ended, the next session knows nothing yet. */
    @Synchronized
    fun reset() {
        byBar = null
        barAtRight = null
        menuSeenMs = 0L
        picture.reset()
        lastKind = null
        firstLookMs = 0L
        listening = false
        appKeyMs = APP_KEY_NONE
        current.value = pinned ?: AaScreen.UNKNOWN
        pendingApps.value = false
        appLooks.restart()
        currentApp.value = when (pinned) {
            null -> AaApp.UNKNOWN
            AaScreen.NAV -> AaApp.NONE
            else -> AaApp.OTHER
        }
        publishCrop()
    }

    /** The side bar has no say any more (its switch off): the crop is [screen]'s again at once, and the bar's side is not known. */
    @Synchronized
    fun barOff() {
        byBar = null
        barAtRight = null
        publishCrop()
    }

    private fun publishCrop() {
        val crop = byBar?.current?.value ?: current.value
        cropped.value = crop
        if (current.value != AaScreen.UNKNOWN) lastKnown = current.value
        if (pinned == null && crop != AaScreen.UNKNOWN) lastRead = crop
    }

    /**
     * The joystick's select was sent with the menu shown: in the menu it always opens something (an app, Settings, Exit),
     * so the apps' screen is taken at once, and the picture says which one it was (a map: the navigation).
     *
     * [rail]: a tap on a shortcut of the side bar ([AaRail]) with an app shown (22/10/2026, the Spotify shortcut with Spotify in front: Android Auto went back to the
     * map and the apps' crop stayed 15 s on Google Maps' picture). The shortcut's app opens, and the one already in front sends Android Auto back to the map, so the
     * screen goes through the same wait; nothing in the menu or in the navigation. The media shortcut means the map only when the last look was of a lit
     * picture (Spotify's): Settings shares Spotify's look and is dark, so with a dark or no look before it the media shortcut opens Spotify, and the screen stays the apps'.
     */
    @Synchronized
    fun selectSent(nowMs: Long = 0L, rail: AaRail.Slot? = null) {
        if (pinned != null) return
        byBar?.selectSent(nowMs, rail)
        select(nowMs, rail)
        publishCrop()
    }

    private fun select(nowMs: Long, rail: AaRail.Slot?) {
        if (current.value != if (rail != null) AaScreen.APPS else AaScreen.MENU) return
        if (rail == AaRail.Slot.MEDIA && lastKind != PictureLook.Kind.MAP) return
        appKeyMs = APP_KEY_NONE
        picture.arm(nowMs + PictureGate.SETTLE_MS)
        pendingApps.value = true
        current.value = AaScreen.APPS
        say(if (rail != null) "aa-screen: a tap on the side bar's shortcuts, the picture says what it picked" else "aa-screen: apps (a select in the menu)")
        // What opened is not known until the picture says it (the app that was in front is leaving).
        appLooks.restart()
        setApp(AaApp.UNKNOWN, "a select")
    }

    /**
     * The Home key was sent: Android Auto opens its app menu, taken at once, and it stays until the picture says another screen or a select or a tap
     * leaves it ([selectSent]). Nothing when the menu is already shown.
     */
    @Synchronized
    fun homeSent(nowMs: Long = 0L) {
        if (pinned != null) return
        menuSeenMs = nowMs
        byBar?.homeSent(nowMs)
        home(nowMs)
        publishCrop()
    }

    private fun home(nowMs: Long) {
        // The map stays on the screen for a moment after the key: looks of it are no news (25/10/2026: the crop went back to the
        // navigation's for 1.5 s after each Home key, from two looks of the map that was still leaving).
        picture.holdMaps(nowMs + PictureGate.SETTLE_MS)
        appKeyMs = APP_KEY_NONE
        if (current.value == AaScreen.MENU) return
        current.value = AaScreen.MENU
        pendingApps.value = false
        say("aa-screen: menu (the Home key)")
        setApp(AaApp.NONE, "the Home key")
    }

    /**
     * The NAVIGATION key was sent: Android Auto opens the last navigation app used, so a map is about to come. Unlike the Home key it takes no screen
     * at once (the key may open nothing, or the app may be slow to draw): the screen stays what it was and the picture says when it is the navigation's.
     * What is still leaving the screen is the old picture, as after a select ([PictureGate.arm]): looks that are not of a map wait for the settle, so the
     * menu or the app that was in front does not count as news. Nothing when the navigation is already shown.
     */
    @Synchronized
    fun navSent(nowMs: Long = 0L) {
        if (pinned != null) return
        byBar?.navSent(nowMs)
        appKeyMs = APP_KEY_NONE
        if (current.value == AaScreen.NAV) return
        picture.arm(nowMs + PictureGate.SETTLE_MS)
        say("aa-screen: waiting for a map (the Navigation key)")
    }

    /**
     * The MEDIA or PHONE key ([what]) was sent: Android Auto opens an app (the last media app used, the phone), so an app's picture is about to come.
     * Like the NAVIGATION key it takes no screen at once (the key may open nothing): the picture says it. What is still leaving the screen is the old
     * picture, a map or the menu, as after a select or the Home key: no look counts until the settle ([PictureGate.arm], [PictureGate.holdMaps]). With an
     * app already in front, the app that opens may be another one: it is not known until the picture says it.
     *
     * A picture the net does not know (22/11/2026, the Media key: 42 s of looks at p=0.73 on a screen that stayed the map's) never makes the three looks
     * of an app in a row, because an unsure look starts the count over. The key only opens an app, so when the looks stay unsure for
     * [PictureGate.UNSURE_APPS_MS] after it the screen is taken as the apps' ([appKeyWait]); a sure look of a map or the menu ends that wait.
     */
    @Synchronized
    fun appSent(nowMs: Long = 0L, what: String = "Media") {
        if (pinned != null) return
        byBar?.appSent(nowMs, what)
        val settled = nowMs + PictureGate.SETTLE_MS
        picture.holdMaps(settled)
        picture.arm(settled)
        // With the apps' screen already shown there is nothing to assume.
        appKeyMs = if (current.value == AaScreen.APPS) APP_KEY_NONE else nowMs
        appKeyWhat = what
        if (current.value == AaScreen.APPS) {
            appLooks.restart()
            setApp(AaApp.UNKNOWN, "the $what key")
        }
        say("aa-screen: waiting for an app (the $what key)")
    }

    /**
     * What Android Auto's picture looks like at [nowMs] ([PictureLook]); the screen it changed to, or null. The first [FIRST_LOOKS_MS] of a
     * session are not read (a loading screen is no screen). Each change, and the first look that agrees with the screen, is said with what it saw.
     * [seen]: which app the net called the picture when it is an app's ([AaApp.of]); it only tells [app], the screen does not read it.
     * [since]: the [epoch] its listener was made in; a look of an earlier one is dropped, as every look is with the automatic crop off ([pin]).
     * [bar]: the same look as the side bar left it ([com.reau.app.video.BarLook.join]), for [crop] alone; null while the bar has no say. [appsByBar]: [bar] is an
     * app's only because the bar said the screen is not the map. The bar does not tell the menu from an app, and the net often reads the menu as a map, so over
     * the menu such a look is an unsure one until [BAR_MENU_HOLD_MS] have passed since the net itself last saw the menu.
     * [atRight]: the side this look saw the bar at, for [barAtRight]; null when it did not recognise the bar, which keeps the side of before.
     */
    @Synchronized
    @Suppress("LongParameterList") // one look: what the net said, when, of which app and listener, and what the side bar made of it
    fun look(
        told: PictureLook.Kind,
        nowMs: Long,
        seen: AaApp = AaApp.UNKNOWN,
        since: Int = epoch,
        bar: PictureLook.Kind? = null,
        appsByBar: Boolean = false,
        atRight: Boolean? = null,
    ): AaScreen? {
        if (pinned != null || since != epoch) return null
        if (atRight != null) barAtRight = atRight
        if (told == PictureLook.Kind.MENU) menuSeenMs = nowMs
        if (bar == null) {
            byBar = null
        } else {
            val other = byBar ?: copy().also { byBar = it }
            val held = appsByBar && other.current.value == AaScreen.MENU && nowMs - menuSeenMs < BAR_MENU_HOLD_MS
            other.look(if (held) PictureLook.Kind.UNSURE else bar, nowMs, seen)
        }
        val to = netLook(told, nowMs, seen)
        publishCrop()
        return to
    }

    /** A watch in this one's state, for the crop to go its own way from here on. */
    private fun copy(): AaScreenWatch {
        val twin = AaScreenWatch { if (!it.startsWith("aa-screen: app ")) say(it.replaceFirst("aa-screen: ", "aa-screen: bar's crop: ")) }
        twin.current.value = current.value
        twin.pendingApps.value = pendingApps.value
        twin.picture.copyFrom(picture)
        twin.lastKind = lastKind
        twin.firstLookMs = firstLookMs
        twin.listening = listening
        twin.appKeyMs = appKeyMs
        twin.appKeyWhat = appKeyWhat
        return twin
    }

    private fun netLook(kind: PictureLook.Kind, nowMs: Long, seen: AaApp): AaScreen? {
        lastKind = kind
        if (firstLookMs == 0L) firstLookMs = nowMs
        if (!listening) {
            if (nowMs - firstLookMs < FIRST_LOOKS_MS) return null
            listening = true
            picture.restart()
            say("aa-screen: the picture says the screen (${FIRST_LOOKS_MS} ms after the first look)")
        }
        val shown = current.value
        val counted = picture.counts(kind, nowMs)
        val verdict = picture.next(kind, nowMs, shown)
        val to = verdict?.changeTo
        if (verdict != null && to == null) say("aa-screen: ${shown.name.lowercase()} confirmed by the picture (${verdict.saw})")
        if (to != null) {
            current.value = to
            say("aa-screen: ${to.name.lowercase()} (by the picture: ${verdict.saw}, from ${shown.name.lowercase()})")
        }
        // A look that confirmed the apps' screen, or any screen that is not the apps', ends the wait for the picture.
        if (verdict != null || current.value != AaScreen.APPS) pendingApps.value = false
        val assumed = appKeyWait(to, kind, counted, nowMs)
        followApp(kind, seen, counted)
        return to ?: assumed
    }

    /**
     * The wait that the MEDIA or PHONE key started, after a look ([changed]: the screen the picture changed to, if it did). A sure look of a map or the menu is the
     * picture's word, and a screen the picture changed is no longer waiting for the key's app: both end the wait. Otherwise an unsure look
     * [PictureGate.UNSURE_APPS_MS] or more after the key takes the apps' screen, said once with the time and the key; the screen it took, or null.
     */
    private fun appKeyWait(changed: AaScreen?, kind: PictureLook.Kind, counted: Boolean, nowMs: Long): AaScreen? {
        val sureNotApp = counted && (kind == PictureLook.Kind.MAP || kind == PictureLook.Kind.MENU)
        if (changed != null || sureNotApp) appKeyMs = APP_KEY_NONE
        if (appKeyMs == APP_KEY_NONE || kind != PictureLook.Kind.UNSURE || nowMs - appKeyMs < PictureGate.UNSURE_APPS_MS) return null
        appKeyMs = APP_KEY_NONE
        picture.restart()
        current.value = AaScreen.APPS
        say("aa-screen: apps (the picture stayed unsure ${PictureGate.UNSURE_APPS_MS} ms after the $appKeyWhat key)")
        return AaScreen.APPS
    }

    /**
     * The app in front after a look: the looks that count are fed to the app count whatever the screen is (the count of the app that makes the apps' screen
     * is the same count), and the app is read only with the apps' screen shown; the map and the menu have none, and an apps' screen whose app is not settled has none known.
     */
    private fun followApp(kind: PictureLook.Kind, seen: AaApp, counted: Boolean) {
        val settled = if (counted) appLooks.next(kind, seen) else null
        when (current.value) {
            AaScreen.NAV, AaScreen.MENU -> setApp(AaApp.NONE, "the picture")
            AaScreen.UNKNOWN -> setApp(AaApp.UNKNOWN, "the picture")
            AaScreen.APPS -> when {
                settled != null -> setApp(settled, "the picture")
                currentApp.value == AaApp.NONE -> setApp(AaApp.UNKNOWN, "the picture")
                else -> Unit
            }
        }
    }

    /**
     * The app in front is [to]. Said once per change of the app the picture named (Spotify or another), with what [why] made it: that the app is none
     * (the map, the menu) or not known yet is what the screen's own lines already say.
     */
    private fun setApp(to: AaApp, why: String) {
        val was = currentApp.value
        if (to == was) return
        currentApp.value = to
        if (was.named || to.named) say("aa-screen: app ${to.name.lowercase()} ($why, from ${was.name.lowercase()})")
    }

    private companion object {
        const val FIRST_LOOKS_MS = 3_000L
        const val APP_KEY_NONE = -1L

        /** Chosen on the study's design sessions: the menus the net reads as maps are left long before this. */
        const val BAR_MENU_HOLD_MS = 10_000L
    }
}

/**
 * What the picture does to the screen ([AaScreenWatch.look]): two looks of a map make the screen the navigation's, and three of the menu, or
 * three of an app, make it the menu or the apps. A look that is not sure starts the count over. A select ([arm]) and the Home key ([holdMaps])
 * make it wait a moment first: what is still leaving the screen is the old picture, not a new one.
 */
internal class PictureGate {
    /** What a look made of the screen: [changeTo] it, or null when it only confirms the screen ([saw] says what the picture was). */
    class Verdict(val changeTo: AaScreen?, val saw: String)

    // Looks that are not of a map before this time do not count: after a select the first moments still show the menu.
    private var fromMs = 0L

    // Looks of a map before this time do not count: it is the one that was in front when the Home key was sent, still leaving.
    private var mapsFromMs = 0L
    private var maps = 0
    private var menus = 0
    private var apps = 0
    private var confirmed = false

    /** A select was sent: looks that are not of a map count only from [fromMs] on. */
    fun arm(fromMs: Long) {
        this.fromMs = fromMs
        restart()
    }

    /** The Home key was sent: looks of a map before [untilMs] are the old screen's, not a new map. */
    fun holdMaps(untilMs: Long) {
        mapsFromMs = untilMs
        restart()
    }

    /** The waits and the counts of [other]. */
    fun copyFrom(other: PictureGate) {
        fromMs = other.fromMs
        mapsFromMs = other.mapsFromMs
        maps = other.maps
        menus = other.menus
        apps = other.apps
        confirmed = other.confirmed
    }

    /** A new session: the waits of the last one and the looks counted are forgotten. */
    fun reset() {
        fromMs = 0L
        mapsFromMs = 0L
        restart()
    }

    /** The looks counted start over (a look changed the screen, or one was not sure). */
    fun restart() {
        maps = 0
        menus = 0
        apps = 0
        confirmed = false
    }

    /** What the look [kind] at [nowMs] does to the [shown] screen. */
    fun next(kind: PictureLook.Kind, nowMs: Long, shown: AaScreen): Verdict? {
        if (!counts(kind, nowMs)) return null
        when (kind) {
            PictureLook.Kind.MAP -> { maps++; menus = 0; apps = 0 }
            PictureLook.Kind.MENU -> { menus++; maps = 0; apps = 0 }
            PictureLook.Kind.APPS -> { apps++; maps = 0; menus = 0 }
            PictureLook.Kind.UNSURE -> restart()
        }
        return verdict(shown)
    }

    /**
     * Whether a look of [kind] at [nowMs] counts. After a select the first moments still show the menu, which no look takes for a map: only the looks
     * that are not of a map wait for the settle, so the map of the app picked comes in as soon as it is drawn (it took 0.8 s more, 25/10/2026).
     * After the Home key it is the other way round: the map leaving the screen is the old one ([holdMaps]).
     */
    fun counts(kind: PictureLook.Kind, nowMs: Long): Boolean =
        if (kind == PictureLook.Kind.MAP) nowMs >= mapsFromMs else nowMs >= fromMs

    private fun verdict(shown: AaScreen): Verdict? {
        val mapNow = maps >= MAP_LOOKS
        val menuNow = menus >= OTHER_LOOKS
        val appsNow = apps >= OTHER_LOOKS
        return when {
            mapNow && shown != AaScreen.NAV -> changed(AaScreen.NAV, "a map")
            menuNow && shown != AaScreen.MENU -> changed(AaScreen.MENU, "the app menu")
            appsNow && shown != AaScreen.APPS -> changed(AaScreen.APPS, "an app")
            confirmed -> null
            mapNow -> confirm("a map")
            menuNow -> confirm("the app menu")
            appsNow -> confirm("an app")
            else -> null
        }
    }

    private fun changed(to: AaScreen, saw: String): Verdict {
        restart()
        return Verdict(to, saw)
    }

    private fun confirm(saw: String): Verdict {
        confirmed = true
        return Verdict(null, saw)
    }

    companion object {
        const val SETTLE_MS = 800L

        /**
         * How long the looks may stay unsure after the MEDIA or PHONE key before the screen is taken as the apps' ([AaScreenWatch.appSent]). With a picture the
         * net knows, the key's app is read in about 1 s (the settle of 0.8 s and three looks); 3 s is three times that, so a slow app that is still drawing
         * does not count, and it is short enough that the map's crop does not stay on an app screen (the 42 s of 22/11/2026).
         */
        const val UNSURE_APPS_MS = 3_000L
        const val MAP_LOOKS = 2
        const val OTHER_LOOKS = 3
    }
}
