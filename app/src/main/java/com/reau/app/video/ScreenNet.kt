package com.reau.app.video

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

/**
 * Which Android Auto screen is open (the map, the app launcher, Spotify, or another app), from the tiny 64x40 copy of the picture that the compositor takes,
 * the only way REau has of knowing it. A hand-written, dependency-free little neural net (stdlib only): 8x5 blocks, 132 inputs, 1 hidden layer of 24 tanh units, 4 outputs, 3292 weights.
 * Cost per call: about 3264 multiply-adds (the 64x40 pass over the pixels is the bulk), about 20 us on a desktop JVM, an estimated 0.15 to 0.3 ms on a 32-bit phone (not measured there); no allocation in [classify] with a given [Result].
 *
 * What it does, step by step (every number below is a constant of the trained model, see the tables at the end of the file):
 *  1. Black gate: if 92% or more of the pixels are black (luma < 16) the picture is the black screen of an opening/transition: UNSURE.
 *  2. Features (132 numbers): the picture is reduced to 8x5 blocks of 8x8 pixels (mean of each block), and each block gives 3 numbers (luma, blue-minus-luma, red-minus-luma, each scaled to about -1..1);
 *     then adds 4 texture numbers (mean luma step to the next pixel along x and y, share of steps above 12) and the 8-bin luma histogram.
 *  3. One hidden layer of 24 units (tanh) and 4 outputs (NAV, MENU, SPOTIFY, OTHER). The z-score normalisation of the training set and the temperature
 *     of the calibration (T = 1.05) are already folded into the weights, so the 4 outputs are calibrated logits; the confidence is the softmax of the winner.
 *  4. Abstention: if the confidence is below [MIN_CONFIDENCE] (0.9) the answer is UNSURE.
 *
 * Trained on 24/10/2026 on 6150 labelled frames (owner's phone, Android Auto 17.x, and the test phone, Android Auto 11.8; the protocols and numbers of the study are in [PictureLook]);
 * retrained on 25/10 and on 27/10/2026 on 7426 frames, and on 03/11/2026 on 22976 frames: those 7426, their mirror images, and 8124 frames of the Android Auto 18 (icon bar on the left, map card
 * with a blue focus border) of the owner's phone, every one looked at by eye (see [PictureLook]); retrained on 08/11/2026 on 33366 frames: those 22976 plus 10390 frames of 27 more
 * recordings of the Android Auto 18 (03/11 to 07/11: Waze by day and by night, the call card laid over the map, the app menu, Spotify by day with its "safety pause" screen, media apps, Phone,
 * and 9 frames of the Android Auto home screen with its cards and a small map, taught as the map); retrained on 10/11/2026 on 38633 frames: those 33366 plus 4621 frames of 10 more recordings of the Android Auto 18 (08/11 to 10/11: Waze by day and by night, Google Maps by day, the app menu, and the Organic Maps navigation app by day and by night, taught as the map), and 646 mirrored/shifted/zoomed copies of the Organic Maps ones, every one looked at by eye (see [PictureLook]).
 *
 * Retrained on 04/12/2026 with 4 classes on 69658 frames (the net called F16 in the study notes: the variant "a5nav_sp100", seed 1; the seed was fixed in advance, without looking at any result by seed),
 * with the same features, the same architecture (24 tanh units), the same arithmetic, the same temperature and the same decision rule as the net of 30/11. What changed is the training set and one weight:
 * the 62921 frames of 30/11 minus 73 empty frames (black, flat dark or "loading" pictures that carried a label), plus 3220 frames of recordings of 02/12 of the app menu laid over a photo wallpaper and of the maps around it
 * (1610 frames and their 1610 mirror images), plus 3590 map frames of recordings of 30/11 to 03/12 (maps by day and by night, light-green maps, a navigation app); and every recording now counts the same
 * in the training (the per-session sampling weight has the exponent 1.0; it was 0.25). Across sessions never seen by the net that read them (40 seeds, folds by trip: recordings of the same phone less than 15 minutes apart are in the same fold),
 * against the net of 30/11 (also 40 seeds, one seed each): on the second phone (a Xiaomi: the recordings of one evening of one phone, one trip, every one of them left out of the training) the map is read right 97.7% of the time against 89.1% (+8.6 points; one trip, so no interval
 * means anything: the gain comes from the new session weight alone, which gives +8.2 points without any new frame); the app menu over the photo wallpaper, in a recording left out (the same photo as in training, another recording), is
 * read right 87.3% of the time against 0% (wrong-and-sure 0.2% against 60.7%); wrong-and-sure maps -0.005 points, menus -2.8 points, Spotify -0.23 points; and in a simulation of the screen state machine from the picture alone (no keys,
 * no touches) the wrong screen changes drop from 1.08 to 0.56 per hour and the time on a wrong screen from 20.9 to 15.9 s per hour. Costs: Spotify of the Android Auto 18 is read right 98.1% of the time against 99.3% (the lost reads become "not sure",
 * not a wrong screen), and Spotify of the Android Auto 17 wrong-and-sure goes from 0.32% to 0.56%, and one Spotify session of 14/11 falls 2.6 points. On the 2464 Spotify frames of 30/11 to 03/12 that neither net had seen, the net that ships (seed 1) reads 77.0% right against 85.0% for the net of 30/11: what is lost becomes "not sure", and the reads as the map fall from 101 to 63 frames. What supports this is thin: the gain on the second phone comes from one phone, and the menu over a wallpaper was seen on one
 * background only (about 5 distinct pictures, one phone, one night): a different wallpaper is still likely to be read as "not sure" or as Spotify. OTHER is still not to be trusted (an app the net has never seen is right about 10% of the time):
 * read OTHER as "another app, not sure which" and SPOTIFY as Spotify; the app treats both as the same screen. Kotlin compiled and run against an independent C
 * implementation: same class and same logits, bit for bit, on 39381 frames.
 *
 * Retrained on 15/12/2026 (study v17; the net called F17nav in the study notes, seed 1, fixed in advance) on 84846 frames: the 69658 frames of 04/12 plus 15188 map frames of 50 recordings of 04/12 to 15/12 of the owner's phone (Waze and Google Maps by day and by night,
 * the owner's own navigation app, and Organic Maps by day and by night, 823 frames of it before cleaning, 2 trips), every one looked at by eye; same features, same architecture (24 tanh units), same arithmetic, temperature, decision rule and session weight (exponent 1.0) as the net of 04/12.
 * Only maps were added: the recordings' new menus (443 frames) and apps (29) were left out of this net on purpose, because with them the net read Spotify as the menu more often (Spotify wrong-and-sure 1.82% to 2.26%, almost all in one long Spotify
 * recording of 03/12). Across trips never seen by the net that read them (40 seeds, folds by trip), against the net of 04/12 (also 40 seeds, one seed each): Organic Maps by night read right from 0.03% to 70% on the two new trips (47% to 91% on the trip of 15/12
 * that the other trip and the older data taught, 0% to 65% on the trip of 05/12), read as the menu or an app with certainty from 9.2% to 0%; wrong-and-sure maps -0.13 points, menus -0.05, Spotify +0.00; Xiaomi maps +1.8 points; the wrong screen changes
 * of the state machine fed by the picture alone go from 0.70 to 0.69 per hour and the time on a wrong screen falls from 80 to 36 s per hour. Costs: Spotify of 03/12 is read right 3.2 points less (81.4% to 78.3%, the lost reads become "not sure"), Spotify of the Android Auto 17 0.7 points less;
 * the new menus (another icon set, with the owner's other navigation app) are still read right only about 42% of the time (46% before). What supports this is thin: the net is an exploratory arm (made after the net with the new menus failed the Spotify margin), the 70% varies from 38% to 95% between seeds (74% for seed 1); 2 trips of Organic Maps by night, one phone; a first half of the same trip alone did not teach the second half (7.7% right), the other trip did (91%).
 * Kotlin compiled and run against an independent C implementation: same class and same logits, bit for bit, on 57232 frames.
 * Correction (study v18, 16/12/2026): every effect number of the v17 paragraph above (the gains and losses in points, the shares read right and the wrong-and-sure rates; not the frame counts, the number of trips or the 40 seeds, which do not come from the arms) comes from study arms that ran with the session weight at 0.25 by mistake; this net, like the app's recipe, uses 1.0. Redone with 1.0 on both sides (the net of 04/12 against this one,
 * the same folds; a check made after the arms were seen, so it is descriptive): Organic Maps by night read right goes from 0.02% to 15.5% on the two trips (+15.5 points, not 70%; on the trip of 05/12 from 0% to 16.3%, on the trip of 15/12 from 46.7% to 53.6%),
 * and read as the menu or an app with certainty falls from 14.1% to 0.0%; wrong-and-sure maps -0.18 points, menus -0.02, Spotify -0.02; Xiaomi maps -0.14 points (not +1.8); the wrong screen changes of the state machine fed by the picture alone go from 0.49 to 0.41 per hour
 * and the time on a wrong screen from 75 to 35 s per hour; Spotify of 03/12 is read right 2.5 points less, Spotify of the Android Auto 17 0.2 points less. The change still passes every margin. The spread of the 70% between seeds, the 42% for the new menus and the half-trip result (7.7% right from the first half of the same trip, 91% from the other trip) were not redone: do not rely on them.
 * It is a picture classifier: like [PictureLook], it can be wrong on screens it has never seen (a full-screen album cover in a day theme,
 * a notification card laid over the map...), so the caller should keep using the displays/focus when they say something and use this only where they say nothing.
 * Not thread-safe (work buffers are reused): call it from one thread (the compositor's).
 */
object ScreenNet {
    enum class Screen {
        NAV, MENU, SPOTIFY, OTHER, UNSURE;

        /** The old APPS: any app that is neither the map nor the launcher grid. */
        val isApps: Boolean get() = this == SPOTIFY || this == OTHER
    }

    /**
     * The answer. Reuse one instance with the 4-argument [classify] to avoid any allocation. [best] is the class the net put first, also when it was
     * not sure enough ([screen] is UNSURE then, and [confidence] is the best's): the class that almost won. UNSURE when the picture was gated (black, or another
     * size), where the net was not asked.
     */
    class Result(@JvmField var screen: Screen = Screen.UNSURE, @JvmField var confidence: Float = 0f, @JvmField var best: Screen = Screen.UNSURE)

    /** The size of the tiny copy the compositor takes of the picture (the same as [PictureLook]). */
    const val SAMPLE_W = 64
    const val SAMPLE_H = 40

    /** Below this confidence (calibrated softmax of the winner) the answer is UNSURE. Chosen on the inner validation only. */
    const val MIN_CONFIDENCE = 0.9f

