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
        1.2566946f, -0.42407185f, 1.3403355f, -0.045086402f, 1.0400597f, -0.014087379f, -0.3840985f, -0.15541665f,
        -0.69504166f, -0.46290222f, 0.17364629f, -0.9481434f, -0.35140106f, -1.5092771f, -1.1677178f, -0.31422433f,
        -0.4097394f, -0.55832285f, -0.7799917f, 0.87340003f, 0.4962084f, -0.052590422f, 1.6625739f, 1.367667f,
        0.7417709f, 0.08096365f, -0.4125576f, -0.050421983f, 0.9487846f, 0.3817758f, 0.2978969f, -0.2619685f,
        0.25652155f, 0.1491637f, -0.376604f, -1.2811369f, 0.13597935f, 0.27527508f, -0.7362333f, 0.050669987f,
        0.06469748f, 1.5027645f, 0.10040631f, 0.62948394f, 0.3629111f, 0.22038543f, -0.45873663f, -1.0775799f,
        0.5047738f, 0.057918712f, -1.3493496f, 0.011218711f, -1.0617957f, -1.0783337f, 0.013685311f, 0.34487724f,
        1.0096972f, 0.028381214f, -0.745311f, 0.044944484f, 0.24943289f, -0.10052125f, 0.24394283f, -0.18717387f,
        0.17479667f, 0.012955943f, -0.065530024f, 0.28713816f, -0.33558637f, -0.20652097f, 0.4531706f, 0.7493083f,
        0.73763335f, -1.7941158f, -0.795963f, 0.066759594f, -1.3273704f, -2.0825686f, 0.10038825f, -0.34887522f,
        -0.5072286f, 0.18996264f, 0.9785123f, 0.32582852f, 0.32510632f, -0.12871462f, -0.68701833f, 0.124664046f,
        -0.5535942f, 0.7299418f, 0.179391f, -0.80805117f, -0.45776367f, 0.015766414f, -0.55465806f, -0.48449907f,
        -0.5995906f, 1.6783942f, -0.40694577f, -0.7367346f, 1.2951376f, 1.5341052f, -0.5095676f, 1.1736883f,
        -1.7162123f, 0.06117138f, -0.75382507f, -1.378315f, 0.04641079f, -1.1069175f, -1.467508f, -0.08142788f,
        0.6929277f, -1.4568393f, -0.52013916f, 1.7440364f, 0.46911633f, -0.30425775f, 2.8384814f, 0.62270665f,
        -1.2807995f, 0.4468831f, -0.75727177f, 0.81023526f, 2.061984f, -0.54076964f, -0.25411984f, -0.58343905f,
        -0.054593064f, -0.46043518f, -3.753587f, -0.16416065f, 0.59335697f, 0.6646248f, -0.26039472f, 0.20823744f,
        0.49470472f, -0.98606527f, 0.015527227f, -0.35967532f, -0.73065686f, 0.0020734342f, 0.361242f, 0.16089396f,
        0.046334818f, -0.72507185f, 0.2563631f, -0.121195786f, -2.3341427f, 0.27842507f, 0.14165096f, 0.19178763f,
        -0.010047575f, 0.10480893f, 1.5941396f, 0.8837311f, -0.18813027f, 1.4486158f, 1.4609448f, 0.033801634f,
        0.26901764f, -0.24676916f, -0.100706406f, -0.4698992f, -0.18419297f, -0.07494086f, -0.18431151f, -1.1692536f,
        0.122375734f, -0.2638155f, -0.4271504f, 0.10199935f, -0.9603928f, 0.33544683f, 0.28551424f, -0.18793519f,
        0.8671703f, 0.102841265f, 0.22928408f, -0.44203207f, 0.16142009f, 1.040183f, 3.0302708f, 0.0007392758f,
        -0.7891326f, 0.42778662f, 0.06103238f, 0.59003407f, 0.50017834f, -0.009689523f, -1.2400414f, -1.6640912f,
        -0.069493316f, -2.2568314f, -1.0022408f, 0.019284582f, 0.67800426f, 0.05007852f, 0.03337279f, 1.0057511f,
        -1.1307853f, 0.11790253f, 0.58628124f, 1.2530314f, -0.44561324f, 1.6677251f, 0.3177072f, -0.20288008f,
        0.28737736f, -2.4845302f, -0.097103134f, 0.4275322f, 0.5504287f, 0.18097238f, -0.62340945f, 0.013828201f,
        0.004873579f, 0.9505329f, 1.0038393f, 0.14055137f, 0.97674316f, 0.59479696f, 0.02597687f, -0.095443f,
        0.33413616f, -0.2695658f, 1.1461383f, 0.2650748f, -0.31959406f, 0.0423573f, -2.4600012f, -0.6655698f,
        -0.34980682f, 1.656316f, -0.3342037f, -1.0820378f, -0.27912802f, 0.20410144f, 0.9631752f, -0.43158227f,
        0.2583177f, -0.114146866f, -1.9025546f, -0.22078268f, -0.31277844f, 1.9373143f, -0.18895876f, 0.38801712f,
        1.5414504f, -0.21572782f, 1.5887156f, -0.7375863f, 1.9421515f, 2.2161784f, -3.4059632f, -0.71478623f,
        1.563607f, 0.49121153f, 0.56629235f, 0.87985146f, -1.0550363f, -0.26589283f, -0.80534875f, 0.01868404f,
        -0.094960846f, 0.56262493f, 0.2130437f, -0.17154488f, -1.1284475f, -0.52732116f, -0.28896147f, -1.6144291f,
        0.09496434f, 0.32266068f, 0.13538003f, -0.759121f, -0.022753064f, 1.7600735f, -0.43293062f, 0.11989465f,
        1.117062f, -0.42964402f, -0.099262714f, -1.028918f, 0.64387494f, 0.022965185f, -1.1797714f, 1.2842718f,
        0.4041138f, 1.1144465f, 0.41440487f, 0.19860347f, 0.09357095f, -0.45059285f, 0.040734325f, -0.25730494f,
        0.3013609f, 0.110662185f, -0.54862696f, -0.6658176f, 0.101246044f, -0.4779794f, 0.3362151f, 0.11841061f,
        -0.51174873f, 1.0142659f, 0.011289946f, 0.813674f, 0.11428201f, 0.048705034f, 0.2518768f, -0.17150337f,
        0.053318862f, -0.76135635f, -0.012724754f, 0.042308718f, -0.5548446f, -0.5886698f, -0.12569135f, -0.7925004f,
        -0.630518f, -0.07423463f, 1.1544533f, -0.27667663f, 0.11826659f, -0.27830487f, -0.1663983f, -0.16863938f,
        -0.107760176f, -0.4799655f, -0.19973096f, 0.17290735f, -1.042166f, 0.041554697f, -0.10557209f, -0.8216145f,
        0.3653436f, -0.6178058f, 0.048778053f, 0.11837068f, 0.016324855f, 0.15882644f, 0.10114353f, 0.6540322f,
        0.14325467f, 0.0039476f, -0.38838318f, -1.4570146f, 0.048575632f, 0.8780456f, -1.4878101f, -0.08624601f,
        0.84314233f, 0.17714429f, 0.13630448f, -0.03430478f, 0.40425646f, 0.22579663f, 0.57809997f, -0.91676897f,
        -0.33330637f, 0.48021182f, 2.4964747f, -0.07418444f, 0.9303941f, 1.1511375f, -0.1497861f, 0.7963042f,
        0.14797802f, 0.111240305f, -0.7016714f, -1.2138325f, 0.0782769f, -0.14199695f, 0.16178124f, 0.28118026f,
        -0.065909356f, -0.10873042f, 0.24331431f, 1.0336475f, -0.16234416f, 0.08271991f, 0.05257686f, 1.6964645f,
        -1.935751f, -0.86003584f, 3.1427345f, 2.1162238f, -0.9172851f, -0.29907468f, 0.0059925066f, 0.06573961f,
        0.011688079f, -0.20223717f, 1.0864763f, 0.45373684f, -0.07835793f, -1.5305656f, 0.6447664f, 0.08302784f,
        -0.4824082f, -1.2058761f, 0.23291889f, -0.79867166f, 0.505745f, -0.06008732f, 0.28840062f, 0.39273396f,
        0.13719709f, -1.0024873f, 0.006863237f, 0.06428385f, -0.107830815f, 0.23836346f, 0.3422984f, -0.57027966f,
        -0.37614605f, -0.09202836f, -0.08901247f, -1.2031918f, -0.23933488f, 0.44837236f, -0.08559664f, -0.08568497f,
        0.8856842f, 0.37358576f, -0.026015308f, 0.1684507f, -0.21910354f, 0.03690046f, 0.52523f, -0.121381775f,
        -0.15881343f, -1.3728561f, -0.052114137f, -0.076779954f, -0.273545f, -0.22751908f, -0.036842655f, -0.13425867f,
        0.09090552f, -0.043072436f, 0.22881155f, 1.0490841f, -0.16749784f, 2.0052934f, 1.996195f, -0.00012432788f,
        0.20689763f, -0.4083338f, 0.20315622f, -0.041901182f, -2.2624478f, -0.018191665f, -0.7089951f, 0.5342284f,
        0.07515052f, -0.15220979f, 0.19947165f, 0.010741328f, -0.9112457f, 0.40079156f, 0.16127591f, 1.2222977f,
        0.113080256f, -0.092218556f, 0.54906476f, 0.5620143f, -0.18364653f, 0.2271019f, -0.41703945f, -0.061673827f,
        -0.80871654f, -0.13165706f, 0.007165669f, 0.40690014f, 0.27923682f, -0.03571228f, -0.16566151f, 0.60615075f,
        -0.2266975f, -0.45308456f, 0.73847806f, -0.00485236f, 1.3251338f, 0.10252352f, 0.1094177f, -0.0013047645f,
        -0.11728624f, -0.23724604f, 0.9579314f, 1.1495355f, -0.0027746886f, 0.35478824f, -2.0096753f, 0.09232389f,
        -1.6390756f, -0.1968051f, -0.07901372f, -0.7448481f, -0.0728589f, -0.08160014f, 1.5662054f, 1.1458611f,
        -0.16241567f, 0.6484172f, 0.6465162f, 0.014938005f, 0.52864224f, 0.41764334f, -0.21909598f, -0.18913542f,
        0.16491936f, -0.08218082f, 0.3565877f, -1.5432829f, 3.2718241f, 1.4895154f, -2.3687148f, -1.123989f,
        1.2091408f, 1.5577735f, -4.7184467f, 1.2826669f, 0.97522444f, -0.72005314f, -0.13118939f, -0.62572724f,
        -0.6799468f, -0.6335449f, -1.0146029f, -0.03562685f, -0.73542565f, 0.37267157f, 0.29235563f, -1.2423444f,
        0.37921777f, -0.046653815f, 0.9151302f, 0.44226605f, -0.012708302f, -0.5933074f, 0.1589977f, -0.15358473f,
        -0.06962555f, 0.2675195f, 0.4937402f, -0.15600842f, 1.1647809f, -0.25528428f, -0.75117195f, -1.5662634f,
        0.14675476f, -0.0028299126f, 2.7991767f, -0.05377489f, -0.39279804f, -0.526052f, -0.061928257f, 0.66051435f,
        0.47261173f, 0.019559419f, 0.45029095f, -0.22575393f, 0.17948835f, 1.6708465f, -0.6551788f, -0.0040934077f,
        0.41547102f, -0.23497824f, 0.0042023556f, -0.4088965f, -0.90232503f, -0.14901684f, 0.071533814f, 0.12182533f,
        -0.5054363f, 0.3268276f, 0.0032653753f, -0.14257608f, 0.4538156f, -0.11862768f, 0.13172144f, -0.9310961f,
        -1.1097027f, -0.07261057f, 0.05783822f, -0.047650073f, -0.20794481f, -0.7502495f, -0.9032519f, 0.2226692f,
        0.16691321f, 0.14444382f, -0.056959525f, -0.3048119f, 1.2276118f, -0.09940232f, 1.5481081f, 0.070348f,
        -0.1732896f, 0.39011088f, 1.1048539f, 0.018447883f, -0.57738984f, 1.1466914f, -0.16428444f, 0.074610375f,
        0.3891108f, -0.27436656f, -0.29822138f, 2.0417426f, -0.3120715f, -0.4141676f, 0.021984898f, -0.31015244f,
        1.3702728f, -0.14468728f, -0.14800407f, 0.09315561f, 0.39827546f, -0.26740858f, 0.0763986f, 0.76501703f,
        0.28240994f, -0.4917464f, -1.1134348f, 0.3966618f, -1.1204387f, -0.07872154f, 0.25866368f, -0.85011536f,
        1.6166232f, -0.34586474f, 0.8457308f, -0.3978656f, -0.049809217f, 1.0880299f, 0.5035548f, -0.20556872f,
        -0.23468995f, 0.33745506f, -0.022860246f, -0.47940996f, -0.21492186f, 0.24024858f, -1.3859401f, -0.21209747f,
        2.039625f, 1.1444066f, 2.6230662f, 0.060666814f, 1.3829523f, -0.9598747f, 0.064581014f, 0.25028083f,
        0.7968705f, 0.32493594f, 1.1992302f, -0.12824155f, 0.9634569f, 1.7362019f, -2.4169545f, -0.14882939f,
        0.14558215f, 1.4636371f, -0.3940573f, -1.3261068f, 2.890166f, -0.03891875f, -2.1232376f, 1.6482799f,
        0.3005003f, -2.554224f, 2.0992217f, -0.29175672f, -0.034518357f, 1.5411452f, -0.4836457f, 1.1370795f,
        2.3370345f, 0.079842694f, 0.4650088f, -0.91222465f, -0.43402293f, 0.5813782f, -0.957608f, -0.19761576f,
        2.0931444f, 0.68639517f, -0.067184314f, 0.2945424f, 0.8524094f, 0.05719182f, -1.230204f, 0.107826866f,
        0.14605127f, -1.1729689f, 1.3503051f, 0.105461314f, 0.5566302f, 0.1126484f, -0.08860299f, 1.7484175f,
        1.1180604f, 0.07070573f, -0.4591286f, -0.5199114f, 0.16913565f, -0.94589037f, -3.9245894f, 0.071288444f,
        0.9300622f, 0.9809746f, -0.022241892f, 0.51498353f, 1.1302255f, 0.20182836f, 0.01746672f, -1.206857f,
        0.13713782f, 0.28042114f, -0.24128741f, -0.066875085f, -0.80491096f, 0.2838555f, -0.16278815f, -0.39459318f,
        1.5385017f, 0.14743778f, -0.15636936f, -1.3719208f, 0.25647032f, -1.0324681f, -1.9288875f, -0.027018875f,
        -1.2427658f, -0.29044715f, -0.11306002f, -0.9842275f, -0.03772823f, 0.43635237f, 0.12823087f, -1.0180701f,
        0.3436626f, 0.74675065f, -1.0469601f, -0.34444195f, -0.5195313f, -0.19742756f, -0.29784104f, -0.014765891f,
        -1.203154f, 0.04160024f, -0.27144745f, -2.1496282f, -0.11199382f, -4.231656f, 3.7483747f, 0.06369462f,
        0.041384947f, -1.457946f, 0.062234156f, 0.23540449f, 0.23436642f, 0.224197f, -0.069846734f, -1.066237f,
        0.25079152f, 1.8049599f, -1.7183928f, -0.039444197f, -0.7201194f, -1.2495888f, 0.21523346f, -0.85814846f,
        0.22913897f, -0.11634305f, -1.0539502f, 0.99632597f, -3.935589f, 0.24411671f, -2.3999305f, 2.1049762f,
        -1.1849989f, -1.5542524f, 0.42591068f, 0.093346894f, 0.33870277f, -0.081774004f, -0.77754563f, -0.20574118f,
        1.1910478f, 3.638515f, -1.0625105f, 0.3831852f, -1.1968601f, -0.5037274f, 0.28189933f, -0.5519344f,
        -0.20526944f, 0.028968332f, -2.0762599f, 0.29743865f, 0.44556436f, -1.3834491f, -0.035749827f, 0.21637756f,
        -0.9689044f, -0.25712222f, 0.14422114f, -1.1867068f, -0.23199426f, 0.5042107f, 0.90424186f, 1.8826917f,
        0.46906704f, 1.70496f, 0.37348315f, 0.21929799f, -0.9373466f, 0.3278854f, 0.14294602f, 0.48994496f,
        1.3440257f, 0.23329915f, -1.1593131f, -0.50739235f, 0.06846155f, -0.5391398f, 0.45786574f, 0.12985896f,
        0.1599214f, 0.41132677f, 0.12509371f, 1.0142858f, -0.8080832f, 0.10370444f, -0.6568129f, 0.71653044f,
        0.28961837f, 2.2949865f, 0.27712157f, 0.11239034f, -1.4592803f, -0.021311259f, -0.049891163f, -1.1181842f,
        0.47501722f, 0.2652234f, -0.6639773f, -0.76761144f, 0.24698052f, -1.5432936f, -0.22131363f, 0.22448196f,
        1.3107045f, 0.08698745f, -0.14699817f, 1.4248965f, -0.87163067f, -0.1708521f, -0.564321f, 1.6718707f,
        0.321113f, -1.4775946f, 1.0436705f, -0.1736899f, -1.794411f, -1.9431255f, 0.17847672f, -2.126622f,
        0.6504454f, 0.14870398f, -2.1282723f, 1.090417f, 0.31680554f, -0.8373935f, -0.4105884f, -0.037612226f,
        -0.11147886f, -0.4862713f, 0.019901436f, -0.8113851f, -0.587765f, -0.099905424f, 0.5700033f, 0.48297778f,
        -0.42832816f, 1.8343287f, -2.0010862f, -0.7319644f, 0.4868736f, 1.1122189f, -0.37574035f, -1.1240418f,
        0.03529997f, 0.38516337f, -0.6964106f, 0.39146882f, 0.49354294f, -1.006057f, 0.3184267f, 0.31712192f,
        -1.7003976f, 0.86375725f, -0.466198f, -0.5997042f, 1.6926798f, -0.40093395f, 4.6631303f, -0.54772913f,
        -0.43176523f, 0.41746005f, -3.999864f, -1.1233268f, 2.2291167f, 0.60860425f, 0.2717465f, -0.17675096f,
        -0.5454588f, -2.8478506f, -1.9314284f, 0.3869547f, 0.10755347f, 1.2461742f, -1.1902055f, -0.19438703f,
        -1.9515191f, 0.022578482f, -0.49946502f, -0.19080734f, 1.0464557f, -0.114050716f, 0.6717234f, -0.2087848f,
        -0.009347087f, -1.2870033f, 0.054032855f, -0.7075759f, 1.7806144f, 0.52212006f, -0.6994938f, 1.2232027f,
        0.9353795f, -0.25216872f, 0.19855045f, -2.338196f, -0.2973788f, -0.8089101f, -1.5634716f, -0.2755457f,
        0.24125805f, -1.5571854f, -0.17840217f, 0.9817341f, -0.09659254f, 0.088598885f, 0.14631154f, 0.023135493f,
        -0.07244274f, 1.12866f, -0.6732341f, -0.16764611f, 1.5020223f, 0.23862825f, -0.2701141f, 0.67735475f,
        0.3642752f, -0.13398534f, 1.0796049f, 0.3958119f, -0.03991912f, -0.912231f, -1.6732054f, -0.16496591f,
        1.5624915f, -0.5706868f, -0.005722131f, 1.4094164f, -0.1021097f, -0.10693633f, 0.41116863f, 0.25978664f,
        -0.07520212f, 1.941622f, -0.2294462f, -0.018701801f, 0.23974074f, -0.06525818f, 0.10170984f, -1.0755537f,
        0.27786362f, -0.036729537f, -0.26738983f, -0.9797099f, -0.34707743f, 3.401185f, -4.4449453f, -0.28413558f,
        0.8715098f, 0.7684142f, -0.11586291f, -0.25340375f, 0.13934918f, -0.05189292f, 1.0298324f, -2.112059f,
        0.094614826f, 2.0674574f, -0.44042563f, -0.15832834f, -0.09274967f, -0.8014309f, -0.2503207f, -0.61076754f,
        0.35851112f, -0.30238545f, 2.4485803f, -0.7768668f, 0.28095996f, -3.0729265f, 2.852858f, 0.29772046f,
        -0.6088254f, -1.7538282f, 0.45624238f, 1.1881185f, 1.3666353f, 0.042659305f, -0.6563352f, -0.66156465f,
        0.2720739f, -0.21329416f, -0.18118103f, 0.12447483f, 0.5546379f, -2.201233f, 0.41889828f, 0.1284936f,
        -0.53886586f, 0.075943336f, -3.7837658f, 0.49768996f, -1.8706077f, 0.06975702f, 0.8023546f, 0.9380445f,
        -0.2687235f, -0.49521452f, -0.05289539f, 0.35282552f, 1.103987f, 3.8569622f, 3.9639158f, -0.5463772f,
        0.5357007f, 0.778116f, -2.0387065f, 0.05087196f, -0.19909698f, 0.35221368f, -0.07211561f, 0.6822014f,
        -0.38706067f, -0.33429262f, -0.633065f, 0.19544806f, -0.36818996f, -2.7704535f, 0.4878897f, -0.20480911f,
        -0.16634871f, 0.24358875f, -0.46384627f, 0.6279929f, 0.7124091f, 0.0719892f, 1.6715627f, -0.51032925f,
        0.117383674f, 0.23680356f, -1.2749625f, -0.16464901f, 2.0078375f, 0.9514598f, -0.13931246f, 0.14686328f,
        1.6854444f, -0.11050551f, 0.28891325f, -1.0351431f, -0.062092207f, -0.75587267f, -0.3115873f, 0.033166643f,
        0.85716754f, 0.6428575f, -0.079471335f, 1.764157f, 0.5935106f, 0.035095952f, 0.34201348f, -0.45639426f,
        -0.077046245f, 0.24417758f, -1.0572541f, -0.12302052f, -1.4330417f, 1.8414301f, 0.09283806f, 1.0961555f,
        2.0887213f, 0.1946972f, -0.91227114f, 0.6877033f, 0.1226251f, -1.7365938f, 0.23804034f, -0.03313882f,
        0.82279754f, 0.9987192f, 0.036497f, 0.28163752f, 0.31692457f, 0.023982909f, -1.0203106f, 0.8728634f,
        -0.2747205f, 1.1955032f, -0.34908924f, -0.16348812f, -0.692142f, -1.9039829f, -0.08528238f, -0.641328f,
        -0.0064606103f, 0.17723477f, -0.79732585f, -0.75868523f, 0.32473525f, -0.6407777f, 0.019719835f, 0.006437474f,
        -1.6125767f, 0.4785346f, -0.010645114f, 0.10306131f, -0.8737642f, -0.17937343f, 0.46176466f, 0.09723401f,
        -0.18399581f, -0.55500835f, 0.9818904f, 0.100050956f, 0.7685328f, 0.5517246f, 0.16762696f, -0.06130363f,
        -0.23511778f, 0.33044577f, 0.3522283f, 1.2771509f, -0.0045166723f, 0.75556976f, -1.2017677f, 0.18420541f,
        -1.0476065f, 0.14134924f, -0.19924173f, 1.2188253f, -1.0365738f, -0.052187048f, 0.891178f, 0.14815019f,
        -2.342081f, 1.430623f, -4.7564692f, -0.14920035f, -0.3301853f, 0.42863417f, 0.53599524f, 0.7115266f,
        0.7953015f, 1.031308f, -1.3860538f, -0.07150409f, 0.98490846f, 2.0659919f, -3.6215413f, 0.008105562f,
        -0.97730315f, 0.48177502f, -0.40206262f, -0.18184184f, 1.2133994f, -0.29297385f, -1.5931592f, 0.88557875f,
        -0.3799882f, -2.7158897f, 1.0698135f, -0.2590037f, -1.1542561f, 1.2699431f, -0.47621715f, -1.1010962f,
        0.8851325f, 0.21217468f, 2.1613789f, -3.0907488f, 0.09696738f, 1.5611211f, -2.6156008f, -0.16929746f,
        0.8978499f, 0.7188247f, -0.017029805f, -0.31174245f, 1.0103505f, -0.110598795f, 0.13770977f, 0.34981233f,
        -0.23198695f, -0.06726194f, 0.22674969f, 0.010201618f, 0.059921328f, 0.37173527f, -0.27097237f, 2.5276504f,
        0.122457005f, 0.102072634f, -0.22544198f, -1.0627481f, 0.12995332f, 1.8509141f, -1.6091254f, -0.004471296f,
        1.3807703f, 1.0181063f, -0.08058761f, 1.3815781f, 0.6120411f, 0.15825425f, 1.0507798f, -0.6267707f,
        0.0055318177f, 0.26512992f, 0.9130932f, -0.013870817f, 0.5149064f, -0.01216719f, 0.005400841f, 0.61161125f,
        0.1809886f, -0.15036774f, 1.1361189f, -0.5400731f, -0.12569632f, -1.7545447f, -0.31003755f, -0.24207798f,
        -0.9441268f, -1.501365f, -0.25618172f, -0.7239249f, -0.06095757f, -0.049077705f, 0.57790035f, -1.3550112f,
        0.2343077f, 0.23209018f, -0.382512f, -0.12315251f, -0.2472158f, -0.57127565f, 0.004977388f, -0.74946064f,
        -1.4117888f, -0.09280835f, 2.3491552f, -3.096315f, -0.6376573f, 0.4388164f, 1.7921041f, 0.024843361f,
        1.867877f, -1.4188579f, -0.017032774f, 0.9849541f, -2.2025902f, 0.2274418f, -0.008376815f, -0.51754606f,
        0.29908517f, 0.8332185f, 0.16038643f, 0.028003197f, 0.68937457f, -1.0127592f, -0.08387456f, -0.7805209f,
        -0.6701078f, -0.26214343f, -0.59508765f, 0.70309275f, -2.9010687f, 0.19934382f, -3.5161808f, 1.2023394f,
        -0.81536186f, -0.15657234f, 0.78202987f, 1.0238333f, 1.4061803f, 1.0849961f, -2.2423828f, -0.33892456f,
        -0.927205f, -0.528685f, -1.0554504f, -0.29340717f, -1.3035764f, 1.5915238f, 0.08547755f, -0.31346297f,
        1.3781836f, -0.009157019f, 0.7933684f, -0.32605404f, -0.05186983f, 1.021472f, -0.4923969f, -0.1141397f,
        1.054661f, 0.65117407f, -0.06087987f, 1.4131731f, 0.51097655f, -0.2543302f, -0.86589205f, -2.4892793f,
        -0.03233813f, 0.10086627f, -2.0919015f, -0.067314796f, 0.960874f, -0.9529033f, -0.077239625f, -0.56741905f,
        0.35037786f, -0.22244382f, 1.145099f, 0.44576496f, -0.06329385f, 0.61735445f, 0.9546487f, -0.031633027f,
        -0.0038436668f, 0.1113571f, -0.047369782f, 0.5361379f, 0.37293914f, -0.044301108f, 0.69192743f, 1.2588918f,
        -0.22331525f, -1.31413f, -0.34874946f, 0.1367709f, 0.136846f, 1.0446864f, 0.008788865f, -0.86843175f,
        0.75064296f, -0.19514333f, 0.6783651f, -0.042054776f, -0.12848182f, 1.3911963f, -0.2679282f, -0.051932067f,
        -0.18457192f, -0.3578637f, -0.02061862f, -0.3743916f, 0.47493693f, 0.026753692f, -1.2592938f, -1.0534425f,
        0.38494214f, -0.24307f, -0.4609681f, 0.33136338f, 1.498079f, 1.6537544f, -0.06657725f, 0.7675917f,
        0.6960299f, -0.0663928f, -0.03963893f, -0.64235824f, 0.009658056f, 0.68851966f, -0.16349925f, -0.23722248f,
        0.5556912f, -0.34093785f, -0.077523366f, -0.50020593f, 0.78161716f, 0.18337336f, -0.239526f, -0.8892464f,
        0.7940063f, -2.9633236f, 1.79086f, 0.8010349f, -0.5794878f, -2.042875f, 0.6405243f, 0.1303408f,
        0.29162818f, -0.022890113f, -0.75579554f, -2.6147969f, -0.4481257f, -0.46898806f, -0.26458338f, 0.11376362f,
        0.22964291f, 1.0585752f, 0.74758095f, -0.8712385f, -1.4376714f, 0.30318034f, -2.7164679f, 0.3645104f,
        -0.6791471f, -1.0781928f, 4.286921f, 1.9211999f, -1.3126363f, 0.4632724f, 0.21906543f, 0.15972075f,
        0.17035939f, 2.932156f, 0.13995685f, 0.199794f, 0.5696814f, 2.4256105f, -0.6145882f, 0.20487998f,
        0.37868246f, 0.26019588f, -0.0056766896f, 0.049420327f, 0.12062974f, -0.07309114f, -0.59319043f, 0.005480604f,
        -0.17657776f, -0.1537054f, -0.76042086f, 0.3115705f, -1.3271422f, -0.112549536f, -0.032020807f, -1.6228617f,
        -2.017365f, 0.202911f, 2.268493f, 0.7974674f, 0.45195723f, 0.4430541f, 3.0020099f, -0.18552446f,
        -0.70601267f, 1.3000869f, 0.03602637f, 0.36518633f, -0.11594208f, 0.23123324f, -0.96430355f, -0.8814324f,
        0.07156167f, -1.3124553f, -0.21922967f, 0.1835912f, -1.0974522f, 0.36136714f, -0.0155063905f, 0.07017619f,
        0.40813196f, 0.05813997f, -0.3452959f, -0.011831463f, 0.13901378f, 1.8450239f, 2.1821237f, -0.070869274f,
        -0.5639237f, -0.8317896f, -0.03662135f, 1.1368328f, -1.6054845f, -0.085543804f, -0.7574243f, 0.25310782f,
        0.18231024f, -0.3901068f, -0.43860683f, -0.0029666706f, 1.5190989f, -0.13746405f, -0.20198727f, 0.6755951f,
        -0.63398594f, 0.040541504f, -0.66520905f, 1.8089144f, -0.4837046f, 0.9484725f, 2.3805757f, -0.18519571f,
        -1.311649f, -2.0488772f, 0.04302122f, -0.3908535f, 0.09036471f, 0.06281421f, -1.5679021f, 0.31210232f,
        0.0058922353f, -0.87435913f, 0.29937714f, -0.19680832f, 0.0011205955f, -0.3704923f, 0.30635282f, -0.52926385f,
        -0.3538304f, -0.0012378878f, 2.5078278f, 0.13357906f, -0.7010217f, 2.6457732f, -1.5096244f, -0.391379f,
        0.21152483f, 1.8178031f, -0.29360402f, 0.018437592f, -0.21191096f, 0.018216353f, 0.31992862f, -0.0541142f,
        0.17636955f, 0.77864593f, -0.19610718f, -0.1009557f, -0.14697257f, 0.4873629f, -0.35268885f, 0.0011190334f,
        1.5063895f, -0.3361543f, 2.6971772f, -1.0098194f, 1.5920954f, 1.5018513f, -3.9869943f, -0.7032031f,
        1.1935253f, -0.065680385f, 0.17790653f, 0.26113412f, -0.11595187f, -0.57714784f, -0.8259098f, -0.14972287f,
        -0.036460243f, 0.17935659f, -2.395537f, -0.1788855f, 0.58118945f, -0.27886686f, 0.17205814f, 0.020169033f,
        -0.90037197f, -0.49100748f, -0.24068119f, -1.2696465f, -0.20593853f, 0.9145187f, -1.2543674f, -0.03594171f,
        0.30050462f, -1.0498657f, 0.41468662f, -0.49263868f, 0.12000624f, 0.14542393f, -1.151626f, -0.27824283f,
        0.03747603f, -0.013216293f, 0.48420495f, -0.23061319f, 0.04273279f, -0.038784057f, -0.024913998f, -0.40855613f,
        0.42645428f, -0.15057564f, 1.1262003f, 0.009147241f, -0.0884619f, 0.9308957f, 0.40933397f, -0.031082606f,
        0.6686812f, 0.37362647f, -0.013456409f, -0.8319171f, -0.5076655f, -0.055918485f, -0.13781476f, -0.04785538f,
        -0.16299504f, -0.6595933f, 0.27117786f, -0.088639714f, 0.5463602f, 0.4744645f, 0.21871674f, 0.5051447f,
        0.099725775f, -0.08141704f, -0.32328656f, 0.6639372f, -0.049673807f, 0.41922995f, 0.66258335f, 0.16296741f,
        -0.17743954f, -0.26041853f, 0.14519103f, -0.52224475f, 0.88305444f, -0.08747329f, -0.43200913f, -1.1690412f,
        -0.39263374f, -0.83419186f, 1.3138634f, -0.1607771f, 0.4373814f, 0.29445446f, 0.1846698f, 0.719587f,
        0.2436022f, -0.08279744f, -1.0021878f, -0.8637522f, -0.15749033f, -0.36154962f, 1.0590168f, -0.071741246f,
        0.04101445f, 0.56464815f, -0.12694758f, 0.7796181f, 0.33213276f, -0.1960264f, 0.31979772f, -0.12963319f,
        0.3186979f, -1.7863942f, 0.41781563f, 0.5912657f, -0.59222394f, -1.8603542f, 0.22749959f, -0.36264327f,
        -0.06413284f, -0.032723796f, -0.5798682f, 1.0000225f, -0.26578996f, -0.7935129f, 1.7990506f, -0.14490762f,
        0.21302858f, 0.92606384f, 0.676687f, -0.6764988f, -0.36813042f, 0.1577174f, -1.667767f, -0.862946f,
        0.5392124f, 0.29940757f, 1.9475577f, -2.3664765f, -2.1994846f, 2.4835107f, 0.10632908f, 0.62875247f,
        0.22706616f, 1.2510664f, 1.310758f, -0.5289977f, -0.87965983f, -2.3424602f, 6.599124f, -0.30546728f,
        1.9098157f, -1.3998944f, 0.3825291f, 1.1138211f, -2.4728518f, 0.22178738f, 2.135977f, -1.5830371f,
        -0.015705774f, 3.8953195f, -0.9896614f, 0.19828983f, 1.3254255f, -0.7990337f, 0.15515321f, 1.8760731f,
        -1.1163646f, -0.27168143f, -0.7568471f, 1.8578193f, 0.0100326f, -1.7875446f, 0.19645831f, 0.0063111456f,
        -0.8617547f, 0.5249161f, 0.056976482f, 0.012250279f, -1.6112599f, -0.05151042f, 2.1193237f, -0.79491127f,
        -0.035051487f, 2.3242304f, -1.5574653f, 0.09252248f, 1.0439317f, -2.5271277f, 0.13628723f, -0.945529f,
        -0.669633f, -0.2016774f, 0.5302519f, 0.22979376f, 0.4266693f, -1.2045141f, 3.0353255f, -0.054658964f,
        -0.5092318f, -1.5172907f, -0.011051157f, -0.16153862f, -1.810635f, -0.3431664f, 1.3165189f, 0.0708226f,
        -0.21052204f, 1.1883107f, -0.7028729f, 0.0055728103f, 0.68157315f, -0.13706265f, -0.07371029f, 0.14281946f,
        -0.49279436f, -0.08441146f, -1.3924284f, -1.4538304f, 0.25868762f, -1.578079f, 3.925055f, 0.078386836f,
        1.1498009f, 0.028142657f, -0.02413106f, 2.117661f, -0.5920617f, -0.301723f, 1.2020518f, 1.4322886f,
        -0.3095238f, 0.80955637f, 0.06884693f, -0.019828204f, -0.08691498f, -1.0151485f, 0.036136176f, 0.6181869f,
        -0.108432874f, 0.14615503f, -0.50995314f, 0.2005129f, 0.13124184f, 1.5995076f, -3.407662f, -0.32083917f,
        0.48708647f, -2.1345675f, -0.5337854f, 1.2680318f, -1.0049886f, -0.41760787f, -1.1689804f, -0.9986488f,
        -0.56029147f, -1.5566777f, 0.76071763f, -0.37285873f, 0.92842054f, -0.97448534f, -0.099046536f, 1.0045142f,
        0.06279418f, -0.011275138f, 1.0161502f, -0.5921044f, 3.3152032f, -1.0017639f, 3.1223059f, -1.0130321f,
        0.6907231f, 0.19519335f, -0.19098687f, 0.0743977f, -0.18002854f, -1.1032846f, -6.9432487f, -0.031029224f,
        -0.32536358f, -1.2182353f, -0.12609302f, 0.15679792f, 0.1696769f, -0.3212716f, 0.17031308f, 1.4639472f,
        -0.1181384f, -0.18770583f, -0.5271573f, 0.5534488f, -0.17023022f, 0.6555579f, -0.43265676f, 0.032805f,
        -1.9981039f, 0.44860986f, 0.10755583f, -1.0323107f, 0.3046125f, -0.0535262f, -0.023904182f, -1.9517876f,
        -0.010646042f, 1.0070843f, 2.0880182f, -0.03069768f, -0.6583577f, 0.1323206f, -0.034924608f, -0.35023293f,
        -0.21844539f, -0.15062973f, 0.34930792f, 1.0241094f, -0.07344933f, 0.2206979f, 1.1364934f, -0.024235513f,
        -0.055753086f, -0.88593066f, 0.031546213f, -0.04088405f, 0.16734137f, -0.22383404f, -0.8439846f, -0.46635202f,
        -0.3764486f, 1.6641719f, -1.1247882f, 0.022061657f, 0.4844829f, -0.28438887f, 0.028303841f, 0.026344812f,
        -0.52928174f, -0.039566834f, -0.41020414f, 0.2687364f, -0.03550251f, -0.39854926f, 0.1087793f, 0.16678208f,
        -0.82243156f, 0.037418347f, 0.08201495f, -0.15744528f, -0.25784478f, 0.019720254f, 1.8143879f, 0.0038148996f,
        -0.2984292f, -1.0294126f, -1.5464962f, -0.2108477f, 0.95164406f, 1.1919857f, 0.13050663f, -0.837656f,
        -0.035710067f, -0.100600585f, -0.49084866f, -0.13778633f, 0.030903004f, 0.7470768f, 1.5837599f, 0.036317218f,
        -0.16596015f, -0.48933238f, -0.039274298f, 0.270175f, 0.24553755f, -0.22899806f, 0.9927295f, 0.8006834f,
        0.4574282f, 1.8070651f, -1.9303025f, 0.25970414f, -1.4070426f, -0.9042685f, -0.06159942f, -0.45171365f,
        0.63416344f, -0.2755757f, 0.6349236f, 0.5659566f, -0.028045615f, 1.1962886f, 0.98368484f, -0.12071693f,
        -0.56259596f, 1.5706984f, 0.05689071f, -0.89813864f, -1.0437797f, -0.12708023f, -0.6699053f, -0.88693243f,
        3.0778399f, 1.3372822f, 0.16946071f, -1.6037694f, 0.057021126f, -1.66522f, 0.94665384f, 0.5872815f,
        -0.49359608f, 0.87310624f, 0.506756f, -0.3882739f, -0.47712314f, -0.7097085f, 1.9040705f, 0.125151f,
        -0.47891158f, -0.44348505f, 0.008569705f, -1.839833f, 0.062889524f, 0.23723555f, 0.09458206f, -0.27563298f,
        0.30181155f, 0.3049934f, -0.42378426f, 0.5905905f, -0.8383976f, -0.32885352f, 0.07748953f, -1.0571207f,
        -1.8549492e-05f, 0.10864279f, -0.720954f, 0.97593194f, 0.66974723f, -3.4797833f, -0.045778133f, 0.44574288f,
        -2.1608536f, 0.30754185f, 0.04533057f, 1.3098468f, -0.71505594f, 0.39291924f, -0.32969883f, 0.012291891f,
        0.23102896f, -0.16759244f, -0.57517123f, -0.14633569f, 0.18699306f, -0.12477104f, 0.24457434f, -0.7700629f,
        0.118094265f, 0.05476547f, -0.320677f, 1.3417555f, -0.6246442f, 1.0262524f, 5.0689616f, 0.10061605f,
        -0.58930916f, 0.052443694f, -0.21826357f, -0.16905099f, 0.0871057f, -0.07822569f, -0.3782125f, -0.34066644f,
        -0.09721262f, 0.13531874f, -1.6501776f, -0.2920061f, 0.11683302f, -0.85936844f, 0.09842128f, 0.33711433f,
        -0.2889296f, 0.13025108f, -0.62159294f, 1.1757982f, 0.2451062f, -0.23116596f, 5.355237f, 0.41176334f,
        0.751909f, -0.94875926f, 0.09894002f, 1.046655f, -0.053888943f, -0.026091678f, 0.29117385f, 0.92207384f,
        -0.348131f, 0.35873982f, 0.4659594f, -0.068854794f, 0.3280113f, -0.381639f, 0.0345589f, -0.75511503f,
        -0.01228481f, 0.28436184f, -3.3735878f, 1.0328968f, -0.022642314f, -1.3627408f, 0.79827565f, -0.41076496f,
        1.3383297f, 0.700295f, -0.47232923f, 0.08401898f, 0.5358948f, 0.022520434f, -1.4785987f, 0.9795868f,
        0.12155109f, -0.45581928f, -0.35516804f, 0.063752f, 0.81092113f, 1.1805171f, -0.1565732f, 1.8296648f,
        -0.2363789f, 0.2799032f, 3.4014466f, 0.029999312f, 2.475723f, 0.062413752f, 1.838787f, 1.3791995f,
        0.13393122f, 1.1798029f, 0.21077359f, -0.033866916f, -0.19378275f, -2.3887339f, -1.2610726f, 0.5723595f,
        -1.1198921f, -0.037491947f, 2.6461208f, -0.12072169f, -0.86679214f, -0.8225589f, 0.15031461f, 0.40792567f,
        -0.41774836f, 0.14281373f, 1.4230945f, 0.23911181f, -0.17784229f, -0.19521081f, 0.87363553f, -0.11008276f,
        1.448109f, -0.5001842f, 0.50678873f, 0.4891739f, 0.018325891f, -0.24047934f, -1.1312914f, -1.2624104f,
        -0.49131262f, -1.3736762f, 0.61067706f, 0.0067348126f, -2.9520655f, -1.159432f, 0.16864412f, -1.3993869f,
        -1.0643696f, -0.06131454f, 1.36478f, 0.7563602f, -0.14847536f, 0.07045315f, 0.07423683f, 0.12853618f,
        0.63259894f, 0.385443f, 0.15590292f, -0.58177984f, 0.8905775f, 0.014573122f, -0.5232367f, 0.6420729f,
        -0.6838232f, -0.7659534f, 0.83033735f, 0.09351508f, -1.465795f, -1.4323077f, -0.00072623155f, -0.79758626f,
        -1.471203f, -0.06259746f, 0.152153f, 0.6386362f, -0.24963602f, 0.7719612f, 0.7782166f, -0.12895f,
        0.43123072f, -0.30317003f, 0.20464289f, -0.9386527f, 0.09546019f, -0.11955935f, 0.5341141f, 0.46409583f,
        -0.58066124f, 3.651744f, -0.94291615f, 0.19645385f, 0.027256805f, 1.6041478f, 0.22433226f, 0.7049474f,
        1.5694735f, -0.26234493f, -0.9421183f, 0.83122224f, -0.50699526f, 0.9559748f, -0.16636722f, -0.030436415f,
        -0.10694389f, 0.29321325f, -0.16472709f, 1.0871053f, 0.98013145f, -0.092976026f, 0.15032852f, 0.78960913f,
        0.9645158f, 0.9004671f, -1.0688117f, 0.69580066f, -1.0772694f, -0.7498463f, 0.30727047f, -0.80208963f,
        0.69602615f, -0.31538507f, 0.6568014f, 0.8359704f, -0.44743884f, 1.312466f, 0.5769635f, -0.020754753f,
        0.037380636f, 1.1727889f, -0.26265734f, -0.24122436f, -0.67308617f, 0.51459867f, -1.1956805f, -0.868333f,
        3.1445842f, 0.21093524f, 2.5356855f, -1.0842408f, -0.0113533465f, -0.07858193f, 0.06017821f, 0.17358759f,
        -0.16234723f, -0.32602262f, 6.9082394f, -0.196581f, 2.044569f, 2.8877542f, -2.6527395f, 0.3153347f,
        -0.22828734f, 0.43799058f, -0.13479334f, -1.4365815f, 0.7029761f, 0.15993515f, -3.9096332f, 0.67504597f,
        0.17578483f, -3.1305966f, 1.2385014f, -0.19895501f, -2.478807f, 1.1526523f, -0.37442297f, -1.675424f,
        1.719199f, 0.3845788f, 1.7689164f, 0.06667751f, 0.30412036f, 2.659891f, 1.2671475f, 0.116478145f,
        -0.6020239f, -0.46040165f, 0.08061803f, 0.048094437f, 2.0850778f, 0.09904146f, -1.2946811f, 0.11863516f,
        0.16375256f, -2.4678993f, 0.5164651f, -0.006594747f, -0.07026636f, 0.92854327f, 0.08816488f, -0.33098313f,
        -0.26338524f, 0.30700892f, -0.68384296f, -0.16438767f, 0.8003428f, 2.137293f, -1.4091804f, -0.12335462f,
        -1.0441624f, 0.2715572f, 0.0005820364f, -0.14836672f, 0.2462694f, 0.20523225f, -0.43229344f, -1.6049358f,
        0.21134512f, -1.9847018f, -0.47984874f, 0.040208794f, 1.4168292f, -0.34524664f, 0.024025934f, -0.34332958f,
        -0.81743765f, 0.24876332f, -0.47949696f, 0.41299942f, -0.4819896f, -0.30206594f, -0.35442162f, -0.009837791f,
        -3.093675f, -0.914754f, -0.17872515f, -1.3303685f, 0.5866094f, 0.30366954f, -1.1370459f, -0.5439332f,
        0.48579484f, -0.21423163f, 0.35383517f, 0.09714036f, -1.4632976f, 0.28403044f, 0.06500839f, -1.2387435f,
        -0.42593637f, 0.084569596f, -0.25265127f, 0.00045770677f, -0.7952515f, 0.10940672f, 1.4395721f, -0.18893932f,
        0.099412575f, 2.1830192f, 0.09258347f, -1.3075881f, -0.14272927f, 0.4160988f, 0.6841599f, 0.5808062f,
        0.5088559f, 0.33622682f, -0.509187f, 0.33983076f, -0.05819068f, -0.1234437f, -0.19665784f, -0.28736225f,
        0.8769119f, -0.1772482f, 1.576094f, 1.0889462f, -3.2234418f, 1.095954f, -3.226187f, 1.1258383f,
        0.2886266f, 0.43076628f, 0.05029669f, -0.4175257f, -0.7811143f, -1.47294f, -5.226747f, 0.27406114f,
        -0.7249114f, 1.3401618f, 0.5976056f, 0.109492145f, 0.3016336f, 1.8096441f, -0.33775693f, 0.30553043f,
        -0.190775f, -0.1676626f, 1.3382492f, -0.21491995f, 0.0026677724f, 0.9191967f, 0.5830511f, -0.4219508f,
        -0.41114035f, 0.6366163f, -0.45651728f, 0.9626438f, 0.0634863f, 0.118022196f, 0.62241864f, 1.0639049f,
        -0.12160085f, 1.0473223f, -1.3009748f, 0.09165184f, 0.32816452f, 0.67935836f, 0.027624149f, -0.13866088f,
        -1.039271f, 0.007067745f, -0.981326f, -1.6262709f, -0.09219694f, -0.018148024f, -0.3613304f, -0.08021891f,
        -1.0153615f, 0.5543031f, -0.10824581f, 0.13735068f, 0.06403867f, 0.24183196f, -0.24546678f, 0.44227353f,
        -0.3872044f, 0.35650587f, -1.8856797f, -0.11311798f, 0.19446652f, 1.1253505f, 0.03625395f, -0.21493365f,
        0.22424461f, 0.11291228f, 0.26708862f, -1.0581676f, 0.12770507f, 0.23797175f, -0.93986714f, -0.021780692f,
        0.68939614f, 0.52589536f, -0.14365567f, 0.34329396f, -0.6716743f, 0.25105068f, 0.050215453f, -0.018364232f,
        -0.37761036f, 0.3633962f, -4.734731f, 0.044987522f, 0.65758324f, -1.0531689f, -0.103530765f, 0.89500636f,
        -0.27502853f, -0.008064571f, -0.58684766f, -1.5161554f, 0.26434386f, 2.0202444f, -1.3492768f, 0.11907788f,
        0.29418f, -0.36569747f, -0.02648418f, -0.14315043f, 0.15556718f, 0.2733111f, -0.47815582f, 0.4121532f,
        -0.43263137f, 1.5985724f, -2.5577412f, -0.049206775f, 1.0175223f, 0.9696311f, -0.16654839f, 1.3507559f,
        -1.4965295f, 0.10141003f, -0.42392737f, -2.5600288f, 0.2613513f, -0.59787554f, -2.314108f, 0.18620577f,
        0.38519293f, -1.3236128f, -0.29360875f, 1.9810878f, -0.20655675f, 0.10674381f, 1.6922221f, 0.84426105f,
        -2.3102999f, -0.41120234f, -0.669799f, 2.1412818f, 2.065756f, -1.5256647f, -0.19118571f, -0.196683f,
        -0.01721547f, -0.10523501f, -2.2035596f, 0.53617936f, 0.42519632f, 1.6229838f, -1.6158557f, 0.04703147f,
        -0.83091265f, 0.5325138f, -0.31051347f, 0.020340003f, 1.4918802f, -0.0669324f, -0.26672983f, 0.11386555f,
        -0.21564557f, 2.225701f, -0.21650502f, -0.122928515f, -0.1681487f, 0.51129484f, -0.61841756f, -0.29341266f,
        1.3576536f, -0.11114641f, -0.97044015f, -0.016729848f, 0.12725385f, -0.59235805f, -1.6203622f, -0.22364844f,
        2.0047967f, 0.3591726f, -0.015581422f, -0.577391f, -0.8961744f, 0.11486895f, 0.37139162f, -1.1346611f,
        0.080349475f, -1.1996392f, 0.9466885f, 0.062600635f, 0.7338949f, 0.8895723f, -0.07320071f, 0.27545863f,
        0.17679064f, 0.26475266f, 0.24459957f, -0.44776005f, 0.20001885f, -0.38781577f, -2.0160983f, 0.16072196f,
        -0.36555445f, -0.3160029f, -0.1590952f, -0.4573501f, 0.8815516f, -0.028092606f, 0.8027674f, 0.14688762f,
        0.20600158f, -0.3839207f, -0.6152471f, 0.058079515f, 0.7139538f, 1.6689181f, -0.07325271f, 0.6656114f,
        -0.21434246f, 0.17875467f, -0.049429018f, -0.7744719f, 0.4072737f, -1.1683937f, -0.12550133f, -0.030910244f,
        -1.203245f, -0.18842548f, 0.010265465f, -0.16315062f, 0.44364235f, 0.11536441f, 0.42029303f, -0.3624577f,
        0.20950092f, -0.13616484f, -0.33162722f, -0.011450085f, 0.33318058f, 1.0316639f, 0.12745772f, -0.13266751f,
        -0.7311769f, 0.36382747f, -1.4625924f, -1.4691815f, -0.2971144f, -0.30907205f, 1.9687389f, -0.4462567f,
        0.33135298f, -0.64328f, 0.11303334f, 0.044986207f, -0.50198156f, 0.19963619f, -0.9318564f, -1.6628513f,
        0.3715323f, 0.50467664f, -0.21508428f, 0.2331074f, 0.842453f, -1.4673371f, 0.28018543f, 0.3134949f,
        0.4809911f, 0.096789494f, -0.4487584f, 0.46237868f, -4.3323283f, -1.3055335f, 1.0771942f, 1.925792f,
        0.17300096f, 1.5428351f, -0.97751004f, 0.38939095f, -0.8085568f, 0.23257974f, -0.122122064f, 0.29343075f,
        -0.95639384f, -3.072818f, 4.146174f, -0.34179372f, 1.556596f, 0.10912117f, -0.031315062f, 0.69620097f,
        -1.5133556f, 0.076638095f, 3.299721f, -1.4011748f, 0.17161737f, 2.8098395f, -1.0423796f, 0.19106352f,
        1.1399962f, -1.5531789f, 0.26669997f, 1.0670044f, -2.0353062f, -0.5903517f, -0.9883627f, 1.2497926f,
        0.07992973f, -2.0341423f, 0.0014276324f, -0.07999747f, -0.11016473f, -1.7098281f, 0.030676275f, 0.13829498f,
        -1.5472755f, -0.13434927f, 0.99699104f, 0.37206948f, -0.033832878f, 0.6430638f, -1.4491332f, 0.07095363f,
        -0.5185675f, -1.9001331f, -0.030174518f, 0.62586135f, -1.5836519f, -0.33128938f, 1.6892289f, -0.39102015f,
        0.046077047f, 0.029889483f, 2.7681744f, 0.083621085f, 0.22449468f, -2.5239875f, -0.11571167f, -1.5064875f,
        -2.4549031f, -0.26864055f, 0.49748063f, 0.13419276f, -0.42258656f, -0.2535132f, -1.4102207f, -0.1303417f,
        -0.22721887f, -1.2633698f, -0.2376153f, 0.5523084f, -1.865252f, -0.21092184f, 0.21109629f, -1.1350509f,
        0.5418851f, -1.0015901f, 5.1795244f, -0.066468805f, 2.1001961f, -0.30513012f, 0.06662962f, 0.7312716f,
        -0.059384283f, -0.13371094f, 1.3408895f, -0.88391614f, -0.3101851f, -0.40458742f, 0.2636753f, 0.11790616f,
        0.4178103f, -0.75494045f, 0.13138798f, 1.1523604f, 1.4239995f, -0.02555866f, 0.12016523f, 0.014078622f,
        0.62008667f, -0.37214425f, -1.4765631f, -0.07619175f, 1.6929243f, -1.0394697f, -0.09097334f, 1.104543f,
        -1.3897269f, -0.21185459f, -0.00043430235f, -1.9729981f, -0.31511316f, -1.8265073f, -1.4326771f, -0.22923039f,
        1.2235848f, -0.9448013f, -0.17622313f, 1.1881622f, -0.81276286f, -0.032284673f, -0.14674386f, -0.03692336f,
        2.67529f, -1.2230988f, 4.4411726f, -1.2802374f, 0.21972215f, -1.2674737f, -0.40534738f, -0.0709436f,
        -0.05786261f, 0.26172534f, -0.18373004f, -0.0415634f, -0.94479054f, -2.319949f, 1.1485467f, -0.017333351f,
        -2.3578684f, 0.19434743f, 0.22940293f, -2.062888f, 1.183304f, 0.15793903f, 1.303821f, 0.93296826f,
        0.09638612f, 1.6251923f, -0.017749049f, 0.0035903158f, 2.0951095f, 0.39797503f, 0.6485191f, 1.1189203f,
        0.44454074f, -0.23743594f, -2.7950835f, -0.43871152f, 0.02206699f, -0.7819999f, 1.1563412f, -0.16067092f,
        -0.075380474f, -1.0301785f, -0.20199418f, -0.9907489f, -0.37238842f, 0.078494556f, 0.8058214f, 0.38284302f,
        -0.056391332f, 0.35514444f, 1.5621763f, -0.11569384f, -0.9866828f, -0.68804055f, 0.05396953f, 0.61440194f,
        0.67501855f, -0.011363834f, 0.12620263f, 0.5818411f, 0.13059081f, -2.2074816f, -0.27034467f, 0.35864207f,
        0.60940975f, 1.5298547f, 0.036456656f, -0.9573176f, 0.244687f, -0.020446708f, -0.29054555f, -0.06808771f,
        -0.01870465f, 0.81970763f, 0.2601634f, 0.15244564f, -0.9257283f, 0.15025617f, 0.012777229f, -0.65742284f,
        0.8106396f, -0.00546342f, 0.031297613f, -0.6464438f, 0.5969941f, -0.25296053f, -2.248699f, 0.22626117f,
        0.8544723f, 1.9311994f, 0.20384355f, 0.22944434f, -0.5271832f, -0.29903477f, 1.0143476f, 0.9720515f,
        -0.35649854f, 1.3430747f, 0.004193959f, -0.07617145f, 0.73380446f, 0.12390947f, 0.00075935107f, 0.90431285f,
        1.067396f, 0.24738199f, 1.3687079f, -1.1021615f, 0.8258473f, -0.0912553f, -2.182593f, 0.4819123f,
        -1.9313042f, -1.0656385f, 0.33372876f, 1.4523838f, 0.031197794f, -0.5431261f, -0.42199016f, -1.6457311f,
        -0.37241468f, 0.15669324f, 0.0041180113f, 0.004205111f, 0.7522999f, -0.21167423f, 0.22157505f, -1.0840974f,
        -0.8991166f, 0.2593368f, -2.57814f, 0.19548136f, 1.0451856f, -0.51023394f, 3.7929575f, 0.47924563f,
        -0.42056048f, 0.27521572f, -0.29364958f, -0.55284315f, -0.7844629f, 1.4043305f, 4.1031365f, -0.5975896f,
        -0.4461195f, -0.045408156f, 3.0702565f, -0.18280534f, -0.27108777f, 0.23640335f, 0.041352887f, 0.41086522f,
        -0.013147464f, 0.2010098f, 0.91141886f, 0.41535264f, 0.057855453f, 0.7768132f, -0.22044873f, 0.27290976f,
        -0.42442247f, -0.16080536f, -0.22864155f, -0.67068356f, 0.23809454f, -0.05011865f, -1.3149084f, 0.14527683f,
        0.27887857f, -1.1519135f, -1.2718241f, 0.30820954f, 0.80176955f, -0.36049914f, 0.0057000355f, -0.09274284f,
        -0.09592387f, 0.12780532f, -0.4484362f, -0.10650811f, -0.023621656f, 0.10876664f, -0.20606221f, 0.05843882f,
        0.06900639f, 0.47956175f, 0.057325844f, -0.5459298f, 0.3379463f, 0.17421386f, -0.4675032f, -0.032351926f,
        0.1420753f, -0.8974953f, -2.0000741f, -0.036652446f, 0.41243044f, 0.058408715f, -0.05978895f, -0.34760118f,
        -0.3217681f, 0.024884675f, -0.27012092f, -0.33951676f, 0.056956314f, 0.33132428f, 0.003926245f, -0.07144928f,
        0.15007275f, 0.69794345f, -0.0594099f, 0.099212825f, -0.098483f, 0.1532255f, 1.063917f, 0.42069817f,
        0.46421966f, 1.1238965f, -4.3908987f, 0.26075348f, 0.6830113f, 0.8095536f, -0.01909699f, 0.5114747f,
        -1.1933825f, -0.15496424f, -0.1595046f, -0.3951788f, 0.0060798265f, 1.1985978f, -1.1614535f, -0.13405749f,
        -0.5989695f, 0.17571205f, 0.1793085f, 0.6616055f, 0.27478647f, 0.32230192f, -1.3105664f, 1.4107223f,
        0.07499908f, 0.52525765f, -2.1016667f, -0.15824851f, 0.8450315f, 0.47308505f, -0.1830531f, 0.8934203f,
        -1.3262968f, 0.06464609f, -1.1518066f, -1.5666258f, 0.009306963f, -0.67213726f, -0.05851119f, 0.05206766f,
        0.4687442f, -1.1185298f, 0.073885344f, 0.8213579f, -0.5163525f, 0.03260648f, 0.22867087f, 2.1157634f,
        -2.2513766f, -1.490921f, -0.11936564f, 1.8759271f, 0.50650066f, -0.26579985f, 0.066804424f, 0.040229466f,
        0.009702785f, -0.40971443f, 0.444496f, 0.3531579f, -0.19963562f, 2.2166715f, -3.1889222f, 0.13146757f,
        0.3535347f, -0.118730746f, -0.097274944f, -0.09194276f, 1.3700017f, -0.24126263f, -0.77822274f, -0.22117458f,
        -0.014070396f, 0.19102043f, 1.0233392f, -0.1789442f, 1.0209837f, -0.3786455f, 0.10647434f, 0.7659843f,
        0.6145273f, 0.22106306f, 1.8396392f, -2.3572948f, -0.38296637f, 1.2195102f, -0.32601577f, -0.14376478f,
        -0.12382331f, -0.4871267f, -0.15904069f, -0.0072267186f, 0.20899972f, -0.012143318f, 0.012173749f, 0.17615601f,
        0.019500054f, 1.0797868f, 0.53533274f, -0.120941386f, -0.10552163f, -0.009165805f, 0.03256115f, 0.38963103f,
        -0.89798075f, -0.21307598f, 0.12628777f, -0.53736126f, 0.09327095f, 0.27037954f, -1.0545832f, -0.13566652f,
        0.49935725f, -0.3616885f, 0.26798832f, 0.17405495f, -0.4467538f, -0.07912122f, 0.54448086f, 2.0140002f,
        -0.12700412f, -0.9743004f, 1.0067431f, 0.31073806f, -0.017223278f, -0.8350627f, 0.1355011f, -0.47206575f,
        1.0316749f, -0.16116393f, 0.17439187f, 0.99138117f, -0.037870396f, -1.8960679f, 0.6854857f, -0.13879901f,
        0.20655407f, -0.1316209f, -0.14648834f, -1.0747432f, 0.6895151f, 0.06662427f, -0.54981077f, -0.35142526f,
        0.07832006f, -0.016164223f, 0.16217563f, 0.03584039f, 0.64860344f, 0.86459404f, -0.15929124f, -0.4844368f,
        -1.087123f, -0.26914904f, 0.48738837f, 0.056456033f, 0.17203969f, -1.3670536f, 0.16601562f, 0.20249161f,
        -1.4557892f, -1.4106692f, 0.4166944f, -1.0881565f, 1.1503124f, 0.28225985f, 0.9952702f, 0.98045605f,
        -0.07078621f, 0.22600964f, -0.4242065f, -0.14545229f, 0.1460702f, 0.23891702f, -0.11452532f, -2.0001388f,
        -0.2425156f, 0.11395996f, -0.57419f, -0.9095517f, -0.07236795f, 1.3348626f, -1.96317f, -0.23974083f,
        -0.52771276f, -0.7622837f, 1.523433f, 0.851801f, 1.4475492f, 1.4467404f, 0.73514885f, -0.24524018f,
    )

    private val B1 = floatArrayOf(
        0.07017293f, -1.508216f, 0.30583912f, -1.9021063f, -2.9180448f, 2.6992168f, 4.5712867f, -3.1719875f,
        0.32124567f, -0.7229465f, -0.4190302f, -0.5280832f, -0.367922f, -3.8977675f, -2.2264612f, -0.046761602f,
        -2.673397f, 5.0947013f, -3.0602615f, 2.065553f, -3.7136428f, 0.7242751f, 1.0534532f, -1.1870662f,
    )

    private val W2 = floatArrayOf(
        0.5066211f, -0.48863253f, 0.65758765f, -0.8986432f, -0.41807306f, 0.37109748f, -0.30191416f, -0.095031634f,
        -0.41052842f, -0.14627996f, 0.47790396f, -0.48485962f, -0.61844534f, 0.32579532f, -0.7191377f, 0.09837481f,
        -0.47521046f, -0.18059254f, 0.8843881f, 0.5533461f, 0.19701731f, 0.25112864f, 0.7082569f, -0.8510816f,
        -0.11343849f, 0.5314913f, -0.22427689f, 0.5200093f, 0.5304655f, -0.6743015f, 0.13494708f, -0.87048596f,
        -0.4251155f, -0.7726144f, -0.23054835f, 0.4808673f, -0.2744156f, 0.47914988f, 0.2761664f, 0.3800545f,
        0.38114548f, -0.41742086f, 0.065441094f, -0.58798885f, 0.29689708f, -0.1008457f, -0.22376323f, -0.36258593f,
        -0.798433f, -0.31451944f, -0.33536318f, 0.0048593334f, 0.522804f, -0.05987635f, -0.6700748f, 0.47852546f,
        0.200804f, 0.013769612f, 0.6734022f, -0.39120525f, 1.0311298f, -0.26575944f, 0.5317375f, -0.36259907f,
        0.47486728f, -0.3813988f, -0.2816072f, -0.22191387f, -0.2799819f, 0.41438907f, -0.283297f, 0.79550993f,
        0.21821457f, 0.4879432f, -0.41009796f, 0.22891378f, -0.22747363f, 0.11646135f, 0.6494587f, -0.2047796f,
        0.86230963f, 0.6676815f, -0.5426305f, 0.53663707f, -0.0025595932f, -0.5737482f, 0.091224745f, -0.24828002f,
        -0.6700857f, 0.5788542f, 0.22845232f, -0.020880578f, -0.81625235f, -0.729496f, -0.34735864f, 0.47290587f,
    )

    private val B2 = floatArrayOf(
        0.49815717f, -0.30285957f, -0.34010622f, -0.39871112f,
    )

    private val HIST_EDGE = intArrayOf(0, 12000, 24000, 36000, 48000, 64000, 96000, 160000)

}
