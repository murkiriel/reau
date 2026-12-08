package com.reau.app.ui

import com.reau.app.service.Phase
import com.reau.app.service.ProjectionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The editor needs a screen, the picker and the running service, so what joins them is read from the source (as the other "...IsWired" tests do); what each part decides is in
 * WallpaperTransformTest, WallpaperPixelsTest, WallpaperStoreEditTest and WallpaperMaskTest.
 */
class WallpaperEditorIsWiredTest {
    private val main = File("src/main/java/com/reau/app")
    private val editor = File(main, "ui/WallpaperEditorScreen.kt").readText()
    private val settings = File(main, "ui/SettingsScreen.kt").readText()
    private val activity = File(main, "MainActivity.kt").readText()
    private val live = File(main, "service/LiveSides.kt").readText()
    private val service = File(main, "service/ProjectionService.kt").readText()

    @Test
    fun `the new picture goes to the dash at once only while the card mode runs`() {
        assertTrue(ProjectionService.redrawCardApplies(Phase.RUNNING, card = true))
        assertFalse("Android Auto's mode keeps its own picture", ProjectionService.redrawCardApplies(Phase.RUNNING, card = false))
        assertFalse(ProjectionService.redrawCardApplies(Phase.PREPARING, card = true))
        assertFalse(ProjectionService.redrawCardApplies(Phase.STOPPED, card = true))
    }

    @Test
    fun `the service hands the new picture to the live sides and never starts by it`() {
        assertTrue(service, "ACTION_REDRAW_CARD -> worker.execute {" in service)
        assertTrue(service, "sides?.redrawCard()" in service)
        val send = service.substringAfter("fun redrawCard(context: Context): Boolean {").substringBefore("fun stop(context: Context)")
        assertTrue(send, "if (!redrawCardApplies(current.value.phase, current.value.card)) return false" in send)
        assertTrue("startService, not startForegroundService", "context.startService(" in send && "startForegroundService" !in send)
    }

    @Test
    fun `the live sides draw it on the same surface, picture after picture, and never end the projection for it`() {
        val redraw = live.substringAfter("override fun redrawCard(): Boolean {").substringBefore("// One picture at a time on the compositor")
        assertTrue(redraw, "if (!wallpaper) return false" in redraw)
        assertTrue(redraw, "compositor.inputSurface.takeIf { started } ?: return false" in redraw)
        assertTrue(redraw, "Setup.cardPictures(appContext)" in redraw)
        assertTrue(redraw, "drawCardTries(surface, pictures.first(), pictures.drop(1))" in redraw)
        assertFalse("a picture that cannot be drawn is not a failure of the projection", "cardFailed" in redraw || "report(" in redraw)
    }

    @Test
    fun `a photo chosen, an example, the editor and the going back to the default all send the new picture`() {
        val intake = File(main, "card/WallpaperIntake.kt").readText()
        assertEquals(3, Regex("ProjectionService.redrawCard\\(context\\)").findAll(intake).count())
        val editing = File(main, "card/WallpaperEditing.kt").readText()
        assertTrue(editing, "store.edit(params)" in editing && "ProjectionService.redrawCard(context)" in editing)
    }

    @Test
    fun `the settings open the editor for the rider's own picture only, and offer the examples`() {
        assertTrue(settings, "settingsActions.onAdjustCard" in settings && ".takeIf { s.cardImage == REauSettings.OWN_CARD }" in settings)
        assertTrue(settings, "\"card_examples\"" in settings && "settingsActions.onPickExample(all[index])" in settings)
        assertTrue(activity, "onAdjustCard = { open(SettingsPage.WALLPAPER) }" in activity && "onPickExample = wallpaperIntake::pickExample" in activity)
        val page = activity.substringAfter("SettingsPage.WALLPAPER -> com.reau.app.ui.WallpaperEditorScreen(").substringBefore("SettingsPage.CREDITS")
        assertTrue(page, "onClose = onBack" in page && "onBack()" in page)
        assertTrue("the page's own back handler takes the editor back to the settings", "BackHandler(onBack = back)" in activity)
    }

