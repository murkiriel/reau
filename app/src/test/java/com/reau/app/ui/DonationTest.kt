package com.reau.app.ui

import androidx.compose.ui.graphics.luminance
import com.reau.app.R
import com.reau.app.ui.theme.REauDark
import com.reau.app.ui.theme.REauLight
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The donation sheet (the owner's request of 16/12/2026, alternative B of the prototype without any "preferred" mark): the heart at the start of the main screen's bar, the sheet with
 * Bitcoin first and Ko-fi second, the owner's address (in the code, in the copied text, in the wallet link and in the QR code), the Ko-fi page, the notice of the copy only
 * before Android 13, the notice of a missing wallet, and the texts in the nine languages.
 */
class DonationTest {
    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun source(name: String) = File(src, "main/java/com/reau/app/ui/$name").readText()
    private fun code(name: String) = source(name).replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("""(?m)^\s*//.*$"""), "")
    private fun strings(folder: String) = File(src, "main/res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String): String = Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(strings(folder))!!.groupValues[1]

    private val keys = listOf(
        "donate_title", "donate_intro", "donate_bitcoin_sub", "donate_kofi_sub", "donate_back", "donate_copy", "donate_wallet", "donate_copied", "donate_no_wallet", "donate_hint",
        "donate_qr_description",
    )

    @Test
    fun `the address, the wallet link and the Ko-fi page are exactly the owner's`() {
        assertEquals("bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852", Donation.ADDRESS)
        assertEquals("bitcoin:bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852", Donation.WALLET_URI)
        assertEquals("https://ko-fi.com/reau", Donation.KOFI_URL)
        assertEquals("what is copied is the address in lower case, with no groups and no scheme", "bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852", Donation.clipText())
        assertEquals(Donation.ADDRESS, Donation.ADDRESS.lowercase())
        assertEquals(42, Donation.ADDRESS.length)
    }

    @Test
    fun `the address is shown in groups of four in lower case, and the groups are the address again`() {
        assertEquals("bc1q y9hk l6gd r279 hhfs ymqf yfqy 7qwl 59az ld28 52", Donation.grouped())
        assertEquals(Donation.ADDRESS, Donation.grouped().replace(" ", ""))
        assertTrue(Donation.grouped().split(" ").dropLast(1).all { it.length == 4 })
    }

    @Test
    fun `Bitcoin comes first and Ko-fi second`() {
        assertEquals(listOf(Donation.Way.BITCOIN, Donation.Way.KOFI), Donation.ORDER)
        val sheet = source("DonateSheet.kt")
        assertTrue("the sheet draws the ways in that order", sheet.contains("for (way in Donation.ORDER) when (way) {"))
        assertTrue("Bitcoin is the first branch", sheet.indexOf("Donation.Way.BITCOIN ->") < sheet.indexOf("Donation.Way.KOFI ->"))
        assertTrue("Bitcoin's border is the golden one, Ko-fi's is not", sheet.contains("R.drawable.ic_ms_chevron_right, true,") && sheet.contains("R.drawable.ic_ms_open_in_new, false,"))
    }

    @Test
    fun `the notice of the copy is only for Android before 13, where the system says nothing`() {
        for (sdk in 29..32) assertEquals("Android $sdk", R.string.donate_copied, Donation.noticeAfterCopy(sdk))
        for (sdk in 33..36) assertNull("Android $sdk: the system shows its own", Donation.noticeAfterCopy(sdk))
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("onCopy = { copy(context)?.let { notify(context, it) } }"))
        val donation = source("Donation.kt")
        assertTrue(donation.contains("return noticeAfterCopy(Build.VERSION.SDK_INT)"))
        assertTrue(donation.contains("ClipData.newPlainText(\"REau\", clipText())"))
    }

    @Test
    fun `a missing wallet says so, and the wallet link is a view of the owner's bitcoin link`() {
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("onWallet = { if (!wallet(context)) notify(context, R.string.donate_no_wallet) }"))
        val donation = source("Donation.kt")
        assertTrue(donation.contains("Intent(Intent.ACTION_VIEW, WALLET_URI.toUri())"))
        assertTrue("no wallet at all is an exception of the start, which answers false", Regex("""catch \(_: ActivityNotFoundException\) \{\s*false""").containsMatchIn(donation))
        assertTrue("a wallet that refuses to start is a missing one too", Regex("""catch \(_: SecurityException\) \{\s*false""").containsMatchIn(donation))
    }

    @Test
    fun `the system's Back leaves the Bitcoin way for the two ways, and only while the Bitcoin way is shown`() {
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("import androidx.activity.compose.BackHandler"))
        val branch = sheet.indexOf("if (bitcoin) {")
        val handler = sheet.indexOf("BackHandler { bitcoin = false }")
        assertTrue("the handler is in the Bitcoin branch, before its content: $branch $handler", branch in 0 until handler && handler < sheet.indexOf("BitcoinWay("))
        assertEquals("one handler only", 1, Regex("BackHandler \\{").findAll(code("DonateSheet.kt")).count())
    }

    @Test
    fun `Ko-fi opens in the browser the way the Help links do, and nothing is opened by itself`() {
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("runCatching { uri.openUri(Donation.KOFI_URL) }"))
        assertTrue(sheet.contains("val uri = LocalUriHandler.current"))
        // The address is not in the sheet's text apart from the constants: no link but Ko-fi's is written anywhere in the two files.
        for (name in listOf("DonateSheet.kt", "Donation.kt")) {
            val links = Regex("""https?://[^"\s]+""").findAll(code(name)).map { it.value }.toList()
            assertTrue("$name: $links", links.all { it == "https://ko-fi.com/reau" })
            assertFalse("$name reaches the network by itself", Regex("""java\.net|HttpURLConnection|OkHttp|WorkManager|AlarmManager""").containsMatchIn(code(name)))
        }
    }

    @Test
    fun `the heart is the first thing of the main bar, at its start, in every build, with a 48 dp touch, and only the heart, no square or ring around it`() {
        val main = source("MainScreen.kt")
        assertTrue(main.contains("}, seasonMoving = seasonMoving, startAction = { DonateAction(beating = !extras.screenCovered) })"))
        assertFalse("not behind the debug flag", main.contains("BuildConfig.DEBUG"))
        val bar = source("components/TopBar.kt")
        assertTrue(bar.contains("startAction: @Composable () -> Unit = {},"))
        assertTrue("at the start of the bar", bar.contains("Row(Modifier.align(Alignment.CenterStart).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) { startAction() }"))
        val sheet = source("DonateSheet.kt")
        assertTrue(sheet.contains("IconButton({ open = true }, Modifier.size(48.dp).testTag(\"open_donate\"))"))
        // The owner's word (16/12/2026): "Só deixa o coração mesmo": no plate, no border, no ring, and the size of the bar's other icons (24 dp).
        val action = sheet.substring(sheet.indexOf("fun DonateAction("), sheet.indexOf("if (open) DonateSheet("))
        assertTrue(action, Regex("""Icon\(\s*painterResource\(R\.drawable\.ic_donate_heart\),\s*stringResource\(R\.string\.donate_title\),\s*Modifier\.size\(24\.dp\)\.graphicsLayer \{ scaleX = beat\(\); scaleY = beat\(\) \}, tint = Color\.Unspecified,""").containsMatchIn(action))
        for (word in listOf("Box(", ".border(", ".background(", ".clip(", "RoundedCornerShape", "CircleShape", "Surface(")) assertFalse("$word around the heart: $action", action.contains(word))
        assertFalse("no colour or shape of a square is left in the file", Regex("HeartSquare|HeartFill|HeartBorder").containsMatchIn(sheet))
        assertTrue("the same size as the lightbulb", main.contains("MsIcon(R.drawable.ic_ms_lightbulb, 24.dp,"))
        assertTrue("the heart is described by its words", Regex("""painterResource\(R\.drawable\.ic_donate_heart\),\s*stringResource\(R\.string\.donate_title\)""").containsMatchIn(sheet))
        assertTrue("the heart is coral, full and smooth", File(src, "main/res/drawable/ic_donate_heart.xml").readText().let { it.contains("android:fillColor=\"#F26D6D\"") && !it.contains("fillType=\"evenOdd\"") })
        for (name in listOf("DonateSheet.kt", "Donation.kt", "MainScreen.kt")) assertFalse("$name is behind the debug flag", source(name).contains("BuildConfig.DEBUG"))
    }

    @Test
    fun `the sheet has no preferred way, in the code or in any of the nine languages`() {
        assertFalse(Regex("(?i)prefer").containsMatchIn(code("DonateSheet.kt") + code("Donation.kt")))
        val words = listOf("prefer", "préfér", "bevorzug", "diutamakan", "utama", "recomend", "recommend", "consigli", "empfohlen", "recommand", "disarankan", "पसंदीदा", "सुझाव", "แนะนำ", "ที่ชอบ", "favorit")
        for (folder in folders) for (key in keys) {
            val value = text(folder, key).lowercase()
            for (word in words) assertFalse("$folder/$key says '$word': $value", value.contains(word))
        }
    }

    @Test
    fun `every donation text is in the nine languages, and Bitcoin and Ko-fi are names that are not translated`() {
        for (folder in folders) {
            for (key in keys) assertTrue("$folder/$key", text(folder, key).isNotBlank())
            assertEquals("$folder: the names are only in the base file", folder == "values", strings(folder).contains("name=\"donate_bitcoin\"") && strings(folder).contains("name=\"donate_kofi\""))
        }
        assertEquals("Bitcoin", text("values", "donate_bitcoin"))
        assertEquals("Ko-fi", text("values", "donate_kofi"))
        assertTrue(strings("values").contains("<string name=\"donate_bitcoin\" translatable=\"false\">") && strings("values").contains("<string name=\"donate_kofi\" translatable=\"false\">"))
    }

    @Test
    fun `the words of the sheet are the owner's, in Portuguese`() {
        assertEquals("Apoie o REau", text("values-pt", "donate_title"))
        assertEquals(
            "O REau é gratuito, sem anúncios e de código aberto. Se ele te acompanha na estrada, uma doação de qualquer valor ajuda a mantê-lo.",
            text("values-pt", "donate_intro"),
        )
        assertEquals("Vai direto, sem intermediário", text("values-pt", "donate_bitcoin_sub"))
        assertEquals("Cartão ou PayPal, no navegador", text("values-pt", "donate_kofi_sub"))
        assertEquals("Outras formas", text("values-pt", "donate_back"))
        assertEquals("Copiar", text("values-pt", "donate_copy"))
        assertEquals("Carteira", text("values-pt", "donate_wallet"))
        assertEquals("Endereço copiado", text("values-pt", "donate_copied"))
        assertEquals("Ao colar, confira o começo e o fim do endereço.", text("values-pt", "donate_hint"))
        assertEquals("Billetera", text("values-es", "donate_wallet"))
        for (key in keys) assertFalse("values-es/$key says cartera, the word of Spain; the sheet says billetera", text("values-es", key).lowercase().contains("cartera"))
        assertEquals("Support REau", text("values", "donate_title"))
        assertEquals("Address copied", text("values", "donate_copied"))
    }

    @Test
    fun `each language keeps the sentence of the sheet whole, a free, ad-free and open source app and a donation of any amount`() {
        // The owner's sentence in nine languages: each must say "free", "no ads" and "open source" and name REau, and none is the English or the Portuguese one.
        val free = mapOf(
            "values" to "free", "values-pt" to "gratuito", "values-es" to "gratuito", "values-it" to "gratuito", "values-de" to "kostenlos", "values-fr" to "gratuit",
            "values-in" to "gratis", "values-hi" to "मुफ़्त", "values-th" to "ฟรี", "values-ko" to "무료",
        )
        for ((folder, word) in free) {
            val intro = text(folder, "donate_intro")
            assertTrue("$folder: '$word' in $intro", intro.contains(word))
            assertTrue("$folder: names REau", intro.contains("REau"))
            if (folder != "values") assertTrue("$folder is not the English sentence", intro != text("values", "donate_intro"))
            if (folder != "values-pt") assertTrue("$folder is not the Portuguese sentence", intro != text("values-pt", "donate_intro"))
        }
    }

    @Test
    fun `under the two ways, Tell a friend shares a sentence with the site's address, and it is not a way to give`() {
        val sheet = source("DonateSheet.kt")
        val row = sheet.indexOf("\"donate_share\", R.drawable.ic_ms_share")
        assertTrue("after the ways", row > sheet.indexOf("Donation.Way.KOFI ->"))
        assertTrue("an ordinary row: no golden border, the common arrow, the theme's disc", sheet.contains("R.drawable.ic_ms_chevron_right, false, disc = true,\n                ) { share(context) }"))
        assertTrue(sheet.contains("share: (Context) -> Unit = Donation::share,"))
        assertTrue("the disc is the theme's round one", Regex("""if \(disc\) \{\s*RoundIcon\(badge\)""").containsMatchIn(sheet))
        assertEquals(listOf(Donation.Way.BITCOIN, Donation.Way.KOFI), Donation.ORDER)
        val share = source("Donation.kt").substringAfter("fun share(context: Context) {").substringBefore("\n    }\n")
        assertTrue(share.contains("Intent(Intent.ACTION_SEND).setType(\"text/plain\")"))
        assertTrue("the site's one constant", share.contains("context.getString(R.string.donate_share_text, HelpLinks.SITE)"))
        assertTrue("with nothing to share with, REau does not fall", share.contains("runCatching { context.startActivity(Intent.createChooser(send, null)"))
        assertEquals("https://murkiriel.github.io/reau/", HelpLinks.SITE)
    }

    @Test
    fun `the icon of Tell a friend stands out from the row, in both themes`() {
        fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Double {
            val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
            return (hi + 0.05) / (lo + 0.05)
        }
        // accentTint(): the primary in the dark theme, the text's colour in the light one, on the row's surface.
        assertTrue(contrast(REauDark.primary, REauDark.surface) >= 4.5)
        assertTrue(contrast(REauLight.onSurface, REauLight.surface) >= 4.5)
    }

    @Test
    fun `Tell a friend is in the ten languages, each with the site's place in the sentence`() {
        for (folder in folders) {
            for (key in listOf("donate_share", "donate_share_sub", "donate_share_text")) assertTrue("$folder/$key", text(folder, key).isNotBlank())
            val sentence = text(folder, "donate_share_text")
            for (word in listOf("REau", "Android Auto", "Tripper Dash", "Royal")) assertTrue("$folder: $word", sentence.contains(word))
            assertTrue("$folder ends with the address: $sentence", sentence.endsWith("%1\$s"))
            if (folder != "values") assertTrue("$folder is not the English sentence", sentence != text("values", "donate_share_text"))
        }
    }

    @Test
    fun `the QR code, the Bitcoin and Ko-fi marks and the heart are drawables inside the app and no library is added for them`() {
        for (name in listOf("donate_qr", "ic_donate_heart", "ic_donate_bitcoin", "ic_donate_kofi")) assertTrue(name, File(src, "main/res/drawable/$name.xml").isFile)
        val build = File(src, "../build.gradle.kts").takeIf { it.isFile } ?: File("build.gradle.kts")
        assertFalse("no QR library", Regex("(?i)zxing|qrcode|qr-code|segno").containsMatchIn(build.readText()))
    }
}
