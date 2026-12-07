package com.reau.app.card

/**
 * The card mode's one drawing, tried picture after picture until one is drawn: each try is waited for no longer than the time given ([BoundedCall]), and a try that fails or is too slow is
 * said (its problem, never its address) and followed by the next. What comes out says which picture went and the first problem there was, if any, so that the rider is told and the
 * dash is never left waiting for a picture that does not come.
 */
object CardShow {
    sealed interface Result {
        /** The try at [index] (0 is the first) was drawn; [problem] is why the ones before it were not, null when it was the first. */
        data class Drawn(val index: Int, val problem: WallpaperProblem?) : Result

        /** Not one try could be drawn: [problem] is the first one's. */
        data class NothingDrawn(val problem: WallpaperProblem) : Result
    }

    /**
     * Runs [tries] in order. A try is a function that makes the picture and draws it; [failed] hears each one that did not work (its index and problem, to write in the ride log).
     * A try that is already a problem ([CardTry.problem] with no kind) is given as a [WallpaperFailure] by the caller.
     */
    fun run(tries: List<() -> Unit>, timeoutMs: Long, failed: (index: Int, problem: WallpaperProblem, error: Throwable?) -> Unit): Result {
        var first: WallpaperProblem? = null
        for ((index, attempt) in tries.withIndex()) {
            val problem = when (val outcome = BoundedCall.run(timeoutMs, "card-$index", attempt)) {
                is BoundedCall.Result.Value -> return Result.Drawn(index, first)
                BoundedCall.Result.TimedOut -> WallpaperProblem.TOO_SLOW.also { failed(index, it, null) }
                is BoundedCall.Result.Failed -> WallpaperProblems.ofDrawing(outcome.error).also { failed(index, it, outcome.error) }
            }
            if (first == null) first = problem
        }
        return Result.NothingDrawn(first ?: WallpaperProblem.DRAW_FAILED)
    }
}
