package com.reau.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.reau.app.R
import com.reau.app.ui.theme.Marfim
import com.reau.app.ui.theme.Ouro
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * "Tell a friend" with its picture: one at a time and off the main thread, always the same file of the cache, the message alone when the picture fails, and the
 * measures of the picture (the drawing itself is looked at on a device, FriendCardTest of androidTest).
 */
class FriendShareTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private fun source(name: String) = File(src, "main/java/com/reau/app/ui/$name").readText()
    private val share by lazy { source("FriendShare.kt") }
    private val card by lazy { source("FriendCard.kt") }

    private class Queue {
        val jobs = ArrayDeque<() -> Unit>()
        fun next() = jobs.removeFirst().invoke()
    }

    private val work = Queue()
    private val later = Queue()
    private val settle = Queue()
    private val send = FriendSend({ work.jobs.add(it) }, { later.jobs.add(it) }, { settle.jobs.add(it) })

    private val ended = ArrayList<FriendTap>()
    private val handed = ArrayList<String?>()
    private var made = 0

    private fun tap(): FriendTap = FriendTap { ended += it }.also { tap -> send.once(tap, { "picture ${++made}" }) { handed += it } }

    @Test
    fun `a second tap while one is prepared is answered with nothing, and the next one after it is served`() {
        val first = tap()
        val second = tap()
        assertEquals("only one is being made", 1, work.jobs.size)
        assertEquals("the refused one does not wait", listOf(second), ended)
        work.next()
        tap()
        assertEquals("nor while it waits for the main thread", 0, work.jobs.size)
        later.next()
        assertTrue("answered as soon as it is handed over", first in ended)
        tap()
        assertEquals("nor before the other window has covered the button", 0, work.jobs.size)
        settle.next()
        tap()
        work.next()
        later.next()
        assertEquals(listOf("picture 1", "picture 2"), handed)
        assertEquals("every tap is answered", 5, ended.size)
    }

    @Test
    fun `nothing is made on the caller's thread, and a failure of any kind is answered and handed over as no picture`() {
        for (failure in listOf(IOException("full"), OutOfMemoryError(), SecurityException())) {
            var told: String? = "not told"
            var drawn = false
            var over = false
            send.once<String>(FriendTap { over = true }, { drawn = true; throw failure }) { told = it }
            assertFalse("not on the caller's thread", drawn)
            work.next()
            later.next()
            settle.next()
            assertNull(failure.javaClass.simpleName, told)
            assertTrue(failure.javaClass.simpleName, over)
        }
    }

    @Test
    fun `a window that fails to open, or a thread that cannot start, neither leaves the wheel turning nor the button deaf`() {
        var over = false
        send.once(FriendTap { over = true }, { 1 }) { error("no window") }
        work.next()
        runCatching { later.next() }
        assertTrue(over)
        settle.next()
        send.once(FriendTap { }, { 2 }) {}
        assertEquals(1, work.jobs.size)

        var told: Int? = -1
        var answered = false
        val stuck = FriendSend({ throw OutOfMemoryError("no thread") }, { it() }, { it() })
        stuck.once(FriendTap { answered = true }, { 3 }) { told = it }
        assertNull("the message goes alone", told)
        assertTrue(answered)
    }

    @Test
    fun `a tap dropped before the picture is ready opens nothing, and is still answered`() {
        val first = tap()
        first.drop()
        work.next()
        later.next()
        assertEquals(emptyList<String?>(), handed)
        assertEquals(listOf(first), ended)
        assertTrue("nothing to cover the button, so nothing to wait for", settle.jobs.isEmpty())
        tap()
        assertEquals(1, work.jobs.size)
    }

    @Test
    fun `a tap that comes while a dropped one is still being made waits for it and is then served`() {
        val first = tap()
        first.drop()
        val second = tap()
        assertEquals("its wheel turns", emptyList<FriendTap>(), ended)
        assertEquals("one at a time still", 1, work.jobs.size)
        work.next()
        later.next()
        work.next()
        later.next()
        assertEquals(listOf("picture 2"), handed)
        assertEquals(listOf(first, second), ended)
    }

    @Test
    fun `a waiting tap that is dropped too makes nothing`() {
        tap().drop()
        val second = tap()
        second.drop()
        work.next()
        later.next()
        assertTrue(work.jobs.isEmpty())
        assertEquals(2, ended.size)
    }

    @Test
    fun `the row drops its tap when the sheet goes and when REau is left, and takes no other while one is on its way`() {
        val row = source("FriendTap.kt")
        assertTrue(row.contains("if (event == Lifecycle.Event.ON_PAUSE) drop()"))
        assertTrue("the sheet closed", Regex("""onDispose \{\s*lifecycle\.removeObserver\(left\)\s*drop\(\)""").containsMatchIn(row))
        assertTrue(Regex("""asked\?\.drop\(\)\s*asked = null""").containsMatchIn(row))
        assertTrue("an old tap's answer does not end a newer one's wait", row.contains("FriendTap { if (asked === it) asked = null }"))
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("val friend = rememberFriend(share)") && sheet.contains("busy = friend.waiting, onClick = friend.tell,"))
        assertTrue(sheet.contains(".clickable(enabled = !busy, role = Role.Button, onClick = onClick)"))
        assertTrue(Regex("""if \(busy\) \{\s*CircularProgressIndicator""").containsMatchIn(sheet))
    }

    @Test
    fun `each theme and language has its own file, and there are no others`() {
        assertEquals("reau-stories-dark-pt.png", FriendShare.fileName(true, "pt"))
        assertEquals("reau-stories-light-pt.png", FriendShare.fileName(false, "pt"))
        assertEquals("Indonesian, as Android still names it", "reau-stories-dark-id.png", FriendShare.fileName(true, "in"))
        assertEquals("a language the app has not reads English", "reau-stories-dark-en.png", FriendShare.fileName(true, "ar"))
        val all = listOf(true, false).flatMap { dark -> listOf("en", "pt", "es", "hi", "it", "th", "de", "fr", "in", "ko", "ar", "ja", null).map { FriendShare.fileName(dark, it) } }
        assertEquals(20, all.toSet().size)
        assertEquals("the Pod's has its own", "reau-stories-pod-dark-pt.png", FriendShare.fileName(true, "pt", pod = true))
        assertTrue(share.contains("val name = fileName(dark, context.resources.configuration.locales[0].language, pod)"))
    }

    @Test
    fun `the picture of one theme and language is written over, and a failed one leaves the earlier whole and no half`() {
        val dir = File(folder.root, "shared")
        fun put(name: String, words: String) = FriendShare.write(dir, name) { it.write(words.toByteArray()); true }
        val first = put("a.png", "first")
        assertEquals(File(dir, "a.png"), first)
        assertEquals(first, put("a.png", "second"))
        assertEquals("second", first.readText())
        put("b.png", "other")
        assertEquals("another name's is not touched", "second", first.readText())
        assertTrue(runCatching { FriendShare.write(dir, "a.png") { it.write("ha".toByteArray()); false } }.isFailure)
        assertTrue(runCatching { FriendShare.write(dir, "a.png") { throw IOException("full") } }.isFailure)
        assertEquals("second", first.readText())
        assertEquals(listOf("a.png", "b.png"), dir.list()!!.sorted())
    }

    @Test
    fun `the file is in the folder that the provider of files already hands from`() {
        assertTrue(share.contains("File(context.cacheDir, DiagnosticsExport.SHARED_DIR)"))
        assertTrue(File(src, "main/res/xml/file_paths.xml").readText().contains("<cache-path name=\"shared\" path=\"shared/\" />"))
        assertTrue(share.contains("FileProvider.getUriForFile(context, \"\${context.packageName}.fileprovider\", file)"))
    }

    @Test
    fun `the picture goes as a PNG with the message, to be read and nothing else, and the message alone when there is none`() {
        val picture = share.substringAfter("fun withPicture(").substringBefore("fun wordsAlone(")
        for (part in listOf(
            "Intent(Intent.ACTION_SEND)", ".setType(\"image/png\")", ".putExtra(Intent.EXTRA_STREAM, picture)", ".putExtra(Intent.EXTRA_TEXT, words)",
            "clipData = ClipData.newRawUri(CLIP, picture)", ".addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)",
        )) assertTrue(part, picture.contains(part))
        assertEquals(listOf("Intent.FLAG_GRANT_READ_URI_PERMISSION", "Intent.FLAG_ACTIVITY_NEW_TASK"), Regex("""Intent\.FLAG_\w+""").findAll(share).map { it.value }.toList())
        assertTrue(share.contains("fun wordsAlone(words: String): Intent = Intent(Intent.ACTION_SEND).setType(\"text/plain\").putExtra(Intent.EXTRA_TEXT, words)"))
        assertTrue("no picture, or one that no window takes", share.contains("if (picture == null || !start(withPicture(words, picture))) start(wordsAlone(words))"))
        assertTrue("with nothing to share with, REau does not fall", share.contains("runCatching { context.startActivity(Intent.createChooser(send, null)"))
    }

    @Test
    fun `the message has the site's and Instagram's one constants`() {
        assertTrue(share.contains("context.getString(if (pod) R.string.donate_share_message_pod else R.string.donate_share_message, HelpLinks.SITE, BrandLinks.INSTAGRAM_URL)"))
        assertEquals("@reau.app", FriendCard.handle())
    }

    @Test
    fun `it is drawn in a thread of its own, and the window is opened on the main one`() {
        assertTrue(share.contains("work = { job -> thread(name = \"friend-card\") { job() } },"))
        assertTrue(share.contains("later = { job -> main.post(job) },"))
        assertTrue(share.contains("settle = { job -> main.postDelayed(job, REOPEN_MS) },"))
        assertTrue(share.contains("send.once(tap, { picture(context, dark, pod) }) { open(context, words, it) }"))
    }

    @Test
    fun `no log, no network and no new permission for it`() {
        assertFalse(Regex("""\bLog\.|DiagLog|RideDiagnostics|java\.net|HttpURLConnection|uses-permission|checkSelfPermission""").containsMatchIn(share + card))
    }

    @Test
    fun `it is a story, and nothing that matters is where the story's buttons are`() {
        assertEquals(1080, FriendCard.WIDE)
        assertEquals(1920, FriendCard.HIGH)
        assertTrue(FriendCard.CROWN_SEEN_TOP >= 200)
        val bottom = 1920 - 280
        assertTrue(FriendCard.PILL_TOP + FriendCard.PILL_HIGH <= bottom)
        assertTrue(FriendCard.DASHES.all { (top, high, _) -> top + high < FriendCard.PILL_TOP })
    }

    @Test
    fun `the sentence's place is under the name and above the sun`() {
        assertTrue("under the name's tail", FriendCard.PHRASE_TOP >= FriendCard.BRAND_BASE + FriendCard.BRAND_SIZE / 4)
        assertTrue("above the sun", FriendCard.PHRASE_TOP + FriendCard.PHRASE_ROOM < FriendCard.SUN_Y - FriendCard.SUN_RADIUS)
        assertEquals(3, FriendCard.PHRASE_LINES)
        assertTrue(FriendCard.PHRASE_WIDE <= FriendCard.WIDE - 120)
        assertTrue(card.contains("it.lineCount <= PHRASE_LINES && it.height <= PHRASE_ROOM"))
    }

    @Test
    fun `the sentence shrinks only as much as it needs to`() {
        assertEquals(80f, FriendCard.sizeThat { true })
        assertEquals(62f, FriendCard.sizeThat { it <= 63f })
        assertEquals(44f, FriendCard.sizeThat { false })
    }

    @Test
    fun `the picture follows the app's theme, never the phone's dark mode`() {
        assertEquals(FriendPaper.DARK, FriendPaper.of(true))
        assertEquals(FriendPaper.LIGHT, FriendPaper.of(false))
        val row = source("FriendTap.kt")
        assertTrue("the theme in force, which is the rider's Tema", row.contains("val dark = LocalREauDark.current") && row.contains("share(context, dark, tap)"))
        assertTrue(share.contains("FriendCard.picture(context, FriendPaper.of(dark), pod)"))
        assertFalse(Regex("""isSystemInDarkTheme|uiMode|UI_MODE_NIGHT""").containsMatchIn(card + share + source("Donation.kt")))
    }

    @Test
    fun `the night's colours are the ones it had, and the day's are the prototype's`() {
        fun colours(paper: FriendPaper) = (paper.sky + listOf(paper.land.hills, paper.land.ground, paper.land.asphalt))
            .joinToString(" ") { "%06x".format(it and 0xFFFFFF) }
        assertEquals("0d0b08 2a1a08 8a4d08 e1a020 3a240a 15110b 1f1b15", colours(FriendPaper.DARK))
        assertEquals("12304a 2f6485 e9b872 8b9a66 6f7a4a 4a4740", colours(FriendPaper.LIGHT))
        assertEquals(listOf(0f, 0.3f, 0.5f, 0.6f), FriendPaper.DARK.skyAt)
        assertEquals(listOf(0f, 0.48f, 0.6f), FriendPaper.LIGHT.skyAt)
        for (paper in FriendPaper.entries) assertTrue("solid", paper.sky.all { it ushr 24 == 0xFFL })
    }

    /** The sky's colour at [y], as the gradient has it. */
    private fun skyAt(paper: FriendPaper, y: Float): Color {
        val at = y / FriendCard.HIGH
        val i = paper.skyAt.indexOfLast { it <= at }.coerceAtMost(paper.sky.size - 2)
        // By the channels as they are written, as Android's gradient goes; Compose's lerp goes by another space.
        val way = ((at - paper.skyAt[i]) / (paper.skyAt[i + 1] - paper.skyAt[i])).coerceIn(0f, 1f)
        val (from, to) = Color(paper.sky[i]) to Color(paper.sky[i + 1])
        fun part(of: (Color) -> Float) = of(from) + (of(to) - of(from)) * way
        return Color(part(Color::red), part(Color::green), part(Color::blue))
    }

    private fun contrast(a: Color, b: Color) = (maxOf(a.luminance(), b.luminance()) + 0.05) / (minOf(a.luminance(), b.luminance()) + 0.05)

    @Test
    fun `the name and every line of the sentence read on the sky behind them, by night and by day`() {
        for (y in FriendCard.CROWN_SEEN_TOP.toInt()..(FriendCard.PHRASE_TOP + FriendCard.PHRASE_ROOM).toInt()) {
            val day = skyAt(FriendPaper.LIGHT, y.toFloat())
            assertTrue("the words at $y: ${contrast(Marfim, day)}", contrast(Marfim, day) >= 3.0)
            if (y <= FriendCard.BRAND_BASE) for (paper in FriendPaper.entries) assertTrue("$paper, au at $y: ${contrast(Ouro, skyAt(paper, y.toFloat()))}", contrast(Ouro, skyAt(paper, y.toFloat())) >= 3.0)
        }
    }

    @Test
    fun `both themes are drawn with the app's letters, each with its crown, sentence and second half of the name`() {
        for (part in listOf("R.font.fraunces_600", "R.font.hanken_grotesk_600", "R.string.donate_share_picture", "R.drawable.ic_friend_crown)", "color = Marfim.toArgb()", "val name = ink(Marfim.toArgb())")) assertTrue(part, card.contains(part))
        assertTrue("no name is broken between two lines", """NAMES = listOf("Android Auto", "Tripper Dash", "Tripper Pod")""" in card && "NAMES.fold(it)" in card)
        assertTrue("nor is a Korean word", """Regex("(?<=\\S)(?=[\uAC00-\uD7A3])")""" in card && """.replace(HANGUL, "\u2060")""" in card)
        assertTrue("au in its own colour", Regex("""name\.color = Ouro\.toArgb\(\)\s*canvas\.drawText\("au"""").containsMatchIn(card))
    }

    @Test
    fun `the crown is the published icon's in both builds, with no DEV seal`() {
        val paths = Regex("""<path\b[^>]*/>""")
        fun drawing(file: File) = paths.findAll(file.readText()).map { it.value.replace(Regex("""\s+"""), " ") }.toList()
        val crown = drawing(File(src, "main/res/drawable/ic_friend_crown.xml"))
        assertEquals(drawing(File(src, "main/res/drawable/ic_launcher_foreground.xml")), crown)
        assertEquals(4, crown.size)
        assertEquals(1, crown.count { "#FFECE7DD" in it })
        val others = src.listFiles()!!.filter { it.name != "main" }.flatMap { set -> set.walkTopDown().filter { it.name.startsWith("ic_friend_crown") }.toList() }
        assertEquals("no build type puts its own in its place", emptyList<File>(), others)
        assertFalse("not the launcher's, which src/debug changes", card.contains("ic_launcher"))
    }

    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun strings(folder: String) = File(src, "main/res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String): String =
        checkNotNull(Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(strings(folder))) { "$folder has no $name" }.groupValues[1]

    @Test
    fun `the message and the picture's sentence are the owner's, in Portuguese and in English`() {
        assertEquals(
            "Rodo com o REau: Android Auto no Tripper Dash da Royal Enfield, grátis e sem anúncios. Vale a pena testar.\\n\\nBaixe: %1\$s\\nInstagram: %2\$s",
            text("values-pt", "donate_share_message"),
        )
        assertEquals("Rodo com o Android Auto no Tripper Dash", text("values-pt", "donate_share_picture"))
        assertEquals(
            "I ride with REau: Android Auto on the Royal Enfield Tripper Dash, free and with no ads. Worth a try.\\n\\nDownload: %1\$s\\nInstagram: %2\$s",
            text("values", "donate_share_message"),
        )
        assertEquals("I ride with Android Auto on my Tripper Dash", text("values", "donate_share_picture"))
        for (folder in listOf("values", "values-pt")) {
            for (key in listOf("donate_share_message", "donate_share_picture")) assertFalse("$folder/$key", text(folder, key).contains("Pod"))
        }
    }

    @Test
    fun `in the Pod mode the message and the picture tell of the Pod's arrows, never of the dash`() {
        assertEquals(
            "Rodo com o REau: as setas do Android Auto no Tripper Pod da Royal Enfield, grátis e sem anúncios. Vale a pena testar.\\n\\nBaixe: %1\$s\\nInstagram: %2\$s",
            text("values-pt", "donate_share_message_pod"),
        )
        assertEquals("Rodo com o Android Auto no Tripper Pod", text("values-pt", "donate_share_picture_pod"))
        for (folder in folders) {
            val message = text(folder, "donate_share_message_pod")
            for (word in listOf("REau", "Android Auto", "Tripper Pod", "Royal Enfield")) assertTrue("$folder: $word", word in message)
            assertFalse("$folder: $message", "Dash" in message)
            assertEquals("$folder: the same two addresses", text(folder, "donate_share_message").substringAfter("\\n\\n"), message.substringAfter("\\n\\n"))
            assertEquals("$folder: the dash's sentence, with the Pod in it", text(folder, "donate_share_picture").replace("Tripper Dash", "Tripper Pod"), text(folder, "donate_share_picture_pod"))
            assertTrue(folder, text(folder, "donate_share_picture").let { "Tripper Dash" in it && "Android Auto" in it })
        }
        assertEquals("each language its own", folders.size, folders.map { text(it, "donate_share_picture_pod") }.toSet().size)
        assertTrue("the picture too", "if (pod) R.string.donate_share_picture_pod else R.string.donate_share_picture\n        val words = context.getString(sentence)" in card && "phrase(context, pod)" in card)
        assertTrue("message(context, pod)" in share)
        assertTrue("FriendShare.send(context, dark, tap, pod = true)" in source("Donation.kt"))
        assertTrue("share = if (pod) Donation::sharePod else Donation::share)" in source("DonateSheet.kt"))
    }

    @Test
    fun `no language keeps the old sentence`() {
        for (folder in folders) assertFalse(folder, strings(folder).contains("donate_share_text"))
    }
}
