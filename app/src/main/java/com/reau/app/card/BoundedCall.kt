package com.reau.app.card

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * A call that is waited for only so long: it runs on a thread of its own, and if it has not ended in [run]'s time the caller goes on without it (the thread is interrupted and left to end
 * by itself). A call that finds it has more to do may be waited for longer ([run]'s `longest`, asked once the first time is over). The wallpaper's picture is read on the thread that carries out the projection's effects, which no file, provider or surface may hold for good.
 */
object BoundedCall {
    sealed interface Result<out T> {
        data class Value<T>(val value: T) : Result<T>
        data object TimedOut : Result<Nothing>
        data class Failed(val error: Throwable) : Result<Nothing>
    }

    @Suppress("TooGenericExceptionCaught") // whatever the call throws is its result
    fun <T> run(timeoutMs: Long, name: String, longest: () -> Long = { timeoutMs }, block: () -> T): Result<T> {
        val box = AtomicReference<Result<T>?>(null)
        val ended = CountDownLatch(1)
        val worker = Thread({
            box.set(try { Result.Value(block()) } catch (e: Throwable) { Result.Failed(e) })
            ended.countDown()
        }, name).apply { isDaemon = true }
        worker.start()
        val inTime = ended.await(timeoutMs, TimeUnit.MILLISECONDS) || ended.await((longest() - timeoutMs).coerceAtLeast(0L), TimeUnit.MILLISECONDS)
        if (inTime) return box.get() ?: Result.TimedOut
        worker.interrupt()
        return Result.TimedOut
    }
}
