package com.reau.app.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * Plan 27, layer 2: golden traces of the stream governor. Each case of [GovernorCases] and each seeded sequence of
 * [GovernorSequences] runs on the bench ([GovernorBench]) with the two bench configurations (400 kbps, and 200 kbps, which no setting gives
 * any more), and what the governor answers at every poll of 250 ms (its actions, and the eight values `VideoLoop` reads of
 * it, [GovernorTrace]) must be, to the letter, what the files in `app/src/test/resources/governador/` say:
 *
 * - `NN-name.txt`: one case of the table, readable, both configurations in the one file;
 * - `digests.txt`: the SHA-256 of the traces that are too long to read (the seeded sequences, and case 7 at its 11 minutes).
 *
 * THE GOLDEN FILES WERE FIRST RECORDED FROM THE CODE BEFORE THE FPS LADDER WAS CUT (step G0, 14/11/2026), and the commits that cut the ladder (G1) and the
 * automatic keyframe (G2) passed with them untouched: that is the proof of those cuts. They were RECORDED AGAIN, on purpose, once: on 20/11/2026 the owner fixed the
 * video of every build at 6 fps (profile A) and 3 fps (profile B), both at the 400 kbps ceiling, in the 528x304 picture (plan 32), and the stream stopped halving its
 * bitrate (a still picture, profile B and the start ramp change the pace only). What the new files show of the old ones: the paces are 6 and 3 where they were 4 and 2
 * (the start ramp is the 3 fps still pace, 334 ms), the encoder is built for 6 (so its own keyframes do for profile A, and `sync=pace` is only profile B's),
 * the light screens stay at 6, and no trace has a `bitrate=` after the first one (it was 400/200 kbps, and a half of each, before). The checks below say it.
 *
 * RECORDED AGAIN a second time for R59 (the pace's keyframe request counts from the encoder's own keyframes too): on this bench's encoder (a request restarts its count) the only
 * changes are the new `idr/s=…[encoder:N,asked:M] keygap_max=N` at the end of every window line, and what follows from the pace's `sync=pace` that the encoder's own keyframe makes needless:
 *  - cases 4, 5, 8 and 17: the first `sync=pace` after the pace falls from 6 to 3 fps is ELIMINATED (the encoder's own keyframe of the 6 fps count fell inside that second), and
 *    nothing else of the trace moves;
 *  - case 7 (speed wobble): the same elimination at 11 s, and at 34 s one more is eliminated and the ones after it come 0.5 s earlier than they did;
 *  - case 10: the one at 11.25 s is eliminated and the next two (12.25 s and 13.25 s) come 0.25 s later;
 *  - case 15: the first request of the pace is eliminated, the next ones move 0.25 s later (6.25 s to 6.5 s, 7.25 s to 7.5 s) and the one at 8.25 s is gone, and the 2 s clock of the idle request (the still screen, after a rebuilt encoder) runs out once, at
 *    9.5 s, in each configuration;
 *  - by consequence, the window lines and the `stats=` lines that held an eliminated or moved keyframe change their numbers: `kbps=` and `frame=` of the 5 s line (216 to 200 kbps and
 *    9000 to 8333 B in cases 4, 5 and 8; 264 to 248 kbps in case 17) and the kbps of the `stats=` of the second that followed (280 to 200 kbps, or 200 to 120).
 * The traces with no change but the new fields are 1, 2, 3, 6, 9, 11, 12, 13, 14 and 16 (`KeyframeRateTest` has the codecs that do not restart their count).
 *
 * RECORDED AGAIN a third time on 16/12/2026, when the owner made REau's profile B 4 fps (it was 3, half of A): the bench's governor is given the pace of B that the video loop gives it
 * ([GovernorConfig.reducedFps]), so profile B is 4 fps (250 ms between pictures, 500 ms idle) where it was 3 (333/666) in every trace that reduces, the bitrate and the keyframe rules being as they were;
 * the cases and the checks below changed only in those numbers (the heat case, where A is held at 4, keeps B at half of it, 2 fps). The files were recorded from the code, never edited.
 *
 * RECORDED AGAIN a fourth time on 26/12/2026, when the owner made every screen that is not the navigation's 6 fps: heat that comes while the stream runs no longer puts the light screens' pace out
 * (profile A's does not move with it either; only the status of the start counts, for both, and this bench starts cool). The only differences are in polls with the app menu on a hot phone and what
 * follows from them. In case 12 the pace is the 6 fps it already was, and the two lines "light screen: pace back to the profile's 6 fps" and "pace up to 6 fps" are gone. Cases 1 to 11 and 13 to 17, the
 * 11 minutes of case 7 and the sequences with the light screens off did not change.
 *
 * To record (only when a case is added, or the bench itself changes, on code whose behaviour is known to be the wanted one; say so in the
 * commit, and never together with a change of `app/src/main`, except for two: the fixed video of plan 32, and R59, whose change of `app/src/main` IS what the files show, and
 * is the one that adds fields to the window line and moves the pace's keyframe requests. The justification of R59 is that every difference of the files was listed and explained
 * before they were recorded (the paragraph above), and that the traces were compared with the old files with the new fields taken out: ten cases did not change at all):
 *
 *     REAU_GRAVAR_OURO=1 ./gradlew --offline :app:testDebugUnitTest --tests '*.GovernadorOuroTest' --rerun
 *
 * The run writes the files and fails on purpose (a recording run proves nothing); run it again without the variable.
 */
class GovernadorOuroTest {
    private val dir = File("src/test/resources/governador")
    private val recording = System.getenv("REAU_GRAVAR_OURO") == "1"

    private fun trace(config: GovernorConfig, steps: List<Step>): List<String> = GovernorTrace.record(config, steps)

    private fun textOf(case: GovernorCase): String = buildString {
        append("# Golden trace of the stream governor (plan 27, GovernadorOuroTest). Recorded from the code, never edited by hand.\n")
        append("# Case ${case.file}: ${case.shows}.\n")
        append("# A line is a poll that had an action (the time in ms, then one action per line); `reads:` are the values the video loop reads, when one changed.\n")
        for (config in GovernorConfig.REAL) {
            append("\n== ${config.name} ==\n")
            trace(config, case.steps).forEach { append(it).append('\n') }
        }
    }

    /** What `digests.txt` holds: a name and the SHA-256 of that trace. */
    private fun digests(): List<String> {
        val long = GovernorConfig.REAL.map { "case 07 for 11 minutes, ${it.name}" to trace(it, GovernorCases.SPEED_WOBBLE_11_MIN) }
        val seeded = (GovernorConfig.REAL.flatMap { c -> (1..REAL_SEEDS).map { c to it } } +
            listOf(GovernorConfig.NO_LIGHT_SCREEN, GovernorConfig.KEYFRAME_2S).flatMap { c -> (1..OTHER_SEEDS).map { c to it } })
            .map { (config, seed) -> "seed $seed, ${GovernorSequences.POLLS} polls, ${config.name}" to trace(config, GovernorSequences.of(seed)) }
        return (long + seeded).map { (name, lines) -> "${sha256(lines.joinToString("\n"))}  $name" }
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Compares [actual] with the golden [name], or writes it when recording. On a difference the actual text is left in `build/governador/` to compare. */
    private fun held(name: String, actual: String): String? {
        val golden = File(dir, name)
        if (recording) {
            dir.mkdirs()
            golden.writeText(actual)
            return null
        }
        if (!golden.isFile) return "$name: no golden file"
        val wanted = golden.readText()
        if (wanted == actual) return null
        val out = File("build/governador").apply { mkdirs() }.resolve(name).also { it.writeText(actual) }
        val (w, a) = wanted.lines() to actual.lines()
        val at = (0 until maxOf(w.size, a.size)).first { w.getOrNull(it) != a.getOrNull(it) }
        return "$name differs at line ${at + 1} (the whole trace of this run is in app/${out.path}):\n  golden: ${w.getOrNull(at)}\n  now:    ${a.getOrNull(at)}"
    }

    private fun judged(differences: List<String>) {
        if (recording) fail("the golden files were RECORDED by this run (REAU_GRAVAR_OURO=1), nothing was compared: run again without the variable")
        assertTrue(
            "the governor no longer answers as the golden traces say. If this is the cut of the ladder, the code is wrong, not the files:\n" +
                differences.joinToString("\n"),
            differences.isEmpty(),
        )
    }

    @Test
    fun `each case of the table gives the trace its golden file holds, at 400 and at 200 kbps`() {
        judged(GovernorCases.ALL.mapNotNull { held("${it.file}.txt", textOf(it)) })
    }

    @Test
    fun `the seeded sequences and the 11 minutes of case 7 give the digests the golden file holds`() {
        val header = "# SHA-256 of the traces too long to read (plan 27, GovernadorOuroTest). Recorded from the code, never edited by hand.\n"
        judged(listOfNotNull(held(DIGESTS, header + digests().joinToString("\n", postfix = "\n"))))
    }

    @Test
    fun `the folder holds the golden files of this table and nothing else`() {
        if (recording) return
        val wanted = (GovernorCases.ALL.map { "${it.file}.txt" } + DIGESTS).sorted()
        assertEquals(wanted, dir.list().orEmpty().sorted())
        assertEquals("the table of the plan", CASES, GovernorCases.ALL.size)
    }

    @Test
    fun `a trace hides the ladder's own text and nothing else, and the rate before it is 6 in every window`() {
        val line = "video fps target=6 sent=6.0 kf=1s idr=5(max 15000B/11pkt) sync=5[pace:5] auto=6fps [healthy 2/3] compose_max=- wake=20(6.0/s)"
        assertEquals(
            "video fps target=6 sent=6.0 kf=1s idr=5(max 15000B/11pkt) sync=5[pace:5] auto=6fps [*] compose_max=- wake=20(6.0/s)",
            GovernorTrace.withoutLadderState(line),
        )
        assertEquals("healthy 2/3", GovernorTrace.ladderStateOf(line))
        var windows = 0
        for (config in GovernorConfig.REAL) {
            for (case in GovernorCases.ALL) {
                for (window in trace(config, case.steps).filter { GovernorTrace.WINDOW_LINE in it }) {
                    windows++
                    assertEquals("${case.file}, ${config.name}: $window", 6, GovernorTrace.autoFpsOf(window))
                    assertTrue("${case.file}, ${config.name}: $window", window.contains("auto=6fps [*]") && " kf=1s " in window)
                }
            }
        }
        assertTrue("the cases closed windows: $windows", windows > 2 * CASES)
    }

    @Test
    fun `the table really shows the paces of the fixed video, the bitrate set once, the kinds of keyframe request and a rebuild after a failure`() {
        val all = GovernorCases.ALL.flatMap { case -> GovernorConfig.REAL.flatMap { trace(it, case.steps) } }.joinToString("\n")
        // The fixed video: the start ramp (334 ms), profile A (167 ms), profile B (250 ms since 16/12/2026, 4 fps; it was 333 ms, the half of the pace), and the bitrate set once, at the start, whatever the picture does.
        assertEquals("the bitrate is set once per stream and nothing moves it", 2 * GovernorCases.ALL.size, Regex("""bitrate=\d+""").findAll(all).count())
        assertTrue("no bitrate below the ceilings (400 kbps; 300 for the 200 kbps experiment, raised to give a 6 fps frame its bits)", "bitrate=100000" !in all && "bitrate=200000" !in all)
        // No idle sync: the encoder's own keyframes do at the idle pace. One exception since R59: the pace's requests count from the encoder's own keyframes too, so those of case 15 moved,
        // and the 2 s clock of the idle request (the still screen, after a rebuilt encoder) runs out inside the trace once, at 9.5 s, in each of the two configurations.
        for (case in GovernorCases.ALL) {
            val idle = GovernorConfig.REAL.flatMap { trace(it, case.steps) }.count { "sync=idle" in it }
            assertEquals("${case.file}: idle syncs", if (case.file == "15-encoder-failed") GovernorConfig.REAL.size else 0, idle)
        }
        for (shown in listOf(
            "pace=334/334", "pace=167/334", "pace=250/500", "bitrate=400000", "bitrate=300000",
            "sync=stream start", "sync=pace", "syncRequested(withheld)", "encoder failed, rebuildAction(): rebuild(fps=6 keyframeSec=1 bitrateBps=400000 encoderKeyframeSec=1)",
            "nav profile: none -> FULL", "nav profile: FULL -> REDUCED", "nav profile: REDUCED -> FULL", "nav profile: REDUCED -> none (no data for 7 s)",
            "light screen: pace up to 6 fps", "light screen: pace back to the profile's 4 fps", " dash=", "thermal=OK",
            "fps=4 profileFps=4 encoderFps=6 gopFps=6 encoderKeyframeSec=1 keyframeSec=1", "fps=6 profileFps=4", "fps=6 profileFps=6",
        )) {
            assertTrue("no trace shows `$shown`", shown in all)
        }
        assertTrue("no case rebuilds the encoder in a poll", GovernorCases.ALL.none { case -> GovernorConfig.REAL.any { c -> trace(c, case.steps).any { it.trim().startsWith("rebuild(") } } })
    }

    private companion object {
        const val DIGESTS = "digests.txt"
        const val CASES = 17
        const val REAL_SEEDS = 24
        const val OTHER_SEEDS = 8
    }
}
