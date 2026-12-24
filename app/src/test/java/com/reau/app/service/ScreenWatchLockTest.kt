package com.reau.app.service

import android.content.ContextWrapper
import android.content.Intent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** REau's lock as [ScreenWatch] tells it, run against the android.jar stubs: no context behind it, so nothing of the phone is read. */
class ScreenWatchLockTest {
    private val context = ContextWrapper(null)
    private val told = mutableListOf<Boolean>()

    private fun listen() {
        ScreenWatch.lockChanged = { told += ScreenWatch.reauLockOn }
    }

    @After
    fun over() {
        ScreenWatch.lockChanged = null
        ScreenWatch.end(ScreenWatch.SOURCE_LOCK)
        ScreenWatch.end(ScreenWatch.SOURCE_KEEPER)
    }

    @Test
    fun `REau's lock going in and out is told at once, with the flag already set`() {
        listen()
        ScreenWatch.begin(context, ScreenWatch.SOURCE_LOCK)
        assertTrue(ScreenWatch.reauLockOn)
        ScreenWatch.end(ScreenWatch.SOURCE_LOCK)
        assertFalse(ScreenWatch.reauLockOn)
        assertEquals(listOf(true, false), told)
    }

    @Test
    fun `the keeper's own watch says nothing of REau's lock`() {
        listen()
        ScreenWatch.begin(context, ScreenWatch.SOURCE_KEEPER)
        ScreenWatch.end(ScreenWatch.SOURCE_KEEPER)
        assertFalse(ScreenWatch.reauLockOn)
        assertTrue(told.isEmpty())
    }

    @Test
    fun `the unlock is told while the watch is on`() {
        ScreenWatch.begin(context, ScreenWatch.SOURCE_KEEPER)
        listen()
        ScreenWatch.screenEvent(Intent.ACTION_USER_PRESENT)
        assertEquals(1, told.size)
    }
}
