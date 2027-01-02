package com.reau.app.pod

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What [AndroidPodTransport] does with Android's Bluetooth is only provable on a phone with a pod (or the bench); what is provable here is that it is built from the decisions of
 * [PodGatt] and not from a copy of them, that it makes the calls the plan lists and none it does not, and that nothing it says carries the pod's address. Read from the source.
 */
class AndroidPodTransportIsWiredTest {
    private val source = File("src/main/java/com/reau/app/pod/AndroidPodTransport.kt").readText()
    private val podSources = File("src/main/java/com/reau/app/pod").listFiles { f -> f.extension == "kt" }!!.associate { it.name to it.readText() }

    private fun has(text: String) = assertTrue("not in the transport: $text", text in source)

    @Test
    fun `the scan is filtered by the pod's service, and the scanner is stopped with the callback it was started with`() {
        has("ScanFilter.Builder().setServiceUuid(ParcelUuid(PodGatt.SERVICE_UUID))")
        has("val filters = listOf(filter.build())")
        has("scanner.startScan(filters, settings, callback)")
        has("stopScan(callback)")
        has("picker.offer(key, result.scanRecord?.deviceName, device, now)")
        assertFalse("nothing that offers the service is thrown away by its name", "mayBePod" in source)
        assertFalse("a name needs the permission to connect: the advertisement's is read", "device.name" in source || ".device.name" in source)
    }

    @Test
    fun `the light scan is the same one with a quarter of the listening and no line for each, and the other is as fast as can be`() {
        has("override fun startScan() = post { doStartScan() }")
        has("override fun startQuietScan() = post { doStartScan(quiet = true) }")
        has("private fun doStartScan(quiet: Boolean = false) {\n        doStopScan()")
        has("val mode = if (quiet) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY")
        has("ScanSettings.Builder().setScanMode(mode).build()")
        has("if (!quiet) say(\"scan: started\")")
        assertEquals("one place asks Android for a scan", 1, Regex("""\.startScan\(""").findAll(source).count())
        assertFalse("the lowest mode listens for half a second in ten with the screen off", "SCAN_MODE_LOW_POWER" in source)
    }

    /** The session tells a pod as gone by a scan that found none, so a scan that could find none is to be known ([PodTransport.scanSees]). */
    @Test
    fun `a scan that Android did not take, or gave up, or whose results it keeps back sees nothing, and none is left out for that`() {
        has("override val scanSees: Boolean get() = scanTaken &&\n        PodGatt.scanSees(Build.VERSION.SDK_INT) { appContext.getSystemService(LocationManager::class.java)?.isLocationEnabled != false }")
        has("@Volatile private var scanTaken = false")
        val start = source.substringAfter("private fun doStartScan(quiet: Boolean = false) {").substringBefore("\n    }\n")
        assertTrue("nothing of the one before", start.indexOf("scanTaken = false") in 0 until start.indexOf("PodGatt.scanBlock("))
        assertEquals("only once it was started", 1, Regex("""scanTaken = true""").findAll(source).count())
        assertTrue(start, "{ scanner.startScan(filters, settings, callback) } != null) {\n            scanCallback = callback\n            blockNote.started()\n            scanTaken = true\n" in start)
        assertFalse("started with the Location off too", "isLocationEnabled" in start || "scanSees" in start)
        has("override fun onScanFailed(errorCode: Int) {\n                val failed = this\n                post { scanFailed(failed, errorCode) }")
        val failed = source.substringAfter("private fun scanFailed(callback: ScanCallback, errorCode: Int) {").substringBefore("\n    }\n")
        val lines = listOf("if (callback === scanCallback) scanTaken = false", "say(\"scan: failed, error \$errorCode\")")
        assertEquals("one that was stopped says nothing of the next, and both are in the log", lines, failed.trim().lines().map { it.trim() })
    }

