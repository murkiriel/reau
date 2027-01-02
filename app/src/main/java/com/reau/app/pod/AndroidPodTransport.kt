package com.reau.app.pod

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import androidx.core.content.ContextCompat
import java.util.UUID

/**
 * The real [PodTransport]: Android's Bluetooth LE client and, beside it, a GATT server of the phone's own. Everything it does is a call into Android that
 * the rules in [PodGatt] decide: the scan is filtered by the pod's service; the connection is `TRANSPORT_LE` with no auto-connect; after the discovery of the
 * services the notifications are turned on (each descriptor written once, none waited for beyond [PodGatt.DESCRIPTOR_WAIT_MS]) and [PodGatt.SETTLE_MS] of calm
 * pass before [PodTransport.Listener.onConnected]; a frame is written without an answer when the characteristic takes that, else with one; the pod's answers
 * come as notifications or as writes to the local server, and the listener does not know which ([Observer] does). Every callback is brought to one [handler]
 * before it reaches the listener, so the listener is called from one thread only and never from inside one of the calls it made.
 *
 * Threads: the calls of [PodTransport] ([startScan], [stopScan], [connect], [disconnect], [write], [askSignal]) may be made from any thread: each one is posted to [handler] and done there, in the
 * order they were made (so `stopScan` then `connect` is that order), and what a [write] could not start is told by [PodTransport.Listener.onWritten] with false. What [hasKnownPod] reads is
 * written on one thread and read on another, so it is volatile. Every other method here runs on the handler's thread only.
 *
 * Nothing here crashes for want of a permission or a switched-off Bluetooth: [allowed] is checked before each call and a [SecurityException] that
 * comes anyway is caught and said; the call then does nothing. The pod's address is never said: a line says "a pod".
 */
