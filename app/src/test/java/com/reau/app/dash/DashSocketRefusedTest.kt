package com.reau.app.dash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.BindException
import java.net.InetAddress
import java.net.SocketException
import java.nio.file.Files

/**
 * A link whose sockets are refused as they are set up leaves none of them open. The projection tries again every few seconds for as long as Android refuses the dash's network (a VPN that blocks the
 * others, say), and each refusal used to leave its socket open until the garbage collector came. Counted in the process's own open files, so on Linux only.
 */
class DashSocketRefusedTest {
    private val openFiles = File("/proc/self/fd")

    private fun openSockets(): Int =
        openFiles.listFiles().orEmpty().count { runCatching { Files.readSymbolicLink(it.toPath()).toString() }.getOrDefault("").startsWith("socket:") }

    @Test
    fun `sockets that are refused are closed again, try after try`() {
        assumeTrue("no list of the open files here", openFiles.isDirectory)
        val nobodys = InetAddress.getByName("203.0.113.7") // an address of the documentation, never this machine's
        val before = openSockets()
        repeat(TRIES) {
            val refused = assertThrows(SocketException::class.java) { DashSocket(null, localAddress = nobodys) }
            assertEquals("refused for the address, not for anything of the test", BindException::class.java, refused.javaClass)
        }
        val left = openSockets() - before
        assertTrue("$left sockets left open by $TRIES refused links", left < TRIES / 2)
    }

    private companion object {
        const val TRIES = 40
    }
}