    /** At least this share (percent) of black pixels (luma < 16): opening logo, black screen, fade. UNSURE without asking the net. */
    const val BLACK_GATE_PERCENT = 92

    private const val W = SAMPLE_W
    private const val H = SAMPLE_H
    private const val PIXELS = SAMPLE_W * SAMPLE_H
    private const val BLOCK = 8
    private const val GRID_W = 8
    private const val GRID_H = 5
    private const val FEATURES = 132
    private const val HIDDEN = 24
    private const val OUTPUTS = 4

    private val luma = IntArray(PIXELS)          // luma x 1000 (299 R + 587 G + 114 B), exact
    private val feat = FloatArray(FEATURES)
    private val hid = FloatArray(HIDDEN)
    private val outBuf = FloatArray(OUTPUTS + 1) // calibrated logits (OUTPUTS) and the confidence

    /** The class of [rgba] ([width] x [height] must be 64 x 40, 4 bytes a pixel) and how sure the net is (0 to 1). Allocates one small [Result]. */
    fun classify(rgba: ByteArray, width: Int, height: Int): Result = classify(rgba, width, height, Result())

    /** The same, written into [into] (no allocation). A picture of another size or a short array is UNSURE with confidence 0. */
    @Synchronized
    fun classify(rgba: ByteArray, width: Int, height: Int, into: Result): Result {
        if (width != W || height != H || rgba.size < PIXELS * 4) {
            into.screen = Screen.UNSURE; into.confidence = 0f; into.best = Screen.UNSURE
            return into
        }
        val black = infer(rgba, outBuf)
        val k = decide(black, outBuf)
        into.screen = screenOf(k)
        into.confidence = outBuf[OUTPUTS]
        // The class that almost won: the first of the logits (the same pick as `decide`), kept when the answer was UNSURE for lack of confidence; a gated picture (confidence 0) has none.
        into.best = if (into.screen != Screen.UNSURE || into.confidence <= 0f) into.screen else screenOf(firstOf(outBuf))
        return into
    }

    /** The index of the first largest of the four logits (a tie goes to the first, as in `decide`); a plain loop, because a look is taken on the compositor thread and allocates nothing. */
    private fun firstOf(o: FloatArray): Int {
        var best = 0
        var c = 1
        while (c < OUTPUTS) {
            if (o[c] > o[best]) best = c
            c++
        }
        return best
    }

    private fun screenOf(k: Int): Screen = when (k) { 0 -> Screen.NAV; 1 -> Screen.MENU; 2 -> Screen.SPOTIFY; 3 -> Screen.OTHER; else -> Screen.UNSURE }

    /** The four calibrated logits of the last call (for tests): NAV, MENU, SPOTIFY, OTHER. */
    fun lastLogits(): FloatArray = floatArrayOf(outBuf[0], outBuf[1], outBuf[2], outBuf[3])

    // ---- BEGIN-TRANSCRIBE (the part below is written in a plain subset of Kotlin on purpose, so that it can be transcribed mechanically to Python for the equivalence proof) ----

    /**
     * Fills [o] with the 4 calibrated logits; returns the number of black pixels. One long function on purpose: the pixel pass, the features and the two layers are
     * written in a plain subset of Kotlin (loops, Int and Float, no helpers) so that the study could transcribe this text mechanically to Python and prove it does the
     * same as an independent C implementation on 39381 frames of the study; cutting it up would void that proof.
     */
    @Suppress("LongMethod", "CyclomaticComplexMethod", "NestedBlockDepth")
    private fun infer(rgba: ByteArray, o: FloatArray): Int {
        var black = 0
        for (p in 0 until PIXELS) {
            val q = p * 4
            val r = (rgba[q].toInt() and 0xFF)
            val g = (rgba[q + 1].toInt() and 0xFF)
            val b = (rgba[q + 2].toInt() and 0xFF)
            val y = 299 * r + 587 * g + 114 * b
            luma[p] = y
            if (y < 16000) black = black + 1
        }
        var k = 0
        for (by in 0 until GRID_H) {
            for (bx in 0 until GRID_W) {
                var sr = 0
                var sg = 0
                var sb = 0
                for (yy in 0 until BLOCK) {
                    for (xx in 0 until BLOCK) {
                        val q = ((by * BLOCK + yy) * W + bx * BLOCK + xx) * 4
                        sr = sr + (rgba[q].toInt() and 0xFF)
                        sg = sg + (rgba[q + 1].toInt() and 0xFF)
                        sb = sb + (rgba[q + 2].toInt() and 0xFF)
                    }
                }
                val inv = 1.0f / (BLOCK * BLOCK).toFloat()
                val fr = sr.toFloat() * inv
                val fg = sg.toFloat() * inv
                val fb = sb.toFloat() * inv
                val yv = 0.299f * fr + 0.587f * fg + 0.114f * fb
                feat[k] = (yv - 128.0f) / 128.0f
                feat[k + 1] = (fb - yv) / 128.0f
                feat[k + 2] = (fr - yv) / 128.0f
                k = k + 3
            }
        }
        // texture: how much the luma changes from a pixel to the next one (a map is full of lines, a card or a menu is flat)
        var exi = 0
        var eyi = 0
        var cx = 0
        var cy = 0
        for (yy in 0 until H) {
            for (xx in 0 until W) {
                val v = luma[yy * W + xx]
                if (xx + 1 < W) {
                    val d = abs(luma[yy * W + xx + 1] - v)
                    exi = exi + d
                    if (d > 12000) cx = cx + 1
                }
                if (yy + 1 < H) {
                    val d = abs(luma[(yy + 1) * W + xx] - v)
                    eyi = eyi + d
                    if (d > 12000) cy = cy + 1
                }
            }
        }
        feat[k] = (exi.toDouble() / 1000.0 / ((W - 1) * H).toDouble() / 255.0 * 8.0).toFloat()
        feat[k + 1] = (eyi.toDouble() / 1000.0 / ((H - 1) * W).toDouble() / 255.0 * 8.0).toFloat()
        feat[k + 2] = cx.toFloat() / ((W - 1) * H).toFloat()
        feat[k + 3] = cy.toFloat() / ((H - 1) * W).toFloat()
        k = k + 4
        // luma histogram: 8 bins (edges 0, 12, 24, 36, 48, 64, 96, 160, 256), share of the pixels in each
        for (t in 0 until 8) feat[k + t] = 0.0f
        for (p in 0 until PIXELS) {
            val y = luma[p]
            var bin = 0
            for (e in 1 until 8) {
                if (y >= HIST_EDGE[e]) bin = e
            }
            feat[k + bin] = feat[k + bin] + 1.0f
        }
        for (t in 0 until 8) feat[k + t] = feat[k + t] / PIXELS.toFloat()
        k = k + 8
        for (j in 0 until HIDDEN) {
            var s = B1[j]
            val base = j * FEATURES
            for (i in 0 until FEATURES) {
                s = s + W1[base + i] * feat[i]
            }
            hid[j] = tanh(s.toDouble()).toFloat()
        }
        for (c in 0 until OUTPUTS) {
            var s = B2[c]
            val base = c * HIDDEN
            for (j in 0 until HIDDEN) {
                s = s + W2[base + j] * hid[j]
            }
            o[c] = s
        }
        return black
    }

    /** 0 NAV, 1 MENU, 2 SPOTIFY, 3 OTHER, 4 UNSURE; puts the confidence (softmax of the winner, 0 when gated) in o[OUTPUTS]. */
    private fun decide(black: Int, o: FloatArray): Int {
        if (black * 100 >= BLACK_GATE_PERCENT * PIXELS) {
            o[OUTPUTS] = 0f
            return OUTPUTS
        }
        var best = 0
        for (c in 1 until OUTPUTS) {
            if (o[c] > o[best]) best = c
        }
        val top = o[best]
        var total = 0.0
        for (c in 0 until OUTPUTS) {
            total = total + exp((o[c] - top).toDouble())
        }
        o[OUTPUTS] = (1.0 / total).toFloat()
        if (o[OUTPUTS] < MIN_CONFIDENCE) return OUTPUTS
        return best
    }

    // ---- END-TRANSCRIBE ----

