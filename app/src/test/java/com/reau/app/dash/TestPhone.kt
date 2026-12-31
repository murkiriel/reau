package com.reau.app.dash

import android.content.Context as RealContext
import android.net.ConnectivityManager.NetworkCallback
import android.net.wifi.ScanResult
import android.net.wifi.SupplicantState
import com.fake.app.service.FrontNow
import com.reau.app.service.DashLink
import com.reau.app.service.ProjectionController
import com.reau.app.service.ProjectionEvent
import com.reau.app.service.WifiDashLinkUp
import com.reau.app.service.WifiRadio
import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import standin.app.KeyguardManager
import standin.content.Context
import standin.net.ConnectivityManager
import standin.net.Network
import standin.net.NetworkRequest
import standin.net.wifi.WifiInfo
import standin.net.wifi.WifiManager
import standin.net.wifi.WifiNetworkSpecifier
import standin.os.Build
import standin.os.PowerManager
import standin.os.SystemClock

/** What the phone remembers of the dash; as it is: a dash that REau joined before, at [TestPhone.HERE], on a phone whose joins are heard. */
internal class TestMemory(
    override var joinedSsid: String = TestPhone.DASH,
    override var joinsHeard: Boolean = true,
    override var joinedPoints: List<Int> = listOfNotNull(NetNotes.apFingerprint(TestPhone.HERE)),
    override var windowLeft: Boolean = false,
) : JoinMemory {
    override val joinedSsids: List<String> get() = listOf(joinedSsid)

    companion object {
        /** A phone that never joined a dash. */
        fun empty() = TestMemory(joinedSsid = "", joinsHeard = false, joinedPoints = emptyList())
    }
}

/** The time of a [TestPhone], moved by [pass] alone: what falls due runs there, on the test's own thread and in its order. */
@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
internal class TestTime : CoroutineDispatcher(), Delay {
    private class Due(val atMs: Long, val turn: Int, val run: () -> Unit)

    private val due = PriorityQueue(compareBy(Due::atMs, Due::turn))
    private var turns = 0

    /** Not from zero, which in the app means never. */
    var nowMs = 10_000_000L
        private set

    fun after(ms: Long, run: () -> Unit): DisposableHandle {
        val mine = Due(nowMs + ms.coerceAtLeast(0), turns++, run)
        due += mine
        return DisposableHandle { due -= mine }
    }

    fun pass(ms: Long) {
        val until = nowMs + ms
        while (true) {
            val next = due.peek()?.takeIf { it.atMs <= until } ?: break
            due -= next
            nowMs = next.atMs
            next.run()
        }
        nowMs = until
    }

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        after(0) { block.run() }
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val mine = after(timeMillis) { with(continuation) { resumeUndispatched(Unit) } }
        continuation.invokeOnCancellation { mine.dispose() }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext) = after(timeMillis) { block.run() }
}

/**
 * A phone with Android [sdk] and [manager] on it, for a test that runs [com.reau.app.OnAPhone]: what is on the air, what the rider does, and what REau asks of Android. Android here [scans] by itself
 * every ten seconds with the phone unlocked, and lets a request run out; whatever else becomes of a request is for the test to say.
 */
internal class TestPhone(sdk: Int = 30, val memory: TestMemory = TestMemory(), var scans: Boolean = true) : ConnectivityManager.Phone, WifiManager.Phone {
    companion object {
        const val DASH = "RE_TEST_000001"
        const val HERE = "one address"
        const val THERE = "another address"
        private const val NEIGHBOUR = "NEIGHBOUR"
        private const val NEXT_DOOR = "the address next door"
        const val SCAN_MS = 3_000L
        const val JOIN_MS = 3_000L
    }

    val time = TestTime()

    init {
        Build.VERSION.SDK_INT = sdk
        SystemClock.now = time::nowMs
    }

    // ── What is on the air, and what the rider does ──

    /** The address of the dash that is on; null: it is off. */
    var dash: String? = HERE

    /** The phone's location: with it off Android gives no list and takes no scan. */
    var location = true
        set(value) {
            field = value
            seen = emptyList()
        }

    /** Android takes the scans that REau asks for; it refuses the fifth in two minutes. */
    var takesScans = true

    override var radio = true

    /** The screen is off, or the phone locked: one and the same here. */
    var locked = false

    // ── What REau does ──

    /** A request for the dash's network. [address]: the access point it names, if any. */
    class Ask(val address: String?, val timeoutMs: Int, val atMs: Long, val callback: NetworkCallback) {
        /** It has not been answered, let go or run out. */
        var out = true
    }

