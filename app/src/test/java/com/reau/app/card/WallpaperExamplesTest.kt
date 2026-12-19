package com.reau.app.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WallpaperExamplesTest {
    private companion object {
        val IDS = listOf("dusk_road", "night_road", "dunes", "speed_lines", "light_rivers", "amber_waves", "relief", "sepia_plain", "misty_forest", "aurora")
    }

    private val res = File("src/main/res")

    @Test
    fun `there are ten examples, each with an id of its own and a file of its own`() {
        val all = WallpaperExamples.all
        assertEquals(10, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.image }.toSet().size)
        assertEquals(all.size, all.map { it.title }.toSet().size)
        for (example in all) assertTrue(example.id, File(res, "raw/wallpaper_example_${example.id}.webp").isFile)
    }

    /** The chunks of a WebP file: its four-letter names, in order, and the data of each. */
    private fun chunks(bytes: ByteArray): List<Pair<String, ByteArray>> {
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WEBP", String(bytes, 8, 4))
        val out = mutableListOf<Pair<String, ByteArray>>()
        var at = 12
        while (at + 8 <= bytes.size) {
            val size = (0..3).sumOf { (bytes[at + 4 + it].toInt() and 0xFF) shl (8 * it) }
            out += String(bytes, at, 4) to bytes.copyOfRange(at + 8, at + 8 + size)
            at += 8 + size + (size and 1)
        }
        assertEquals("the file ends where its chunks end", bytes.size, at)
        return out
    }

    private fun size(chunk: Pair<String, ByteArray>): Pair<Int, Int> {
        val d = chunk.second
        fun u(i: Int) = d[i].toInt() and 0xFF
        return if (chunk.first == "VP8 ") {
            assertEquals("the start code of a key frame", listOf(0x9D, 0x01, 0x2A), listOf(u(3), u(4), u(5)))
            ((u(6) or (u(7) shl 8)) and 0x3FFF) to ((u(8) or (u(9) shl 8)) and 0x3FFF)
        } else {
            assertEquals("the signature of a lossless image", 0x2F, u(0))
            val bits = u(1) or (u(2) shl 8) or (u(3) shl 16) or (u(4).toLong().shl(24).toInt())
            ((bits and 0x3FFF) + 1) to (((bits ushr 14) and 0x3FFF) + 1)
        }
    }

    @Test
    fun `each is a small plain WebP of the frame's own size, with no metadata of any kind`() {
        for (example in WallpaperExamples.all) {
            val file = File(res, "raw/wallpaper_example_${example.id}.webp")
            assertTrue("${example.id} is ${file.length()} bytes", file.length() in 1_000..50_000)
            val parts = chunks(file.readBytes())
            assertEquals("${example.id}: one chunk, the picture's (no VP8X, EXIF, XMP or ICCP)", 1, parts.size)
            assertTrue(example.id + " " + parts[0].first, parts[0].first == "VP8 " || parts[0].first == "VP8L")
            assertEquals(example.id, 526 to 300, size(parts[0]))
        }
        assertTrue("together they weigh little in the APK", WallpaperExamples.all.sumOf { File(res, "raw/wallpaper_example_${it.id}.webp").length() } < 300_000)
    }

    @Test
    fun `the files and the titles are the ten that were chosen, in the four languages`() {
        assertEquals(
            IDS.sorted(),
            File(res, "raw").list()!!.filter { it.startsWith("wallpaper_example_") }.map { it.removePrefix("wallpaper_example_").removeSuffix(".webp") }.sorted(),
        )
        assertEquals("the five lightest first, then the heavier ones", IDS, WallpaperExamples.all.map { it.id })
        val expected = mapOf(
            "values" to listOf(
                "Road at dusk", "Road at night", "Dunes at sunset", "Lines of speed", "Rivers of light",
                "Amber waves", "Golden relief", "Sepia plain", "Misty forest", "Northern lights",
            ),
            "values-pt" to listOf(
                "Estrada ao entardecer", "Estrada à noite", "Dunas ao pôr do sol", "Linhas de velocidade", "Rios de luz",
                "Ondas âmbar", "Relevo dourado", "Planície em sépia", "Floresta com neblina", "Aurora boreal",
            ),
            "values-es" to listOf(
                "Carretera al atardecer", "Carretera de noche", "Dunas al atardecer", "Líneas de velocidad", "Ríos de luz",
                "Ondas ámbar", "Relieve dorado", "Llanura en sepia", "Bosque con niebla", "Aurora boreal",
            ),
            "values-hi" to listOf(
                "शाम की सड़क", "रात की सड़क", "सूर्यास्त के समय रेत के टीले", "रफ़्तार की लकीरें", "रोशनी की नदियाँ",
                "एम्बर लहरें", "सुनहरा उभार", "सीपिया मैदान", "धुंध भरा जंगल", "ध्रुवीय ज्योति",
            ),
            "values-it" to listOf(
                "Strada al crepuscolo", "Strada di notte", "Dune al tramonto", "Linee di velocità", "Fiumi di luce",
                "Onde d\\'ambra", "Rilievo dorato", "Pianura seppia", "Foresta nella nebbia", "Aurora boreale",
            ),
            "values-th" to listOf(
                "ถนนยามพลบค่ำ", "ถนนยามค่ำคืน", "เนินทรายยามอาทิตย์ตก", "เส้นแห่งความเร็ว", "สายธารแห่งแสง",
                "คลื่นสีอำพัน", "ลายนูนสีทอง", "ที่ราบสีซีเปีย", "ป่าหมอก", "แสงเหนือ",
            ),
            "values-de" to listOf(
                "Straße in der Dämmerung", "Straße bei Nacht", "Dünen bei Sonnenuntergang", "Geschwindigkeitslinien", "Lichtströme",
                "Bernsteinwellen", "Goldenes Relief", "Sepia-Ebene", "Nebelwald", "Nordlichter",
            ),
            "values-fr" to listOf(
                "Route au crépuscule", "Route de nuit", "Dunes au coucher du soleil", "Lignes de vitesse", "Rivières de lumière",
                "Vagues d\\'ambre", "Relief doré", "Plaine sépia", "Forêt brumeuse", "Aurores boréales",
            ),
            "values-in" to listOf(
                "Jalan saat senja", "Jalan di malam hari", "Bukit pasir saat matahari terbenam", "Garis kecepatan", "Sungai cahaya",
                "Gelombang ambar", "Relief keemasan", "Dataran sepia", "Hutan berkabut", "Aurora",
            ),
            "values-ko" to listOf(
                "해 질 녘의 도로", "밤의 도로", "일몰의 모래 언덕", "속도의 선", "빛의 강",
                "호박색 물결", "금빛 부조", "세피아 평원", "안개 낀 숲", "오로라",
            ),
        )
        for ((folder, titles) in expected) {
            val xml = File(res, "$folder/strings.xml").readText()
            val found = WallpaperExamples.all.map { Regex("""<string name="wallpaper_example_${it.id}">(.*?)</string>""").find(xml)?.groupValues?.get(1) }
            assertEquals(folder, titles, found)
        }
    }

    @Test
    fun `an example takes its place in the gallery's folder the first time it is marked or looked at, through the store`() {
        val intake = File("src/main/java/com/reau/app/card/WallpaperIntake.kt").readText()
        val kept = intake.substringAfter("private fun kept(").substringBefore("/** The rider marked")
        assertTrue(kept, "context.resources.openRawResource(example.image)" in kept)
        assertTrue(kept, "WallpaperPick.importBounded(store, IMPORT_MS)" in kept)
        assertTrue(kept, "if (store.hasPicture()) return true" in kept)
        assertTrue("a failure is said to the rider", "WallpaperNotice.raise(outcome.problem)" in kept)
        val toggle = intake.substringAfter("fun toggle(").substringBefore("/** The rider looked at")
        assertTrue(toggle, "!kept(entry)" in toggle && "ProjectionService" !in toggle)
        assertTrue("the dash is told by the one place that settles a change", "ProjectionService.redrawCard(context)" in intake.substringAfter("private fun settle("))
    }

    @Test
    fun `every example is in the gallery under a name of its own that is safe as a folder`() {
        val ids = WallpaperExamples.entryIds
        assertEquals(WallpaperExamples.all.size, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        for (id in ids) assertTrue(id, WallpaperGalleryState.isId(id) && WallpaperGalleryState.isExample(id))
        assertEquals(WallpaperExamples.all[2], WallpaperExamples.ofEntry(ids[2]))
        assertEquals(null, WallpaperExamples.ofEntry("u1"))
    }
}