    // Trained constants. W1: HIDDEN rows of FEATURES; W2: 4 rows of HIDDEN. z-score and temperature already folded in.
    private val W1 = floatArrayOf(
        0.7934879f, -0.44394872f, 1.6926762f, -0.21185958f, 2.1356509f, -0.5272995f, -0.18990625f, -0.40580603f,
        -1.0772134f, -0.25466478f, -0.24860728f, -1.2347611f, -0.17144132f, -1.4734507f, -1.5478325f, -0.106749006f,
        -1.0481849f, -0.4288133f, -0.451873f, 0.66260195f, 1.0690175f, -0.10320393f, 2.9241683f, 2.464527f,
        0.5469232f, 0.32024944f, -0.06600102f, -0.0878435f, 0.9888966f, 1.0063857f, 0.24114594f, -0.21481125f,
        0.77202433f, 0.09001505f, -0.6441485f, -1.4853975f, 0.089119814f, 0.447678f, -1.2268878f, 0.04028044f,
        0.30294034f, 1.3253529f, 0.0728011f, 0.5429885f, 0.43674582f, 0.07570029f, -0.41098806f, -1.2908306f,
        0.33410275f, -0.23845091f, -0.6291718f, -0.057207406f, -0.8351846f, -1.1044508f, -0.063781716f, 0.68819094f,
        1.1372046f, -0.00048619744f, -0.3139109f, -0.3916764f, 0.1912539f, -0.23255163f, 0.12811387f, -0.18411434f,
        0.21201313f, -0.113820486f, -0.09412159f, 0.40705857f, -0.58780855f, -0.35190636f, -0.47666803f, -0.50395155f,
        0.51492476f, -2.5658982f, 0.14210114f, 0.0066336137f, -1.2230662f, -2.1488922f, -0.0115604345f, -0.22377193f,
        -0.4013314f, 0.07886019f, 1.4828138f, 0.11224717f, 0.16803902f, -0.36616266f, -0.99095064f, 0.09001975f,
        0.22155629f, 0.3805924f, 0.16401073f, -0.5464943f, -0.62894994f, -0.14271973f, -0.8057921f, -1.4542924f,
        -0.38085842f, 0.767933f, -0.7106474f, -0.9728715f, 1.6355486f, 1.4217321f, -0.41508085f, 0.6143587f,
        -1.1384014f, 0.120346345f, -0.7519279f, -0.93865544f, 0.06762865f, -1.3979892f, -1.208589f, -0.05974483f,
        0.9369963f, -1.3186277f, -0.26256302f, 1.7066395f, 0.8579017f, -0.60570383f, 3.7137997f, 0.07793661f,
        -0.41062248f, 0.27085432f, 0.24490266f, 0.5090517f, 1.4079653f, 0.17033651f, -0.5406193f, -0.47983402f,
        -0.17830305f, -0.51259696f, -4.960832f, -0.26124543f, 0.37073636f, 0.0062608845f, 0.014847241f, 0.2354632f,
        0.34957585f, -1.0567938f, 0.008461808f, -0.49228355f, -0.90484923f, 0.004285812f, 0.13892768f, 0.37948903f,
        0.06696557f, -1.0498991f, 0.5074847f, -0.17673244f, -2.1694653f, 0.4001442f, 0.15535231f, 0.067234814f,
        -0.334386f, 0.1265304f, 1.6151505f, 1.1095884f, -0.18384698f, 1.3594583f, 1.2929585f, 0.051733818f,
        0.258354f, -0.35326585f, -0.04397954f, -0.5613198f, -0.22663371f, -0.048605833f, -0.20030862f, -1.3156217f,
        0.13846776f, -0.40942788f, -0.26064786f, 0.14005384f, -0.9850249f, 0.3922877f, 0.28217205f, -0.044175085f,
        0.9372451f, 0.09924409f, -0.1755234f, -0.2721571f, -0.019249756f, 0.84699893f, 2.14227f, 0.0079236105f,
        -0.8910507f, 0.6592499f, 0.09365037f, 0.4451125f, 0.34029457f, -0.024619494f, -1.1322819f, -1.5969456f,
        -0.017644098f, -2.1210113f, -1.2858624f, 0.05801172f, 0.9494589f, -0.39872426f, 0.0062444992f, 0.8083888f,
        -1.2032224f, 0.056568444f, 0.84975046f, 1.8993278f, -0.2827808f, 1.5831337f, 0.85218656f, -0.17235823f,
        0.4329567f, -2.6064742f, -0.029651111f, 0.37478983f, 0.6811768f, 0.20527323f, -0.6985808f, 0.41344988f,
        0.06446958f, 1.1703728f, 0.82458264f, 0.16492195f, 0.74782497f, 0.8039197f, -0.0069755516f, -0.04982658f,
        0.40896982f, -0.35358292f, 0.5437561f, 0.57261425f, -0.14574708f, 0.77847415f, -1.6795517f, -0.7592848f,
        -0.27209538f, 1.7975624f, -0.3256659f, -1.0086046f, -0.28448963f, 0.21100168f, 0.8046158f, -0.29711932f,
        0.21881522f, -0.46358517f, -1.5785974f, -0.18529348f, -0.19601983f, 1.0482635f, -0.303794f, 0.5507591f,
        1.2041508f, -0.23292197f, 1.5733873f, -0.59189355f, 1.094648f, 2.055398f, -3.8208826f, -0.7671004f,
        1.5311276f, 0.1089756f, 0.8514033f, 0.9124504f, -1.5723845f, -0.29874766f, -0.71641284f, 0.0719327f,
        -0.034217406f, 0.8205355f, -1.0356896f, 0.13669242f, -0.5560036f, 0.7617156f, -0.08392296f, -0.7435471f,
        1.5395701f, 0.27106375f, -0.14306003f, 1.0720751f, -0.09575523f, 0.66995525f, 1.4463617f, 0.20182833f,
        0.20775001f, 1.4793278f, 0.0326147f, -1.0200438f, 2.2626514f, 0.15211888f, -0.7511798f, 0.6926657f,
        0.25270626f, 2.0067732f, -1.1451278f, 0.14384073f, -0.6837064f, 0.45696086f, -0.10268877f, 0.38617122f,
        1.4100586f, -0.05053896f, -0.25786248f, 0.5468513f, -0.026850864f, -0.83576065f, 0.4843399f, -0.00964105f,
        -0.6988555f, 1.2034503f, -0.06288196f, 1.3516077f, -0.21384025f, 0.037616048f, 0.89332175f, -1.1001668f,
        0.18634705f, 0.4465637f, -2.5281117f, 0.000367297f, -1.1638213f, 0.21034217f, -0.19169156f, -0.62991065f,
        0.177556f, -0.19029f, 0.19772081f, 1.3350174f, -0.0068352893f, -1.7966279f, 0.94855183f, -0.28364226f,
        -0.9873441f, 0.942443f, -0.23122631f, 0.040359613f, -1.3776416f, -0.024827939f, 0.16241167f, -0.79322237f,
        0.08667995f, 0.06435342f, -1.8109598f, 0.00023485259f, 0.21591963f, 1.212398f, -0.02127405f, 0.16576596f,
        1.1412734f, -0.16890968f, -1.3495048f, -0.32861063f, -0.15172651f, -0.7184365f, 0.06984961f, -0.19017242f,
        0.27052164f, 0.52076447f, -0.019170925f, -0.23861068f, -0.5581196f, 0.12914889f, 0.7277241f, -0.37405124f,
        -0.11755075f, 0.6279369f, 1.4975923f, 0.021191096f, 0.22303846f, 1.9552288f, -0.39210892f, -0.20883134f,
        1.0529405f, -0.0726715f, 0.8343329f, -2.2612097f, -0.034644466f, 0.87868243f, -2.5425162f, 0.010930592f,
        -0.40976977f, 0.35185143f, 0.057772495f, 0.12598892f, 0.02904746f, 0.1554673f, 0.45997822f, 1.1274297f,
        -1.6192535f, -0.41143346f, 0.7305846f, 0.69178575f, -0.040109545f, -1.7269193f, 0.7602614f, -0.44329932f,
        0.8684506f, 1.0232278f, -1.5995834f, 0.17128728f, 0.08145031f, -0.94771934f, 0.30488402f, 0.10411624f,
        -0.59846807f, -1.357904f, 0.23731759f, -0.8171407f, 0.6342428f, -0.10789783f, 0.066140585f, 0.5666604f,
        0.11933686f, -1.1285354f, 0.31561524f, 0.062278863f, -0.03684916f, 0.31639513f, 0.3332558f, -0.4482643f,
        -0.6243718f, -0.1333081f, -0.27589437f, -1.2016453f, -0.20843194f, 0.41746533f, -0.6490472f, -0.065364555f,
        0.8644863f, 0.27938393f, 0.009082083f, -0.034360643f, -0.5591274f, 0.030175641f, 0.5403035f, -0.38689f,
        -0.15570596f, -1.5922294f, -0.13506989f, -0.044875145f, -0.26851252f, 0.036066536f, -0.029741427f, -0.1433258f,
        0.23727791f, -0.06886064f, 0.38759434f, 1.1309365f, -0.16455404f, 1.6832277f, 0.9448382f, -0.019192021f,
        -0.02023776f, -0.48972756f, 0.2116264f, -0.33521378f, -2.4793215f, -0.1202844f, -0.8153461f, 0.78204536f,
        0.022765405f, -0.28335866f, 0.23624368f, 0.04186188f, -1.0751053f, 0.289731f, 0.11737611f, 0.8385422f,
        0.45535725f, -0.13190992f, 1.1746542f, 0.88915324f, -0.14886971f, 0.46789423f, -0.10346961f, -0.04196573f,
        -0.63117594f, -0.29309157f, 0.045083214f, 0.3066329f, 0.32141143f, -0.03508322f, -0.3662269f, 0.50979286f,
        -0.18419562f, -0.49518287f, 0.6183143f, 0.0020461213f, 0.97472847f, 0.37231082f, 0.05466375f, -0.206886f,
        0.22610615f, -0.33293393f, 0.8397443f, 1.3994842f, 0.0055046487f, 0.9898071f, -1.4230185f, 0.054319903f,
        -1.7040823f, 0.016667243f, -0.070672f, -0.7727275f, -0.18183272f, -0.045258276f, 1.5552969f, 0.47294754f,
        -0.115104966f, 0.47083437f, 0.7767392f, 0.055425446f, 0.40703017f, -0.12860256f, -0.35852385f, -0.38184887f,
        0.19255722f, -0.101029076f, 0.5370909f, -1.7047205f, 3.559504f, 1.8563846f, -1.4612905f, -0.41951916f,
        0.82162356f, 1.6927584f, -4.2852583f, 1.3768926f, 1.1428306f, -0.7684956f, 0.02108217f, -0.6309414f,
        -0.34447995f, -1.2075859f, -1.0268859f, -0.039103363f, -0.40907112f, 0.16998473f, 0.38902617f, -0.9769025f,
        0.3360937f, -0.12891676f, 0.9170995f, 0.67220604f, -0.028940536f, -0.7945868f, 0.53725684f, -0.0033503342f,
        -0.15637203f, 0.17670043f, 0.48458472f, 0.12978646f, 0.96689826f, -0.2779827f, -0.9309629f, -1.1412157f,
        0.037595917f, 0.084249824f, 1.7123296f, -0.030995939f, -0.35758176f, -0.7628043f, -0.0005911122f, 0.85266954f,
        0.47035652f, 0.04047003f, 0.66336584f, -0.0059796656f, 0.1886494f, 1.5339452f, -0.84356856f, 0.04635178f,
        0.47237518f, -0.3549993f, 0.020194093f, -0.37840536f, -1.0807284f, -0.14372754f, 0.054733984f, 0.1612466f,
        -0.33045703f, 0.6090672f, 0.14821751f, -0.12008851f, 0.08075805f, -0.5365492f, 0.16169275f, -1.138615f,
        -1.2798095f, -0.12774712f, -0.008697653f, 0.38425642f, -0.20603344f, -0.93383133f, -1.1071576f, 0.28015977f,
        0.06396143f, -0.07406301f, -0.054401632f, -0.5693734f, 1.3582402f, -0.09576258f, 1.9862943f, 0.5398132f,
        -0.14834194f, 1.1387817f, 0.7880969f, 0.0949516f, -0.22222075f, 0.73442745f, -0.09346212f, 0.069906496f,
        0.4081931f, -0.23310876f, -0.69273114f, 2.1930592f, -0.21063733f, -0.5973651f, -0.34144425f, -0.23082206f,
        1.0491353f, -0.17245297f, -0.13117917f, -0.024500262f, 0.44952813f, -0.29474375f, -0.20032568f, 1.0556642f,
        0.19418566f, 0.43793496f, -1.7209686f, 0.35444394f, -1.0768011f, 0.46871468f, 0.17142007f, -0.93947273f,
        1.9158417f, -0.47713828f, 0.48153895f, -0.57123727f, -0.087364115f, 0.8692452f, 0.72733116f, -0.20236996f,
        -0.18561767f, -0.14473377f, -0.15461622f, -0.81766856f, -0.017601432f, 0.2304339f, -0.8473781f, -0.7127229f,
        2.3682697f, 1.1254134f, 2.844306f, -0.23988299f, 0.65335083f, -0.61771524f, 0.4812322f, 0.32078052f,
        1.0453557f, 0.066336446f, 1.2703975f, -0.116389655f, 0.32527903f, 2.0219395f, -2.917449f, -0.14400947f,
        -0.5622545f, 1.6524421f, -0.35817078f, -0.8849469f, 2.6699986f, 0.070375204f, -2.073211f, 1.4017289f,
        0.3672992f, -2.2800932f, 1.5024307f, -0.35519668f, 0.41221836f, 1.38511f, -0.45701942f, 0.9019713f,
        2.3514893f, 0.025961425f, 0.44766447f, -1.358085f, -0.2006351f, 0.016824206f, -0.39195824f, -0.21512243f,
        2.0430276f, 0.67439485f, -0.07811072f, 0.3691841f, 0.5544769f, 0.023592236f, -1.5642977f, 0.27073944f,
        0.12192671f, -1.2223226f, 1.4890853f, 0.07079628f, 0.57062554f, 0.19494444f, -0.064544775f, 1.8356429f,
        1.045112f, 0.06358899f, -0.61022705f, -0.49772617f, 0.1470497f, -0.1790261f, -3.405968f, 0.07132405f,
        1.4504546f, 0.78242534f, -0.00978402f, 0.57469034f, 1.1565905f, 0.27510267f, -0.093663946f, -1.214211f,
        0.16253081f, 0.37672114f, -0.36619994f, -0.09024663f, -0.12454311f, 0.60866076f, -0.12514739f, 0.51727486f,
        1.1750382f, 0.16284716f, -0.7282779f, -2.0242882f, 0.24495883f, -0.55947745f, -2.998288f, -0.060073275f,
        -1.621415f, -0.43676686f, -0.15086836f, -1.1416229f, -0.14584702f, 0.39961195f, 0.2811785f, -0.26384223f,
        0.27891555f, 0.77589613f, -0.46800447f, -0.3535768f, -0.08334565f, -0.27499765f, -0.2810267f, -0.18690906f,
        -1.3454106f, 0.08097486f, -0.54530746f, -1.8919976f, 0.08284821f, -3.7029405f, 3.028979f, 0.14964834f,
        -0.017232772f, -1.986423f, 0.08743817f, 0.08262604f, 0.4004965f, 0.1957002f, -0.05199926f, -0.6705397f,
        0.21180212f, 1.9243281f, -1.8319378f, -0.055039503f, -0.3917383f, -0.39211857f, 0.21326284f, -0.5782707f,
        -0.17549936f, -0.15038037f, -1.4566572f, 0.49926484f, -4.1341815f, -0.31295156f, -2.644297f, 1.531158f,
        -1.4173315f, -0.85200965f, -0.21408209f, -0.2909869f, 0.23427367f, 1.0298148f, -0.6669098f, -0.19041233f,
        0.7260016f, 2.8483887f, -1.5575602f, 0.32131922f, -1.7390192f, 0.40871656f, 0.15248685f, -1.145788f,
        0.28655884f, -0.07002945f, -3.2805014f, 0.7802234f, 0.31974223f, -2.3064578f, 0.6729958f, -0.004140363f,
        -0.7513805f, 0.6381593f, 0.094905f, -2.1623747f, 0.56719524f, 0.5079614f, 1.2768734f, 1.508701f,
        0.34086367f, 1.3601269f, 0.47436056f, 0.186782f, -1.128304f, 0.26146215f, 0.14577538f, 0.47070852f,
        1.938237f, 0.19393882f, -1.612747f, -0.21498796f, 0.034350906f, -0.9796466f, 1.2272018f, 0.11813341f,
        -0.15909795f, 1.1975944f, 0.093756944f, 1.0001646f, -0.38289297f, 0.095145985f, -0.20642844f, 0.21906969f,
        0.16903317f, 2.2818701f, -0.40557876f, 0.122376114f, -1.3912252f, 0.31632975f, -0.013889956f, -0.8496877f,
        0.5510725f, 0.29884693f, -0.3004738f, -0.67076457f, 0.2750322f, -1.6893326f, -0.08895547f, 0.25541556f,
        1.6815848f, 0.06988047f, -0.14404987f, 0.96102655f, -0.53861517f, -0.18963638f, 0.23257083f, 1.1614405f,
        0.3221571f, -1.5609937f, 2.639888f, -0.14637499f, -2.0970302f, -1.9534501f, 0.20471333f, -2.4175282f,
        0.352258f, 0.18827866f, -1.4120519f, 0.770167f, 0.29579508f, -0.51290184f, -0.6074126f, -0.04558671f,
        0.15116368f, -0.45452878f, -0.019336516f, -1.135342f, -0.2848735f, -0.14468652f, 0.28476152f, -0.060063414f,
        0.025750736f, 0.67726755f, 1.0986205f, -0.61324465f, 0.43224412f, 1.5421422f, -0.15265098f, -0.68089056f,
        -0.3939673f, 0.40769255f, -0.41914093f, -0.04423705f, 0.3783273f, -0.5569032f, 0.56003594f, 0.3582614f,
        -0.78023523f, 0.14167413f, -0.4194966f, -0.45308915f, 1.2152767f, -0.46175447f, 4.1184106f, -0.27311948f,
        -1.2262723f, 0.626816f, -4.5498195f, -0.289878f, 1.4761802f, 0.44392344f, 0.20524572f, -0.040683627f,
        -0.44590032f, -3.1076798f, -2.5064847f, 0.33968595f, -0.075171426f, 1.7485125f, -2.013942f, -0.19129272f,
        -3.1566105f, 0.30765468f, -0.3889903f, 0.31901956f, 1.4803814f, 0.031766035f, 0.95015717f, -0.16025591f,
        0.05830378f, -0.9570742f, -0.2996574f, -0.6046736f, 2.6566947f, 0.42360666f, -0.5978781f, 0.17892763f,
        2.064836f, -0.32800484f, -0.5205257f, -1.9676554f, -0.1596201f, -1.2283044f, -1.6026566f, -0.20648332f,
        -0.5388129f, -1.2631675f, -0.056581832f, 0.5294685f, 0.23703197f, 0.1887304f, -0.041351028f, -0.062019594f,
        0.028668895f, 0.9707071f, -0.5826849f, -0.07282435f, 1.2425103f, 0.8067123f, -0.1823928f, 0.3285133f,
        1.0508213f, -0.09174966f, 0.3583644f, 0.9621455f, 0.047390293f, -0.26938266f, -0.9990429f, -0.07756124f,
        0.75497115f, -0.012072362f, 0.12839423f, 0.80649924f, 0.54892766f, 0.029673707f, -0.032155056f, 0.722735f,
        0.046036374f, 1.2120787f, 0.52094626f, 0.1027936f, -0.18787752f, 0.6154115f, 0.1874517f, -1.179359f,
        0.8121032f, 0.068731114f, -1.7408279f, -1.1121696f, -0.0788849f, 2.6638062f, -3.1125019f, -0.20966502f,
        -0.07487755f, 1.4214653f, 0.020108495f, -0.9148041f, 0.57628626f, 0.07108744f, 0.4986257f, -1.2116542f,
        0.20368682f, 1.3383759f, 0.73657995f, -0.027769247f, -0.8429058f, -0.27210626f, -0.09318522f, -1.505247f,
        0.5248475f, -0.2133875f, 1.707602f, -0.793406f, 0.27650625f, -2.774344f, 2.0965097f, 0.45642465f,
        -0.23126262f, -1.9994183f, 0.7018431f, 0.97271866f, 1.0601034f, 0.21743527f, -1.8913187f, -0.7959936f,
        0.40227425f, -1.1008073f, 0.7010937f, 0.34663197f, 0.11483226f, -1.1921709f, 0.71608627f, 0.11155856f,
        -0.82175654f, 0.110377625f, -4.00949f, 0.29979825f, -2.3833046f, -0.7741243f, -0.0629161f, -0.37396082f,
        0.24502562f, -0.39994517f, -0.39826167f, -0.16357273f, 0.2217627f, 2.0285604f, 3.1647542f, -0.037493754f,
        0.39188322f, 0.62273973f, -3.6006238f, 0.07307098f, 0.0036880863f, 0.05645094f, 0.080481306f, 1.1210133f,
        -0.37435633f, -0.34653452f, -0.57789564f, 0.34774488f, -0.37259322f, -2.9767277f, 0.9380832f, -0.15582655f,
        0.2569916f, 0.34584108f, -0.29555312f, 0.4190675f, 0.8923328f, 0.038165532f, 2.01949f, -1.199986f,
        0.08645762f, 0.090502635f, -1.6755052f, -0.17090315f, 1.879307f, 0.86117625f, -0.066186376f, 0.40604213f,
        1.7372701f, -0.13437073f, 0.30137035f, -0.6479257f, -0.08365807f, -0.9135194f, -0.25833315f, 0.08136207f,
        1.1304334f, 0.5179186f, -0.0509154f, 1.7356648f, 0.28681797f, 0.009979076f, 0.38618457f, -0.8196123f,
        -0.03621706f, 0.55981344f, -1.5159954f, -0.12343823f, -1.4835922f, 1.3903143f, 0.13069208f, 1.1351128f,
        1.6413529f, 0.110468574f, -0.91218275f, 1.0646998f, 0.062483653f, -1.8234715f, 0.043774493f, 0.0051352917f,
        0.9662855f, 0.55176127f, 0.029363895f, -0.3107716f, 0.60731274f, 0.0025392934f, -0.31139973f, 0.92891115f,
        -0.11731188f, 1.3257079f, -0.72163117f, -0.17684242f, -0.35069546f, -1.9621615f, -0.05151128f, -0.54723066f,
        -0.29173294f, 0.108377755f, -0.8737296f, -0.41169572f, 0.23686019f, -0.7248802f, 0.0763796f, 0.005665001f,
        -1.9062766f, 0.5610777f, -0.072306015f, 0.10233204f, -0.9204862f, -0.31428316f, 0.15126592f, 0.60582995f,
        -0.06855105f, -0.51680857f, 1.4253017f, 0.10509465f, 0.30773783f, 0.18864079f, 0.20147152f, -0.4509516f,
        -0.035176065f, 0.33714688f, 0.28557912f, 1.0563157f, -0.05790853f, 0.9247841f, -1.1453853f, 0.13308693f,
        -0.9617256f, 0.3076551f, -0.33587137f, 0.7905227f, -0.98677546f, -0.102968335f, 0.32255408f, -0.3865471f,
        -1.4351904f, 1.795471f, -3.3049414f, 0.6228941f, -0.6966615f, 0.63816077f, 0.8251247f, 0.79372585f,
        0.956041f, 0.9534008f, -1.3671459f, -0.098466724f, 0.5662314f, 1.6490818f, -4.9096417f, 0.043259237f,
        -0.77296454f, 0.3847493f, -0.31145847f, 0.17032252f, 1.2793597f, -0.34278783f, -1.458657f, 0.89741987f,
        -0.42807811f, -2.775283f, 1.2353758f, -0.24926826f, -0.60216874f, 1.4841788f, -0.37494785f, -0.92356014f,
        0.99166304f, 0.2360023f, 1.9207913f, -3.4696488f, 0.029495863f, 1.1621011f, -3.2526014f, -0.1851747f,
        1.194957f, 0.62962615f, 0.0073367627f, -0.13034025f, 0.8042659f, -0.15616435f, 0.08553071f, 0.69186485f,
        -0.251818f, -0.15129784f, 0.47453672f, 0.012968718f, 0.26472738f, 0.2645092f, -0.26951215f, 2.9973998f,
        -0.42889717f, 0.10024713f, 0.3981629f, -1.6544744f, 0.055284858f, 1.9831139f, -2.6047707f, -0.021624144f,
        1.7554569f, 0.04675178f, -0.07802092f, 1.5712492f, 0.13337046f, 0.09981713f, 0.6620544f, -0.11827483f,
        -0.043077126f, 0.116860606f, 1.1972642f, -0.008055299f, 0.7008877f, -0.10461071f, 0.00925799f, 0.32606542f,
        0.34677666f, -0.14228588f, 1.997832f, -1.050673f, -0.12030317f, -1.2266934f, -2.2974234f, -0.27063474f,
        -0.2586599f, -1.7398067f, -0.2567731f, -0.5456781f, -0.37876964f, -0.07486048f, 0.50120604f, -1.0217464f,
        0.15066656f, 0.053997308f, -0.39680478f, -0.13607119f, -0.55843467f, -0.56033933f, -0.05260543f, -1.2372911f,
        -1.684957f, -0.13119024f, 2.647857f, -3.4067295f, -0.37407497f, 0.17529419f, 2.1890764f, 0.029447006f,
        1.8015965f, -1.8160725f, 0.015425185f, 0.71394295f, -2.2583764f, 0.31386238f, -0.4266687f, -0.81351304f,
        0.27660188f, 0.73564184f, 0.16527493f, 0.0130598135f, 0.4429521f, -0.42011353f, -0.2373721f, -0.9344005f,
        -0.6029577f, -0.26444298f, -1.0687132f, 0.6378277f, -2.2456682f, 0.6638111f, -2.4312737f, 2.3201883f,
        -1.0853516f, 0.059208594f, 0.8322694f, 1.141036f, 1.5581706f, 2.5120225f, -0.6541623f, -0.38101134f,
        -0.7809287f, -0.17539307f, 0.32094494f, -0.26610968f, -1.4367775f, 1.6567142f, 0.01013855f, -0.67306596f,
        1.7167298f, -0.09914791f, 1.1849848f, -0.65342045f, -0.19876602f, 1.3113395f, -0.6754591f, -0.13414866f,
        0.7937301f, 0.2131385f, -0.30149966f, 2.7360759f, 0.3463218f, -0.15566327f, -1.5085084f, -3.4041455f,
        -0.38828197f, 0.26465496f, -1.0518655f, -0.10668248f, 1.3340831f, -0.8933252f, -0.13747513f, -0.7583578f,
        0.26906073f, -0.2324163f, 1.4636747f, 0.39069566f, -0.07570434f, 0.91605043f, 1.1310297f, -0.11301819f,
        -0.019754225f, 0.4999735f, -0.084225595f, 0.7033784f, 0.9031473f, 0.08681724f, 1.2056366f, 0.77557546f,
        -0.35579175f, -1.803646f, -0.7748555f, 0.09201919f, 0.3931867f, 0.7284092f, -0.053646304f, -0.9682971f,
        0.87973946f, -0.21165647f, 0.9800591f, -0.392012f, -0.18301974f, 1.8445375f, 0.12698576f, -0.13243453f,
        -0.8552001f, 0.52720934f, -0.03675829f, -0.483137f, 0.87336826f, 0.20210241f, -2.0654054f, -2.1742513f,
        -0.2056284f, -0.21912135f, -1.0911843f, 0.2611725f, 1.9843763f, 1.7595955f, -0.1109533f, 1.2860063f,
        0.603407f, -0.097495f, -0.29643586f, -0.88981843f, -0.064552896f, 1.1979101f, -0.012318692f, -0.28555548f,
        1.0998904f, -0.01512586f, -0.062258705f, -0.1666703f, 0.7145586f, 0.341216f, -0.6274135f, -1.2315567f,
        0.1144882f, -1.5983084f, 2.0160463f, 0.9038025f, 0.077026196f, -1.9075738f, 0.5172353f, 0.65638334f,
        0.39084178f, -0.11187062f, -0.29985774f, -2.2021089f, -0.4723865f, 0.035101198f, -0.26028046f, 0.062764086f,
        0.12088221f, 1.2723618f, 0.72015214f, -0.31179875f, -1.6397709f, 0.46154046f, -3.137691f, 0.5106682f,
        0.06186282f, -0.77171403f, 5.8863873f, 2.0703228f, -1.6145937f, 0.40188143f, 0.39137033f, 0.4537462f,
        0.59813887f, 3.437352f, 0.067734756f, -0.0028561363f, 0.010563166f, 3.6250558f, -1.0019203f, 0.38167936f,
        -0.5470278f, 0.26757318f, 0.060822286f, 0.0042890157f, 0.0141662955f, -0.012856753f, -0.7243145f, -0.14131577f,
        -0.114998415f, -0.32721666f, -0.5189236f, 0.30856097f, -0.67037123f, -0.029877396f, -0.012285029f, -2.0530522f,
        -2.2296383f, 0.46103957f, 1.4729236f, 1.1761237f, -0.10071741f, 2.051772f, 1.6921848f, -0.1324137f,
        -0.94561553f, 0.26811576f, 0.11680546f, -0.0004812427f, -0.7091467f, 0.28813684f, -1.6039981f, -1.6093353f,
        0.115644984f, -1.7548852f, -0.13383241f, 0.25726217f, -1.2158403f, 1.0552664f, 0.035281673f, -0.49510527f,
        0.8808693f, 0.3767958f, -2.4961455f, 1.926483f, -0.38020146f, 2.7558892f, 1.4400758f, -0.020803286f,
        -1.1292262f, -0.56370866f, 0.04785231f, 0.38371238f, -1.7657342f, -0.065746404f, -1.5723841f, 0.86928034f,
        0.2086637f, -0.75058204f, -0.44292617f, 0.06991338f, 1.5806394f, 0.25226966f, -0.19637387f, -0.14948441f,
        0.2056106f, 0.3200432f, -1.387732f, 3.5005653f, -0.5615782f, 1.6558381f, 1.8342788f, -0.10384529f,
        -1.6148798f, -2.1057053f, 0.14134784f, -1.1002452f, 0.14524578f, 0.13947135f, -2.0024529f, 0.72606283f,
        0.059813157f, -0.6035936f, -0.3918006f, -0.123049915f, -0.8609412f, -0.019725187f, 0.3118542f, -0.5197983f,
        -0.64010984f, 0.24271251f, 0.4460852f, 2.5470994f, -0.584508f, 3.7255287f, -0.82054836f, -0.21064316f,
        -0.55296445f, 2.3132992f, -0.2400173f, -0.38194823f, -0.2945478f, -0.023793792f, 0.5770322f, 0.99923825f,
        -0.00054721197f, 0.76837444f, -0.5332144f, -0.185908f, -0.60802275f, 0.34117553f, -0.39981484f, -0.11112819f,
        1.0760107f, -0.03033022f, 2.2604427f, -0.70199376f, 0.51640034f, 1.0161601f, -5.032066f, -1.3506844f,
        1.6440116f, -0.26387316f, -0.19277498f, -0.3289388f, 0.022616137f, -0.18810098f, -0.010965793f, 0.019824013f,
        0.06891099f, -0.13900574f, -2.6895015f, -0.16735286f, 0.6985705f, -0.42976722f, 0.2604315f, 0.43027127f,
        -1.1344916f, -0.4878463f, -0.040571794f, -1.6181715f, -0.17977981f, 0.81932485f, -1.4134917f, -0.012031088f,
        0.67844284f, -1.5576253f, 0.4686576f, -0.6138387f, -0.034805655f, 0.1148277f, -1.1889513f, -0.6569427f,
        -0.033673942f, -0.33055687f, 0.5305543f, -0.222434f, 0.1165434f, -0.08020628f, 0.021950262f, -0.5880812f,
        0.39948127f, -0.13301541f, 1.076447f, 0.10908448f, -0.081965186f, 0.67819864f, 0.4823478f, -0.00085776113f,
        0.67736554f, 0.5408129f, 0.02231976f, -0.7859244f, -0.456451f, -0.04980841f, -0.36094302f, 0.24928679f,
        -0.12839156f, -0.35074958f, 0.81961596f, -0.087457806f, 0.5830893f, 0.49771693f, 0.2319671f, 0.6491374f,
        0.20323348f, -0.1495995f, -0.10903913f, 0.748424f, -0.050016727f, 0.41592097f, 0.52466303f, 0.18402714f,
        -0.15695588f, -0.3807538f, 0.12626338f, -0.57037425f, 0.88011295f, -0.050540395f, -0.03958019f, -0.63942474f,
        -0.28883678f, -0.62663263f, 1.2536447f, -0.14890942f, 0.52392286f, 0.16605386f, 0.21320839f, 0.8264503f,
        0.25682175f, -0.11344943f, -1.2938538f, -0.547091f, -0.13560452f, -0.41113636f, 1.0231056f, -0.04421533f,
        -0.11148527f, 0.42034855f, -0.14458418f, 0.89294624f, 0.4958338f, -0.23764753f, 0.47628623f, 0.35711297f,
        0.16513409f, -1.6314948f, 0.34820396f, 0.6842972f, -0.26248902f, -1.8291562f, 0.2485237f, -0.38694695f,
        0.549504f, -0.13377441f, -0.7183718f, 1.4412f, -0.29996794f, -0.85739684f, 1.9941019f, -0.15772721f,
        0.03986837f, 0.7094697f, 0.5064149f, -0.9043233f, -0.41519716f, 0.13029295f, -1.9543927f, -0.6339689f,
        0.2271521f, 0.13495383f, 1.0237586f, -3.1509104f, -2.4841218f, 2.3342028f, -0.029675134f, 0.55307275f,
        0.33551756f, 1.4259204f, 0.49628535f, -0.541465f, -0.4982447f, -1.1695267f, 3.738877f, -0.12840615f,
        1.9197468f, -2.04369f, 0.5465747f, 1.8714578f, -3.7986283f, 0.21967803f, 2.1992557f, -2.180741f,
        0.07034896f, 3.4944081f, -1.4889781f, 0.3353276f, 0.991536f, -1.659152f, 0.32005948f, 1.6756965f,
        -2.189801f, -0.19777319f, -1.7878202f, 2.3088367f, -0.20587674f, -0.89974415f, 0.592807f, 0.07455808f,
        -1.7579211f, 0.15237483f, 0.14572883f, 0.031306323f, -1.7542555f, 0.03994618f, 1.7900964f, -0.4728417f,
        0.04877022f, 1.5478702f, -0.8644224f, 0.1863979f, 0.5731303f, -2.2563858f, 0.24537359f, -1.7773683f,
        -0.8955914f, -0.17023037f, -0.989851f, 1.5680714f, 0.06887524f, 0.6669967f, 2.8974516f, -0.01301354f,
        -0.9577154f, -1.3227065f, 0.11115806f, -0.054492984f, -2.084278f, -0.31872904f, 0.06640413f, 1.189214f,
        -0.15154931f, -0.06740714f, -0.30850214f, 0.10719511f, -0.1757607f, 0.79963624f, 0.01838575f, -0.23323621f,
        -0.29881468f, -0.10536099f, -0.8046333f, 0.2961406f, -0.23069331f, 1.5240972f, 2.5122342f, 0.07893401f,
        0.5124775f, -0.052770603f, 0.10259389f, 0.77224255f, 0.1731561f, -0.23442745f, -0.46553323f, 2.0883968f,
        -0.22669147f, -0.31230238f, 0.7236362f, 0.079336554f, -1.366416f, -0.3202499f, 0.052996613f, 0.6730117f,
        0.039270826f, 0.058817584f, -0.5692047f, 2.2248044f, 0.015116177f, 0.5893474f, -3.306337f, -0.14110678f,
        -1.3206055f, -2.5586264f, -0.35374454f, 0.25574055f, -0.6201479f, -0.20937008f, 0.16551764f, 0.15679038f,
        -0.24537009f, -1.4698856f, 1.0966539f, -0.2907098f, -0.4077145f, 0.59775937f, -0.08867557f, -0.30979484f,
        0.23031229f, 0.1214882f, -0.17203939f, -0.782941f, 4.1828866f, -0.032701563f, 2.5470536f, -1.6511515f,
        0.9157738f, 0.24016635f, -0.077856794f, -0.6097709f, -0.7634135f, -0.78484327f, 2.0156772f, 0.07366335f,
        -0.08953029f, -1.3311923f, -0.39760715f, 0.15724206f, 0.27794f, -0.24362402f, 0.24686919f, 1.5970134f,
        -0.10623382f, -0.24449255f, -0.5385837f, 0.7173974f, -0.19748825f, 0.7695385f, -0.1653384f, 0.053016767f,
        -1.8181001f, 0.5432528f, 0.19457573f, -1.0280197f, 0.30030802f, -0.039410956f, -0.007243045f, -2.0531192f,
        -0.08909905f, 0.75059676f, 1.4173895f, -0.004904645f, -0.5869381f, 0.257351f, 0.01149311f, -0.08954075f,
        -0.25930318f, -0.13302422f, 0.7156774f, 1.1484596f, -0.058279537f, 0.059386935f, 0.92677f, 0.012214404f,
        -0.022774322f, -1.030705f, 0.06203339f, -0.07082315f, 0.03135804f, -0.22450918f, -1.2373397f, -0.7140639f,
        -0.28161597f, 1.6236897f, -1.0576829f, 0.019823425f, 0.3550939f, -0.34966174f, 0.045597706f, -0.013250346f,
        -0.5303365f, -0.13289152f, -0.44144952f, 0.4623131f, -0.06717977f, -0.38985038f, -0.044662755f, 0.19267197f,
        -0.7664657f, -0.3209587f, 0.037583053f, -0.47197244f, -0.15855531f, 0.03770058f, 2.2344792f, 0.48094988f,
        -0.23595814f, -0.70038015f, -0.4287382f, -0.1770436f, 1.2726309f, 0.9836684f, 0.17158711f, -0.8537927f,
        -0.17022187f, -0.12185837f, -0.77454686f, 0.065991f, 0.03389649f, 0.65481746f, 1.3181808f, 0.059661128f,
        -0.7185001f, -0.7498829f, -0.087168925f, 0.25777936f, 0.46070343f, -0.26778615f, 0.85040516f, 1.0471424f,
        0.32155964f, 2.0973718f, -1.2083735f, 0.28999466f, -1.2054378f, -0.74995035f, -0.07931099f, -0.57719517f,
        1.111799f, -0.3445883f, 0.33702618f, 0.7810894f, -0.06773191f, 1.1858847f, 1.2580402f, -0.13832374f,
        -0.4816932f, 0.9080841f, -0.029759608f, -1.0545683f, -0.89201f, -0.15542342f, -0.661348f, -0.64104915f,
        2.843265f, 1.3438659f, 0.1406431f, -1.6412568f, 0.0052560214f, -2.1265378f, 1.2920004f, 0.7930061f,
        -0.66346294f, 0.48542634f, -0.28783756f, -0.40966848f, -0.06004677f, -0.5296852f, 1.47093f, 0.034733403f,
        -1.5911041f, 0.17005205f, -0.0485683f, -1.4983871f, -0.019522615f, 0.08345674f, -0.85158944f, 0.18517658f,
        0.18799305f, -1.0300614f, 0.3056479f, 0.34392238f, -1.1144038f, -0.09172642f, 0.025560923f, -1.5794204f,
        0.052865524f, 0.16669528f, -0.7883564f, 0.55334085f, 0.44651955f, -3.02722f, 0.378932f, 0.3199935f,
        -2.3304052f, 0.45696846f, -0.082353115f, 0.60625386f, 0.10233124f, 0.2813332f, -1.1341457f, 0.7796928f,
        0.1445001f, -0.9548336f, 0.7627108f, -0.29318127f, -0.45615065f, 0.43526638f, 0.05328195f, -0.6645819f,
        0.1974224f, 0.020331437f, -0.58811456f, 1.4768368f, -0.1252205f, 0.86930245f, 3.7304034f, 0.17209719f,
        -0.61979365f, 0.7143032f, -0.121578835f, -0.5836091f, 0.3298523f, 0.050222754f, -0.6860748f, -0.49167997f,
        0.057303388f, 0.020258244f, -1.5901157f, -0.3319923f, -0.105343424f, -0.7260103f, 0.14906773f, 0.23673172f,
        -0.48926923f, 0.108701326f, -0.55977595f, 0.4663002f, 0.15633726f, -0.19732173f, 4.5142803f, 0.37187052f,
        -0.07353279f, -0.6504076f, 0.14739864f, 0.31417567f, 0.14904736f, 0.09135574f, 0.5291169f, 0.5465281f,
        -0.12913097f, 0.73555195f, -0.09286428f, -0.077864215f, 0.4189463f, -0.30179432f, 0.07285332f, -0.6670183f,
        0.12950137f, 0.25104603f, -2.4062006f, 1.0562768f, 0.23032147f, -1.2973921f, 0.93322957f, -0.12659541f,
        1.4061983f, 0.3808284f, -0.31448144f, 0.54171884f, 0.29260617f, -0.014293881f, -1.8552642f, 1.676142f,
        0.14786695f, -0.4968205f, -0.13179496f, 0.2172162f, 0.89845f, 0.46968788f, 0.33893457f, 1.2017317f,
        -0.2074922f, 0.2432331f, 1.8307368f, 0.93791825f, 1.382967f, 0.040375814f, 2.7719858f, 2.6043067f,
        -0.7429288f, 1.8453279f, 0.37255466f, -0.017849686f, -0.03052795f, -2.599934f, -1.2582563f, 0.53391176f,
        -0.3867772f, 0.15447493f, 2.5809848f, -0.1265666f, -0.69834894f, -0.9286897f, 0.23413883f, 0.409927f,
        -0.51694953f, 0.15779898f, 1.0940647f, 0.25036848f, -0.108931296f, -0.32101837f, 0.8893446f, -0.014411494f,
        0.90149766f, -0.6947389f, 0.5147127f, 0.28690532f, -0.22972642f, -0.32129386f, -0.9351165f, -1.8410462f,
        -0.24502946f, -1.4077734f, 1.0355021f, -0.028789619f, -3.3049152f, -0.9867488f, 0.12899055f, -1.8122791f,
        -0.9288896f, -0.034035537f, 1.1463318f, 0.5051331f, -0.12668155f, -0.29175082f, -0.3259887f, 0.12402991f,
        0.36287877f, 0.6410652f, 0.12826884f, -0.5178932f, 1.1755308f, -0.06141493f, -0.5147597f, 1.0243446f,
        -0.32123384f, -0.35693848f, 0.8481097f, 0.043467175f, -1.6745415f, -1.2038652f, -0.023413312f, -0.75177497f,
        -1.2580718f, -0.11969263f, 0.21338426f, 0.44112f, -0.23613383f, 0.6374548f, 0.32264003f, -0.1339091f,
        0.24591124f, -0.37183765f, 0.16377528f, -0.92949075f, 0.26791996f, -0.18757755f, 0.8510605f, 0.77932674f,
        -0.29270202f, 3.935091f, 0.01882893f, 0.1230361f, 0.34657985f, 1.5744591f, 0.19942026f, 1.0322372f,
        1.7471755f, -0.28835857f, -0.9901254f, 0.68807423f, -0.46110138f, 1.0537128f, -0.58910084f, -0.038836263f,
        -0.33637035f, 0.16424479f, -0.2384023f, 1.443809f, 1.1763299f, -0.23566993f, 1.0237827f, 0.79199624f,
        0.5664089f, 0.8948935f, -0.6149306f, 0.72111064f, -0.85746616f, -0.9227803f, 0.2746724f, -0.54036754f,
        1.1688569f, -0.34007993f, 1.1869546f, 0.59562284f, -0.35892805f, 1.4585807f, -0.12536779f, -0.014836207f,
        0.25720593f, 0.23837756f, -0.17027082f, -0.45750242f, -0.5780421f, 0.4217334f, -0.31727153f, -0.952506f,
        2.6908789f, 0.19100097f, 1.7221068f, -1.714105f, -0.09550877f, -0.16877086f, 0.16490519f, 0.21606754f,
        0.13826801f, 0.2616986f, 4.9775815f, -0.30227208f, 1.1051757f, 2.2796462f, -4.857237f, 0.27073103f,
        -0.58657897f, 1.1503357f, -0.016486414f, -1.1477808f, 0.8288011f, 0.12739529f, -4.063309f, 0.68261236f,
        0.09905268f, -3.180828f, 1.312587f, -0.20186448f, -2.115876f, 1.7054873f, -0.14793517f, -2.389305f,
        2.403633f, 0.3387746f, 1.7378006f, -0.27336782f, 0.22996365f, 1.9384147f, 0.300185f, 0.061682913f,
        -0.40199783f, -0.37620005f, 0.08407816f, -0.072736405f, 2.8412545f, 0.03276325f, -2.1775017f, 1.0694757f,
        0.101084575f, -3.2082436f, 1.1204171f, -0.029094778f, -0.5263792f, 1.3678524f, 0.06506834f, -0.40645888f,
        -0.3125081f, 0.26419434f, -0.3713659f, 0.021262573f, 0.6176477f, 2.236645f, -2.547921f, -0.14995372f,
        -0.4792272f, 0.27891818f, 0.025464907f, -0.22326122f, 0.51539755f, 0.122102186f, -0.94350123f, -0.6423527f,
        0.13663559f, -2.463859f, -0.12744634f, 0.020500494f, 1.3494984f, -0.04550255f, 0.006015009f, -1.0754861f,
        -0.28123555f, 0.22924267f, 0.3493426f, -0.0849472f, -0.18892655f, 0.51291835f, -1.2328992f, -0.033424865f,
        -2.9633565f, -0.27637643f, -0.17164503f, -1.6003127f, 0.51345164f, 0.22910435f, -0.96176875f, 0.04645412f,
        0.35323334f, -0.39356196f, 0.7758378f, 0.06354195f, -1.6338258f, 0.7388362f, 0.015738685f, -1.979226f,
        0.1668621f, -0.021043997f, -0.7168755f, 0.22893709f, -0.22650865f, -0.04702861f, 2.495394f, -0.08239575f,
        -0.797625f, 2.8214161f, 0.2565245f, -1.8139137f, 0.621706f, 0.4182928f, 0.15199193f, 1.1313084f,
        0.44883212f, 0.5318365f, -0.52311796f, 0.32879847f, 0.2002538f, 0.031161053f, -0.24295136f, -0.8176398f,
        0.75367934f, -0.18250003f, 1.4262553f, 1.1957072f, -2.2822106f, 1.4906851f, -1.4453057f, 2.3251474f,
        -0.50633156f, 0.95927006f, 0.32379997f, -0.24015862f, -0.49165085f, -0.058225278f, -3.0288327f, 0.12589395f,
        -0.78041005f, 2.0663586f, 1.8350377f, 0.060864557f, 0.41364104f, 1.6416862f, -0.348735f, -0.16623211f,
        0.04188851f, -0.15633085f, 1.4328456f, -0.41131777f, 0.004576035f, 1.1923798f, 0.08703129f, -0.44081855f,
        0.13799226f, 0.5081675f, -0.4350414f, 1.7774693f, 0.2607942f, 0.20904131f, 0.6891654f, 1.0571473f,
        -0.22662406f, 1.8184179f, -1.1189916f, 0.0887586f, 0.23714966f, 0.0023628254f, 0.0019318704f, -0.2718964f,
        -1.6323377f, 0.017052066f, -1.1543365f, -2.5676024f, -0.068166584f, 0.5783266f, -0.38770306f, -0.06064158f,
        -0.8535965f, 0.5697226f, -0.0978928f, 0.13051455f, 0.10763086f, 0.3069833f, -0.6096194f, 0.3879696f,
        -0.35318455f, 0.9333756f, -1.156488f, -0.09782083f, 0.6983825f, 0.6131049f, 0.041476037f, 0.0035798636f,
        -0.12647189f, 0.23676832f, 0.6828263f, -1.9487672f, 0.13722542f, 1.0654685f, -1.2933432f, -0.01362998f,
        1.1060928f, 0.65758103f, -0.08038721f, 0.77864015f, -0.6141244f, 0.2965568f, -0.8638454f, -0.19342397f,
        -0.44221002f, 1.4494528f, -5.0592847f, 0.0077099707f, 0.97581863f, -1.1312461f, -0.13907821f, 1.29851f,
        -0.50915444f, -0.0008783086f, -0.28811568f, -2.4147804f, 0.18349707f, 2.587448f, -1.9259541f, 0.11535768f,
        0.9549677f, -0.7985881f, -0.002677426f, 0.0089295255f, 0.06374015f, 0.3682597f, -0.5395809f, 0.76097697f,
        -0.4590591f, 1.5523549f, -1.9062012f, 0.086905666f, 1.2913562f, 0.66427165f, -0.017323807f, 1.4546157f,
        -1.6835889f, 0.08138414f, -0.86063313f, -1.6379433f, 0.22020078f, -0.8836751f, -1.8522971f, 0.21447867f,
        0.3754298f, -0.6790025f, -0.083014354f, 2.7362294f, -0.8143012f, 0.2428504f, 1.6950563f, 0.6633576f,
        -2.7006705f, -0.84316146f, -1.4289823f, 1.417821f, 1.8199508f, -1.3598007f, -0.42607152f, -0.003782695f,
        -0.13776359f, -0.45615086f, -3.4709618f, 0.49098083f, 0.057343695f, 1.3414909f, -1.2332275f, 0.19085446f,
        -0.47583413f, -0.4311807f, 0.13647835f, 0.26322547f, 0.47846127f, 0.08686672f, -0.021401543f, -0.5071675f,
        -0.06278945f, 2.6685739f, -0.87412083f, 0.24120504f, 0.0060714683f, -0.3905638f, -0.32303542f, 0.8947665f,
        -0.12587817f, -0.07114771f, -0.78264105f, -0.17615336f, 0.22218725f, 0.57494f, -1.495049f, -0.16028818f,
        1.9635369f, -0.46142727f, 0.011376886f, -0.7013845f, -1.2534711f, 0.09354017f, 0.36910138f, -1.6098465f,
        0.06558502f, -0.9378551f, 1.0301327f, 0.09209841f, 0.43443862f, 0.8555764f, -0.004903851f, -0.30275434f,
        0.1323336f, 0.31802303f, 0.9313106f, 0.2457871f, 0.3129074f, -0.15366398f, -1.6789912f, 0.22629271f,
        -0.21858552f, -1.4128629f, -0.1259176f, -0.9152308f, 0.32896158f, -0.039448787f, 0.33089566f, 0.03532951f,
        0.10108274f, -0.6743298f, -0.5239238f, 0.03496611f, 0.3053008f, 1.7083173f, 0.02614911f, 0.061616246f,
        0.29200238f, 0.18593869f, 0.7173476f, -0.35084337f, 0.33801442f, -0.80607885f, -0.14114746f, 0.0327108f,
        -0.9879603f, 0.27309415f, 0.031059438f, -0.35378578f, 0.87501365f, 0.042257056f, 0.16578409f, 0.36965856f,
        0.045933682f, 0.073226504f, 0.1878914f, -0.032809153f, 0.5529128f, 1.0477139f, 0.18194264f, -0.46383113f,
        -0.29206306f, 0.42016003f, -0.9113097f, -1.3148706f, -0.0630007f, -0.27027708f, 0.06062497f, -0.39372137f,
        -0.35211688f, -0.38025513f, 0.082552f, 0.162869f, -0.49989077f, 0.070312075f, -0.6161799f, -1.4519659f,
        0.19609153f, 0.28680816f, 0.73905677f, 0.011330512f, 0.7866794f, -0.63200307f, -0.031188529f, 0.11836486f,
        0.22073175f, 0.20276153f, -0.24234489f, -0.56996244f, -2.8138082f, -1.0590937f, 3.6429198f, 2.577728f,
        -0.22669367f, -1.2084227f, -0.93865615f, 0.60736877f, -0.084808305f, 1.403626f, 2.5143209f, 0.22975029f,
        -0.44934013f, -2.7811203f, 5.48685f, -0.33376527f, 1.4089411f, 0.683972f, 0.008580878f, -1.0065733f,
        -0.4352766f, 0.30627155f, 1.991729f, -1.1149491f, 0.31914163f, 1.0844715f, -0.25035205f, 0.3982088f,
        -0.44335374f, -2.073564f, 0.3451313f, 0.9505462f, -1.906518f, -0.78396493f, -0.5468986f, 1.6575361f,
        0.220398f, -1.9902314f, 1.1385677f, 0.0061142445f, -0.40828142f, -1.671274f, 0.066412866f, -0.48088828f,
        -0.727638f, -0.043803595f, 0.9352524f, 0.96923524f, 0.053316496f, 0.24890679f, -0.5775134f, 0.105244435f,
        -1.2108414f, -1.9595387f, 0.007520199f, 0.10648444f, -1.2825925f, -0.47447258f, 2.0450432f, -0.738703f,
        0.14490458f, -0.2516629f, 3.1083403f, 0.15460172f, 0.5529749f, -2.5689442f, -0.10773085f, -1.4129285f,
        -2.6917276f, -0.19292562f, 1.3626853f, -0.59733266f, -0.33844802f, -0.46562135f, -1.3400203f, -0.11900151f,
        -0.60437983f, -0.8491264f, -0.20949079f, 0.90814155f, -1.9264302f, -0.3661652f, 0.35200915f, -1.4651042f,
        0.4447092f, -0.016227106f, 3.7189808f, -0.0069709676f, 2.0084717f, 0.040535353f, 0.083653264f, 0.6763694f,
        0.28709042f, -0.116045736f, 1.2918774f, -1.2025797f, -0.25721708f, -0.7961117f, 0.8624021f, 0.12341835f,
        0.29003194f, -0.23443992f, 0.19262071f, 1.2497786f, 1.9082284f, -0.112882555f, 1.1098863f, -0.5114057f,
        0.59731597f, -0.858477f, -1.4717255f, -0.04762736f, 1.0769099f, 0.4936952f, -0.14988935f, 0.11909827f,
        0.4186955f, -0.29854766f, 0.009144598f, -0.38762024f, -0.28093418f, -2.5206687f, 0.42655432f, -0.20902815f,
        0.6557732f, -0.36070657f, 0.048503853f, 0.765835f, -0.49965882f, -0.12699679f, 0.38820267f, -0.4677489f,
        2.6620858f, -1.5468521f, 4.3936167f, -1.5374998f, 0.13009506f, -0.54664814f, -0.38025177f, -0.18888046f,
        -0.14311793f, -0.06803749f, -0.012233967f, 0.10961881f, -0.5913794f, -1.7010878f, 0.4298503f, 0.004352186f,
        -2.514795f, -0.1368371f, 0.22133635f, -1.8741285f, 1.1715633f, 0.16870767f, 1.7173003f, 0.45476103f,
        0.07555088f, 1.4926895f, -0.5779862f, 0.05417011f, 1.7347131f, -0.004952782f, 0.4252381f, 0.8579519f,
        0.79720813f, -0.2652128f, -2.6270442f, -1.1221544f, -0.025455924f, -0.636126f, 0.63839996f, -0.18177146f,
        -0.07676079f, -1.2032142f, -0.3065759f, -1.2457565f, -0.3497135f, 0.056493748f, 0.658751f, 0.15588376f,
        -0.06570655f, -0.010778079f, 1.465984f, -0.16876681f, -1.4441735f, -0.5587122f, -0.032735586f, 0.5981868f,
        0.46047658f, 0.0049076094f, 0.36060622f, 0.70093006f, 0.16019985f, -2.1573899f, -1.0433517f, 0.33568776f,
        0.6357522f, 1.134668f, -0.0027863027f, -0.97164434f, 0.21946955f, -0.0053393748f, -0.5801167f, -0.5904087f,
        -0.009050083f, 0.7748871f, -0.2586243f, 0.12039707f, -1.2459353f, 0.13854878f, -0.044504233f, -0.59347165f,
        0.7258839f, 0.03769372f, 0.039574888f, -0.96281797f, 0.2182917f, -0.5031539f, -1.166123f, 0.18459798f,
        0.8278211f, 2.290086f, 0.11534674f, 0.09789953f, -0.23401344f, -0.35775727f, 1.1299969f, 0.6520545f,
        -0.3693663f, 1.4733044f, -0.31135622f, -0.10164823f, 0.79248124f, -0.33385485f, -0.06786897f, 0.770607f,
        1.0365934f, 0.26137894f, 1.5115683f, -0.53474635f, 0.47715607f, -1.5469612f, -0.015285969f, 0.7166713f,
        -1.799826f, -1.079733f, 0.37809533f, 1.3421195f, 0.63181174f, -0.52476037f, -0.15740149f, -1.0973302f,
        -0.25757813f, 0.039770044f, 0.25629246f, 0.0019766162f, 0.3714291f, 0.07068766f, 0.34593886f, -1.0292511f,
        -0.7464982f, 0.3299284f, -2.9902785f, 0.3282112f, 1.230323f, -0.0056300825f, 5.2465353f, 1.3392255f,
        -1.6664635f, 0.74107933f, 0.12448764f, -0.47619373f, -0.7013955f, 1.6704704f, 5.3992686f, -0.6760195f,
        -0.5513912f, -0.13995631f, 3.734688f, -0.07541448f, -0.41232005f, 0.29517728f, 0.063085705f, -0.099990994f,
        0.31241897f, 0.24656118f, 1.079986f, 0.586076f, 0.06478763f, 0.9522193f, -0.31648892f, 0.2861766f,
        -0.3381915f, 0.06175681f, -0.30884108f, -0.05329253f, 0.30824172f, 0.1354993f, -1.6495602f, 0.46486428f,
        -0.010024519f, -0.86016667f, -1.3149185f, 0.30345568f, 0.34806433f, -0.40048978f, -0.02425405f, -0.54557f,
        0.039943155f, 0.13233306f, -0.68268144f, -0.60830414f, 0.0038236645f, 0.3759787f, -0.13649781f, 0.040231127f,
        -0.13294005f, 0.41125426f, 0.02665949f, -0.53991264f, 0.30210152f, 0.33248278f, -0.4110418f, 0.030536477f,
        -0.123519175f, -0.6827549f, -2.4937947f, -0.036738217f, 0.59015965f, -0.5014091f, -0.06749659f, -0.3439256f,
        -0.8395112f, 0.10791249f, -0.6323903f, -0.7057874f, 0.062953986f, 0.55429995f, -0.05457621f, -0.09439943f,
        0.13396503f, 1.0127469f, -0.032580327f, 0.55029726f, -0.23950754f, 0.27113464f, 0.7875879f, 0.29671034f,
        0.0016476583f, 2.237114f, -6.0801697f, 0.18778533f, 1.0563014f, 1.045209f, -0.087732f, 0.7260427f,
        -1.1650428f, -0.1558967f, -0.40290195f, -1.0894634f, -0.09253352f, 1.3092251f, -1.3672805f, -0.1834956f,
        -0.18193585f, 0.07875282f, 0.15743506f, 0.68126637f, 0.05503099f, 0.47843322f, -1.2381389f, 2.1176634f,
        -0.246608f, 1.1634281f, -2.8100407f, -0.121924505f, 0.89080584f, 0.5849987f, -0.2662971f, 1.093508f,
        -1.8589375f, -0.029409958f, -1.1453519f, -1.2409234f, -0.09443446f, -0.2579191f, -0.42085978f, -0.04564382f,
        0.43482375f, -0.29383153f, -0.036356393f, 1.4660115f, -1.0549892f, 0.17545319f, 0.4142108f, 1.7777771f,
        -1.9380423f, -1.3812255f, 0.021143837f, 1.9238411f, 0.8469721f, 0.15001121f, 0.16724592f, 0.34275967f,
        -0.068582855f, -0.15182231f, -3.7511737f, 0.28781408f, 0.116766565f, 1.3319805f, -3.194578f, 0.14482252f,
        0.39115703f, 0.2809228f, -0.039340165f, -1.2342257f, 2.1503053f, -0.21069649f, -0.99473935f, -0.13904648f,
        -0.008246589f, -0.09971673f, 1.3142872f, -0.21860714f, 1.5604148f, -0.64574414f, 0.121179044f, 0.5209102f,
        0.86775464f, 0.25603515f, 2.404635f, -3.1182365f, -0.28260645f, 0.28253287f, 0.41137987f, -0.14223588f,
        0.039898913f, -0.26464596f, -0.13392776f, -0.09055529f, 0.6132996f, -0.001971599f, -0.12686352f, 0.40881816f,
        0.020547252f, 0.6398986f, 0.49698454f, -0.10808666f, 0.07699421f, -0.37819165f, 0.053728417f, 0.40893504f,
        -0.783093f, -0.19348118f, 0.36506367f, -0.9815056f, -0.019956581f, 0.3731193f, -0.4046489f, -0.1508834f,
        0.55694145f, -0.70123696f, 0.25022933f, 0.0883717f, -0.4576556f, -0.139432f, 0.85395f, 2.1612127f,
        -0.15165183f, -1.0984193f, 0.7354035f, 0.30585647f, 0.49205697f, -1.2549586f, 0.077549286f, -0.62518305f,
        1.2192574f, -0.14529435f, 0.9414445f, 1.2494977f, -0.07397715f, -1.8205856f, 0.9831537f, -0.16817522f,
        -0.07060281f, -0.85100394f, -0.14220075f, -1.3306365f, 0.46648377f, 0.051976815f, -0.85815936f, -0.17162235f,
        0.05627791f, -0.0025329015f, 0.044234745f, 0.012835887f, 0.35071146f, 0.87040544f, -0.23723966f, -0.6084696f,
        -0.86849517f, -0.30773446f, 0.7218088f, -0.007177737f, 0.06459705f, -0.9681452f, 0.9326663f, 0.16369483f,
        -1.3213943f, -1.3560255f, 0.3951424f, -0.82287526f, 1.0977094f, 0.35694408f, 1.8980216f, -0.4169581f,
        -0.019766973f, 0.60031885f, -0.45614552f, -0.16162015f, 0.19746278f, 0.25570756f, -0.3417512f, -2.061361f,
        -0.22884135f, 0.07534753f, -0.22043079f, -1.0992235f, -0.25698528f, 1.7014998f, -2.6768513f, 0.08298853f,
        -0.4318155f, -0.17191097f, 0.87986463f, 0.7099061f, 1.4620497f, 1.5636586f, 0.24514353f, -0.31865424f,
    )

