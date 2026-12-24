package com.reau.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The credits: one project per line, name, "© holder · licence", its role. Every project whose code or facts REau uses
 * is there, grouped by the side of the app it serves, with the licence its terms ask to be named.
 */
class CreditsTest {
    private val all = Credits.groups.flatMap { it.entries }

    /** The one line with no address to copy: EstrelaAustral's repository is private (the NOTICE says so). */
    private val NO_ADDRESS = "EstrelaAustral"

    @Test
    fun `the three groups, in order`() {
        assertEquals(listOf(Credits.Side.ANDROID_AUTO, Credits.Side.DASH, Credits.Side.LIBRARIES), Credits.groups.map { it.side })
    }

    @Test
    fun `in the dash group the starting point comes second, right after the first dash project`() {
        val dash = Credits.groups.single { it.side == Credits.Side.DASH }.entries.map { it.name }
        assertEquals(listOf("NorthStar", "EstrelaAustral"), dash.take(2))
    }

    @Test
    fun `libraries and fonts go by their maker, A to Z, with each maker's lines together`() {
        val libs = Credits.groups.single { it.side == Credits.Side.LIBRARIES }.entries
        fun maker(e: Credits.Entry) = e.holder.removePrefix("© ").replace(Regex("^\\d{4}(-\\d{4})? "), "").removePrefix("The ").lowercase()
        assertEquals(libs.sortedWith(compareBy({ maker(it) }, { it.name.lowercase() })), libs)
        assertEquals(
            listOf(
                "AndroidX and Jetpack Compose", "Conscrypt", "Fraunces", "protobuf-java", "Material Symbols", "Hanken Grotesk",
                "Kotlin and kotlinx-coroutines", "JetBrains Mono", "NOAA solar position equations", "Open-Meteo", "JMuxer",
            ),
            libs.map { it.name },
        )
    }

    @Test
    fun `every project REau uses is credited with its licence`() {
        val expected = mapOf(
            // The AGPL as each project states it: "or later" in OpenCfMoto (and its fork) and in Reid's original, "only" in MOTO-HUB.
            "OpenCfMoto" to "AGPL-3.0-or-later", "ridescreen-aa" to "AGPL-3.0-or-later", "headunit-revived" to "AGPL-3.0", "open-headunit" to "AGPL-3.0",
            "headunit" to "AGPL-3.0-or-later", "MOTO-HUB" to "AGPL-3.0-only", "aa-proxy-rs" to "GPL-2.0", "NorthStar" to "Apache-2.0",
            "better-dash" to "Apache-2.0", "recon-dash" to "AGPL-3.0", "open-dash" to "Apache-2.0",
            // Facts only, no code: the glyph scan's licence does not allow commercial use, the Pod's protocol document is Apache.
            "TripperDashPlusPlus" to "PolyForm-Noncommercial-1.0.0", "WazeTripper" to "Apache-2.0",
            "EstrelaAustral" to "Apache-2.0", "AndroidX and Jetpack Compose" to "Apache-2.0", "protobuf-java" to "BSD-3-Clause",
            "Conscrypt" to "Apache-2.0",
            // The language and the coroutines inside the APK, and the weather's data (CC BY asks for the credit).
            "Kotlin and kotlinx-coroutines" to "Apache-2.0", "Open-Meteo" to "CC-BY-4.0",
            // The sun's equations behind the day/night theme: NOAA publishes them for anyone's use.
            "NOAA solar position equations" to "Public domain",
            // The player of the page the web server gives the browsers, inside the APK's assets.
            "JMuxer" to "MIT",
            // The fonts and the icons inside the APK.
            "Fraunces" to "OFL-1.1", "Hanken Grotesk" to "OFL-1.1", "JetBrains Mono" to "OFL-1.1", "Material Symbols" to "Apache-2.0",
        )
        assertEquals(expected.keys, all.map { it.name }.toSet())
        for (e in all) assertEquals(e.name, expected[e.name], e.licence)
    }

    @Test
    fun `each line has a holder, a role and an address to copy`() {
        for (e in all) {
            assertTrue(e.name, e.role != 0)
            // EstrelaAustral is a private repository: its line has no address to copy (the NOTICE says so); every other has one.
            assertTrue(e.name, e.url.startsWith("https://") || (e.name == NO_ADDRESS && e.url.isEmpty()))
        }
        assertTrue("every line names a holder", all.none { it.holder.isBlank() })
    }

