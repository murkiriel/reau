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
     * One try's own sign that it was left behind: a try that is too slow is given up, but its thread goes on (reading a file or waiting for a lock cannot be interrupted) and may come to
     * draw long after another picture went on the dash. It looks at its [Turn] before it draws ([drawIfCurrent]).
     */
    class Turn {
        @Volatile var abandoned = false
            private set

        fun abandon() {
            abandoned = true
        }
    }

    /** Draws with [draw] only if [turn] is still the current try, and one try at a time under [lock]: a late try never paints over the picture that went on, nor locks the surface twice. */
    fun drawIfCurrent(lock: Any, turn: Turn, draw: () -> Unit) = synchronized(lock) { if (!turn.abandoned) draw() }

    /**
     * Runs [tries] in order. A try is a function of its [Turn] that makes the picture and draws it ([drawIfCurrent]); [failed] hears each one that did not work (its index and problem, to
     * write in the ride log). A try that is already a problem ([CardTry.problem] with no kind) is given as a [WallpaperFailure] by the caller.
     */
    fun run(tries: List<(Turn) -> Unit>, timeoutMs: Long, failed: (index: Int, problem: WallpaperProblem, error: Throwable?) -> Unit): Result {
        var first: WallpaperProblem? = null
        for ((index, attempt) in tries.withIndex()) {
            val turn = Turn()
            val problem = when (val outcome = BoundedCall.run(timeoutMs, "card-$index") { attempt(turn) }) {
                is BoundedCall.Result.Value -> return Result.Drawn(index, first)
                BoundedCall.Result.TimedOut -> WallpaperProblem.TOO_SLOW.also {
                    turn.abandon()
                    failed(index, it, null)
                }
                is BoundedCall.Result.Failed -> WallpaperProblems.ofDrawing(outcome.error).also { failed(index, it, outcome.error) }
            }
            if (first == null) first = problem
        }
        return Result.NothingDrawn(first ?: WallpaperProblem.DRAW_FAILED)
    }
}
