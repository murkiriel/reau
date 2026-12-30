package com.reau.app.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Canvas
import androidx.core.graphics.withScale
import com.reau.app.R
import com.reau.app.trips.TripEncoder
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripReelMoment
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripSoFar
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripVideoMaker
import com.reau.app.trips.TripView
import com.reau.app.trips.onOwnThread
import java.io.File
import java.util.Locale

/** What a video is made of: the same as the picture of what is seen of a trip ([sent]), drawn and written the same way. */
internal class TripFilmStory(
    val sent: TripSent, val shape: TripShape, val words: TripCardWords, val numbers: TripNumbers, val locale: Locale,
    /** The name of the altitude, which the video alone has: it is of a moment, and the picture is of the whole ride. */
    val altitude: String,
)

/**
 * How the rider looks at the paths: in three dimensions when [solid] was chosen, turned and tilted as [view] is, the eye going around them when [moving]; and whether the video is wanted in Full HD.
 */
internal class TripFilmWish(val solid: Boolean, val view: TripView, val moving: Boolean = true, val fullHd: Boolean = false)

/** A video that was made: the name it is to have, and how wide it came out when that is less than what was wished, null when it is as wished. */
internal class TripFilmMade(val name: String, val smaller: Int?)

/**
 * The frames of a video, each a [TripCard]. On the way, every number is what it was where the bike is, added up as the page does ([TripSoFar]), so that they end in those of the whole ride. [time] writes a time, and [taller] how many times
 * as high the road is drawn. After those of the picture comes how high the bike is, when the phone gave the altitude for most of what is seen; each part of it is
 * smoothed on its own ([TripHeights.ofParts]).
 */
internal class TripFilmFrames private constructor(
    private val story: TripFilmStory, private val reel: TripReel, private val soFar: TripSoFar, private val heights: TripHeights?, val solid: TripFilmSolid?,
    private val time: (Long) -> String,
) {
    fun card(frame: Int): TripCard {
        val at = reel.at(frame)
        val words = story.words
        val now = onTheWay(at)
        // At the end, the whole ride's, but for the times, written all along in the same words: those of the picture for less than a minute would come in at the last moment, and do not fit.
        val ridden = if (at.done) words.figures.mapIndexed { i, whole -> if (words.tags[i] in TIMES) now[i] else whole } else now
        val figures = if (heights == null) ridden else ridden + (story.numbers.heightAt(heights, at.tMs) to story.altitude)
        val ride = TripCardRide(at.tMs, at.place, at.known, at.done, solid, gone = frame / (TripReel.FRAMES - 1f))
        return TripCard(story.shape, TripCardWords(words.name, words.day, figures, words.marks, words.hidden), story.numbers, story.locale, HIGH, ride)
    }

    /** The numbers as they were at this moment, each under its name; one that there is nothing of yet (no speed seen) is a dash. */
    private fun onTheWay(at: TripReelMoment): List<Pair<String, String>> {
        val now = tripFigures(soFar.at(at.tMs), story.numbers).associateBy { it.tag }
        return story.words.tags.zip(story.words.figures) { tag, (_, name) ->
            val number = when (tag) {
                // Where the bike is between two points, as the drawing has it.
                "trip_distance" -> story.numbers.distance(at.meters.toLong())
                "trip_total_time" -> time(at.elapsedMs.toLong())
                else -> now[tag]?.let { it.text ?: time((it.ms ?: 0).toLong()) }
            }
            (number ?: NOT_YET) to name
        }
    }

    companion object {
        private const val NOT_YET = "–"
        private val TIMES = setOf("trip_total_time", "trip_moving")

        /** The card of a video is as wide as the picture's, and as high as a standing screen's. */
        const val HIGH = TripCard.WIDE * TripEncoder.HIGH / TripEncoder.WIDE

        /** How much the road is looked down on when the rider has not moved the view: more than on the page, whose drawing lies, since the video stands, and not so much that the climbs are lost. */
        private const val PITCH = 46f

        /** The frames of [story] as [wish] has them; flat when the trip has not the altitudes for more. Null when there is no ride to see. */
        fun of(story: TripFilmStory, wish: TripFilmWish, time: (Long) -> String, taller: (Int) -> String): TripFilmFrames? {
            val reel = TripReel.of(story.sent.seen, story.shape)
            val soFar = TripSoFar.of(story.sent.seen.parts)
            if (reel == null || soFar == null) return null
            val heights = TripHeights.ofParts(story.sent.seen.parts)
            val solid = heights?.takeIf { wish.solid }?.let { solidOf(story, it, wish, taller) }
            return TripFilmFrames(story, reel, soFar, heights, solid, time)
        }

        private fun solidOf(story: TripFilmStory, heights: TripHeights, wish: TripFilmWish, taller: (Int) -> String): TripFilmSolid? {
            val view = wish.view
            val parts = story.sent.seen.parts
            // Tilted as the rider left it, and going around from one side to the other of how it was turned, or still at that. How near and to which side it was does not matter: the video frames what there is to see.
            val still = if (view.isHome) view.copy(pitch = PITCH) else view
            return TripSolid.of(parts.flatten(), story.shape, heights, parts.drop(1).map { it.first().tMs }.toSet())?.let { solid ->
                TripFilmSolid(solid, heights, still, solid.taller.takeIf { it > 1 }?.let(taller), wish.moving)
            }
        }
    }
}

