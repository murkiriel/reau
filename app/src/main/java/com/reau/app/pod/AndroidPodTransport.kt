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

        /** The services were found: the characteristic's [properties] (see [PodGatt.describeProperties]), the kind of write chosen for it and the descriptors it has. */
        fun onCharacteristic(properties: Int, writeKind: PodWriteKind?, descriptors: List<UUID>) {}
    }

    override var listener: PodTransport.Listener? = null
    var observer: Observer? = null

    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    /** Whether a pod was found by a scan that is recent enough to connect to its device ([PodGatt.FOUND_VALID_MS]): only then does [connect] have somewhere to go. */
    override val hasKnownPod: Boolean get() = PodGatt.foundIsFresh(foundAtMs, clockMs())

    /** Counts the links tried: a callback of an older one is not the current one's and is dropped. */
    @Volatile private var generation = 0
    private var scanCallback: ScanCallback? = null
    private var found: BluetoothDevice? = null
    private var foundAtMs: Long? = null
    private var pendingDevice: BluetoothDevice? = null
    @Volatile private var serverReady = false
    private var foundTold = false
    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var writeKind: PodWriteKind? = null
    private var server: BluetoothGattServer? = null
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

    /** Runs [call] when the permissions are there, and says (once) what stopped it; null when it did not run or a permission was taken in the meantime. */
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
        }
    }

    private fun post(block: () -> Unit) {
        handler.post(block)
    }

    // ---- The scan ----

    override fun startScan() {
        stopScan()
        val scanner = secure("scan") { adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner }
        if (scanner == null) {
            say("scan: Bluetooth is off or not there")
            return
        }
        foundTold = false
        // A pod kept from before filters the scan by its address too (the address only filters: the connection is made with the device a result brings).
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(PodGatt.SERVICE_UUID))
        store.address?.let { filter.setDeviceAddress(it) }
        val filters = listOf(filter.build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) = scanned(result)

            override fun onScanFailed(errorCode: Int) = say("scan: failed, error $errorCode")
        }
        if (secure("scan") { scanner.startScan(filters, settings, callback) } != null) {
            scanCallback = callback
            say("scan: started")
        }
    }

    private fun scanned(result: ScanResult) {
        if (!PodGatt.mayBePod(result.scanRecord?.deviceName)) return
        found = result.device
        foundAtMs = clockMs()
        if (foundTold) return
        foundTold = true
        say("scan: a pod was found")
        post { listener?.onPodFound() }
    }

    override fun stopScan() {
        val callback = scanCallback ?: return
        scanCallback = null
        secure("scan") { adapter?.bluetoothLeScanner?.stopScan(callback) }
    }

    // ---- The connection ----

    override fun connect() {
        stopScan()
        val device = found?.takeIf { PodGatt.foundIsFresh(foundAtMs, clockMs()) }
        if (device == null) {
            say("connect: no pod from a recent scan")
            post { listener?.onDisconnected(PodDropCause.OTHER) }
            return
        }
        release()
        val mine = ++generation
        phoneAsked = false
        ready = false
        // The steps are the ones of [PodGatt.connectSteps], in that order: the pod is a client of the phone as well and ends the link within half a second when the phone has no
        // server with its service. So the server is opened and the service added first, and the connection is made only when the server says the service is there.
        if (!openServer(mine, device)) {
            post { if (mine == generation) refuse("server: the pod's service could not be added") }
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

    override fun disconnect() {
        stopScan()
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
        if (status != BluetoothGatt.GATT_SUCCESS || own == null || kind == null) {
            say("services: the pod's characteristic was not found, or it takes no write")
            lost(g, status)
            return
        }
        characteristic = own
        writeKind = kind
        store.remember(g.device.address)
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

    // ---- Writing and hearing ----

    override fun write(frame: ByteArray): Boolean {
        val g = gatt ?: return false
        val c = characteristic ?: return false
        val kind = writeKind ?: return false
        if (!ready || writing) return false
        writing = true
        val started = secure("write") { writeFrame(g, c, kind, frame) } == true
        if (!started) writing = false
        return started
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

    private fun received(path: PodRxPath, bytes: ByteArray) {
        observer?.onRx(path, bytes)
        listener?.onReceived(bytes)
    }

    // ---- The phone's own server ----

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
            val accepted = c.uuid == PodGatt.CHARACTERISTIC_UUID && !preparedWrite && PodGatt.acceptServerWrite(ready, offset, bytes.size)
            if (responseNeeded) {
                val status = if (accepted) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_WRITE_NOT_PERMITTED
                secure("server") { server?.sendResponse(device, requestId, status, offset, bytes) }
            }
            if (accepted) post { received(PodRxPath.SERVER, bytes) }
        }
    }

    private companion object {
        /** How long an orderly disconnect is waited for before the link is closed anyway. */
        const val CLOSE_WAIT_MS = 1_000L
    }
}
