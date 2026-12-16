package com.reau.app.util

import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.data.RideDiagnostics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipInputStream

/**
 * On the emulator: the export zips every file of the diag
 * folder, the share intent hands a link the picked app can read (REau's FileProvider), and the share sheet opens.
 */
@RunWith(AndroidJUnit4::class)
class DiagnosticsExportOnDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).bufferedReader().use { it.readText() }

    private fun entries(uri: Uri): List<String> = context.contentResolver.openInputStream(uri)!!.use { input ->
        val zip = ZipInputStream(input)
        generateSequence { zip.nextEntry }.map { it.name }.toList()
    }

    @Test
    fun theZipHasEveryFileOfTheFolderAndTheLinkReadsBack() {
        RideDiagnostics.startProcess("test")
        RideDiagnostics.logAndWait("test", "export-test-${System.nanoTime()}")
        val diag = RideDiagnostics.logDir()!!
        val zip = DiagnosticsExport.write(context)
        assertNotNull("a zip", zip)

        val intent = DiagnosticsExport.shareIntent(context, zip!!)
        assertEquals(Intent.ACTION_SEND, intent.action)
        assertEquals("application/zip", intent.type)
        assertTrue("the picked app may read it", intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        @Suppress("DEPRECATION") val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("${context.packageName}.fileprovider", uri.authority)
        val inFolder = diag.listFiles()!!.filter { it.isFile }.map { it.name }.sorted()
        // Plus the header the zip opens with (what the app was when it was exported), which is no file of the folder.
        val inZip = entries(uri)
        assertEquals("the header first", DiagnosticsExport.HEADER_ENTRY, inZip.firstOrNull())
        assertEquals("every file of the folder", inFolder, inZip.drop(1).sorted())
    }

    @Test
    fun theRecordingsGoInTheirFoldersWhenAskedFor() {
        RideDiagnostics.startProcess("test")
        val video = File(context.filesDir, "video").apply { mkdirs() }
        val marker = File(video, "export-test.h264").apply { writeText("x") }
        try {
            val zip = DiagnosticsExport.write(context, withRecordings = true)!!
            @Suppress("DEPRECATION") val uri = DiagnosticsExport.shareIntent(context, zip).getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
            assertTrue("the recording in its folder", "video/export-test.h264" in entries(uri))
        } finally {
            marker.delete()
        }
    }

    /**
     * The riders' case: a messenger is handed the link, reads it late (a queue, a big upload, a conversation picked minutes later), and meanwhile the
     * rider shares again ("without", then "with" the recordings) and a projection starts. The first link has to read still.
     */
    @Test
    fun aLinkAlreadyHandedOutStillReadsAfterTheNextShareAndAProjectionStart() {
        RideDiagnostics.startProcess("test")
        val first = DiagnosticsExport.write(context)!!
        @Suppress("DEPRECATION") val uri = DiagnosticsExport.shareIntent(context, first).getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        val before = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().size }

        val second = DiagnosticsExport.write(context, withRecordings = true)!!
        DiagnosticsExport.forgetZips(File(context.cacheDir, DiagnosticsExport.SHARED_DIR)) // what ProjectionService.housekeeping does

        assertTrue("the second share is not the first", second.name != first.name)
        val after = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().size } // FileNotFoundException before the zips were kept
        assertEquals("the very same file", before, after)
        assertTrue("and the second is there too", second.exists())
    }

    /** The grant the picked app gets follows the intent's ClipData with the read flag: the link is in both the extra and the clip. */
    @Test
    fun theLinkIsAlsoTheClipDataThatTheGrantFollows() {
        RideDiagnostics.startProcess("test")
        val zip = DiagnosticsExport.write(context)!!
        val intent = DiagnosticsExport.shareIntent(context, zip)
        @Suppress("DEPRECATION") val extra = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        assertEquals(1, intent.clipData?.itemCount)
        assertEquals(extra, intent.clipData?.getItemAt(0)?.uri)
        val chooser = Intent.createChooser(intent, "Compartilhar registros")
        assertTrue("the read flag on the chooser too", chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("the link in the chooser's clip", extra, chooser.clipData?.getItemAt(0)?.uri)
    }

    @Test
    fun theShareSheetOpens() {
        RideDiagnostics.startProcess("test")
        val zip = DiagnosticsExport.write(context)!!
        val chooser = Intent.createChooser(DiagnosticsExport.shareIntent(context, zip), "Compartilhar registros")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        try {
            val deadline = System.currentTimeMillis() + 10_000
            var top = ""
            while (System.currentTimeMillis() < deadline) {
                top = shell("dumpsys activity activities").lines().firstOrNull { "mResumedActivity" in it || "topResumedActivity" in it }.orEmpty()
                if ("Chooser" in top || "Resolver" in top) break
                Thread.sleep(200)
            }
            assertTrue("the share sheet on top: $top", "Chooser" in top || "Resolver" in top)
        } finally {
            shell("input keyevent KEYCODE_BACK")
        }
    }
}
