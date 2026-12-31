package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of "Tell a friend" in the ten languages: the message, the sentence written on the picture and the row. The owner's words are held in FriendShareTest. */
class FriendShareWordsTest {
    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private val folders = listOf("values", "values-pt", "values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")
    private fun strings(folder: String) = File(src, "main/res/$folder/strings.xml").readText()
    private fun text(folder: String, name: String): String =
        checkNotNull(Regex("""<string name="$name"[^>]*>([^<]*)</string>""").find(strings(folder))) { "$folder has no $name" }.groupValues[1]

    @Test
    fun `Tell a friend is in the ten languages, each with the two addresses at the end of the message`() {
        for (folder in folders) {
            for (key in listOf("donate_share", "donate_share_sub", "donate_share_message", "donate_share_picture")) assertTrue("$folder/$key", text(folder, key).isNotBlank())
            val message = text(folder, "donate_share_message")
            for (word in listOf("REau", "Android Auto", "Tripper Dash", "Royal")) assertTrue("$folder: $word", message.contains(word))
            assertTrue("$folder: the site, then Instagram: $message", Regex("""\\n\\n[^\\]*%1\${'$'}s\\n[^\\]*Instagram[^\\]*%2\${'$'}s$""").containsMatchIn(message))
            if (folder != "values") {
                for (key in listOf("donate_share_message", "donate_share_picture")) assertTrue("$folder/$key is the English", text(folder, key) != text("values", key))
            }
        }
    }
}
