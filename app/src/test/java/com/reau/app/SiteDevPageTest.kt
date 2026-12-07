package com.reau.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The REau Dev page (the test build's fixed address, 07/12/2026) is a page of the site like the others: docs/pt/dev.html, docs/en/dev.html and docs/es/dev.html
 * with the same header, menu, flags that lead to the same page in the other language, footer and style sheet, plus the script that sends the browser to the APK.
 * docs/dev.html, at the root, stays the address that is shared: it picks the browser's language like the home page and goes to one of the three. The pages
 * are not indexed, and neither the menu nor the sitemap lists them. Read from the files, as [SiteIntegrityTest] does; the script's behavior is tested by
 * scripts/test_dev_page.py.
 */
class SiteDevPageTest {
    private val root = listOf(File(".."), File(".")).first { File(it, "gradle/wrapper").isDirectory }
    private val docs = File(root, "docs")
    private val languages = mapOf("pt" to "pt-BR", "en" to "en", "es" to "es")
    private fun page(language: String) = File(docs, "$language/dev.html").readText()
    private fun menu(html: String) = Regex("""<nav class="main".*?</nav>""", RegexOption.DOT_MATCHES_ALL).find(html)!!.value

    @Test
    fun `each language has its REau Dev page, in the layout of the site and not indexed`() {
        for ((language, said) in languages) {
            val html = page(language)
            assertTrue("$language: lang", html.startsWith("""<!doctype html><html lang="$said">"""))
            assertTrue("$language: noindex", """<meta name="robots" content="noindex">""" in html)
            assertTrue("$language: the style sheet", """<link rel="stylesheet" href="../assets/site.css">""" in html)
            assertTrue("$language: canonical", """<link rel="canonical" href="https://murkiriel.github.io/reau/$language/dev.html">""" in html)
            for (other in languages.keys) assertTrue("$language: hreflang $other", """href="https://murkiriel.github.io/reau/$other/dev.html"""" in html)
            assertTrue("$language: header, menu and footer", listOf("""<header class="top">""", """<nav class="main"""", """<div class="langs"""", """<footer class="foot">""").all { it in html })
            assertEquals("$language: scripts", listOf("../assets/dev.js", "../assets/site.js"), Regex("""<script src="([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList())
            assertEquals("$language: one h1", 1, Regex("""<h1\b""").findAll(html).count())
            assertTrue("$language: the fallback", """<p class="dev-wait">""" in html && """<p class="dev-fail" hidden>""" in html && """class="dev-apk" href="https://github.com/Murkiriel/reau/releases" hidden""" in html)
            assertTrue("$language: noscript", "<noscript><p>" in html)
            assertFalse("$language: the text is in one language only", Regex("""<section\b""").containsMatchIn(html))
        }
        assertTrue("Baixando a REau Dev mais recente…" in page("pt"))
        assertTrue("Downloading the latest REau Dev…" in page("en"))
        assertTrue("Descargando la REau Dev más reciente…" in page("es"))
    }

    @Test
    fun `the flags lead to the REau Dev page of the other language and the page's own flag is the current one`() {
        for (language in languages.keys) {
            val flags = Regex("""<div class="langs".*?</div>""", RegexOption.DOT_MATCHES_ALL).find(page(language))!!.value
            val links = Regex("""<a href="([^"]+)" hreflang="([^"]+)"[^>]*?(aria-current="page")?>""").findAll(flags).map { Triple(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }.toList()
            assertEquals(language, listOf("pt-BR", "en", "es"), links.map { it.second })
            for ((href, hreflang, current) in links) {
                val target = languages.entries.first { it.value == hreflang }.key
                assertEquals("$language -> $target", if (target == language) "dev.html" else "../$target/dev.html", href)
                assertEquals("$language -> $target: current", target == language, current.isNotEmpty())
            }
        }
    }

    @Test
    fun `the menu is the site's own, with no REau Dev item, and the sitemap, the home page and the other pages do not name the page except by its flags`() {
        for (language in languages.keys) {
            val own = menu(page(language)).substringBefore("""<div class="langs"""")
            val privacy = menu(File(docs, "$language/privacy.html").readText()).substringBefore("""<div class="langs"""")
            assertEquals(language, privacy.replace(""" aria-current="page"""", ""), own)
            assertFalse(language, "dev.html" in own)
            assertFalse(language, "aria-current" in own)
        }
        assertFalse("dev.html" in File(docs, "sitemap.xml").readText())
        assertFalse("dev.html" in File(docs, "index.html").readText())
        assertFalse("dev.html" in File(docs, "404.html").readText())
        for (language in languages.keys) for (other in File(docs, language).listFiles { f -> f.extension == "html" && f.name != "dev.html" }!!) {
            assertFalse(other.name, "dev.html" in other.readText())
        }
    }

    @Test
    fun `the fixed address picks the browser's language like the home page and goes to one of the three pages, and shows the three links without JavaScript`() {
        val html = File(docs, "dev.html").readText()
        val home = File(docs, "index.html").readText()
        fun chooser(text: String) = Regex("""<script>try\{var s=null;.*?</script>""", RegexOption.DOT_MATCHES_ALL).find(text)!!.value
        assertEquals(chooser(home).replace("location.replace(v+'/')", "location.replace(v+'/dev.html')"), chooser(html))
        assertTrue("""<meta name="robots" content="noindex">""" in html)
        assertEquals(listOf("pt/dev.html", "en/dev.html", "es/dev.html"), Regex("""<a class="btn p" href="([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList())
        assertTrue("no script is loaded", "<script src=" !in html)
        assertTrue("the style sheet and the logo are there", File(docs, "assets/site.css").isFile && File(docs, "assets/logo.svg").isFile)
    }

    @Test
    fun `the script that sends the browser to the APK is kept to its checks`() {
        val script = File(docs, "assets/dev.js").readText()
        for (needed in listOf("credentials: 'omit'", "referrerPolicy: 'no-referrer'", "TIMEOUT_MS = 8000", "AbortController", "location.replace(apk)")) assertTrue(needed, needed in script)
        for (banned in listOf("innerHTML", "eval(", "document.write", "document.cookie", "localStorage", "XMLHttpRequest", "sendBeacon")) assertFalse(banned, banned in script)
    }
}
