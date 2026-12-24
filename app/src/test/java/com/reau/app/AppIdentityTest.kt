package com.reau.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The identity the phone knows the app by: one app, one package (com.reau.app; since 0.3.0 there is no second edition), with the debug build
 * installed beside it as its own app (com.reau.app.dev, "REau Dev"; the code keeps the namespace com.reau.app), and the
 * version is semantic (0.y.z);
 * debug builds add the build's own timestamp (-dev+yy.MM.dd-HH.mm), which the ride log prints so a log can be matched to
 * the APK that wrote it.
 */
class AppIdentityTest {

    @Test
    fun `the app is its own package, and the test build is another app beside it`() {
        assertEquals(if (BuildConfig.DEBUG) "com.reau.app.dev" else "com.reau.app", BuildConfig.APPLICATION_ID)
    }

    @Test
    fun `the build file gives the debug build the dev suffix and nothing else`() {
        val gradle = java.io.File("build.gradle.kts").readText()
        assertEquals("one suffix in the whole file", 1, Regex("applicationIdSuffix").findAll(gradle).count())
        val debug = gradle.substringAfter("        debug {").substringBefore("        release {")
        assertTrue(debug, "applicationIdSuffix = \".dev\"" in debug)
        assertTrue("the shortcut of the icon follows the build's package", "resValue(\"string\", \"reau_application_id\", \"com.reau.app.dev\")" in debug)
        assertTrue("the release keeps the id of the published app", "applicationId = \"com.reau.app\"" in gradle && "resValue(\"string\", \"reau_application_id\", \"com.reau.app\")" in gradle)
        assertEquals("the namespace stays the code's", 1, Regex("""namespace = "com\.reau\.app"""").findAll(gradle).count())
    }

    @Test
    fun `the version name is semantic, with the build's timestamp on debug builds`() {
        val semantic = Regex("""\d+\.\d+\.\d+(-dev\+\d{2}\.\d{2}\.\d{2}-\d{2}\.\d{2})?""")
        assertTrue(BuildConfig.VERSION_NAME, semantic.matches(BuildConfig.VERSION_NAME))
    }

    @Test
    fun `this is the 0 5 line of releases`() {
        assertTrue(BuildConfig.VERSION_NAME, BuildConfig.VERSION_NAME.startsWith("0.5."))
    }

    @Test
    fun `a build made later has a higher version code`() {
        // Minutes since the Unix epoch: any build of 2026 or later is above 29 million.
        assertTrue(BuildConfig.VERSION_CODE.toString(), BuildConfig.VERSION_CODE > 29_000_000)
    }

    @Test
    fun `the phone shows the app by app_label, which the debug build makes REau Dev, and the name inside the app stays REau`() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertEquals("the app and the Quick Settings tile", 2, Regex("""android:label="@string/app_label"""").findAll(manifest).count())
        assertTrue("no other label", "android:label=\"@string/app_name\"" !in manifest)
        val main = File("src/main/res/values/strings.xml").readText()
        assertTrue(main, """<string name="app_label" translatable="false">@string/app_name</string>""" in main)
        assertTrue(main, """<string name="app_name" translatable="false">REau</string>""" in main)
        val debug = File("src/debug/res/values/app_label.xml").readText()
        assertTrue(debug, """<string name="app_label" translatable="false">REau Dev</string>""" in debug)
        assertTrue("the tile", "tile.label = getString(R.string.app_label)" in File("src/main/java/com/reau/app/service/QuickStart.kt").readText())
        // No language of the published app redefines the name: it is the brand, the same in all of them.
        for (dir in listOf("values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            for (file in File("src/main/res/$dir").listFiles().orEmpty()) assertTrue(file.path, "app_label" !in file.readText() && "name=\"app_name\"" !in file.readText())
        }
    }

    @Test
    fun `the notifications carry no app name of their own, so the phone's header (the manifest's app_label) is the one the rider reads`() {
        for (name in listOf("service/ProjectionNotification.kt", "update/UpdateNoticeAndroid.kt")) {
            val code = File("src/main/java/com/reau/app/$name").readText()
            assertTrue(name, "R.string.app_name" !in code)
        }
    }

    @Test
    fun `the debug build has its own icon with the DEV seal on the published ground, and the published icon is untouched`() {
        val main = File("src/main/res/drawable")
        val debug = File("src/debug/res/drawable")
        for (name in listOf("ic_launcher_foreground", "ic_launcher_monochrome")) {
            assertNotEquals(name, File(main, "$name.xml").readText(), File(debug, "$name.xml").readText())
        }
        // The ground is the published one (03/12/2026): the debug build has no ground of its own, only the seal tells the two apart.
        assertTrue("the published ground is dark grey", "#FF121212" in File(main, "ic_launcher_background.xml").readText())
        assertTrue("the Dev build has no ground of its own", !File(debug, "ic_launcher_background.xml").exists())
        assertTrue("the seal", "#FFE64A19" in File(debug, "ic_launcher_foreground.xml").readText() && "#FFE64A19" !in File(main, "ic_launcher_foreground.xml").readText())
        // The launcher's adaptive icon files are the published app's, shared: only the drawables they name differ in the debug build.
        assertTrue(File("src/main/res/mipmap-anydpi/ic_launcher.xml").readText().contains("@drawable/ic_launcher_foreground"))
        assertTrue(!File("src/debug/res/mipmap-anydpi").exists())
    }
}
