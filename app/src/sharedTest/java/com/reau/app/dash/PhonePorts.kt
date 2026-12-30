package com.reau.app.dash

import org.junit.rules.ExternalResource

/** For a test that opens the phone's real ports: it waits its turn for [PhonePorts], as a [FakeDashPeer] does. */
class PhonePortsRule : ExternalResource() {
    override fun before() = PhonePorts.take()

    override fun after() = PhonePorts.release()
}

/**
 * The phone's two ports are fixed and its sockets reuse the address, so two test processes on one machine (two builds, two forks) do not get "port in use": the one that
 * bound last gets every packet of the other's dash, and the other's session fails as if its dash had gone quiet. So while a process has a fake dash or a test of [PhonePortsRule] open it holds a file
 * lock, and the next one waits. Where the file cannot be opened or locked, the tests go on without it.
 */
internal object PhonePorts {
    private var holders = 0
    private var held: java.nio.channels.FileChannel? = null

    @Synchronized
    fun take() {
        if (holders++ > 0) return
        held = runCatching {
            val file = java.io.File(System.getProperty("java.io.tmpdir"), "reau-fake-dash.lock")
            java.io.RandomAccessFile(file, "rw").channel.also { it.lock() }
        }.getOrNull()
    }

    @Synchronized
    fun release() {
        if (--holders > 0) return
        runCatching { held?.close() } // closing the channel lets the lock go
        held = null
    }
}