    /** Checked with `gh` on 30/10/2026: these projects moved, and the old address only redirects. The new one is the one given. */
    @Test
    fun `the addresses given are the projects' current ones, not the ones that redirect`() {
        val urls = all.associate { it.name to it.url }
        assertEquals("https://github.com/aa-proxy/aa-proxy-rs", urls["aa-proxy-rs"])
        assertEquals("https://github.com/OpenMotoDash/better-dash", urls["better-dash"])
        assertEquals("https://github.com/webstream-labs/jmuxer", urls["JMuxer"])
        assertEquals("https://github.com/mgb1982/ridescreen-aa", urls["ridescreen-aa"])
        assertEquals("https://github.com/jnsdias/wazetripper", urls["WazeTripper"])
        assertEquals("https://github.com/kolaCZek/TripperDashPlusPlus", urls["TripperDashPlusPlus"])
        val notice = java.io.File("../NOTICE").readText()
        assertTrue("the NOTICE says EstrelaAustral's repository is private", "a private repository" in notice.substringAfter("EstrelaAustral (Apache License 2.0)"))
    }

    @Test
    fun `the starting point is credited for what REau took from it`() {
        val role = all.single { it.name == "EstrelaAustral" }.role
        assertEquals("the starting-point text, in both languages' resources", com.reau.app.R.string.credit_role_estrelaaustral, role)
    }

    @Test
    fun `REau's own source address is the one the Credits screen gives`() {
        assertEquals("https://github.com/Murkiriel/reau", Credits.SOURCE_URL)
    }

    @Test
    fun `the weather's data is credited as Open-Meteo asks, with its address`() {
        val e = all.single { it.name == "Open-Meteo" }
        assertTrue(e.holder, e.holder.contains("Open-Meteo.com"))
        assertEquals("https://open-meteo.com", e.url)
    }

    @Test
    fun `the fonts and protobuf carry the year their own font tables and licence files state`() {
        val years = mapOf("Fraunces" to "2020", "Hanken Grotesk" to "2021", "JetBrains Mono" to "2020", "protobuf-java" to "2008", "JMuxer" to "2018", "Conscrypt" to "2013")
        for ((name, year) in years) assertTrue(name, all.single { it.name == name }.holder.startsWith("© $year "))
    }

    /** Audit of 20/10/2026 (second pass): the credits screen linked projects (the fonts', open-headunit's holder) that the NOTICE did not. */
    @Test
    fun `the NOTICE carries the address of every project the Credits screen links`() {
        val notice = java.io.File("../NOTICE").readText()
        // The AndroidX line links the library family's page, the NOTICE the Jetpack page it belongs to.
        val shorter = mapOf("AndroidX and Jetpack Compose" to "https://developer.android.com/jetpack")
        val missing = all.filter { it.url.isNotEmpty() }.filter { e -> (shorter[e.name] ?: e.url) !in notice }.map { "${it.name} ${it.url}" }
        assertEquals("addresses the Credits screen has and the NOTICE has not", emptyList<String>(), missing)
    }

    @Test
    fun `the NOTICE names the holder the Credits screen gives open-headunit`() {
        val notice = java.io.File("../NOTICE").readText()
        val block = notice.substringAfter("open-headunit (GNU Affero").substringBefore("headunit-revived (GNU Affero")
        assertTrue(all.single { it.name == "open-headunit" }.holder, "Copyright André Rinas (andreknieriem)" in block)
    }

    /** Audit of 17/12/2026: the two projects of that lineage are signed by the person, not by the GitHub user alone, on the screen and in the NOTICE. */
    @Test
    fun `headunit-revived and open-headunit are credited to André Rinas, as the projects sign it, and open-headunit's role says the handshake`() {
        for (name in listOf("headunit-revived", "open-headunit")) assertTrue(name, all.single { it.name == name }.holder.contains("André Rinas (andreknieriem)"))
        val en = java.io.File("src/main/res/values/strings_extra.xml").readText()
        assertTrue(en, "name=\"credit_holder_headunit_revived\">© André Rinas (andreknieriem) and the headunit lineage<" in en)
        assertTrue(en, "name=\"credit_role_open_headunit\">frame reassembly, video recovery and the handshake fix<" in en)
    }