/** Makes the video of a trip with the phone's encoders; [projecting] says whether REau is on. Not for the main thread. */
internal class TripFilm(private val context: Context, private val story: TripFilmStory, private val projecting: () -> Boolean) {
    /** Writes it in [file] and says what was made, or null when this phone could not make it; [goOn] and [progress] as in [TripVideoMaker]. */
    fun make(file: File, wish: TripFilmWish, goOn: () -> Unit, progress: (Int) -> Unit): TripFilmMade? {
        val words = context.resources
        val frames = TripFilmFrames.of(story, wish, { tripTimeOf(words, it) }) { words.getString(R.string.trip_solid_taller, it) } ?: return null
        var painter: TripPainter? = null
        fun draw(canvas: Canvas, frame: Int) {
            canvas.drawColor(TripCard.GROUND)
            canvas.withScale(TripEncoder.WIDE / TripCard.WIDE, TripEncoder.WIDE / TripCard.WIDE) {
                val brush = painter?.on(this) ?: TripPainter.brush(context, this).also { painter = it }
                frames.card(frame).paint(brush)
            }
        }
        val maker = TripVideoMaker(TripEncoder.cameras(::draw, wish.fullHd), projecting)
        val wished = if (wish.fullHd) TripEncoder.FULL_WIDE else TripEncoder.WIDE
        return onOwnThread(TripEncoder::behind) { maker.make(file, goOn, progress) }
            ?.let { camera -> TripFilmMade(TripSent.fileName(listOf(story.sent.day), "mp4"), camera.wide.takeIf { it < wished }) }
    }
}

/** [ms] on the way of a video, out of the composition: under a minute it is 0 [minutes], since the words for that do not fit in its column. */
internal fun tripFilmTime(ms: Long, minutes: (Int) -> String, hours: (Int, Int) -> String): String {
    val all = TripNumbers.minutesOf(ms)
    return if (all < MINUTES_PER_HOUR) minutes(all) else hours(all / MINUTES_PER_HOUR, all % MINUTES_PER_HOUR)
}

/** The same in the words of the screen. */
internal fun tripTimeOf(words: Resources, ms: Long): String =
    tripFilmTime(ms, { words.getString(R.string.trip_time_min, it) }) { h, min -> words.getString(R.string.trip_time_h_min, h, min) }

private const val MINUTES_PER_HOUR = 60
