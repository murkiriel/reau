package com.reau.app.util

import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test

class TestThreadsTest {
    @Test
    fun `the name of a thread a coroutine runs on is the one it was given, with or without the debug mark`() {
        val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "plain-name-test") }
        try {
            // Inside the coroutine the name carries the mark (when assertions are on); outside it, or in the moment the mark is still there, the plain name is the same.
            val inside = runBlocking { withContext(pool.asCoroutineDispatcher()) { Thread.currentThread().plainName() } }
            assertEquals("plain-name-test", inside)
        } finally {
            pool.shutdownNow()
        }
        assertEquals("a thread", Thread(null, null, "a thread @coroutine#12", 0).plainName())
        assertEquals("a thread", Thread(null, null, "a thread", 0).plainName())
        assertEquals("pool-2", Thread(null, null, "pool-2 @coroutine#3", 0).plainName())
        // A name that only begins like another one stays as it is: the mark is cut, not any " @" nor any prefix.
        assertEquals("home-load-test-2", Thread(null, null, "home-load-test-2 @coroutine#1", 0).plainName())
    }
}
