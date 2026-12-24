package com.reau.app.pod

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Bluetooth permissions of the Tripper Pod (phase E3, and the owner's decision of 18/12/2026 that the Pod is in the published app) are in the main manifest, the one every build shares, and nowhere
 * else: the debug build's manifest only has the lab and the test activities. They are asked at run time only when the Pod is the chosen panel. Read from the manifests themselves, as the other tests of the permissions do.
 */
class BluetoothManifestTest {
    private val root = File("src")
    private val main = File(root, "main/AndroidManifest.xml").readText()
    private val debug = File(root, "debug/AndroidManifest.xml").readText()

    private fun tags(manifest: String, tag: String): List<String> = Regex("""<$tag\b[^>]*?/?>""", RegexOption.DOT_MATCHES_ALL).findAll(manifest).map { it.value }.toList()

    private fun permission(manifest: String, name: String): String? = tags(manifest, "uses-permission").firstOrNull { "\"android.permission.$name\"" in it }

    @Test
    fun `the main manifest has the four Bluetooth permissions and the feature, as the plan says`() {
        val scan = permission(main, "BLUETOOTH_SCAN")!!
        assertTrue(scan, "android:usesPermissionFlags=\"neverForLocation\"" in scan)
        assertFalse("the scan is for Android 12 and later: no maxSdkVersion", "maxSdkVersion" in scan)
        val connect = permission(main, "BLUETOOTH_CONNECT")!!
        assertFalse(connect, "maxSdkVersion" in connect || "usesPermissionFlags" in connect)
        for (old in listOf("BLUETOOTH", "BLUETOOTH_ADMIN")) {
            val tag = permission(main, old)!!
            assertTrue("$old only for Android 10 and 11: $tag", "android:maxSdkVersion=\"30\"" in tag)
        }
        val feature = tags(main, "uses-feature").single { "android.hardware.bluetooth_le" in it }
        assertTrue(feature, "android:required=\"false\"" in feature)
        assertEquals("only those four, and no advertising: the local server does not advertise", 4, tags(main, "uses-permission").count { "BLUETOOTH" in it })
        assertFalse(main, "BLUETOOTH_ADVERTISE" in main)
        assertTrue("the manifest was read", tags(main, "uses-permission").size >= 19)
    }

    @Test
    fun `no other source set has a manifest that names Bluetooth, and the debug one has only the lab and the test activities`() {
        val manifests = root.listFiles { f -> f.isDirectory }!!.map { File(it, "AndroidManifest.xml") }.filter { it.isFile }.associateBy { it.parentFile!!.name }
        assertTrue(manifests.keys.toString(), manifests.keys.containsAll(listOf("main", "debug")))
        for ((set, manifest) in manifests) assertEquals("$set: Bluetooth in the manifest", set == "main", Regex("""android\.permission\.BLUETOOTH|bluetooth_le""").containsMatchIn(manifest.readText()))
        assertFalse("a release has no manifest of its own", File(root, "release/AndroidManifest.xml").exists())
        assertFalse(File(root, "benchmark/AndroidManifest.xml").exists())
        assertTrue("the debug manifest asks for no permission at all", tags(debug, "uses-permission").isEmpty())
    }

    @Test
    fun `the lab is an activity of the debug manifest, not exported and with no filter`() {
        val activity = Regex("""<activity\s+android:name="\.debug\.PodLabActivity"[^>]*?/>""", RegexOption.DOT_MATCHES_ALL).find(debug)!!.value
        assertTrue(activity, "android:exported=\"false\"" in activity)
        assertFalse(debug.substringAfter("PodLabActivity").substringBefore("</activity>").contains("intent-filter") && "/>" !in activity)
        assertTrue("the class is where the manifest says", File(root, "debug/java/com/reau/app/debug/PodLabActivity.kt").isFile)
    }

    @Test
    fun `the code of every build names a Bluetooth permission only in PodPermissions, and the debug-only lab only as text in its entry`() {
        val named = File(root, "main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }
            .filter { Regex(""""BLUETOOTH_(SCAN|CONNECT|ADVERTISE|ADMIN)"""").containsMatchIn(it.readText()) }.map { it.name }.toList()
        assertEquals(listOf("PodGatt.kt"), named)
        val lab = File(root, "main/java").walkTopDown().filter { it.isFile && it.extension == "kt" && "PodLabActivity" in it.readText() }.map { it.name }.toList()
        assertEquals("the debug-only lab is named in the code of every build as text, in one place", listOf("PodLabEntry.kt"), lab)
    }
}
