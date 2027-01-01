package com.reau.app.ui

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import com.reau.app.trips.TripShape
import java.io.File
import java.util.Locale
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The picture of a made-up trip in both colours, left in the app's files (`files/trip-paper/`) to be looked at: REau's name is on a dark ground in both, with its gold. */
@RunWith(AndroidJUnit4::class)
class TripPaperPictureTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val brazil = Locale.forLanguageTag("pt-BR")
    private val road = (0..200).map { i -> TripPoint(TripKind.MOVE, i * 1_000, 100_000_000 + (60_000 * sin(i / 25.0)).toInt() / 5, 200_000_000 + i * 500, 1_200) }

    private fun picture(paper: TripPaper, hidden: String?): Bitmap {
        val figures = listOf("41,7 km", "1 h 5 min", "52 min", "48 km/h", "97 km/h", "320 m").zip(TripKpi.DEFAULT) { number, kpi -> number to context.getString(kpi.label) }
        val marks = TripCardWords.Marks("Início", "Fim", "Sem sinal de GPS", "Norte")
        val words = TripCardWords("Volta da serra", "1 de janeiro de 2027 · 08:12 – 09:05", figures, marks, hidden, TripKpi.DEFAULT.map { it.tag })
        return TripPainter.picture(context, TripCard(TripShape.of(road)!!, words, TripNumbers(false, brazil), brazil), paper)
    }

    @Test
    fun theNameIsOnADarkGroundInBothColoursWithItsGold() {
        val out = File(context.filesDir, "trip-paper").apply { mkdirs() }
        for (paper in TripPaper.entries) for (hidden in listOf(null, "O início e o fim estão escondidos")) {
            val picture = picture(paper, hidden)
            File(out, "${paper.name.lowercase()}${if (hidden == null) "" else "-hidden"}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val dark = 0xFF121212.toInt()
            for (x in listOf(0, picture.width / 2, picture.width - 1)) assertEquals("$paper: the foot at $x", dark, picture.getPixel(x, picture.height - 1))
            assertEquals("$paper: and the head is the colours' own", paper.grounds.ground, picture.getPixel(0, 0))
            var gold = 0
            for (y in picture.height - 110 until picture.height) for (x in 120 until 220) if (picture.getPixel(x, y) == TripPaper.GOLD) gold++
            assertTrue("$paper: the au is gold, $gold", gold > 200)
        }
    }
}