    @Test
    fun `the editor draws the exact glass with no ring, and saves off the main thread through the editing`() {
        assertTrue(editor, "WallpaperMask(window, Modifier.fillMaxSize())" in editor)
        assertTrue(editor, "withContext(Dispatchers.IO) { WallpaperEditing.save(context, params) }" in editor)
        val code = editor.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/**") }.joinToString("\n")
        for (word in listOf("DashMask", "bubble", "BUBBLE", "PanelMaskOverlay")) assertFalse("the editor uses $word", word in code)
    }

    @Test
    fun `the gestures are the limits' own, a snap at the end of a drag and a double tap`() {
        assertTrue(editor, "WallpaperTransform.zoomedAround(" in editor && "WallpaperTransform.pannedBy(" in editor)
        assertTrue(editor, "WallpaperTransform.snapped(now, size.first, size.second)" in editor)
        assertTrue(editor, "WallpaperTransform.doubleTapped(now, size.first, size.second)" in editor)
        assertTrue("the touch slop of the system", "LocalViewConfiguration.current.touchSlop" in editor)
        assertTrue("the shortcuts only set the parameters", "WallpaperTransform.fitted(params, fit, pw, ph)" in editor)
    }

    @Test
    fun `every icon button of the editor has its words and a touch target of 48 dp`() {
        val buttons = Regex("IconButton\\(").findAll(editor).count()
        assertEquals("the turn, the two zooms and the four moves", 7, buttons)
        // Each icon button, up to the next one: its icon says what it does, and its target is 48 dp.
        val each = editor.split("IconButton(").drop(1)
        assertEquals(buttons, each.size)
        for (chunk in each) {
            val own = chunk.substringBefore("@Composable")
            assertTrue(own.take(300), "description = stringResource" in own.take(400))
            assertTrue(own.take(300), "heightIn(min = 48.dp)" in own.take(300))
        }
        assertEquals("the save and cancel buttons are 48 dp too", 2, Regex("testTag\\(\"wallpaper_editor_(save|cancel)\"\\)").findAll(editor).count())
        for (line in editor.lines().filter { "heightIn(min =" in it }) assertTrue(line, "48.dp" in line || "160.dp" in line)
    }

    @Test
    fun `the main controls are in sight and the rest is folded under more adjustments`() {
        val body = editor.substringAfter("private fun EditorBody(").substringBefore("@Composable\nprivate fun androidx.compose.foundation.layout.RowScope.RowCancel")
        val order = listOf("FitRow(", "ZoomRow(", "ToneRows(", "WeightLine(", "MoreAdjustments(")
        assertEquals(order, order.sortedBy { body.indexOf(it) })
        val more = editor.substringAfter("private fun MoreAdjustments(")
        assertTrue(more, "if (!open) return" in more)
        assertTrue("the softness is under it", more.indexOf("wallpaper_softness") > more.indexOf("if (!open) return"))
    }

    @Test
    fun `the texts of the editor and of the examples are in the four languages, with the same placeholders`() {
        val values = File("src/main/res/values/strings.xml").readText()
        val names = Regex("""<string name="((?:action_)?wallpaper_[a-z_]+)">""").findAll(values).map { it.groupValues[1] }.toList()
        assertTrue(names.size > 40)
        for (folder in listOf("values-pt", "values-es", "values-hi")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names) {
                val text = Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1)
                assertTrue("$folder: $name", !text.isNullOrBlank())
                val english = Regex("""<string name="$name">(.*?)</string>""").find(values)!!.groupValues[1]
                assertEquals("$folder: $name placeholders", Regex("%\\d\\$[sd]").findAll(english).map { it.value }.sorted().toList(), Regex("%\\d\\$[sd]").findAll(text!!).map { it.value }.sorted().toList())
            }
        }
    }
}
