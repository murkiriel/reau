package com.reau.app.phone

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * [VoiceLink] on [BluetoothHeadset]. It needs BLUETOOTH_CONNECT, which is not asked for here: without it the link is unknown and nothing is started. The profile proxy
 * comes on the main thread; nothing waits for it, and one that comes after [close] is let go at once.
 */
internal class AndroidVoiceLink(context: Context) : VoiceLink, BluetoothProfile.ServiceListener {
    private val allowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter

    // Guarded by this object's lock.
    private var proxy: BluetoothHeadset? = null
    private var started: BluetoothDevice? = null
    private var closed = false

    init {
        if (allowed) runCatching { adapter?.getProfileProxy(context.applicationContext, this, BluetoothProfile.HEADSET) }
    }

    override fun onServiceConnected(profile: Int, service: BluetoothProfile) = synchronized(this) {
        if (closed) letGo(service) else proxy = service as BluetoothHeadset
    }

    override fun onServiceDisconnected(profile: Int) = synchronized(this) { proxy = null }

    @SuppressLint("MissingPermission") // [allowed]
    override fun connected(headset: Headset): Boolean? = runCatching {
        val up = synchronized(this) { proxy } ?: return null
        target(up, headset)?.let { up.isAudioConnected(it) }
    }.getOrNull()

    @SuppressLint("MissingPermission") // [allowed]
    override fun start(headset: Headset): LinkStart {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !allowed) return LinkStart.NO_PERMISSION
        val up = synchronized(this) { proxy } ?: return LinkStart.NOT_READY
        val all = up.connectedDevices
        val device = target(up, headset) ?: return if (all.isEmpty()) LinkStart.NO_HEADSET else LinkStart.SEVERAL
        return when {
            !up.isVoiceRecognitionSupported(device) -> LinkStart.UNSUPPORTED
            all.any { up.isAudioConnected(it) } -> LinkStart.IN_USE
            !up.startVoiceRecognition(device) -> LinkStart.REFUSED
            else -> {
                synchronized(this) { started = device }
                LinkStart.STARTED
            }
        }
    }

    @SuppressLint("MissingPermission") // [allowed]
    override fun stop() {
        val (up, device) = synchronized(this) { (proxy to started).also { started = null } }
        if (up != null && device != null) runCatching { up.stopVoiceRecognition(device) }
    }

    override fun close() = synchronized(this) {
        closed = true
        proxy?.let { letGo(it) }
        proxy = null
    }

    private fun letGo(service: BluetoothProfile) {
        runCatching { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, service) }
    }

    /** The connected headset that is [headset]: the only one, else the one with its address (Android may hide all but the last two bytes). */
    @SuppressLint("MissingPermission") // [allowed]
    private fun target(up: BluetoothHeadset, headset: Headset): BluetoothDevice? {
        val all = up.connectedDevices
        val tail = headset.address?.takeLast(TAIL)?.takeIf { it.length == TAIL }
        return all.singleOrNull() ?: tail?.let { end -> all.singleOrNull { it.address.endsWith(end, ignoreCase = true) } }
    }

    private companion object {
        /** "ab:cd". */
        const val TAIL = 5
    }
}
