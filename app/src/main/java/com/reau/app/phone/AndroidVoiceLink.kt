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
import androidx.core.content.edit

/**
 * [VoiceLink] on [BluetoothHeadset]. It needs BLUETOOTH_CONNECT, which is not asked for here: without it the link is unknown and nothing is started. The profile proxy
 * comes on the main thread; nothing waits for it, and one that comes after [close] is let go at once.
 *
 * Android does not end a voice recognition when its app's process dies: the headset would stay on its call link, without music, until it went away. So one that is on is
 * noted on disk, and the next process ends it ([endLeftover]). Android ends a recognition by the headset, whoever asked, so of two listenings only the last one to start it may
 * end it ([RecognitionOwner]).
 */
internal class AndroidVoiceLink(context: Context) : VoiceLink, BluetoothProfile.ServiceListener {
    private val allowed = permitted(context)
    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val note = note(context)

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
            !owner.start(this, { begin(up, device) }, { note.edit { remove(ON) } }) -> LinkStart.REFUSED
            else -> {
                synchronized(this) { started = device }
                LinkStart.STARTED
            }
        }
    }

    @SuppressLint("MissingPermission") // [allowed]
    private fun begin(up: BluetoothHeadset, device: BluetoothDevice): Boolean {
        // On disk before the recognition is on: a process killed right after still leaves the note.
        note.edit(commit = true) { putBoolean(ON, true) }
        startedHere = true
        return up.startVoiceRecognition(device)
    }

    @SuppressLint("MissingPermission") // [allowed]
    override fun stop() {
        val (up, device) = synchronized(this) { (proxy to started).also { started = null } }
        if (up == null || device == null) return
        owner.stop(this) {
            runCatching { up.stopVoiceRecognition(device) }
            note.edit { remove(ON) }
        }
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

    companion object {
        /** "ab:cd". */
        private const val TAIL = 5
        private const val ON = "on"

        /** One for the process. */
        private val owner = RecognitionOwner()

        /** This process has started a voice recognition of its own. */
        @Volatile private var startedHere = false

        private fun permitted(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

        private fun note(context: Context) = context.getSharedPreferences("voice_link", Context.MODE_PRIVATE)

        /** Ends the voice recognition that a process of REau's left on when it died, if one did. Only before this process starts its own; nothing waits for it. */
        @SuppressLint("MissingPermission") // [permitted]
        fun endLeftover(context: Context) {
            val note = note(context)
            if (!note.contains(ON) || !permitted(context)) return
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            val ending = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, service: BluetoothProfile) {
                    // Android ignores it on a headset with none on.
                    // A profile slow to come must not end what this process has started since.
                    if (!startedHere) {
                        runCatching { service.connectedDevices.forEach { (service as BluetoothHeadset).stopVoiceRecognition(it) } }
                        note.edit { remove(ON) }
                    }
                    runCatching { adapter.closeProfileProxy(profile, service) }
                }

                override fun onServiceDisconnected(profile: Int) = Unit
            }
            adapter.getProfileProxy(context.applicationContext, ending, BluetoothProfile.HEADSET)
        }
    }
}

/** Whose voice recognition is on. Its lock is held over Android's start and stop, so that neither falls between the other's check and its call. */
internal class RecognitionOwner {
    private var owner: Any? = null

    /** Runs [start] for [by], who then owns what is on. [nothingOn] when it failed and nobody owns one. */
    @Synchronized
    fun start(by: Any, start: () -> Boolean, nothingOn: () -> Unit): Boolean = start().also {
        if (it) owner = by else if (owner == null) nothingOn()
    }

    /** Runs [stop] only for the one who owns what is on. */
    @Synchronized
    fun stop(by: Any, stop: () -> Unit) {
        if (owner !== by) return
        owner = null
        stop()
    }
}
