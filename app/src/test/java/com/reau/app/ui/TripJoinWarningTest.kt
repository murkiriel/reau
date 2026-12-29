package com.reau.app.ui

import com.reau.app.trips.TripHiding
import com.reau.app.trips.TripKind
import com.reau.app.trips.TripPoint
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The question before two trips are joined by hand says that where one ended and the other started may be seen when shared, should it be a home (the owner's request of 29/12/2026). */
class TripJoinWarningTest {
    private val source = File("src/main/java/com/reau/app/ui/TripEditing.kt").readText()

    private fun string(folder: String) =
        Regex("""<string name="trip_join_home">(.*?)</string>""").find(File("src/main/res/$folder/strings.xml").readText())!!.groupValues[1]

    @Test
    fun `the question of the join has the warning under what it always said, and the cut's has none`() {
        val join = source.substringAfter("private fun JoinRow(").substringBefore("\n}\n")
        assertTrue(join, "val text = \"\${stringResource(R.string.trip_join_text, tripTime(betweenMs))}\\n\\n\${stringResource(R.string.trip_join_home)}\"" in join)
        assertTrue(join, "Asking(R.string.trip_join_ask, text, R.string.trip_join_do, { asking = false }, onJoin)" in join)
        assertEquals("the join by hand alone", 1, Regex("R\\.string\\.trip_join_home").findAll(source).count())
    }

    @Test
    fun `the warning is in the ten languages, and names the home`() {
        assertEquals("O ponto onde um termina e o outro começa pode ficar no meio do desenho. Se for a sua casa, ela pode aparecer ao compartilhar, a não ser que já tenha sido escondida num arquivo que você enviou.", string("values-pt"))
        for (folder in listOf("values-es", "values-hi", "values-it", "values-th", "values-de", "values-fr", "values-in", "values-ko")) {
            assertNotEquals(folder, string("values"), string(folder))
        }
    }

    // What the warning says is so: hidden are the ends of what is shared, so a place that was an end of each of two trips is in sight once they are one.
    @Test
    fun `the place between two trips is hidden while each ends there, and seen in the middle of the one they become`() {
        // North along a meridian, a point every 100 m or so.
        fun way(from: Int, to: Int) = (from..to).map { i -> TripPoint(TripKind.MOVE, i * 10_000, -230_000_000 + i * 9_000, -460_000_000) }
        val first = way(0, 30)
        val second = way(30, 60)
        val home = first.last()
        fun seen(points: List<TripPoint>) = TripHiding(TripHiding.endsOf(points), 500).of(points)!!.parts.flatten()
        assertTrue(listOf(first, second).none { home in seen(it) })
        assertTrue(home in seen(first + second.drop(1)))
    }
}