    /** Audit of 17/12/2026: the Google projects carry the holder their own notice names, the same on the screen and in the NOTICE. */
    @Test
    fun `the holders of the Google projects are the ones the NOTICE gives`() {
        val notice = java.io.File("../NOTICE").readText()
        for (name in listOf("AndroidX and Jetpack Compose", "Conscrypt", "Material Symbols", "protobuf-java")) {
            val holder = all.single { it.name == name }.holder.removePrefix("© ")
            assertTrue("$name: Copyright $holder", "Copyright $holder" in notice)
        }
    }

    /** The AGPL's version is said as each project states it, and the NOTICE's headings say the same. */
    @Test
    fun `the AGPL versions on the screen are the ones the NOTICE headings give`() {
        val notice = java.io.File("../NOTICE").readText()
        val heading = mapOf("OpenCfMoto" to "or later", "ridescreen-aa" to "or later", "MOTO-HUB" to "only")
        for ((name, suffix) in heading) {
            assertTrue(name, Regex("""\n${Regex.escape(name)} \(GNU Affero General Public License v3\.0 $suffix\)\n""").containsMatchIn(notice))
        }
        assertEquals("AGPL-3.0-or-later", all.single { it.name == "OpenCfMoto" }.licence)
        assertEquals("AGPL-3.0-only", all.single { it.name == "MOTO-HUB" }.licence)
    }

    /** The projects whose ideas or facts REau uses, with no code of theirs: each has its entry, with the words that say so, and its address. */
    @Test
    fun `the idea-only and facts-only projects are in the NOTICE, with no code copied`() {
        val notice = java.io.File("../NOTICE").readText().replace(Regex("\\s+"), " ")
        val ridescreen = notice.substringAfter("ridescreen-aa (GNU Affero General Public License v3.0 or later)").substringBefore("open-headunit (GNU Affero")
        assertTrue("the address", "https://github.com/mgb1982/ridescreen-aa" in ridescreen)
        assertTrue("ideas only", "What REau took are ideas and two values, and no code of it is in the repository or in the APK" in ridescreen)
        for (file in listOf("util/BoundedRelease.kt", "aa/VideoDecoder.kt", "aa/DecoderStartGuard.kt")) assertTrue(file, file in ridescreen)
        assertTrue("the two values", "1.5 s" in ridescreen && "after 2 stalls" in ridescreen)
        assertTrue("the date of the copy it was checked in", "local copy of 2026-11-26" in ridescreen)
        val waze = notice.substringAfter("WazeTripper (Apache License 2.0)").substringBefore("The full text of the Apache License 2.0")
        assertTrue("the address", "https://github.com/jnsdias/wazetripper" in waze)
        assertTrue("facts only", "no code copied" in waze && "No file, text or image of that project is in the repository or in the APK" in waze)
        for (file in listOf("pod/PodProtocol.kt", "pod/PodManeuverMap.kt")) assertTrue(file, file in waze)
        assertTrue(java.io.File("src/main/java/com/reau/app/pod/PodProtocol.kt").isFile)
        assertTrue(java.io.File("src/main/java/com/reau/app/pod/PodManeuverMap.kt").isFile)
    }

    /** Audit of 17/12/2026: the file HeadQLink's value lived in was removed in 0.3.1, so the credit left the screen, the NOTICE and the resources. */
    @Test
    fun `HeadQLink is gone from the screen, the NOTICE and the resources of every language`() {
        assertTrue(all.none { it.name == "HeadQLink" })
        assertTrue(!java.io.File("../NOTICE").readText().contains("HeadQLink", ignoreCase = true))
        val dirs = java.io.File("src/main/res").listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
        assertEquals(10, dirs.count { java.io.File(it, "strings_extra.xml").isFile })
        for (d in dirs) {
            val f = java.io.File(d, "strings_extra.xml")
            if (f.isFile) assertTrue(d.name, !f.readText().contains("headqlink", ignoreCase = true))
        }
    }