@SuppressLint("MissingPermission") // every call goes through [secure]: the permissions are checked first and a SecurityException is caught
@Suppress("TooManyFunctions") // one small function per call into Android and per callback; splitting them would only scatter the same link
class AndroidPodTransport(
    context: Context,
    private val store: PodStore,
    private val handler: Handler = Handler(Looper.getMainLooper()),
    private val clockMs: () -> Long = SystemClock::elapsedRealtime,
    private val note: (String) -> Unit = {},
) : PodTransport {

    /** What a screen of tests wants to see beyond what [PodSession] needs. */
    interface Observer {
        /** A line of what the transport does (never the pod's address). */
        fun onNote(text: String) {}

        /** The pod said [bytes], reaching the phone [path]. */
        fun onRx(path: PodRxPath, bytes: ByteArray) {}

        /** How many devices that offer the pod's service, other than a pod named as the pod is, a scan has seen (a count, never a name or an address). */
        fun onOthersSeen(count: Int) {}

        /** The services were found: the characteristic's [properties] (see [PodGatt.describeProperties]), the kind of write chosen for it and the descriptors it has. */
        fun onCharacteristic(properties: Int, writeKind: PodWriteKind?, descriptors: List<UUID>) {}
    }

    override var listener: PodTransport.Listener? = null
    var observer: Observer? = null

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    /** Whether a pod was found by a scan that is recent enough to connect to its device ([PodGatt.FOUND_VALID_MS]): only then does [connect] have somewhere to go. */
    override val hasKnownPod: Boolean get() = PodGatt.foundIsFresh(foundAtMs, clockMs())

    /** Whether the phone's Bluetooth is on (no permission asked); a phone with no adapter counts as on, and the scan says it is not there. */
    override val bluetoothOn: Boolean get() = adapter?.isEnabled ?: true

    /** Whether the scan last asked for was started and Android said of no failure since ([ScanCallback.onScanFailed]). */
    @Volatile private var scanTaken = false

    /** With the phone's Location off an older Android takes the scan and keeps the results back ([PodGatt.scanSees]): it is started all the same, since not every phone does. */
    override val scanSees: Boolean get() = scanTaken &&
        PodGatt.scanSees(Build.VERSION.SDK_INT) { appContext.getSystemService(LocationManager::class.java)?.isLocationEnabled != false }

    /** Counts the links tried: a callback of an older one is not the current one's and is dropped. */
    @Volatile private var generation = 0
    private var scanCallback: ScanCallback? = null
    private val blockNote = PodGatt.ScanBlockNote()
    private val picker = PodGatt.ScanPicker<BluetoothDevice>(PodGatt.LeftDevices.shared)
    @Volatile private var found: BluetoothDevice? = null
    @Volatile private var foundAtMs: Long? = null
    private var pendingDevice: BluetoothDevice? = null
    @Volatile private var serverReady = false
    private var foundTold = false

    /** The device last connected to: until it proves to be the pod ([confirmPod]) its address is only here. */
    @Volatile private var tried: BluetoothDevice? = null
    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var characteristic: BluetoothGattCharacteristic? = null
    @Volatile private var writeKind: PodWriteKind? = null
    @Volatile private var server: BluetoothGattServer? = null

    /** The [generation] in which a write of another device was said ([fromAnother]). */
    private var otherSaidAt = -1

    /** The [generation] in which the pod wrote by the address that the link was made with ([fromAnother]). */
    private var podWroteAt = -1
    private var gate: PodGatt.StartGate? = null
    private val descriptorQueue = ArrayDeque<BluetoothGattDescriptor>()
    private var phoneAsked = false
    @Volatile private var ready = false
    @Volatile private var writing = false

    private fun say(text: String) {
        note(text)
        observer?.onNote(text)
    }

    /** Whether the permissions of this Android are granted. */
    private fun allowed(): Boolean = PodPermissions.missing(Build.VERSION.SDK_INT) {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }.isEmpty()

    /** Runs [call] when the permissions are there, and says (once) what stopped it; null when it did not run, or the permission or the Bluetooth went away in the meantime. */
    private fun <T> secure(what: String, call: () -> T): T? {
        if (!allowed()) {
            say("$what: the Bluetooth permission is missing")
            return null
        }
        return try {
            call()
        } catch (e: SecurityException) {
            say("$what: the system refused (${e.javaClass.simpleName})")
            null
        } catch (e: IllegalStateException) {
            // Bluetooth switched off between the check and the call (the scanner throws this): as a refusal, and the next try finds it off.
            say("$what: Bluetooth went off meanwhile (${e.javaClass.simpleName})")
            null
        }
    }

    private fun post(block: () -> Unit) {
        handler.post(block)
    }

    // ---- The scan ----

    override fun startScan() = post { doStartScan() }

    override fun startQuietScan() = post { doStartScan(quiet = true) }

    private fun doStartScan(quiet: Boolean = false) {
        doStopScan()
        scanTaken = false
        picker.newWindow()
        // The permission and the Bluetooth are two causes, told apart and once each: the scan comes again every 30 s with the same trouble.
        val block = PodGatt.scanBlock(allowed(), adapter?.isEnabled == true)
        if (block != null) {
            blockNote.line(block)?.let(::say)
            return
        }
        val scanner = secure("scan") { adapter?.bluetoothLeScanner }
        if (scanner == null) {
            blockNote.line(PodGatt.ScanBlock.BLUETOOTH)?.let(::say)
            return
        }
        foundTold = false
        // A pod kept from before filters the scan by its address too (the address only filters: the connection is made with the device a result brings).
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(PodGatt.SERVICE_UUID))
        store.address?.let { filter.setDeviceAddress(it) }
        val filters = listOf(filter.build())
        // The light scan listens a quarter of the time, with the screen on or off. The lowest mode is half a second in ten with the screen off: three moments in the 30 s a pod calls for, too few to count on.
        val mode = if (quiet) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY
        val settings = ScanSettings.Builder().setScanMode(mode).build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = post { scanned(result) }

            override fun onScanFailed(errorCode: Int) {
                val failed = this
                post { scanFailed(failed, errorCode) }
            }
        }
        if (secure("scan") { scanner.startScan(filters, settings, callback) } != null) {
            scanCallback = callback
            blockNote.started()
            scanTaken = true
            // The light one comes again every 30 s for as long as the pod is away: the session says when it begins and what it finds.
            if (!quiet) say("scan: started")
        }
    }

    /** Android gave the scan up. One that was stopped already says nothing of the one after it. */
    private fun scanFailed(callback: ScanCallback, errorCode: Int) {
        if (callback === scanCallback) scanTaken = false
        say("scan: failed, error $errorCode")
    }

    /** A result of the scan: a device named as the pod is wins at once; any other that offers the service is taken only if no such pod shows in [PodGatt.OTHERS_GRACE_MS]. */
    private fun scanned(result: ScanResult) {
        val now = clockMs()
        val device = result.device
        val key = device.address
        if (key in PodPassOver.addresses()) return
        val firstOther = picker.offer(key, result.scanRecord?.deviceName, device, now)
        observer?.onOthersSeen(picker.othersSeen)
        if (firstOther) handler.postDelayed({ settle(clockMs()) }, PodGatt.OTHERS_GRACE_MS)
        settle(now)
        if (picker.chosen(now)?.key == key) foundAtMs = now
    }

    /** Takes what the picker has chosen, once per scan, and tells the listener. */
    private fun settle(now: Long) {
        val pick = picker.chosen(now) ?: return
        if (foundAtMs == null || found !== pick.device) {
            found = pick.device
            foundAtMs = now
        }
        if (foundTold) return
        foundTold = true
        say("scan: a pod was found")
        listener?.onPodFound()
    }

    override fun stopScan() = post { doStopScan() }

    private fun doStopScan() {
        val callback = scanCallback ?: return
        scanCallback = null
        secure("scan") { adapter?.bluetoothLeScanner?.stopScan(callback) }
    }

    // ---- The candidate ----

    override val podKept: Boolean get() = store.hasPod

    override fun newSearch() = post { picker.newSearch() }

    override fun confirmPod() {
        if (podKept) return
        val device = tried ?: return
        store.remember(device.address)
        say("the pod took the PIN: it is the pod kept from now on")
    }

    override fun podFailed(atPin: Boolean) = post { doPodFailed(atPin) }

    override fun podLeft() = post { doPodLeft() }

    private fun doPodLeft() {
        if (podKept) return
        val device = tried ?: return
        picker.left(device.address, clockMs())
        say("candidate: left at its PIN screen; for a while, named as a pod it waits its turn, not named as one it is not taken")
    }

    private fun doPodFailed(atPin: Boolean) {
        if (podKept) return
        val device = tried ?: return
        picker.failed(device.address, atPin)
        tried = null
        found = null
        foundAtMs = null
        say(if (atPin) "candidate: its PIN failed, the search goes on without it" else "candidate: its link failed, the search goes on, the others first")
    }

    // ---- The connection ----

    override fun connect() = post { doConnect() }

    private fun doConnect() {
        doStopScan()
        val device = found?.takeIf { PodGatt.foundIsFresh(foundAtMs, clockMs()) }
        if (device == null) {
            say("connect: no pod from a recent scan")
            listener?.onDisconnected(PodDropCause.OTHER)
            return
        }
        release()
        tried = device
        picker.trying(device.address)
        val mine = ++generation
        phoneAsked = false
        ready = false
        // The steps are the ones of [PodGatt.connectSteps], in that order: the pod is a client of the phone as well and ends the link within half a second when the phone has no
        // server with its service. So the server is opened and the service added first, and the connection is made only when the server says the service is there.
        if (!openServer(mine, device)) {
            refuse("server: the pod's service could not be added")
            return
        }
        handler.postDelayed({ if (mine == generation && !serverReady) refuse("server: the pod's service was not added in time") }, PodGatt.SERVER_WAIT_MS)
    }

    /** The last step of a connection: the device of the scan result, over LE, with no auto-connect. Only [serviceAdded] calls it. */
    private fun startClient(device: BluetoothDevice, mine: Int) {
        val opened = secure("connect") {
            device.connectGatt(appContext, false, ClientCallback(mine), BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler)
        }
        if (opened == null) {
            refuse("connect: the system did not start the connection")
            return
        }
        if (gatt == null) gatt = opened
        say("connect: asked")
    }

    /** A connection that cannot be made: said, everything closed, and the listener told it did not come up. */
    private fun refuse(why: String) {
        say(why)
        release()
        listener?.onDisconnected(PodDropCause.OTHER)
    }

    override fun disconnect() = post { doDisconnect() }

    private fun doDisconnect() {
        doStopScan()
        val mine = generation
        val g = gatt
        if (g == null) {
            release()
            return
        }
        phoneAsked = true
        ready = false
        say("disconnect: asked")
        if (secure("disconnect") { g.disconnect() } == null) {
            release()
            return
        }
        // The stack says when the link is over; if it never does, the link is closed here.
        handler.postDelayed({ if (mine == generation && gatt === g) release() }, CLOSE_WAIT_MS)
    }

    /** Closes the link and the local server, at once; nothing is told to the listener. */
    private fun release() {
        generation++
        ready = false
        serverReady = false
        pendingDevice = null
        writing = false
        gate = null
        descriptorQueue.clear()
        characteristic = null
        writeKind = null
        val g = gatt
        gatt = null
        if (g != null) secure("close") { g.close() }
        closeServer()
    }

    private fun closeServer() {
        val s = server ?: return
        server = null
        secure("server") { s.close() }
    }

    /** The callbacks of one connection ([mine]); a callback of another one is dropped. */
    private inner class ClientCallback(private val mine: Int) : BluetoothGattCallback() {
        /** Whether [g] is the link of this connection (the first callback may come before the caller has stored it, so it is stored here). */
        private fun current(g: BluetoothGatt): Boolean {
            if (mine != generation) return false
            if (gatt == null) gatt = g
            return g === gatt
        }

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (!current(g)) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                say("link: up, looking for the services")
                if (secure("discover") { g.discoverServices() } != true) lost(g, status)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                lost(g, status)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (!current(g)) return
            servicesFound(g, status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (!current(g)) return
            say("notify: a descriptor was written, status ${PodGatt.describeStatus(status)}")
            writeNextDescriptor(g)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (!current(g)) return
            writing = false
            listener?.onWritten(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("The framework calls it below Android 13; the three-argument form below is the one of 13 and later")
        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (current(g)) c.value?.let { received(PodRxPath.NOTIFY, it) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (current(g)) received(PodRxPath.NOTIFY, value)
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            if (current(g)) listener?.onSignal(PodGatt.signal(status))
        }
    }

    /** The link ended (or never came up): [status] is the stack's. */
    private fun lost(g: BluetoothGatt, status: Int) {
        val cause = PodGatt.dropCause(status, phoneAsked)
        say("link: over, status ${PodGatt.describeStatus(status)}, $cause")
        if (gatt === g) release() else secure("close") { g.close() }
        listener?.onDisconnected(cause)
    }

    private fun servicesFound(g: BluetoothGatt, status: Int) {
        val own = g.getService(PodGatt.SERVICE_UUID)?.getCharacteristic(PodGatt.CHARACTERISTIC_UUID)
        val kind = own?.let { PodGatt.writeKind(it.properties) }
        if (status != BluetoothGatt.GATT_SUCCESS || own == null) {
            say("services: the pod's characteristic was not found")
            lost(g, status)
            return
        }
        if (kind == null || !PodGatt.isPodCharacteristic(own.properties)) {
            // A device that offers the service and not this characteristic, or a characteristic that takes no write without an answer, is not a pod: the link is closed and it is not tried again.
            picker.reject(g.device.address)
            found = null
            foundAtMs = null
            refuse("not a pod: the characteristic takes ${PodGatt.describeProperties(own.properties)}, and a pod's takes a write without an answer")
            return
        }
        characteristic = own
        writeKind = kind
        val descriptors = own.descriptors.map { it.uuid }
        say("services: found; the characteristic takes ${PodGatt.describeProperties(own.properties)}, write $kind")
        observer?.onCharacteristic(own.properties, kind, descriptors)
        gate = PodGatt.StartGate(clockMs())
        // Notifications are tried only when the characteristic has the descriptor that turns them on, and the link never waits for them: the pod's answers come to the local server.
        if (PodGatt.shouldEnableNotifications(descriptors)) secure("notify") { g.setCharacteristicNotification(own, true) }
        descriptorQueue.clear()
        for (uuid in PodGatt.descriptorsToEnable(descriptors)) own.getDescriptor(uuid)?.let { descriptorQueue.addLast(it) }
        val mine = generation
        handler.postDelayed({ if (mine == generation) checkReady() }, PodGatt.SETTLE_MS)
        handler.postDelayed({ if (mine == generation) checkReady() }, PodGatt.DESCRIPTOR_WAIT_MS)
        writeNextDescriptor(g)
    }

    /** Writes the next descriptor of the queue, or marks them all done; a descriptor the stack refuses to start counts as written. */
    private fun writeNextDescriptor(g: BluetoothGatt) {
        while (true) {
            val next = descriptorQueue.removeFirstOrNull()
            if (next == null) {
                gate?.descriptorsDone = true
                checkReady()
                return
            }
            if (secure("notify") { writeDescriptor(g, next) } == true) return
            say("notify: a descriptor could not be written, going on")
        }
    }

    @Suppress("DEPRECATION") // below Android 13 the value is set on the descriptor and the one-argument write is the only one
    private fun writeDescriptor(g: BluetoothGatt, descriptor: BluetoothGattDescriptor): Boolean {
        val value = PodGatt.enableValue(characteristic?.properties ?: 0)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = value
            g.writeDescriptor(descriptor)
        }
    }

    /** Tells the listener the link is up once the gate says so (the calm has passed and the descriptors are done, or waited for long enough). */
    private fun checkReady() {
        val g = gate ?: return
        if (ready || !g.ready(clockMs())) return
        ready = true
        say("link: ready")
        listener?.onConnected()
    }

    // ---- The link with nothing to show on it ----

    override fun askSignal() = post { doAskSignal() }

    /**
     * The strength itself is of no use: what counts is that the radio has one. With no link here there is nothing to ask of, and no answer comes. A question Android did not take says nothing of the link, unless Android has no
     * such connection either.
     */
    private fun doAskSignal() {
        val g = gatt?.takeIf { ready } ?: return
        if (secure("signal") { g.readRemoteRssi() } == true) return
        val manager = appContext.getSystemService(BluetoothManager::class.java)
        val gone = secure("signal") { manager?.getConnectionState(g.device, BluetoothProfile.GATT) } == BluetoothProfile.STATE_DISCONNECTED
        listener?.onSignal(if (gone) PodSignal.NONE else PodSignal.NOT_ASKED)
    }

    // ---- Writing and hearing ----

    /**
     * Starts writing [frame]. A frame that [PodProtocol.isSendable] refuses (the opcodes 02 and 04 to 0A belong to the channel that updates the pod's software) is never written, whoever asks: false,
     * said without its bytes. Otherwise it is posted to the handler and false only when there is no link, it is not ready or a write is not over; what the stack then refuses to start comes back as
     * [PodTransport.Listener.onWritten] with false.
     */
    override fun write(frame: ByteArray): Boolean {
        if (!PodProtocol.isSendable(frame)) {
            say("write: a frame that is not sent was refused")
            return false
        }
        if (!writable()) return false
        writing = true
        val copy = frame.copyOf()
        post { doWrite(copy) }
        return true
    }

    /** Whether there is a link to write on: ready, with its characteristic and the kind of write, and no write in flight. */
    private fun writable(): Boolean = ready && !writing && gatt != null && characteristic != null && writeKind != null

    private fun doWrite(frame: ByteArray) {
        val g = gatt
        val c = characteristic
        val kind = writeKind
        val started = g != null && c != null && kind != null && secure("write") { writeFrame(g, c, kind, frame) } == true
        if (!started) {
            writing = false
            listener?.onWritten(false)
        }
    }

    @Suppress("DEPRECATION") // below Android 13 the value is set on the characteristic and the one-argument write is the only one
    private fun writeFrame(g: BluetoothGatt, c: BluetoothGattCharacteristic, kind: PodWriteKind, frame: ByteArray): Boolean {
        val type = if (kind == PodWriteKind.NO_RESPONSE) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, frame, type) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = type
            c.value = frame
            g.writeCharacteristic(c)
        }
    }

    /** What the pod said: the observer of the lab always sees it; the session only while the link is ready (what comes before is not an answer to a frame of its). */
    private fun received(path: PodRxPath, bytes: ByteArray) {
        observer?.onRx(path, bytes)
        if (PodGatt.reachesSession(ready, bytes.size)) listener?.onReceived(bytes)
    }

    // ---- The phone's own server ----

    /** A write of a device that is not the pod ([PodGatt.fromAnother]); said once for each link, with no address. */
    private fun fromAnother(writer: BluetoothDevice): Boolean {
        val pod = (gatt?.device ?: tried)?.address
        val other = PodGatt.fromAnother(writer.address, pod, podWroteAt == generation)
        if (writer.address == pod) podWroteAt = generation
        if (other && otherSaidAt != generation) {
            otherSaidAt = generation
            say("server: a write that is not the Pod's was left out")
        }
        return other
    }

    /** Opens the server and starts adding the pod's service to it; false when that could not even be started. The answer is [ServerCallback.onServiceAdded]. */
    private fun openServer(mine: Int, device: BluetoothDevice): Boolean {
        val manager = appContext.getSystemService(BluetoothManager::class.java)
        val opened = secure("server") { manager?.openGattServer(appContext, ServerCallback(mine)) } ?: return false
        val own = BluetoothGattCharacteristic(PodGatt.CHARACTERISTIC_UUID, PodGatt.SERVER_PROPERTIES, BluetoothGattCharacteristic.PERMISSION_WRITE)
        val service = BluetoothGattService(PodGatt.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(own) }
        server = opened
        pendingDevice = device
        val started = secure("server") { opened.addService(service) } == true
        if (started) say("server: open, adding the pod's service")
        return started
    }

    /** What the server said of adding the pod's service: the connection goes on only if it is there. */
    private fun serviceAdded(mine: Int, status: Int, service: UUID?) {
        if (mine != generation) return
        if (!PodGatt.serviceAdded(status, service)) {
            refuse("server: the pod's service was not added, status ${PodGatt.describeStatus(status)}")
            return
        }
        serverReady = true
        say("server: the pod's service is there")
        pendingDevice?.let { pendingDevice = null; startClient(it, mine) }
    }

    private inner class ServerCallback(private val mine: Int) : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            val id = service?.uuid
            post { serviceAdded(mine, status, id) }
        }

        @Suppress("LongParameterList") // the signature of Android's callback
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, c: BluetoothGattCharacteristic, preparedWrite: Boolean,
            responseNeeded: Boolean, offset: Int, value: ByteArray?,
        ) {
            val bytes = value ?: ByteArray(0)
            // Every whole write to the pod's characteristic is answered with success, ready or not (a pod that gets no answer ends the link); only what is delivered depends on the link.
            val whole = PodGatt.serverAnswerIsSuccess(c.uuid == PodGatt.CHARACTERISTIC_UUID, preparedWrite, offset)
            if (responseNeeded) {
                val status = if (whole) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                secure("server") { server?.sendResponse(device, requestId, status, offset, null) }
            }
            if (whole && bytes.isNotEmpty()) post { if (!fromAnother(device)) received(PodRxPath.SERVER, bytes) }
        }
    }

    private companion object {
        /** How long an orderly disconnect is waited for before the link is closed anyway. */
        const val CLOSE_WAIT_MS = 1_000L
    }
}