    val asks = ArrayList<Ask>()
    val asked: Ask? get() = asks.lastOrNull()?.takeIf { it.out }

    /** When REau asked for each scan. */
    val scansAsked = ArrayList<Long>()

    /** Each time that the rider was told to tap Connect, or no longer to; what he is told now, and the dash he is told is away. */
    val tells = ArrayList<Boolean>()
    val toldToTap get() = tells.lastOrNull() == true
    var toldAway: String? = null

    /** How many times the projection was told to look now. */
    var sightings = 0

    // ── Android ──

    private var seen = emptyList<ScanResult>()
    private val watchers = ArrayList<NetworkCallback>()
    private var networks = 0
    override var joined: Pair<Network, WifiInfo>? = null
        private set
    override var connection = WifiInfo(SupplicantState.DISCONNECTED)
        private set
    override val list: List<ScanResult> get() = if (radio) seen else emptyList()

    override fun scanAsked(): Boolean {
        scansAsked += time.nowMs
        val taken = takesScans && radio && location
        if (taken) time.after(SCAN_MS, ::scan)
        return taken
    }

    /** The list is of this moment. */
    fun scan() {
        if (location) seen = listOfNotNull(NEIGHBOUR to NEXT_DOOR, dash?.let { DASH to it }).map { (name, address) -> sighting(name, address) }
    }

    @Suppress("DEPRECATION") // where the app reads the name
    private fun sighting(name: String, address: String) = ScanResult().apply {
        SSID = name
        BSSID = address
        level = -50
        timestamp = time.nowMs * 1_000
    }

    override fun asked(request: NetworkRequest, callback: NetworkCallback, timeoutMs: Int) {
        val ask = Ask((request.specifier as WifiNetworkSpecifier).address, timeoutMs, time.nowMs, callback)
        asks += ask
        time.after(timeoutMs.toLong()) { if (ask.out) end(ask) }
    }

    override fun watched(callback: NetworkCallback) {
        watchers += callback
        joined?.let { (network, _) -> callback.onAvailable(network.real()) }
    }

    override fun letGo(callback: NetworkCallback) {
        watchers -= callback
        asks.filter { it.callback === callback }.forEach { it.out = false }
    }

    private fun end(ask: Ask) {
        ask.out = false
        ask.callback.onUnavailable()
    }

    /** Android ends the request out with no network: the rider closed its window, or the dash refused the phone. */
    fun refuses() = end(asked!!)

    /** The phone's Wi-Fi goes off, which ends the request that is out, or comes on again: Android tells the app of it. */
    fun switchesWifi(on: Boolean) {
        radio = on
        asked?.takeIf { !on }?.let(::end)
        WifiRadio.heard(on)
    }

    /** The phone begins to join the Wi-Fi [name] at [address], as it does by itself and as the rider's tap on Connect makes it. */
    fun beginsToJoin(name: String = DASH, address: String = dash!!) {
        connection = WifiInfo(SupplicantState.ASSOCIATING, "\"$name\"", address)
        JoinTries.shared.state("ASSOCIATING")
    }

    fun isJoined(name: String = DASH, address: String = dash!!): Network {
        connection = WifiInfo(SupplicantState.COMPLETED, "\"$name\"", address)
        JoinTries.shared.state("COMPLETED")
        return Network(++networks).also { joined = it to connection }
    }

    /** The phone joins the Wi-Fi next door, as it does when the dash's is not there. */
    fun goesToAnotherWifi() {
        beginsToJoin(NEIGHBOUR, NEXT_DOOR)
        pass(JOIN_MS)
        isJoined(NEIGHBOUR, NEXT_DOOR)
    }

    fun isJoinedToNone() {
        connection = WifiInfo(SupplicantState.DISCONNECTED)
        JoinTries.shared.state("DISCONNECTED")
        joined = null
    }

    /** The request out gets the dash's network. */
    fun connects() {
        val ask = asked!!
        beginsToJoin()
        pass(JOIN_MS)
        val network = isJoined()
        ask.out = false
        watchers += ask.callback
        ask.callback.onAvailable(network.real())
    }

    /** The dash's network goes, as when the ignition is switched off. */
    fun loses() {
        val (network, _) = joined!!
        isJoinedToNone()
        watchers.toList().forEach { it.onLost(network.real()) }
    }

    private fun Network.real() = (this as Any) as android.net.Network

    private val context = Context(
        mapOf(
            RealContext.CONNECTIVITY_SERVICE to ConnectivityManager(this),
            RealContext.WIFI_SERVICE to WifiManager(this),
            RealContext.POWER_SERVICE to PowerManager { !locked },
            RealContext.KEYGUARD_SERVICE to KeyguardManager { locked },
        ),
    )

