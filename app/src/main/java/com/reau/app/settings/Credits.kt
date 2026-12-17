package com.reau.app.settings

import androidx.annotation.StringRes
import com.reau.app.R

/**
 * The credits page: one project per line, the name, "© holder · licence", and its role. The list holds every project
 * whose code or published facts REau uses, directly or through another project in it, grouped by the side of the app
 * it serves. Names and holders are as each project states them in its own LICENSE or NOTICE. What each project gave to REau ([Entry.role]) is a text of the resources, in the nine languages; the few names and
 * holders with a word of the language in them have a resource too ([Entry.nameText], [Entry.holderText]), and the
 * [Entry.name] and [Entry.holder] given are then the language-free keys (the tag of the line, the order of the list).
 */
object Credits {
    /** The licence of a work in the public domain: shown in the rider's language (the other licences are names that need no translation). */
    const val PUBLIC_DOMAIN = "Public domain"

    enum class Side { ANDROID_AUTO, DASH, LIBRARIES }

    data class Entry(
        val name: String,
        val holder: String,
        val licence: String,
        @param:StringRes val role: Int,
        val url: String,
        /** The name as the rider reads it, when the name has a word of the language in it; 0 shows [name]. */
        @param:StringRes val nameText: Int = 0,
        /** The holder as the rider reads it, when it has a word of the language in it; 0 shows [holder]. */
        @param:StringRes val holderText: Int = 0,
    )

    data class Group(val side: Side, val entries: List<Entry>)

    // The AGPL as each project states it: "or later" where its NOTICE or file headers say so (REau itself is version 3 only, which both combine with).
    private const val AGPL = "AGPL-3.0"
    private const val AGPL_ONLY = "AGPL-3.0-only"
    private const val AGPL_LATER = "AGPL-3.0-or-later"
    private const val POLYFORM_NC = "PolyForm-Noncommercial-1.0.0"
    private const val GPL2 = "GPL-2.0"
    private const val APACHE = "Apache-2.0"
    private const val OFL = "OFL-1.1"
    private const val MIT = "MIT"

    /**
     * Where REau's own source code is published. REau is under the AGPL-3.0, whose section 13 asks that a user of the
     * app can get its source: the credits page shows this address and copies it on a tap.
     */
    const val SOURCE_URL = "https://github.com/Murkiriel/reau"

    /**
     * The group and the people the "who tested it on the road" section thanks, each in bold in the section's two paragraphs (a text of the
     * resources, in the nine languages). The names are the same in every language, in Latin letters.
     */
    val THANKED: List<String> = listOf(
        "Brazil Riders Community", "Marcus Pessoa", "João Henrique", "Benjamim Vilela", "Cláudio Vianna", "Luiz Henrique", "Léo Amato", "Matheus Castellar",
    )

