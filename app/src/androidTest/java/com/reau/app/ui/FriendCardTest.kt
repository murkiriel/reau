package com.reau.app.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.Locale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The picture of "Tell a friend" in the ten languages and both themes, left in the app's files (`files/friend/`) to be looked at, and what goes to the other app. */
@RunWith(AndroidJUnit4::class)
class FriendCardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun speaking(tag: String): Context =
        context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) })

    @Test
    fun theSentenceFitsInTheTenLanguagesAndEachPictureIsLeftToBeSeen() {
        val out = File(context.filesDir, "friend").apply { mkdirs() }
        for (pod in listOf(false, true)) for (tag in listOf("en", "pt", "es", "hi", "it", "th", "de", "fr", "id", "ko")) {
            val there = speaking(tag)
            val phrase = FriendCard.phrase(there, pod)
            assertTrue("$tag: ${phrase.lineCount} lines", phrase.lineCount <= FriendCard.PHRASE_LINES)
            assertTrue("$tag: ${phrase.height} px high", phrase.height <= FriendCard.PHRASE_ROOM)
            val lines = (0 until phrase.lineCount).map { phrase.text.substring(phrase.getLineStart(it), phrase.getLineEnd(it)).replace('\u00A0', ' ') }
            for (name in listOf("Android Auto", if (pod) "Tripper Pod" else "Tripper Dash")) assertTrue("$tag: $name in one line of $lines", lines.any { name in it })
            val starts = (1 until phrase.lineCount).map { phrase.text[phrase.getLineStart(it) - 1] }
            if (tag == "ko") assertTrue("$tag: a word broken in $lines", starts.all { it.isWhitespace() })
            for (paper in FriendPaper.entries) {
                val picture = FriendCard.picture(there, paper, pod)
                assertEquals(FriendCard.WIDE, picture.width)
                assertEquals(FriendCard.HIGH, picture.height)
                assertNear("$tag $paper: the sky's top", paper.sky.first().toInt(), picture.getPixel(0, 0))
                File(out, "$tag-${paper.name.lowercase()}${if (pod) "-pod" else ""}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    /** The sky is a dithered gradient: a shade or so away is the same colour. */
    private fun assertNear(what: String, expected: Int, seen: Int) {
        for (part in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) {
            assertTrue("$what: ${Integer.toHexString(expected)} against ${Integer.toHexString(seen)}", abs(part(expected) - part(seen)) <= SHADES)
        }
    }

    private companion object {
        const val SHADES = 3
    }

    @Test
    fun thePictureCanBeReadThroughItsLinkAndGoesWithTheMessage() {
        val link = FriendShare.picture(context, dark = false)
        assertEquals("${context.packageName}.fileprovider", link.authority)
        val read = context.contentResolver.openInputStream(link)!!.use(BitmapFactory::decodeStream)
        assertEquals(FriendCard.WIDE, read.width)
        assertEquals(FriendCard.HIGH, read.height)
        val words = FriendShare.message(context)
        assertTrue(words, words.contains(HelpLinks.SITE) && words.contains("https://www.instagram.com/reau.app/"))
        val send = FriendShare.withPicture(words, link)
        assertEquals("image/png", send.type)
        @Suppress("DEPRECATION")
        assertEquals(link, send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(words, send.getStringExtra(Intent.EXTRA_TEXT))
        assertEquals(link, send.clipData!!.getItemAt(0).uri)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }
}