    // ── REau ──

    private val scope = CoroutineScope(time)
    val manager = DashWifiManager((context as Any) as RealContext, scope, memory).apply {
        onWindowMayBeUp = { tells += it }
        onDashAway = { toldAway = it }
    }
    val state get() = manager.state.value

    init {
        DashSighting.listener = { sightings++ }
        lookAround()
    }

    private fun lookAround() {
        if (scans && !locked) scan()
        time.after(10_000, ::lookAround)
    }

    fun pass(ms: Long) = time.pass(ms)

    /** The time passes until [due], or for five minutes: what never comes is for the test to find. */
    fun passUntil(due: () -> Boolean) {
        val late = time.nowMs + 5 * 60_000
        while (!due() && time.nowMs < late) pass(1_000)
    }

    fun connect() = manager.connect(DASH, "password")

    /** REau's screen is in front, or no longer. */
    fun reauInFront(now: Boolean) = if (now) FrontNow.watch.resumed(this) else FrontNow.watch.paused(this)

    /** The dash had connected by a request, and now its network is lost: what follows is a reconnection. */
    fun hadConnected() {
        connect()
        connects()
        pass(10_000)
        loses()
    }

    /** The same, but the phone had joined the dash by itself: Android asks the rider at each request, as REau never had its address approved. */
    fun hadJoinedByItself() {
        beginsToJoin()
        isJoined()
        connect()
        pass(10_000)
        loses()
    }

    // ── The projection's side ──

    private val pairing = object : WifiDashLinkUp.Pairing {
        override val ssid = DASH
        override val ssidPrefix = "RE_"
        override val password = "password"
        override val joinedSsid get() = memory.joinedSsid

        override fun remember(ssid: String) = Unit

        override fun seenInScan(wanted: String, isPrefix: Boolean) = manager.seenInLastScan(wanted, isPrefix)
    }

    /** Wired to [manager] as the projection's own is. */
    val link = WifiDashLinkUp(scope, manager.state, { manager.network }, manager::connect, manager::disconnect, pairing, { radio }).apply {
        joining = WifiDashLinkUp.Joining({ manager.reconnectUnderWay() }, worthWaiting = { manager.worthWaiting() }, tapPending = { manager.tapPending() })
    }

    /** Why each start of the projection's failed. */
    val failures = ArrayList<String>()

    /** The projection tries the dash. */
    fun start() {
        link.start({ _, _ -> }, { failures += it })
        pass(0)
    }
}

/** The projection on [phone], with nothing but its dash: there is no Android Auto nor any picture. What it is told reaches it [lateMs] later, as it has a thread of its own. */
internal class TestProjection(private val phone: TestPhone, private val lateMs: Long = 0L) : ProjectionController.Ports {
    private val controller = ProjectionController(this, clock = phone.time::nowMs)
    val phase get() = controller.state.phase
    val dash get() = controller.state.dash

    init {
        DashSighting.listener = { tell(ProjectionEvent.DashSighted) }
        phone.manager.onNetworkAvailable = phone.link::bikeNetworkAvailable
        phone.link.onBikeNetwork { tell(ProjectionEvent.BikeNetworkAvailable) }
        val radio: (Boolean) -> Unit = { tell(ProjectionEvent.WifiRadio(it)) }
        WifiRadio.listener = radio
        phone.link.onWifiRadio(radio)
        controller.submit(ProjectionEvent.Start)
    }

    private fun tell(event: ProjectionEvent) {
        phone.time.after(lateMs) { controller.submit(event) }
    }

    /** The ignition is switched off: the session is lost with the dash's network. */
    fun losesTheDash() {
        phone.dash = null
        phone.loses()
        tell(ProjectionEvent.DashChanged(DashLink.DROPPED))
    }

    override fun prepare(): String? = null

    override fun startDash() = phone.link.start(
        { _, _ -> tell(ProjectionEvent.DashChanged(DashLink.READY)) }, { tell(ProjectionEvent.DashChanged(DashLink.DROPPED)) },
    )

    override fun stopDash() = phone.link.stop()

    override fun dashTapPending() = phone.link.tapPending

    override fun schedule(delayMs: Long, action: () -> Unit): () -> Unit = phone.time.after(delayMs, action)::dispose

    override fun release() = Unit

    override fun startAndroidAuto() = Unit

    override fun stopAndroidAuto() = Unit

    override fun startVideo() = Unit

    override fun stopVideo() = Unit
}
