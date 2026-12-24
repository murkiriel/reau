package com.reau.app.ui

import com.reau.app.ui.components.BrandLinks
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Instagram link of the logo and of the "REau" written as the brand (the owner's request of 19/12/2026): the address, where it is wired (the main bar, the credits header, the
 * terms once accepted) and where it is not (the lock mode's screen, the terms' gate, anything of the panel), the way it is opened (the rider's tap, through Android, a failure a notice)
 * and the button's words in the ten languages. The Compose behaviour is in the instrumented BrandLinkTest.
 */
class BrandLinkSourceTest {
    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun source(name: String) = File(src, "main/java/com/reau/app/$name").readText()
    private fun code(name: String) = source(name).replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("""(?m)^\s*//.*$"""), "")
    private fun text(folder: String, name: String): String =
        Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(File(src, "main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `the address is the project's profile and is written once, in one object`() {
        assertEquals("https://www.instagram.com/reau.app/", BrandLinks.INSTAGRAM_URL)
        val writers = File(src, "main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && "instagram.com" in code(it.relativeTo(File(src, "main/java/com/reau/app")).path) }.map { it.name }.toList()
        assertEquals(listOf("BrandLinks.kt"), writers)
    }

    @Test
    fun `the tap hands the address to Android's handler, guarded, and says so when nothing can open it`() {
        val link = code("ui/components/BrandLink.kt")
        assertTrue(link.contains("val uri = LocalUriHandler.current"))
        assertTrue(link.contains("runCatching { uri.openUri(BrandLinks.INSTAGRAM_URL) }.onFailure { Toast.makeText(context, none, Toast.LENGTH_LONG).show() }"))
        assertTrue("a button for the services", link.contains("role = Role.Button") && link.contains("contentDescription = description"))
        assertTrue(link.contains("stringResource(R.string.brand_instagram)") && link.contains("stringResource(R.string.brand_instagram_none)"))
        // Nothing but the tap: no ripple-less trick, no network, no automatic open.
        assertFalse(Regex("""java\.net|HttpURLConnection|OkHttp|WorkManager|AlarmManager|LaunchedEffect|startActivity""").containsMatchIn(link))
        assertEquals("one place opens it", 1, Regex("""openUri\(""").findAll(link).count())
        // A disabled link leaves the content alone: no wrapper, no touch, no semantics.
        assertTrue(link.contains("if (!enabled) {\n        content()\n        return\n    }"))
    }

    @Test
    fun `the logo is a link on the main bar, on the credits header and on the terms to read, and only there`() {
        assertTrue(code("ui/MainScreen.kt").contains("REauTopBar(brandLink = !extras.screenCovered, actions = {"))
        assertTrue("the terms gate has none, the terms to read have it", code("ui/TermsScreen.kt").contains("REauTopBar(onBack = if (gate) null else onBack, markBesideName = true, brandLink = !gate)"))
        val credits = code("ui/CreditsScreen.kt")
        assertTrue(credits.contains("BrandLink(enabled = true, tag = \"credits_brand_link\")"))
        assertTrue("the icon and the name are inside the one button", credits.indexOf("BrandLink(enabled") < credits.indexOf("BrandIcon(52.dp") && credits.indexOf("BrandIcon(52.dp") < credits.indexOf("BrandName(34.sp"))
        val bar = code("ui/components/TopBar.kt")
        assertTrue(bar.contains("brandLink: Boolean = false"))
        assertTrue("both ways the main bar draws the name are inside a link", bar.contains("BrandLink(brandLink, tag = if (brandLink) \"brand_link\" else null) {") && bar.contains("BrandLink(brandLink, tag = \"title\") { BrandName(28.sp, name) }"))
        // The bars of the inner screens do not draw the logo as a link (their titles may hold the word REau, which is only text).
        val users = File(src, "main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && Regex("""\bBrandLink\(""").containsMatchIn(code(it.relativeTo(File(src, "main/java/com/reau/app")).path)) }.map { it.name }.sorted().toList()
        assertEquals(listOf("BrandLink.kt", "CreditsScreen.kt", "TopBar.kt"), users)
        val withFlag = File(src, "main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && "brandLink =" in it.readText() }.map { it.name }.sorted().toList()
        assertEquals(listOf("MainScreen.kt", "TermsScreen.kt"), withFlag)
    }

    @Test
    fun `the lock mode's screen, the projection screens and the panel code have no link`() {
        for (name in listOf("ui/ScreenLockScreen.kt", "ui/LockOverHost.kt", "ui/LockModeNoticeLook.kt", "ui/AndroidAutoScreen.kt", "ui/PodAndroidAutoScreen.kt", "ui/AaFullScreen.kt")) {
            val c = code(name)
            assertFalse("$name has a brand link", Regex("""BrandLink|BrandLinks|brandLink|instagram""", RegexOption.IGNORE_CASE).containsMatchIn(c))
        }
        // The lock screen's small "REau" is plain text.
        assertTrue(code("ui/ScreenLockScreen.kt").contains("brandTitle(stringResource(R.string.app_name), LockInk.brand)"))
        for (dir in listOf("dash", "pod", "video", "aa", "service")) {
            val hits = File(src, "main/java/com/reau/app/$dir").walkTopDown().filter { it.isFile && it.extension == "kt" && "instagram" in it.readText().lowercase() }.map { it.name }.toList()
            assertTrue("$dir: $hits", hits.isEmpty())
        }
    }

    @Test
    fun `the words are in the ten languages, name the account, and are not the English one left behind`() {
        val en = text("values", "brand_instagram")
        val enNone = text("values", "brand_instagram_none")
        assertEquals("REau on Instagram (@reau.app)", en)
        for (folder in folders) {
            val d = text(folder, "brand_instagram")
            val none = text(folder, "brand_instagram_none")
            assertTrue("$folder: $d", "@reau.app" in d && "REau" in d && "Instagram" in d)
            assertTrue("$folder: $none", "Instagram" in none)
            if (folder != "values") {
                assertTrue("$folder left in English: $d", d != en)
                assertTrue("$folder left in English: $none", none != enNone)
            }
            assertFalse("$folder: no stray link in the words", "http" in d || "http" in none)
        }
    }
}
