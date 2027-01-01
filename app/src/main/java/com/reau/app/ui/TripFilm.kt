package com.reau.app.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.format.DateFormat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale
import com.reau.app.R
import com.reau.app.trips.TripEncoder
import com.reau.app.trips.TripHeights
import com.reau.app.trips.TripPoint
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone

/** What a video is made of: what is seen of a trip ([sent]), and the words of it, whose numbers are those that the rider picked ([TripCardWords.tags]). */
internal class TripFilmStory(
    val sent: TripSent, val shape: TripShape, val words: TripCardWords, val numbers: TripNumbers, val locale: Locale,
    /** What is beside the way, as the rider chose to share it. */
    val beside: TripBeside = TripBeside(),
)

/**
 * How the video is wanted: the paths in three dimensions when [solid] was chosen, turned and tilted as [view] is, the eye going around them when [moving]; in Full HD when [fullHd]; in the light colours when [light].
 */
internal class TripFilmWish(
    val solid: Boolean, val view: TripView, val moving: Boolean = true, val fullHd: Boolean = false, val light: Boolean = false,
    /** What stands beside the way in three dimensions. */
    val beside: TripBeside = TripBeside(),
)

/** How a video writes a time, and the [hour] of a moment by a clock so many minutes ahead of UTC. */
internal class TripFilmClock(val time: (Long) -> String, val hour: (Long, Int) -> String)

/** A video that was made: the name it is to have, and how wide it came out when that is less than what was wished, null when it is as wished. */
internal class TripFilmMade(val name: String, val smaller: Int?)

/**
 * The frames of a video, each a [TripCard]. On the way, every number is what it was where the bike is, added up as the page does ([TripSoFar]), so that they end in those of the whole ride; the speed, the hour and the altitude
 * are those of the moment, written as [clock] does. The altitude is there when the phone gave it for most of what is seen; each part of it is smoothed on its
 * own ([TripHeights.ofParts]).
 */
internal class TripFilmFrames private constructor(
    private val story: TripFilmStory, private val reel: TripReel, private val soFar: TripSoFar, private val heights: TripHeights?, val solid: TripFilmSolid?,
    private val clock: TripFilmClock,
) {
    /** The same for every frame, so that no text is broken into lines again. */
    private val kept = HashMap<String, TripLines>()

    fun card(frame: Int): TripCard {
        val at = reel.at(frame)
        val words = story.words
        val now = tripFigures(soFar.at(at.tMs), story.numbers).associateBy { it.tag }
        val figures = words.figures.mapIndexed { i, whole -> numberOf(words.tags[i], at, now, whole.first) to whole.second }
        val ride = TripCardRide(at.tMs, at.place, at.known, at.done, gone = frame / (TripReel.FRAMES - 1f))
        val said = TripCardWords(words.name, words.day, figures, words.marks, words.hidden, words.tags)
        return TripCard(story.shape, said, story.numbers, story.locale, TripCardLook(solid, ride, kept, story.beside))
    }

    /** The number [tag] at this moment; one that there is nothing of (no speed seen, no altitude) is a dash. [whole] is what it is of all that is seen. */
    private fun numberOf(tag: String, at: TripReelMoment, now: Map<String, TripFigure>, whole: String): String {
        val number = when {
            tag == TripKpi.SPEED_NOW.tag -> at.speedCms?.let(story.numbers::speed)
            tag == TripKpi.CLOCK.tag -> hourAt(at.tMs)
            tag == TripKpi.ALTITUDE_NOW.tag -> heights?.let { story.numbers.heightAt(it, at.tMs) }
            // At the end, the whole ride's, but for the times, written all along in the same words: those of the picture for less than a minute would come in at the last moment, and do not fit.
            at.done && tag !in TIMES -> whole
            // Where the bike is between two points, as the drawing has it.
            tag == TripKpi.DISTANCE.tag -> story.numbers.distance(at.meters.toLong())
            // Added up as on the page ([tripFigures]): the total is the time moving, the time standing and the one with no GPS, at every moment.
            tag in TIMES -> clock.time((now[tag]?.ms ?: 0).toLong())
            else -> now[tag]?.text
        }
        return number ?: NOT_YET
    }

    private fun hourAt(tMs: Int): String {
        val sent = story.sent
        return clock.hour(sent.startMs - sent.seen.first.tMs + tMs, sent.offsetAt(tMs))
    }

    companion object {
        private const val NOT_YET = "–"
        private val TIMES = setOf(TripKpi.TOTAL_TIME.tag, TripKpi.MOVING.tag, TripKpi.STANDING.tag)

        /** The card of a video is as wide as the picture's, and as high as a standing screen's. */
        const val HIGH = TripCard.WIDE * TripEncoder.HIGH / TripEncoder.WIDE

        /** How much the road is looked down on when the rider has not moved the view: more than on the page, whose drawing lies, since the video stands, and not so much that the climbs are lost. */
        private const val PITCH = 46f

        /** The frame that the page shows before the video is made: two thirds of the ride, with some of the way gone and some ahead. */
        const val STILL = TripReel.RIDE_FRAMES * 2 / 3

        /** The frames of [story] as [wish] has them; flat when the trip has not the altitudes for more. Null when there is no ride to see. */
        fun of(story: TripFilmStory, wish: TripFilmWish, clock: TripFilmClock, alive: () -> Unit = {}, taller: (Int) -> String): TripFilmFrames? {
            val reel = TripReel.of(story.sent.seen, story.shape)
            val soFar = TripSoFar.of(story.sent.seen.parts)
            if (reel == null || soFar == null) return null
            alive()
            val heights = TripHeights.ofParts(story.sent.seen.parts)
            alive()
            // Tilted as the rider left it, and going around from one side to the other of how it was turned, or still at that. How near and to which side it was does not matter: the video frames what there is to see.
            val view = if (wish.view.isHome) wish.view.copy(pitch = PITCH) else wish.view
            val seen = TripFilmWish(wish.solid, view, wish.moving, beside = story.beside)
            val solid = heights?.takeIf { wish.solid }?.let { tripFilmSolid(story.sent, story.shape, it, seen, taller) }
            return TripFilmFrames(story, reel, soFar, heights, solid, clock)
        }
    }
}

