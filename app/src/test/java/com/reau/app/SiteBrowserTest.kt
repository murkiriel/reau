package com.reau.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** What a look at the site in a browser found, kept fixed: the bar over the links' targets, pages wider than the phone, the subtitles on a change of language, the search and the enlarged picture. */
class SiteBrowserTest {
    private val docs = listOf(File("docs"), File("../docs")).first { it.isDirectory }
    private val css = File(docs, "assets/site.css").readText()
    private val site = File(docs, "assets/site.js").readText()
    private val faq = File(docs, "assets/faq.js").readText()

    @Test
    fun `what is linked to stops under the bar at the top, whatever its height`() {
        assertTrue("before the script the bar is as tall as it gets", ":root{--top:184px}" in css)
        assertTrue("html{scroll-padding-top:calc(var(--top) + 16px)}" in css)
        assertTrue(".toc{position:sticky;top:calc(var(--top) + 12px)" in css)
        assertTrue(".toc{max-height:calc(100vh - var(--top) - 28px)" in css)
        assertTrue("r.style.setProperty('--top',h.offsetHeight+'px')" in site)
        assertTrue("measured at the start and at each new width", "}topBar();window.addEventListener('resize',topBar);" in site)
        assertTrue("and at each new language", "tracks(l);topBar();" in site)
        assertTrue("the index marks the section under the bar", "getPropertyValue('--top'),10)||84)+26)+'px 0px -60% 0px'" in faq)
    }

    @Test
    fun `where the bar scrolls away the index does not leave room for it, and above the text it shows whole`() {
        val narrow = "@media(max-width:1000px){.toc{top:12px;max-height:calc(100vh - 28px)}}@media(max-width:900px){.toc{max-height:none}}"
        assertTrue("the bar scrolls away up to 1000px", "@media(max-width:1000px){header.top{position:static}" in css)
        assertTrue("after the rules it changes", css.indexOf(narrow) > css.indexOf(".toc{max-height:calc(100vh - var(--top) - 28px)"))
    }

    @Test
    fun `a long word or address goes to the next line on the phone`() {
        assertTrue("main code,main a{overflow-wrap:anywhere}" in css)
        assertTrue("in a table the columns keep their words", "main td code,main td a{overflow-wrap:normal}" in css)
        assertTrue("h1{overflow-wrap:break-word}@media(max-width:600px){h1{hyphens:auto}}" in css)
    }

    @Test
    fun `a change of language shows one subtitle, or none when they are off`() {
        assertTrue("what the rider had is read before the tracks change", "var on=a.subsOn=[].some.call(a.textTracks" in site)
        assertTrue("var on=v.subsOn;" in site)
        assertTrue("t.mode=on&&m?'showing':'disabled';" in site)
        assertTrue("said again after the browser's own choice", "}one();setTimeout(one,0);" in site)
    }

    @Test
    fun `the search finds wifi and wi-fi alike`() {
        val dashes = Regex(Regex("""replace\(/(\[-[^/]+])/g,''\)""").find(faq)!!.groupValues[1])
        for (written in listOf("wi-fi", "wi\u2011fi", "wi\u2013fi", "wifi")) assertTrue(written, "wifi" == dashes.replace(written, ""))
    }

    @Test
    fun `the enlarged picture takes the focus, has a name and gives the focus back`() {
        assertTrue("o.tabIndex=-1;" in site && "document.body.appendChild(o);o.focus();" in site)
        assertTrue("o.setAttribute('aria-label',im.alt)" in site)
        assertTrue("else if(ev.key==='Tab')ev.preventDefault();" in site)
        assertTrue("if(last&&last.focus)last.focus();" in site)
    }

    // Reads the CSS: the net of the CI, which may have no Chrome. Where the browser puts each piece is scripts/dev/test_site_layout.py's.
    /** The owner's request of 24/12/2026: on the phone the menu is under the name in every language (in Hindi and Korean it fitted beside it), and on a wide screen the name fills the two rows. */
    @Test
    fun `the menu is always under the name on the phone, and the name fills the two rows on a wide screen`() {
        val phone = "@media(max-width:640px),(max-width:1000px) and (max-height:500px){nav.main{flex:0 0 100%}"
        assertTrue("the phone upright and on its side", phone in css)
        assertFalse("no later rule lets the menu go up again", Regex("""nav\.main\{[^}]*flex:""").containsMatchIn(css.substringAfter(phone)))
        val start = "@media(min-width:1240px){"
        val wide = css.substringAfter(start).substringBefore("}}")
        assertTrue("the size of the name", ";font-size:52px;line-height:1}" in wide && ".brand img{width:84px;height:84px;" in wide)
        assertFalse("no later rule changes the name", Regex("""\.brand( img)?\{""").containsMatchIn(css.substringAfter(start).substringAfter("}}")))
        assertTrue(".bar{display:grid;grid-template-columns:auto 1fr" in wide && ".brand{grid-row:1/3" in wide && ".tools{grid-column:2" in wide)
        assertTrue("one letter for the name in every language", "font:700 24px Georgia,\"Noto Serif\"," in css)
    }

    @Test
    fun `the golden text of the light theme is easy to read on the page and on the code's background`() {
        val light = css.substringAfter(":root[data-theme=light]{").substringBefore("}")
        fun colour(name: String) = Regex("--$name:#([0-9A-F]{6})").find(light)!!.groupValues[1]
        for (behind in listOf("paper", "code", "card", "cream")) assertTrue(behind, contrast(colour("goldt"), colour(behind)) >= 4.5)
        assertFalse("the big 404 uses it too", "Georgia,serif;color:var(--gold);margin:0}" in css)
    }

    private fun contrast(a: String, b: String): Double {
        val (dark, bright) = listOf(luminance(a), luminance(b)).sorted()
        return (bright + 0.05) / (dark + 0.05)
    }

    private fun luminance(hex: String): Double {
        val (r, g, b) = hex.chunked(2).map { it.toInt(16) / 255.0 }.map { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
}