    @Test
    fun `Bluetooth switched off between the check and the call is a refusal, not a crash`() {
        val secure = source.substringAfter("private fun <T> secure(").substringBefore("private fun post(")
        assertTrue("the scanner throws it with Bluetooth off", "catch (e: IllegalStateException)" in secure)
        assertTrue("a permission taken back", "catch (e: SecurityException)" in secure)
        assertTrue("the call is made inside the try", "return try {\n            call()\n        } catch (e: " in secure)
        val refusals = secure.split("} catch (e: ").drop(1).map { it.substringBefore("\n        }") }
        assertEquals("both are caught", 2, refusals.size)
        for (refusal in refusals) {
            val body = refusal.lines().drop(1).map { it.trim() }.filterNot { it.isEmpty() || it.startsWith("//") }
            assertEquals("a refusal is said and gives null, and nothing else: $body", 2, body.size)
            assertTrue("the refusal is said: $body", body[0].startsWith("say(\""))
            assertEquals("and nothing is given back or thrown again", "null", body[1])
        }
        for (call in listOf("adapter?.bluetoothLeScanner }", "scanner.startScan(filters, settings, callback) }", "adapter?.bluetoothLeScanner?.stopScan(callback) }")) {
            has("secure(\"scan\") { $call")
        }
    }

