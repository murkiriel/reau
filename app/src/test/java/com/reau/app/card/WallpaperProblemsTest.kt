package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class WallpaperProblemsTest {
    @Test
    fun `choosing a picture, each failure is the problem it says`() {
        assertEquals(WallpaperProblem.TOO_BIG, WallpaperProblems.ofChoosing(WallpaperFailure(WallpaperProblem.TOO_BIG)))
        assertEquals(WallpaperProblem.NO_ACCESS, WallpaperProblems.ofChoosing(SecurityException("x")))
        assertEquals(WallpaperProblem.NOT_READABLE, WallpaperProblems.ofChoosing(FileNotFoundException("x")))
        assertEquals(WallpaperProblem.TOO_BIG, WallpaperProblems.ofChoosing(OutOfMemoryError()))
        assertEquals(WallpaperProblem.NO_ROOM, WallpaperProblems.ofChoosing(IOException("write failed: ENOSPC (No space left on device)")))
        assertEquals(WallpaperProblem.NO_ROOM, WallpaperProblems.ofChoosing(IOException("NO SPACE LEFT")))
        assertEquals(WallpaperProblem.NO_ROOM, WallpaperProblems.ofChoosing(FileNotFoundException("img/u1/incoming.tmp.1: open failed: ENOSPC (No space left on device)")))
    }

    @Test
    fun `any other failure is a picture that could not be read`() {
        assertEquals(WallpaperProblem.NOT_READABLE, WallpaperProblems.ofChoosing(IOException("stream closed")))
        assertEquals(WallpaperProblem.NOT_READABLE, WallpaperProblems.ofChoosing(IOException()))
        assertEquals(WallpaperProblem.NOT_READABLE, WallpaperProblems.ofChoosing(IllegalStateException("x")))
    }

    @Test
    fun `drawing, only a failure that names itself keeps its name`() {
        assertEquals(WallpaperProblem.MISSING, WallpaperProblems.ofDrawing(WallpaperFailure(WallpaperProblem.MISSING)))
        assertEquals(WallpaperProblem.DRAW_FAILED, WallpaperProblems.ofDrawing(IllegalStateException("surface")))
        assertEquals(WallpaperProblem.DRAW_FAILED, WallpaperProblems.ofDrawing(SecurityException("x")))
    }

    @Test
    fun `the notice holds the last problem until it is cleared`() {
        WallpaperNotice.clear()
        assertNull(WallpaperNotice.problem.value)
        WallpaperNotice.raise(WallpaperProblem.MISSING)
        assertEquals(WallpaperProblem.MISSING, WallpaperNotice.problem.value)
        WallpaperNotice.raise(WallpaperProblem.TOO_SLOW)
        assertEquals(WallpaperProblem.TOO_SLOW, WallpaperNotice.problem.value)
        WallpaperNotice.clear()
        assertTrue(WallpaperNotice.problem.value == null)
    }
}
