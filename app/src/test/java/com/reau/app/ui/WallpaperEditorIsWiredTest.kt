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
    private val screen = File(main, "ui/WallpaperScreen.kt").readText()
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
        val redraw = live.substringAfter("override fun redrawCard(): Boolean {").substringBefore("// The slides of the wallpaper")
        assertTrue(redraw, "if (!wallpaper) return false" in redraw)
        assertTrue(redraw, "compositor.inputSurface.takeIf { started } ?: return false" in redraw)
        assertTrue(redraw, "Setup.cardPictures(appContext, slide, textContext)" in redraw)
        assertTrue(redraw, "drawCardTries(surface, pictures.first(), pictures.drop(1))" in redraw)
        assertFalse("a picture that cannot be drawn is not a failure of the projection", "cardFailed" in redraw || "report(" in redraw)
    }

    @Test
    fun `a photo chosen, a mark, a removal, the editor and the going back to the default all send the new picture`() {
        val intake = File(main, "card/WallpaperIntake.kt").readText()
        assertEquals("a picture taken, a gallery change, the going back to the default", 3, Regex("ProjectionService.redrawCard\\(context\\)").findAll(intake).count())
        assertTrue("the settings follow the marks", "cardImageFor(after.marked.isNotEmpty(), now.cardImage)" in intake)
        assertTrue("a default picture chosen leaves no picture marked", "if (before == REauSettings.DEFAULT_CARD && gallery.state().marked.isNotEmpty()) writtenOrNull { gallery.update { it.unmarkedAll() } }" in intake)
        val editing = File(main, "card/WallpaperEditing.kt").readText()
        assertTrue(editing, "gallery.store(id).edit(params)" in editing && "ProjectionService.redrawCard(context)" in editing)
    }

    @Test
    fun `the wallpaper's screen opens the editor for the picture looked at, and show the gallery with the marks and the interval`() {
        assertTrue(screen, "settingsActions.onAdjustCard" in screen && "if (moving) settingsActions.onAdjustVideo(looked!!) else settingsActions.onAdjustCard()" in screen && ".takeIf { looked != null }," in screen)
        assertTrue("only the rider's own picture is removed", ".takeIf { looked != null && WallpaperGalleryState.isUserId(looked) }" in screen)
        assertTrue(screen, "WallpaperGalleryRow(shown, gallery, settingsActions.onGalleryLook, settingsActions.onGalleryMark)" in screen)
        assertTrue("the interval is asked only with two or more marked", "takeIf { it.marked.size >= 2 }" in screen && "SlideIntervalRow(" in screen)
        assertTrue(activity, "onAdjustCard = { open(SettingsPage.WALLPAPER_EDITOR) }" in activity && "onGalleryMark = wallpaperIntake::toggle" in activity)
        assertTrue(activity, "onGalleryLook = wallpaperIntake::focus" in activity && "onSlideInterval = wallpaperIntake::interval" in activity && "onGalleryDelete = wallpaperIntake::delete" in activity)
        val page = activity.substringAfter("SettingsPage.WALLPAPER_EDITOR -> com.reau.app.ui.WallpaperEditorScreen(").substringBefore("SettingsPage.CREDITS")
        assertTrue(page, "onClose = back" in page && "back()" in page)
        assertTrue("the page's own back handler takes the editor back to the wallpaper's screen", "BackHandler(onBack = back)" in activity)
        assertTrue(activity, "SettingsPage.WALLPAPER_EDITOR -> ({ goTo(SettingsPage.WALLPAPER) })" in activity)
    }

    @Test
    fun `the preview and the gallery look again by the observed number, and say it when the preview could not be made`() {
        // What makes the number move is tested as behavior (WallpaperChangesTest); what the compose code can only show is that it observes that number, and not a file's date.
        val preview = screen.substringAfter("private fun CardPreview(").substringBefore("\n}\n")
        assertTrue(preview, "WallpaperChanges.version.collectAsStateWithLifecycle().value" in preview)
        assertTrue(preview, "produceState<WallpaperPreview<ImageBitmap>?>(null, image, version)" in preview)
        assertFalse("the date of the frame is not what makes the preview look again", "lastModified" in preview)
        assertTrue("a preview that could not be made is said, not left as the one before", "WallpaperPreview.of(" in preview && "card_preview_unavailable" in preview)
        assertTrue(preview, "if (preview == WallpaperPreview.Unavailable) {" in preview)
        val gallery = File(main, "ui/WallpaperGalleryRow.kt").readText()
        assertTrue(gallery, "LaunchedEffect(version)" in gallery && "LaunchedEffect(entry, version)" in gallery)
    }

    @Test
    fun `the editor draws the exact glass with no ring, and saves off the main thread through the editing`() {
        assertTrue(editor, "WallpaperMask(window, Modifier.fillMaxSize())" in editor)
        assertTrue(editor, "withContext(Dispatchers.IO) { WallpaperEditing.save(context, entry, params) }" in editor)
        val code = editor.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/**") }.joinToString("\n")
        for (word in listOf("DashMask", "bubble", "BUBBLE", "PanelMaskOverlay")) assertFalse("the editor uses $word", word in code)
    }

    @Test
    fun `the gestures are the limits' own, a snap at the end of a drag and a double tap`() {
        assertTrue(editor, "WallpaperTransform.zoomedAround(" in editor && "WallpaperTransform.pannedBy(" in editor)
        assertTrue(editor, "WallpaperTransform.snapped(now, size.first, size.second)" in editor)
        assertTrue(editor, "WallpaperTransform.doubleTapped(now, size.first, size.second)" in editor)
        assertTrue("the touch slop of the system", "LocalViewConfiguration.current.touchSlop" in editor)
        assertTrue("the shortcuts only set the parameters", "WallpaperTransform.touched(params, fit, pw, ph)" in editor)
    }

    @Test
    fun `every icon button of the editor has its words and a touch target of 48 dp`() {
        val buttons = Regex("IconButton\\(").findAll(editor).count()
        assertEquals("the turn and the two zooms: the picture is moved by the gestures alone", 3, buttons)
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
    fun `the main controls are in sight, the reset is one of them, and there is no tone, no lightness, no mover and no second view of the result`() {
        val body = editor.substringAfter("private fun EditorBody(").substringBefore("private fun ResetButton")
        val order = listOf("FitRow(", "ZoomRow(", "ResetButton {")
        assertEquals(order, order.sortedBy { body.indexOf(it) })
        assertTrue("the reset is in sight, not behind a fold", "if (open)" !in editor && "wallpaper_more" !in editor)
        for (gone in listOf("Slider", "ToneRows", "MoveRow", "MoreAdjustments", "wallpaper_result", "wallpaper_sun", "wallpaper_soft", "WeightLine", "liveTone", "MOVE_STEP_PX", "brightness", "contrast")) {
            assertFalse("the editor still has $gone", gone in editor)
        }
    }

    @Test
    fun `the texts of the editor and of the examples are in the four languages, with the same placeholders`() {
        val values = File("src/main/res/values/strings.xml").readText()
        val names = Regex("""<string name="((?:action_)?wallpaper_[a-z_]+)">""").findAll(values).map { it.groupValues[1] }.toList()
        assertTrue(names.size > 40)
        for (folder in listOf("values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in names) {
                val text = Regex("""<string name="$name">(.*?)</string>""").find(xml)?.groupValues?.get(1)
                assertTrue("$folder: $name", !text.isNullOrBlank())
                val english = Regex("""<string name="$name">(.*?)</string>""").find(values)!!.groupValues[1]
                assertEquals("$folder: $name placeholders", Regex("%\\d\\$[sd]").findAll(english).map { it.value }.sorted().toList(), Regex("%\\d\\$[sd]").findAll(text!!).map { it.value }.sorted().toList())
            }
        }
    }

    @Test
    fun `nothing heavy is done on the main thread, the kept photo is decoded off it and the turn is the canvas's`() {
        val load = editor.substringAfter("private fun loadKept(gallery: WallpaperGallery): Loaded {").substringBefore("@Composable")
        assertTrue(load, "BitmapFactory.decodeFile" in load)
        assertTrue("loaded in the IO dispatcher", "withContext(Dispatchers.IO) { loadKept(gallery) }" in editor)
        val body = editor.substringAfter("private fun EditorBody(").substringBefore("private fun androidx.compose.foundation.layout.RowScope.RowCancel")
        assertFalse(body, "photoOf" in body || "turnedBitmap" in body || "createBitmap" in body || "WallpaperPixels.render" in body)
        assertFalse("no second bitmap is made for a turn", "turnedBitmap" in editor || "Matrix()" in editor)
        assertTrue("the photo is turned by the canvas", "withTransform({ rotate(90f * Math.floorMod(params.turns, WallpaperParams.TURNS), middle) })" in editor)
    }

    @Test
    fun `the guides come on only past the slop, and two fingers that did not move are no tap`() {
        val step = editor.substringAfter("fun step(event: PointerEvent, moved: Float): Boolean {").substringBefore("/** A pinch and a drag")
        assertTrue(step, step.indexOf("if (event.changes.size <= 1 && moved <= slop) return false") < step.indexOf("dragging(true)"))
        val gesture = editor.substringAfter("private suspend fun AwaitPointerEventScope.editGesture(").substringBefore("\n}\n")
        assertFalse("not at the touch's start", "dragging(true)" in gesture)
        assertTrue(gesture, "multi = multi || last.changes.size > 1" in gesture && "env.ended(edited, multi, down" in gesture)
        val ended = editor.substringAfter("fun ended(").substringBefore("private suspend fun AwaitPointerEventScope.editGesture")
        assertTrue(ended, ended.indexOf("multi -> taps.broken()") in 0 until ended.indexOf("WallpaperTaps.isTap("))
    }

    @Test
    fun `the shortcuts row and the touch of one are the transform's, which is tested as behavior`() {
        // What is marked and what a touch leaves is in WallpaperTransformTest (fitMarks, touched); here only that the screen takes both from it and keeps the touch across a turn of the phone.
        val row = editor.substringAfter("internal fun FitRow(").substringBefore("@Composable")
        assertTrue(row, "WallpaperTransform.fitMarks(params, pw, ph, picked)" in row && "onFit(fit)" in row)
        assertTrue("the touch is the transform's, kept by the screen", "WallpaperTransform.touched(params, fit, pw, ph)" in editor && "picked = touch.picked" in editor)
        assertTrue("the touch is kept by the screen", "var picked by rememberSaveable(stateSaver = FitSaver) { mutableStateOf<WallpaperFit?>(null) }" in editor)
    }

    @Test
    fun `the saved note does not say the dash shows it already`() {
        val sent = mapOf("values" to "sent", "values-pt" to "enviada", "values-es" to "enviando", "values-hi" to "भेजी", "values-it" to "inviata", "values-th" to "ส่ง", "values-de" to "gesendet", "values-fr" to "envoyée", "values-in" to "dikirim", "values-ko" to "보내는")
        for ((folder, word) in sent) {
            val text = Regex("""<string name="wallpaper_saved_live">(.*?)</string>""").find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]
            assertTrue("$folder: $text", word in text)
            for (claim in listOf("showing", "mostrando", "muestra", "दिखा रहा")) assertFalse("$folder: $text", claim in text)
        }
    }

    @Test
    fun `the editor tells the main screen where the picture saved is, and the note is only for a picture the dash shows`() {
        assertTrue(editor, "is WallpaperEditing.Result.Saved -> onSaved(outcome.reach)" in editor)
        assertTrue(activity, "WallpaperSavedText.of(reach)" in activity)
        val editing = File(main, "card/WallpaperEditing.kt").readText()
        assertTrue("only a marked picture is sent to the dash, and the slides are counted", "reachOf(id in state.marked, state.playlist(WallpaperExamples.entryIds).size) { ProjectionService.redrawCard(context) }" in editing)
    }

    @Test
    fun `the site's FAQ tells of the editor and the examples in the three languages, and not of an ideal size`() {
        for ((lang, word) in mapOf("pt" to "Ajustar a imagem", "en" to "Adjust the picture", "es" to "Ajustar la imagen")) {
            val faq = File("../docs/$lang/faq.html").readText()
            assertTrue(lang, word in faq)
            assertFalse(lang, "526×300)" in faq.substringAfter("id=\"s7-q8\"").substringBefore("id=\"s7-q9\"") || "ideal" in faq.substringAfter("id=\"s7-q8\"").substringBefore("id=\"s7-q9\""))
        }
    }
}