    private val B1 = floatArrayOf(
        -1.061494f, -1.0094566f, 2.070127f, -2.4678621f, -2.7800534f, 2.9514296f, 4.2796655f, 1.3796526f,
        -0.6860271f, -2.1672745f, -2.9595537f, 1.6045802f, 0.4987074f, -2.6039143f, -1.8881645f, 0.63465154f,
        -1.5433642f, 3.9054701f, -2.5823116f, 0.29905304f, -1.5896838f, -0.5615003f, -0.2201525f, -0.8651135f,
    )

    private val W2 = floatArrayOf(
        0.46759772f, -0.48534927f, 0.39553273f, -0.97561735f, -0.5307824f, 0.39997545f, -0.1525195f, 0.14621511f,
        -0.57039446f, -0.28363362f, 0.47141817f, -0.54852915f, -0.66933584f, -0.2526629f, -0.7871858f, 0.14555886f,
        -0.6154458f, -0.2577451f, 0.9805201f, 0.48941034f, 0.18023537f, 0.3515361f, 0.606861f, -0.9626395f,
        -0.073667064f, 0.5467157f, 0.04269491f, 0.58197063f, 0.68393505f, -0.6654243f, -0.03207143f, -0.9720472f,
        -0.32421175f, -0.7687205f, -0.22314842f, 0.46876898f, -0.24699324f, 0.6670176f, 0.35760742f, 0.294281f,
        0.46064845f, -0.50514835f, -0.047639012f, -0.48332244f, 0.45520452f, -0.17244504f, -0.19614856f, -0.26763198f,
        -0.85899436f, -0.3550171f, -0.16273004f, 0.019710772f, 0.565547f, -0.058576755f, -0.59056157f, 0.35771605f,
        0.28769863f, 0.10672795f, 0.86853224f, -0.27099285f, 1.1187568f, 0.015280266f, 0.5915624f, -0.29310426f,
        0.5434342f, -0.26634294f, -0.27577063f, -0.19752248f, -0.29756638f, 0.5802563f, -0.2992978f, 0.80881107f,
        0.24293523f, 0.49661556f, -0.4142496f, 0.288546f, -0.14818782f, 0.055052083f, 0.6119031f, -0.26716733f,
        0.83511f, 0.74191207f, -0.6194101f, 0.50153786f, 0.008033779f, -0.34322363f, 0.14335763f, -0.26861596f,
        -0.57080877f, 0.5889712f, 0.12619062f, -0.058582287f, -0.79308814f, -0.77210784f, -0.30067113f, 0.55750537f,
    )

    private val B2 = floatArrayOf(
        0.52135164f, -0.30654627f, -0.38156927f, -0.39659032f,
    )

    private val HIST_EDGE = intArrayOf(0, 12000, 24000, 36000, 48000, 64000, 96000, 160000)

}
