package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The line of the wallpaper mode, on the main screen and in the notification: the wallpaper takes a video or a GIF too (26/12/2026), so neither says a still picture, and both say the same.
 */
class CardWordsTest {
    private val words = mapOf(
        "values" to "Picture, video or GIF, no Android Auto",
        "values-pt" to "Imagem, vídeo ou GIF, sem Android Auto",
        "values-es" to "Imagen, video o GIF, sin Android Auto",
        "values-fr" to "Image, vidéo ou GIF, sans Android Auto",
        "values-de" to "Bild, Video oder GIF, ohne Android Auto",
        "values-it" to "Immagine, video o GIF, senza Android Auto",
        "values-hi" to "तस्वीर, वीडियो या GIF, Android Auto के बिना",
        "values-in" to "Gambar, video, atau GIF, tanpa Android Auto",
        "values-ko" to "이미지, 동영상 또는 GIF, Android Auto 없음",
        "values-th" to "ภาพ วิดีโอ หรือ GIF ไม่มี Android Auto",
    )

    @Test
    fun `the screen and the notification say picture, video or GIF in the ten languages`() {
        for ((folder, expected) in words) {
            val xml = File("src/main/res/$folder/strings.xml").readText()
            for (name in listOf("sub_card", "notif_text_card")) {
                assertEquals("$folder/$name", expected, Regex("""<string name="$name">([^<]*)</string>""").find(xml)?.groupValues?.get(1))
            }
        }
    }
}