    @Test
    fun `the connection is LE, with no auto-connect, and asks for no MTU, no bond and no advertising`() {
        has("device.connectGatt(appContext, false, ClientCallback(mine), BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler)")
        for (never in listOf("requestMtu", "createBond", "requestConnectionPriority", "setPreferredPhy", "startAdvertising", "BluetoothLeAdvertiser", "BLUETOOTH_ADVERTISE")) {
            assertFalse("the transport calls $never", never in source.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n"))
        }
    }

    @Test
    fun `the decisions are PodGatt's, each used where it decides`() {
        has("PodGatt.writeKind(it.properties)")
        has("PodGatt.dropCause(status, phoneAsked)")
        has("PodGatt.descriptorsToEnable(descriptors)")
        has("PodGatt.StartGate(clockMs())")
        has("g.ready(clockMs())")
        has("PodGatt.enableValue(characteristic?.properties ?: 0)")
        has("PodGatt.serverAnswerIsSuccess(c.uuid == PodGatt.CHARACTERISTIC_UUID, preparedWrite, offset)")
        has("PodGatt.reachesSession(ready, bytes.size)")
        has("PodGatt.isPodCharacteristic(own.properties)")
        has("handler.postDelayed({ if (mine == generation) checkReady() }, PodGatt.SETTLE_MS)")
        has("handler.postDelayed({ if (mine == generation) checkReady() }, PodGatt.DESCRIPTOR_WAIT_MS)")
        has("if (kind == PodWriteKind.NO_RESPONSE) BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT")
        has("PodPermissions.missing(Build.VERSION.SDK_INT)")
    }

    @Test
    fun `the server and its service come first, and the connection only when the server says the service is there`() {
        val opened = source.indexOf("openGattServer(")
        val added = source.indexOf("opened.addService(service)")
        val answer = source.indexOf("override fun onServiceAdded(")
                assertTrue("$opened $added $answer", opened in 0 until added && added < answer)
        assertEquals("the connection is made in one place...", 1, Regex("""\.connectGatt\(""").findAll(source).count())
        assertEquals("...which is called from one place, the answer of the server", 1, Regex("""startClient\(""").findAll(source).count() - 1)
        has("pendingDevice?.let { pendingDevice = null; startClient(it, mine) }")
        has("if (!PodGatt.serviceAdded(status, service)) {\n            refuse(")
        has("handler.postDelayed({ if (mine == generation && !serverReady) refuse(\"server: the pod's service was not added in time\") }, PodGatt.SERVER_WAIT_MS)")
        has("refuse(\"server: the pod's service could not be added\")")
        assertFalse("no direct connection by address", "getRemoteDevice" in source)
        has("found?.takeIf { PodGatt.foundIsFresh(foundAtMs, clockMs()) }")
        has("override val hasKnownPod: Boolean get() = PodGatt.foundIsFresh(foundAtMs, clockMs())")
    }

    @Test
    fun `the notifications are tried only with the descriptor, and the link never waits for them`() {
        has("if (PodGatt.shouldEnableNotifications(descriptors)) secure(\"notify\") { g.setCharacteristicNotification(own, true) }")
        has("private fun writeNextDescriptor(g: BluetoothGatt)")
        has("override fun onDescriptorWrite(")
        assertTrue("the next descriptor goes whatever the status of the last one", "say(\"notify: a descriptor was written, status ${'$'}{PodGatt.describeStatus(status)}\")\n            writeNextDescriptor(g)" in source)
        has("say(\"notify: a descriptor could not be written, going on\")")
    }

    @Test
    fun `the pod's answers come by the notification and by the local server, both ways into the same listener`() {
        has("received(PodRxPath.NOTIFY, value)")
        has("received(PodRxPath.SERVER, bytes)")
        has("override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray)")
        has("c.value?.let { received(PodRxPath.NOTIFY, it) }")
        has("\n        observer?.onRx(path, bytes)\n        if (PodGatt.reachesSession(ready, bytes.size)) listener?.onReceived(bytes)")
        has("BluetoothGattCharacteristic(PodGatt.CHARACTERISTIC_UUID, PodGatt.SERVER_PROPERTIES, BluetoothGattCharacteristic.PERMISSION_WRITE)")
        has("BluetoothGattService(PodGatt.SERVICE_UUID, BluetoothGattService.SERVICE_TYPE_PRIMARY)")
        has("val status = if (whole) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_WRITE_NOT_PERMITTED")
        has("sendResponse(device, requestId, status, offset, null)")
        has("if (whole && bytes.isNotEmpty()) post { if (!fromAnother(device)) received(PodRxPath.SERVER, bytes) }")
        has("val pod = (gatt?.device ?: tried)?.address\n        val other = PodGatt.fromAnother(writer.address, pod, podWroteAt == generation)\n")
        has("        if (writer.address == pod) podWroteAt = generation\n")
        assertFalse("the answer does not wait for the link to be ready", "acceptServerWrite" in source || "PodGatt.serverAnswerIsSuccess(ready" in source)
    }

    @Test
    fun `Android 13 and the older ones both write, a descriptor and a frame`() {
        has("g.writeCharacteristic(c, frame, type) == BluetoothStatusCodes.SUCCESS")
        has("g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS")
        has("c.value = frame\n            g.writeCharacteristic(c)")
        has("descriptor.value = value\n            g.writeDescriptor(descriptor)")
        assertEquals("both branches test the version", 2, Regex("""Build\.VERSION\.SDK_INT >= Build\.VERSION_CODES\.TIRAMISU""").findAll(source).count())
    }

    @Test
    fun `a missing permission or a refusal of the system ends in a said no, never in a crash`() {
        has("} catch (e: SecurityException) {")
        has("say(\"${'$'}what: the Bluetooth permission is missing\")")
        // Every call that needs the permission goes through secure(), on its own line or on the one before it (the two helpers that write are called through it).
        has("secure(\"write\") { writeFrame(g, c, kind, frame) }")
        has("secure(\"notify\") { writeDescriptor(g, next) }")
        val android = Regex("""\.(startScan|stopScan|discoverServices|setCharacteristicNotification|openGattServer|addService|sendResponse|connectGatt|disconnect|close|readRemoteRssi|getConnectionState)\(""")
        val lines = source.lines()
        val offenders = lines.indices.filter { android.containsMatchIn(lines[it]) && !lines[it].trimStart().startsWith("*") }
            .filter { "secure(" !in lines[it] && "secure(" !in lines[it - 1] }.map { lines[it].trim() }
        assertEquals(offenders.toString(), emptyList<String>(), offenders)
    }

    @Test
    fun `the device the rider left is remembered by the process, and only while no pod is kept`() {
        has("PodGatt.ScanPicker<BluetoothDevice>(PodGatt.LeftDevices.shared)")
        has("override fun podLeft() = post { doPodLeft() }")
        has("private fun doPodLeft() {\n        if (podKept) return\n        val device = tried ?: return\n        picker.left(device.address, clockMs())")
    }

    @Test
    fun `no line says the pod's address`() {
        // What is said goes through say() or the lab's note(); none of them carries an address or a device (the one use of the address is to keep it in the store).
        val said = Regex("""\b(?:say|note)\((.*)\)""").findAll(source).map { it.groupValues[1] }.toList()
        assertTrue("the lines were found: ${said.size}", said.size >= 15)
        for (text in said) assertFalse("a line that may say the address: $text", Regex("""address|\bmac\b|\bdevice\b|getRemote|\.name\b""", RegexOption.IGNORE_CASE).containsMatchIn(text))
        val uses = source.lines().filter { ".address" in it && !it.trimStart().startsWith("*") }.map { it.trim() }
        assertEquals(
            "the address is read eleven times: to filter the scan for the pod kept, as the key of a scan result (never said; one already paired is passed over by it while another is added), to keep the one that proved to be the pod, to send a candidate to the end of the line and to say which is being tried, to leave aside the one the rider switched off at its PIN, to reject a device that is not a pod, and to tell the Pod's own writes from those of another device",
            listOf(
                "store.address?.let { filter.setDeviceAddress(it) }",
                "val key = device.address",
                "if (key in PodPassOver.addresses()) return",
                "store.remember(device.address)",
                "picker.left(device.address, clockMs())",
                "picker.failed(device.address, atPin)",
                "picker.trying(device.address)",
                "picker.reject(g.device.address)",
                "val pod = (gatt?.device ?: tried)?.address",
                "val other = PodGatt.fromAnother(writer.address, pod, podWroteAt == generation)",
                "if (writer.address == pod) podWroteAt = generation",
            ),
            uses,
        )
    }

    @Test
    fun `nothing in the pod's package logs, and the address is read only by the store and the transport`() {
        for ((name, text) in podSources) {
            assertFalse("$name logs through Android", "android.util.Log" in text || "Log.d(" in text || "Log.w(" in text || "Log.i(" in text)
            assertFalse("$name writes to the ride log", "RideDiagnostics" in text || "AaLog" in text)
        }
        val readers = podSources.filter { (_, text) -> Regex("""\baddress\b""").containsMatchIn(text.lines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") || it.trimStart().startsWith("//") }.joinToString("\n")) }.keys.sorted()
        assertEquals("and the deleting of a motorcycle, which only compares it, to let go of Android's association with that Pod", listOf("AndroidPodTransport.kt", "PodCompanionLeave.kt", "PodStore.kt"), readers)
        val usersOfTheStore = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && "PodStore" in it.readText() }.map { it.name }.sorted().toList()
        assertEquals("and the pod mode's sides, which keep the pairing, and the rider's Esquecer o Pod, which drops it (the screen only opens the store), and the app's start, which opens it ahead in the pod mode, and the book of the motorcycles, which tells one Pod from another, and keeps the pairing of each, and forgets the one of a motorcycle deleted", listOf("AndroidPodTransport.kt", "BikeErase.kt", "BikeLink.kt", "BikeLinks.kt", "BikeShelves.kt", "PodFactsFollow.kt", "PodForget.kt", "PodForgetAction.kt", "PodSides.kt", "PodStore.kt", "REauApp.kt"), usersOfTheStore)
    }

    @Test
    fun `the transport is the class PodSession needs, and calls the listener from its handler only`() {
        has("class AndroidPodTransport(")
        has(") : PodTransport {")
        has("private val handler: Handler = Handler(Looper.getMainLooper()),")
        has("private fun post(block: () -> Unit) {\n        handler.post(block)")
        has("listener?.onPodFound()")
    }

    @Test
    fun `every call of the transport is posted to the handler, in order, and what the stack refuses to start comes back by onWritten`() {
        for (call in listOf("startScan", "stopScan", "connect", "disconnect", "askSignal")) has("override fun $call() = post { do${call.replaceFirstChar { it.uppercase() }}() }")
        has("override fun onScanResult(callbackType: Int, result: ScanResult) = post { scanned(result) }")
        has("post { doWrite(copy) }")
        has("            writing = false\n            listener?.onWritten(false)")
        for (field in listOf("found", "foundAtMs", "gatt", "characteristic", "writeKind", "server", "serverReady", "ready", "writing", "generation")) {
            assertTrue("$field is read from another thread: volatile", Regex("""@Volatile private var $field\b""").containsMatchIn(source))
        }
        has("Every other method here runs on the handler's thread only")
    }

    /** With nothing to show nothing is written, and the end of a link that Android does not tell of is found only by asking ([PodQuietLink]). */
    @Test
    fun `the strength of the link is asked of the phone's radio, only of one that is ready, and the answer of another link is nobody's`() {
        val ask = source.substringAfter("private fun doAskSignal() {\n").substringBefore("\n    }\n").lines().map { it.trim() }
        val lines = listOf(
            "val g = gatt?.takeIf { ready } ?: return",
            "if (secure(\"signal\") { g.readRemoteRssi() } == true) return",
            "val manager = appContext.getSystemService(BluetoothManager::class.java)",
            "val gone = secure(\"signal\") { manager?.getConnectionState(g.device, BluetoothProfile.GATT) } == BluetoothProfile.STATE_DISCONNECTED",
            "listener?.onSignal(if (gone) PodSignal.NONE else PodSignal.NOT_ASKED)",
        )
        assertEquals("nothing is written to the pod, and a question not taken counts against the link only when Android has none", lines, ask)
        has("override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {\n            if (current(g)) listener?.onSignal(PodGatt.signal(status))\n        }")
        fun users(word: String) = File("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && word in it.readText() }.map { it.name }.toSortedSet()
        assertEquals("the quiet link alone asks: nothing of it is in the dash mode", setOf("AndroidPodTransport.kt", "PodQuietLink.kt"), users("askSignal()"))
        assertEquals(setOf("AndroidPodTransport.kt"), users("readRemoteRssi"))
        assertEquals(setOf("PodQuietLink.kt", "PodSession.kt"), users("PodQuietLink("))
    }

    @Test
    fun `a frame that updates the pod is never written, whoever asks, and the line does not carry its bytes`() {
        has("if (!PodProtocol.isSendable(frame)) {\n            say(\"write: a frame that is not sent was refused\")\n            return false\n        }")
        assertTrue("the guard comes before anything else in write()", source.indexOf("PodProtocol.isSendable(frame)") < source.indexOf("post { doWrite(copy) }"))
        assertTrue("and before the link is looked at", source.indexOf("PodProtocol.isSendable(frame)") < source.indexOf("if (!writable()) return false"))
        assertEquals("the one place that writes is behind it", 1, Regex("""\.writeCharacteristic\(""").findAll(source).count() - 1)
    }

    @Test
    fun `a device that is not a pod is closed with a clear note and not taken again`() {
        has("picker.reject(g.device.address)")
        has("refuse(\"not a pod: the characteristic takes")
        assertEquals("the pod is kept in one place, when the session says it proved to be it", 1, Regex("""store\.remember\(""").findAll(source).count())
    }

    @Test
    fun `a candidate is kept only by confirmPod and forgotten by podFailed, and a pod already kept is touched by neither`() {
        has("override val podKept: Boolean get() = store.hasPod")
        val confirm = source.substringAfter("override fun confirmPod() {").substringBefore("\n    }")
        assertTrue(confirm, "if (podKept) return" in confirm && "val device = tried ?: return" in confirm && "store.remember(device.address)" in confirm)
        assertFalse("done before it returns: the pairing is kept right after it", "post" in confirm)
        has("override fun podFailed(atPin: Boolean) = post { doPodFailed(atPin) }")
        val failed = source.substringAfter("private fun doPodFailed(atPin: Boolean) {").substringBefore("\n    }")
        assertTrue(failed, failed.indexOf("if (podKept) return") in 0 until failed.indexOf("picker.failed(device.address, atPin)"))
        for (line in listOf("tried = null", "found = null", "foundAtMs = null")) assertTrue(line, line in failed)
        has("override fun newSearch() = post { picker.newSearch() }")
        has("        tried = device\n        picker.trying(device.address)\n")
        has("@Volatile private var tried: BluetoothDevice? = null")
    }
}