/** What is seen of [sent] in three dimensions, seen from the view of [wish], the eye going around it when it says so; [taller] writes how many times as high the road is drawn. Null when there is no way to draw. */
internal fun tripFilmSolid(sent: TripSent, shape: TripShape, heights: TripHeights, wish: TripFilmWish, taller: (Int) -> String): TripFilmSolid? {
    val parts = sent.seen.parts
    return TripSolid.of(parts.flatten(), shape, heights, parts.drop(1).map { it.first().tMs }.toSet())?.let { solid ->
        // A point of the way is at its height; what was marked or brought as a waypoint may be of a moment after the last altitude.
        fun stood(point: TripPoint, metres: Float, sign: Boolean) =
            shape.placeOf(point).let { TripStood(solid.east(it), solid.north(it), solid.up(metres), sign) }
        val beside = wish.beside.signs.map { stood(it, heights.at(it.tMs), sign = true) } +
            wish.beside.places.map { stood(it, heights.within(it.tMs), sign = false) }
        TripFilmSolid(solid, heights, wish.view, solid.taller.takeIf { it > 1 }?.let(taller), TripOrbit(wish.view, wish.moving), beside)
    }
}

/** Makes the video of a trip with the phone's encoders; [projecting] says whether REau is on. Not for the main thread. */
internal class TripFilm(private val context: Context, private val story: TripFilmStory, private val projecting: () -> Boolean) {
    /** Writes it in [file] and says what was made, or null when this phone could not make it; [goOn] and [progress] as in [TripVideoMaker]. */
    fun make(file: File, wish: TripFilmWish, goOn: () -> Unit, progress: (Int) -> Unit): TripFilmMade? {
        val frames = framesOf(wish) ?: return null
        val paper = TripPaper.of(wish.light)
        var painter: TripPainter? = null
        fun draw(canvas: Canvas, frame: Int) {
            canvas.drawColor(paper.grounds.ground)
            canvas.withScale(TripEncoder.WIDE / TripCard.WIDE, TripEncoder.WIDE / TripCard.WIDE) {
                val brush = painter?.also { it.canvas = this } ?: TripPainter.brush(context, this, paper).also { painter = it }
                frames.card(frame).paint(brush)
            }
        }
        val maker = TripVideoMaker(TripEncoder.cameras(::draw, wish.fullHd), projecting)
        val wished = if (wish.fullHd) TripEncoder.FULL_WIDE else TripEncoder.WIDE
        return onOwnThread(TripEncoder::behind) { maker.make(file, goOn, progress) }
            ?.let { camera -> TripFilmMade(TripSent.fileName(listOf(story.sent.day), "mp4"), camera.wide.takeIf { it < wished }) }
    }

    /** One frame of the video as [wish] has it ([TripFilmFrames.STILL]), for the page to show; null when there is no ride to see. */
    fun still(wish: TripFilmWish, alive: () -> Unit = {}): Bitmap? {
        val frames = framesOf(wish, alive) ?: return null
        alive()
        val paper = TripPaper.of(wish.light)
        val still = createBitmap(TripEncoder.WIDE, TripEncoder.HIGH)
        val canvas = Canvas(still)
        canvas.drawColor(paper.grounds.ground)
        canvas.withScale(TripEncoder.WIDE / TripCard.WIDE, TripEncoder.WIDE / TripCard.WIDE) {
            val card = frames.card(TripFilmFrames.STILL)
            alive()
            card.paint(TripPainter.brush(context, this, paper))
        }
        return still
    }

    private fun framesOf(wish: TripFilmWish, alive: () -> Unit = {}): TripFilmFrames? {
        val words = context.resources
        val clock = TripFilmClock({ tripTimeOf(words, it) }, tripHours(story.locale))
        return TripFilmFrames.of(story, wish, clock, alive) { words.getString(R.string.trip_solid_taller, it) }
    }
}

/** The hour of each moment as the page writes it, with one format for them all: it is asked for at each frame. */
private fun tripHours(locale: Locale): (Long, Int) -> String {
    val format = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "HHmm"), locale)
    val moment = Date()
    var zone: Int? = null
    return { ms, offsetMin ->
        if (zone != offsetMin) {
            format.timeZone = SimpleTimeZone(offsetMin * MS_PER_MINUTE, "")
            zone = offsetMin
        }
        moment.time = ms
        format.format(moment)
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
private const val MS_PER_MINUTE = 60_000
