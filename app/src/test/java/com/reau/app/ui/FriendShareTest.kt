package com.reau.app.ui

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

    @Test
    fun `a second tap while one is prepared does nothing, and the next one after it is served`() {
        val handed = ArrayList<String?>()
        var made = 0
        fun tap() = send.once({ "picture ${++made}" }) { handed += it }
        tap()
        tap()
        assertEquals("only one is being made", 1, work.jobs.size)
        work.next()
        tap()
        assertEquals("nor while it waits for the main thread", 0, work.jobs.size)
        later.next()
        tap()
        assertEquals("nor before the other window has covered the button", 0, work.jobs.size)
        settle.next()
        tap()
        work.next()
        later.next()
        assertEquals(listOf("picture 1", "picture 2"), handed)
    }

    @Test
    fun `nothing is made on the caller's thread, and a failure of any kind is handed over as no picture`() {
        for (failure in listOf(IOException("full"), OutOfMemoryError(), SecurityException())) {
            var handed: String? = "not told"
            var made = false
            send.once<String>({ made = true; throw failure }) { handed = it }
            assertFalse("not on the caller's thread", made)
            work.next()
            later.next()
            settle.next()
            assertNull(failure.javaClass.simpleName, handed)
        }
    }

    @Test
    fun `a window that fails to open does not leave the button deaf`() {
        send.once({ 1 }) { error("no window") }
        work.next()
        runCatching { later.next() }
        settle.next()
        send.once({ 2 }) {}
        assertEquals(1, work.jobs.size)
    }

    @Test
    fun `the picture is always the same file, written over, and a failed one leaves the earlier whole and no half`() {
        val dir = File(folder.root, "shared")
        val first = FriendShare.write(dir) { it.write("first".toByteArray()); true }
        assertEquals(File(dir, "reau-stories.png"), first)
        val second = FriendShare.write(dir) { it.write("second".toByteArray()); true }
        assertEquals(first, second)
        assertEquals("second", second.readText())
        assertTrue(runCatching { FriendShare.write(dir) { it.write("ha".toByteArray()); false } }.isFailure)
        assertTrue(runCatching { FriendShare.write(dir) { throw IOException("full") } }.isFailure)
        assertEquals("second", second.readText())
        assertEquals(listOf("reau-stories.png"), dir.list()!!.toList())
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
            "clipData = ClipData.newRawUri(FILE, picture)", ".addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)",
        )) assertTrue(part, picture.contains(part))
        assertEquals(listOf("Intent.FLAG_GRANT_READ_URI_PERMISSION", "Intent.FLAG_ACTIVITY_NEW_TASK"), Regex("""Intent\.FLAG_\w+""").findAll(share).map { it.value }.toList())
        assertTrue(share.contains("fun wordsAlone(words: String): Intent = Intent(Intent.ACTION_SEND).setType(\"text/plain\").putExtra(Intent.EXTRA_TEXT, words)"))
        assertTrue("no picture, or one that no window takes", share.contains("if (picture == null || !start(withPicture(words, picture))) start(wordsAlone(words))"))
        assertTrue("with nothing to share with, REau does not fall", share.contains("runCatching { context.startActivity(Intent.createChooser(send, null)"))
    }

    @Test
    fun `the message has the site's and Instagram's one constants`() {
        assertTrue(share.contains("context.getString(R.string.donate_share_message, HelpLinks.SITE, BrandLinks.INSTAGRAM_URL)"))
        assertEquals("@reau.app", FriendCard.handle())
    }

    @Test
    fun `it is drawn in a thread of its own, and the window is opened on the main one`() {
        assertTrue(share.contains("work = { job -> thread(name = \"friend-card\") { job() } },"))
        assertTrue(share.contains("later = { job -> main.post(job) },"))
        assertTrue(share.contains("settle = { job -> main.postDelayed(job, REOPEN_MS) },"))
        assertTrue(share.contains("send.once({ picture(context) }) { open(context, words, it) }"))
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
    fun `the picture is the dark one in any theme, with the app's letters and the crown`() {
        assertFalse(Regex("""LocalREauDark|MaterialTheme|isSystemInDarkTheme|uiMode|REauLight|colorResource""").containsMatchIn(card))
        for (part in listOf("R.font.fraunces_600", "R.font.hanken_grotesk_600", "R.drawable.ic_friend_crown", "R.string.donate_share_picture")) assertTrue(part, card.contains(part))
        assertTrue("au in gold", Regex("""name\.color = Ouro\.toArgb\(\)\s*canvas\.drawText\("au"""").containsMatchIn(card))
    }

    @Test
    fun `the crown is the published icon's in both builds, with no DEV seal`() {
        val paths = Regex("""<path\b[^>]*/>""")
        fun drawing(file: File) = paths.findAll(file.readText()).map { it.value.replace(Regex("""\s+"""), " ") }.toList()
        val crown = drawing(File(src, "main/res/drawable/ic_friend_crown.xml"))
        assertEquals(drawing(File(src, "main/res/drawable/ic_launcher_foreground.xml")), crown)
        assertEquals(4, crown.size)
        val others = src.listFiles()!!.filter { it.name != "main" }.flatMap { set -> set.walkTopDown().filter { it.name == "ic_friend_crown.xml" }.toList() }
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
        assertEquals("Rodo com o Android Auto no painel", text("values-pt", "donate_share_picture"))
        assertEquals(
            "I ride with REau: Android Auto on the Royal Enfield Tripper Dash, free and with no ads. Worth a try.\\n\\nDownload: %1\$s\\nInstagram: %2\$s",
            text("values", "donate_share_message"),
        )
        assertEquals("I ride with Android Auto on my dash", text("values", "donate_share_picture"))
        for (folder in listOf("values", "values-pt")) {
            for (key in listOf("donate_share_message", "donate_share_picture")) assertFalse("$folder/$key", text(folder, key).contains("Pod"))
        }
    }

    @Test
    fun `no language keeps the old sentence`() {
        for (folder in folders) assertFalse(folder, strings(folder).contains("donate_share_text"))
    }
}