    @Test
    fun `the new credits have their role in the nine languages, and the headunit-revived holder names André Rinas in each`() {
        val dirs = listOf("values", "values-pt", "values-es", "values-it", "values-de", "values-fr", "values-hi", "values-th", "values-in", "values-ko")
        for (d in dirs) {
            val text = java.io.File("src/main/res/$d/strings_extra.xml").readText()
            for (key in listOf("credit_role_ridescreen_aa", "credit_role_tripperdashplusplus", "credit_role_wazetripper")) {
                assertTrue("$d $key", Regex("""name="$key">[^<]{10,}<""").containsMatchIn(text))
            }
            assertTrue("$d: the holder names André Rinas", "André Rinas (andreknieriem)" in text)
        }
    }

    @Test
    fun `the NOTICE credits the glyph scan with its licence and its required notice, and the glyph table says who measured it`() {
        val notice = java.io.File("../NOTICE").readText()
        val block = notice.substringAfter("): dash maneuver glyph bytes").substringBefore("recon-dash (GNU Affero")
            .replace(Regex("\\s+"), " ")
        assertTrue("the entry is there", block.length in 200..2_000)
        assertTrue("the holder, as that licence's Required Notice asks", Regex("""Copyright \d{4} \S+""").containsMatchIn(block) && "Required Notice" in block)
        assertTrue("the licence is named in the entry's title", Regex("""\n\S+ \([A-Za-z ]+License [0-9.]+\): dash maneuver glyph bytes\n""").containsMatchIn(notice))
        assertTrue("the file", "dash/nav/DashManeuverGlyphs.kt" in block)
        assertTrue("facts only", "no code, text or images of that project are in the repository or in the APK" in block)
        val table = java.io.File("src/main/java/com/reau/app/dash/nav/DashManeuverGlyphs.kt").readText()
        assertTrue("who measured", "Its author, not REau," in table)
        assertTrue("what REau's own dash confirmed", "NOT yet confirmed on REau's own dash" in table)
        assertTrue("the old claim is gone", "each visible glyph was checked by eye" !in table)
    }

    @Test
    fun `the NOTICE lists the weather among the parts copied or adapted from EstrelaAustral, with files that exist`() {
        val notice = java.io.File("../NOTICE").readText()
        val block = notice.substringAfter("EstrelaAustral (Apache License 2.0)").substringBefore("OpenCfMoto (GNU Affero")
        assertTrue("copied or adapted", "copied or adapted from EstrelaAustral" in block)
        assertTrue("the weather", "the weather (weather/ and its screen, ui/WeatherScreen.kt)" in block.replace(Regex("\\s+"), " "))
        assertTrue(java.io.File("src/main/java/com/reau/app/weather").isDirectory)
        assertTrue(java.io.File("src/main/java/com/reau/app/ui/WeatherScreen.kt").isFile)
    }

    @Test
    fun `NOAA is credited as public domain, with the address its NOTICE block gives`() {
        val e = all.single { it.name == "NOAA solar position equations" }
        assertEquals("Public domain", e.licence)
        val notice = java.io.File("../NOTICE").readText()
        val block = notice.substringAfter("NOAA solar position equations (public domain)").substringBefore("Open-Meteo (data under")
        assertTrue(e.url, e.url in block)
        assertTrue("data/SolarClock.kt" in block)
        assertTrue(java.io.File("src/main/java/com/reau/app/data/SolarClock.kt").isFile)
    }

    @Test
    fun `the public domain licence is said in the rider's language, and only that one`() {
        val en = java.io.File("src/main/res/values/strings_extra.xml").readText()
        val pt = java.io.File("src/main/res/values-pt/strings_extra.xml").readText()
        assertTrue(en, "name=\"credit_licence_public_domain\">Public domain<" in en)
        assertTrue(pt, "name=\"credit_licence_public_domain\">Domínio público<" in pt)
        assertEquals(listOf("NOAA solar position equations"), Credits.groups.flatMap { it.entries }.filter { it.licence == Credits.PUBLIC_DOMAIN }.map { it.name })
        assertTrue(java.io.File("src/main/java/com/reau/app/ui/CreditsScreen.kt").readText().contains("Credits.PUBLIC_DOMAIN"))
    }
}