    val groups: List<Group> = listOf(
        Group(
            Side.ANDROID_AUTO,
            listOf(
                Entry("OpenCfMoto", "© 2026 Alexandru", AGPL_LATER,
                    R.string.credit_role_opencfmoto, "https://github.com/zanderp/open-cfmoto", holderText = R.string.credit_holder_opencfmoto),
                // A fork of OpenCfMoto: REau took ideas from it, no code (the NOTICE says which). The project carries no copyright line of its own.
                Entry("ridescreen-aa", "© mgb1982", AGPL_LATER,
                    R.string.credit_role_ridescreen_aa, "https://github.com/mgb1982/ridescreen-aa"),
                // The holder as the project signs it (André Rinas; andreknieriem is his name on GitHub).
                Entry("headunit-revived", "© André Rinas (andreknieriem)", AGPL,
                    R.string.credit_role_headunit_revived, "https://github.com/andreknieriem/headunit-revived",
                    holderText = R.string.credit_holder_headunit_revived),
                Entry("open-headunit", "© André Rinas (andreknieriem)", AGPL,
                    R.string.credit_role_open_headunit, "https://github.com/andreknieriem/open-headunit"),
                Entry("headunit", "© 2011-2015 Michael A. Reid", AGPL_LATER,
                    R.string.credit_role_headunit, "https://github.com/mikereidis/headunit"),
                Entry("MOTO-HUB", "© 2026 Vincenzo Buonomano", AGPL_ONLY,
                    R.string.credit_role_moto_hub, "https://github.com/vincenzobpt/MOTO-HUB", holderText = R.string.credit_holder_moto_hub),
                // Protocol facts only (GPL-2.0 does not combine with the AGPL-3.0, so no code is taken from it).
                Entry("aa-proxy-rs", "© Mariusz Białończyk", GPL2,
                    R.string.credit_role_aa_proxy_rs, "https://github.com/aa-proxy/aa-proxy-rs"),
            ),
        ),
        Group(
            Side.DASH,
            listOf(
                Entry("NorthStar", "© 2026 Aditya Dasika", APACHE,
                    R.string.credit_role_northstar,
                    "https://github.com/adityadasika21/NorthStar"),
                // A private repository: an address that does not open for anyone else is not offered to copy (the NOTICE says so).
                Entry("EstrelaAustral", "© 2026 Murkiriel", APACHE,
                    R.string.credit_role_estrelaaustral, ""),
                Entry("better-dash", "© norbertFeron", APACHE,
                    R.string.credit_role_better_dash, "https://github.com/OpenMotoDash/better-dash"),
                Entry("recon-dash", "© MinotaurG", AGPL,
                    R.string.credit_role_recon_dash, "https://github.com/dubey44/recon-dash"),
                Entry("open-dash", "© 2026 Subtle Sayak", APACHE,
                    R.string.credit_role_open_dash, "https://github.com/subtlesayak/open-dash", holderText = R.string.credit_holder_open_dash),
                // Facts only: which byte draws which maneuver arrow, from its published glyph scan. Its licence does not allow commercial use
                // and does not combine with the AGPL-3.0, so nothing but facts is taken (the NOTICE says so).
                Entry("TripperDashPlusPlus", "© 2026 Martin Kolací", POLYFORM_NC,
                    R.string.credit_role_tripperdashplusplus, "https://github.com/kolaCZek/TripperDashPlusPlus"),
                // The Tripper Pod's protocol, as its docs/PROTOCOL.md sets it out: facts only, no code. The repository's LICENSE has no copyright line
                // of the project's own (the one in it is of the pipeline it was built on), so the holder is the repository's owner on GitHub.
                Entry("WazeTripper", "© jnsdias", APACHE,
                    R.string.credit_role_wazetripper, "https://github.com/jnsdias/wazetripper"),
            ),
        ),
        Group(
            Side.LIBRARIES,
            // By maker, A to Z (the leading year and "The" do not count), each maker's lines together and by name; the
            // fonts and the icons are the ones inside the APK (NOTICE, licenses/). A year shows only where the project
            // states one: the fonts' in their own name tables, protobuf's in its LICENSE.
            listOf(
                Entry("AndroidX and Jetpack Compose", "© The Android Open Source Project", APACHE, R.string.credit_role_androidx,
                    "https://developer.android.com/jetpack/androidx", nameText = R.string.credit_name_androidx),
                Entry("Conscrypt", "© 2013 The Android Open Source Project", APACHE, R.string.credit_role_conscrypt, "https://github.com/google/conscrypt"),
                Entry(
                    "Fraunces", "© 2020 The Fraunces Project Authors (Undercase Type)", OFL, R.string.credit_role_fraunces,
                    "https://github.com/undercasetype/Fraunces",
                ),
                Entry("protobuf-java", "© 2008 Google Inc.", "BSD-3-Clause", R.string.credit_role_protobuf, "https://github.com/protocolbuffers/protobuf"),
                Entry("Material Symbols", "© Google LLC", APACHE, R.string.credit_role_material_symbols, "https://github.com/google/material-design-icons"),
                Entry(
                    "Hanken Grotesk", "© 2021 The Hanken Grotesk Project Authors", OFL, R.string.credit_role_hanken,
                    "https://github.com/marcologous/hanken-grotesk",
                ),
                Entry(
                    "Kotlin and kotlinx-coroutines", "© JetBrains", APACHE, R.string.credit_role_kotlin,
                    "https://github.com/JetBrains/kotlin", nameText = R.string.credit_name_kotlin, holderText = R.string.credit_holder_kotlin,
                ),
                Entry(
                    "JetBrains Mono", "© 2020 The JetBrains Mono Project Authors", OFL, R.string.credit_role_jetbrains_mono,
                    "https://github.com/JetBrains/JetBrainsMono",
                ),
                // The equations behind the day/night theme (data/SolarClock.kt, REau's own code); NOAA's pages are public domain.
                Entry("NOAA solar position equations", "NOAA Global Monitoring Laboratory", PUBLIC_DOMAIN, R.string.credit_role_noaa,
                    "https://gml.noaa.gov/grad/solcalc/azel.html"),
                // CC BY 4.0 asks for the credit; the free API asks for "Weather data by Open-Meteo.com" with a link.
                Entry("Open-Meteo", "© Open-Meteo.com", "CC-BY-4.0", R.string.credit_role_open_meteo, "https://open-meteo.com"),
                // MIT asks for the notice to travel with the code: the licence text is in assets/web/jmuxer.LICENSE, inside the APK.
                Entry("JMuxer", "© 2018 Samir Das", MIT, R.string.credit_role_jmuxer, "https://github.com/webstream-labs/jmuxer"),
            ),
        ),
    )
}
