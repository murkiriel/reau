package com.reau.app.ui

import android.content.Context
import android.graphics.Canvas
import com.reau.app.R
import com.reau.app.trips.TripEncoder
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripReel
import com.reau.app.trips.TripSent
import com.reau.app.trips.TripShape
import com.reau.app.trips.TripSolid
import com.reau.app.trips.TripVideoMaker
import com.reau.app.trips.TripView
import java.io.File
import java.util.Locale

/** What a video is made of: the same as the picture of what is seen of a trip ([sent]), drawn and written the same way. */
internal class TripFilmStory(val sent: TripSent, val shape: TripShape, val words: TripCardWords, val numbers: TripNumbers, val locale: Locale)

/** How the rider looks at the paths: in three dimensions when [solid] was chosen, turned and tilted as [view] is. */
internal class TripFilmWish(val solid: Boolean, val view: TripView)

/**
 * The frames of a video, each a [TripCard]. On the way, the distance and the time grow with the bike, and the other numbers, which are of the whole ride, come at the end. [time] writes a time, and [taller] how many times
 * as high the road is drawn.
 */
internal class TripFilmFrames private constructor(
    private val story: TripFilmStory, private val reel: TripReel, val solid: TripFilmSolid?, private val time: (Long) -> String,
) {
    fun card(frame: Int): TripCard {
        val at = reel.at(frame)
        val words = story.words
        // The first two numbers of a picture are the distance and the total time ([tripFigures]).
        val figures = if (at.done) words.figures else words.figures.mapIndexed { i, (_, name) ->
            val number = when (i) {
                0 -> story.numbers.distance(at.meters.toLong())
                1 -> time(at.elapsedMs.toLong())
                else -> LATER
            }
            number to name
        }
        val ride = TripCardRide(at.tMs, at.place, at.known, at.done, solid)
        return TripCard(story.shape, TripCardWords(words.name, words.day, figures, words.marks, words.hidden), story.numbers, story.locale, HIGH, ride)
    }

    companion object {
        /** The card of a video is as wide as the picture's, and as high as a standing screen's. */
        const val HIGH = TripCard.WIDE * TripEncoder.HIGH / TripEncoder.WIDE
        private const val LATER = "–"

        /** The frames of [story] as [wish] has them; flat when the trip has not the altitudes for more. Null when there is no ride to see. */
        fun of(story: TripFilmStory, wish: TripFilmWish, time: (Long) -> String, taller: (Int) -> String): TripFilmFrames? {
            val reel = TripReel.of(story.sent.seen, story.shape) ?: return null
            return TripFilmFrames(story, reel, if (wish.solid) solidOf(story, wish.view, taller) else null, time)
        }

        private fun solidOf(story: TripFilmStory, view: TripView, taller: (Int) -> String): TripFilmSolid? {
            val parts = story.sent.seen.parts
            val points = parts.flatten()
            // Turned and tilted as the rider left it; as near and as far to a side, not: part of the path would be out of the video.
            val still = TripView(view.yaw, view.pitch)
            return TripHeights.of(points)?.let { heights ->
                TripSolid.of(points, story.shape, heights, parts.drop(1).map { it.first().tMs }.toSet())?.let { solid ->
                    TripFilmSolid(solid, heights, still, solid.taller.takeIf { it > 1 }?.let(taller))
                }
            }
        }
    }
}

/** Makes the video of a trip with the phone's encoders; [projecting] says whether REau is on. Not for the main thread. */
internal class TripFilm(private val context: Context, private val story: TripFilmStory, private val projecting: () -> Boolean) {
    /** Writes it in [file] and gives the name it is to have, or null when this phone could not make it; [goOn] and [progress] as in [TripVideoMaker]. */
    fun make(file: File, wish: TripFilmWish, goOn: () -> Unit, progress: (Int) -> Unit): String? {
        val words = context.resources
        val frames = TripFilmFrames.of(story, wish, { tripTimeOf(words, it) }) { words.getString(R.string.trip_solid_taller, it) } ?: return null
        var painter: TripPainter? = null
        fun draw(canvas: Canvas, frame: Int) {
            canvas.drawColor(TripCard.GROUND)
            canvas.save()
            canvas.scale(TripEncoder.WIDE / TripCard.WIDE, TripEncoder.WIDE / TripCard.WIDE)
            val brush = painter?.on(canvas) ?: TripPainter.brush(context, canvas).also { painter = it }
            frames.card(frame).paint(brush)
            canvas.restore()
        }
        val made = TripVideoMaker(TripEncoder.cameras(::draw), projecting).make(file, goOn, progress)
        return TripSent.fileName(listOf(story.sent.day), "mp4").takeIf { made }
    }
}
