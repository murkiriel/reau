package com.reau.app.card

import com.reau.app.settings.REauSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperGalleryStateTest {
    private val examples = listOf("x_a", "x_b", "x_c")

    @Test
    fun `a new picture of the rider's is the newest and is counted before it is in the gallery`() {
        val (counted, id) = WallpaperGalleryState().reserved()
        assertEquals("u1", id)
        assertTrue("not in the gallery until it is taken", counted.users.isEmpty())
        val withIt = counted.withUser(id)
        assertEquals(listOf("u1"), withIt.users)
        val (_, second) = withIt.reserved()
        assertEquals("u2", second)
        assertEquals(listOf("u2", "u1"), withIt.reserved().first.withUser("u2").users)
        assertEquals("the same one twice is one", listOf("u1"), withIt.withUser("u1").users)
    }

    @Test
    fun `the order is the rider's own, newest first, then the examples, and the playlist is the marked ones in it`() {
        val state = WallpaperGalleryState(users = listOf("u2", "u1"), marked = setOf("x_b", "u1", "u2"))
        assertEquals(listOf("u2", "u1", "x_a", "x_b", "x_c"), state.order(examples))
        assertEquals(listOf("u2", "u1", "x_b"), state.playlist(examples))
        assertEquals("a mark of a picture the gallery has not is no slide", listOf("u1"), WallpaperGalleryState(users = listOf("u1"), marked = setOf("u1", "ghost")).playlist(examples))
    }

    @Test
    fun `a mark is put on and taken off, and a picture just marked is the one looked at`() {
        val state = WallpaperGalleryState(users = listOf("u1"))
        val on = state.toggled("u1")
        assertEquals(setOf("u1"), on.marked)
        assertEquals("u1", on.focus)
        val two = on.toggled("x_a")
        assertEquals(setOf("u1", "x_a"), two.marked)
        assertEquals("x_a", two.focus)
        val off = two.toggled("x_a")
        assertEquals(setOf("u1"), off.marked)
        assertEquals("taking a mark off does not move the look", "x_a", off.focus)
    }

    @Test
    fun `a picture just taken is the only one marked`() {
        val state = WallpaperGalleryState(users = listOf("u1"), marked = setOf("u1", "x_a"))
        val taken = state.withUser("u2").onlyMarked("u2")
        assertEquals(setOf("u2"), taken.marked)
        assertEquals("u2", taken.focus)
    }

    @Test
    fun `a picture taken with none or one marked is the only one marked, and with two or more it joins the slides`() {
        val none = WallpaperGalleryState(users = listOf("u1")).adopted("u2")
        assertEquals(setOf("u2"), none.marked)
        assertEquals("u2", none.focus)
        assertEquals(listOf("u2", "u1"), none.users)
        val one = WallpaperGalleryState(users = listOf("u1"), marked = setOf("u1")).adopted("u2")
        assertEquals("the new one takes the place of the fixed one", setOf("u2"), one.marked)
        val slides = WallpaperGalleryState(users = listOf("u1"), marked = setOf("u1", "x_a"), focus = "x_a").adopted("u2")
        assertEquals("the new one joins the slides", setOf("u1", "x_a", "u2"), slides.marked)
        assertEquals("u2", slides.focus)
        assertEquals(listOf("u2", "u1"), slides.users)
    }

    @Test
    fun `no mark is the default picture, and the pictures stay`() {
        val state = WallpaperGalleryState(users = listOf("u1"), marked = setOf("u1"), focus = "u1").unmarkedAll()
        assertTrue(state.marked.isEmpty())
        assertEquals(listOf("u1"), state.users)
        assertEquals("u1", state.focus)
    }

    @Test
    fun `a picture that goes leaves the marks, and the look moves to the first that is marked`() {
        val state = WallpaperGalleryState(users = listOf("u2", "u1"), marked = setOf("u2", "x_a"), focus = "u2")
        val gone = state.without("u2")
        assertEquals(listOf("u1"), gone.users)
        assertEquals(setOf("x_a"), gone.marked)
        assertEquals("x_a", gone.focus)
        assertNull(gone.without("x_a").focus)
        assertEquals("the look of another is left", "u1", WallpaperGalleryState(users = listOf("u1", "u2"), focus = "u1").without("u2").focus)
    }

    @Test
    fun `what is written is read back as it was`() {
        val state = WallpaperGalleryState(
            users = listOf("u3", "u1"), marked = setOf("u1", "x_dunes"), focus = "x_dunes", interval = SlideInterval.ONE_MINUTE, nextUser = 4,
        )
        assertEquals(state, WallpaperGalleryState.parse(state.serialized()))
        assertEquals(WallpaperGalleryState(), WallpaperGalleryState.parse(WallpaperGalleryState().serialized()))
    }

    @Test
    fun `the interval of a gallery that says none is 30 seconds`() {
        assertEquals(SlideInterval.THIRTY_SECONDS, WallpaperGalleryState().interval)
        assertEquals(SlideInterval.THIRTY_SECONDS, WallpaperGalleryState.parse("gallery-v1\ninterval=7").interval)
        assertEquals(SlideInterval.TEN_SECONDS, WallpaperGalleryState.parse("gallery-v1\ninterval=10").interval)
    }

    @Test
    fun `a text of another version, an empty one or none is the empty gallery`() {
        assertEquals(WallpaperGalleryState(), WallpaperGalleryState.parse(null))
        assertEquals(WallpaperGalleryState(), WallpaperGalleryState.parse(""))
        assertEquals(WallpaperGalleryState(), WallpaperGalleryState.parse("gallery-v2\nusers=u1"))
        assertEquals(WallpaperGalleryState(), WallpaperGalleryState.parse("users=u1"))
    }

    @Test
    fun `a name that could climb out of the folder is not read, nor kept`() {
        val state = WallpaperGalleryState.parse("gallery-v1\nusers=u1,../etc,u2/x,\nmarked=u1,..,/abs\nfocus=../x\nnext=zz")
        assertEquals(listOf("u1"), state.users)
        assertEquals(setOf("u1"), state.marked)
        assertNull(state.focus)
        assertEquals(1, state.nextUser)
        assertFalse(WallpaperGalleryState.isId("../x"))
        assertFalse(WallpaperGalleryState.isId(""))
        assertTrue(WallpaperGalleryState.isId("x_dusk_road"))
        assertTrue(WallpaperGalleryState.isUserId("u12"))
        assertFalse(WallpaperGalleryState.isUserId("x_dunes"))
        assertEquals("x_dunes", WallpaperGalleryState.exampleId("dunes"))
        assertTrue(WallpaperGalleryState.isExample("x_dunes"))
    }

    @Test
    fun `checked keeps only what the gallery has and the counter beyond the highest of the rider's own`() {
        val state = WallpaperGalleryState(
            users = listOf("u5", "u5", "x_a", "u2"), marked = setOf("u5", "x_a", "x_zzz", "u9"), focus = "x_zzz", nextUser = 1,
        ).checked(examples)
        assertEquals(listOf("u5", "u2"), state.users)
        assertEquals(setOf("u5", "x_a"), state.marked)
        assertNull(state.focus)
        assertEquals(6, state.nextUser)
    }

    @Test
    fun `the settings follow the marks, to the rider's own while any is, to the default when the last is taken off`() {
        assertEquals(REauSettings.OWN_CARD, cardImageFor(marked = true, current = REauSettings.DEFAULT_CARD))
        assertEquals(REauSettings.OWN_CARD, cardImageFor(marked = true, current = null))
        assertEquals(REauSettings.DEFAULT_CARD, cardImageFor(marked = false, current = REauSettings.OWN_CARD))
        assertEquals(REauSettings.DEFAULT_CARD, cardImageFor(marked = false, current = REauSettings.DEFAULT_CARD))
        assertNull("the legibility card is not the gallery's to change", cardImageFor(marked = false, current = null))
    }
}
