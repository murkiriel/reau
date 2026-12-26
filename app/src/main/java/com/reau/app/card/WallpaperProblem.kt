package com.reau.app.card

import java.io.IOException

/**
 * Why the wallpaper's picture is not the one the rider chose: said in words on the screen (the settings and the main screen) and by name in the ride log,
 * never with the picture's address or file name.
 */
enum class WallpaperProblem {
    /** Android refused to open the picture (the provider took its permission back). */
    NO_ACCESS,

    /** The picture could not be read: gone, or the provider failed. */
    NOT_READABLE,

    /** The format is not one the phone opens, or the file is damaged. */
    UNSUPPORTED,

    /** More pixels or bytes than REau takes (a photo of hundreds of megapixels). */
    TOO_BIG,

    /** The phone has no room to keep the copy. */
    NO_ROOM,

    /** The phone has no room to write what the rider changed in the gallery (a mark, the interval, the going back to the default): nothing changed. */
    CHANGE_NOT_SAVED,

    /** The kept copy is not there when the wallpaper turns on. */
    MISSING,

    /** The picture chosen in an earlier version could not be carried over to the copy REau keeps now. */
    OLD_PICTURE,

    /** The picture chosen in an earlier version could not be read yet: the default one is shown for now and another opening of the app tries again. */
    OLD_PICTURE_PENDING,

    /** Drawing the picture on the dash's frame failed. */
    DRAW_FAILED,

    /** Reading the picture took longer than the wallpaper may wait, when it is being shown (the default one goes in its place). */
    TOO_SLOW,

    /** Reading the picture the rider is choosing took too long (a provider that stalls): the picture that was there stays. */
    CHOICE_TOO_SLOW,

    /** The original of a video or GIF, to be cut again, does not open any more (or its address was never kept): the wallpaper stays as it is. */
    ORIGINAL_GONE,

    /** The conversion of a video stopped on its way and kept much less than the piece chosen: what came out is the wallpaper all the same. */
    CUT_SHORTER,
}

/** A step of the wallpaper's picture failed for the [problem]; any other exception is classified by [WallpaperProblems]. */
class WallpaperFailure(val problem: WallpaperProblem, cause: Throwable? = null) : Exception(problem.name, cause)

object WallpaperProblems {
    /** What went wrong in choosing and keeping a picture, from the exception that said so; a failure that says nothing more is that the picture could not be read. */
    fun ofChoosing(error: Throwable): WallpaperProblem = when {
        error is WallpaperFailure -> error.problem
        error is SecurityException -> WallpaperProblem.NO_ACCESS
        error is OutOfMemoryError -> WallpaperProblem.TOO_BIG
        // Before any other word on the file: a full disk may also be said by a file that could not be created (FileNotFoundException).
        error is IOException && error.message.orEmpty().contains(NO_SPACE, ignoreCase = true) -> WallpaperProblem.NO_ROOM
        else -> WallpaperProblem.NOT_READABLE
    }

    /** What went wrong in drawing the card on the dash: only a failure that says what it is keeps its name, anything else is that the drawing failed. */
    fun ofDrawing(error: Throwable): WallpaperProblem = (error as? WallpaperFailure)?.problem ?: WallpaperProblem.DRAW_FAILED

    // The text Android's file system gives for a full disk (ENOSPC).
    private const val NO_SPACE = "No space left"
}
