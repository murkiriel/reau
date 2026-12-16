package com.reau.app.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The donation QR code (`res/drawable/donate_qr.xml`, written by scripts/dev/qr_doacao.py) is read back from the XML, the matrix is rebuilt and checked as a
 * scanner would: the size (version 4, 33 modules and a margin of 2), the three finder patterns with their separators, the timing lines, the alignment pattern,
 * the dark module, the two copies of the format bits (valid, error correction M, one of the eight masks), then the data is read through that mask and must be the text
 * `bitcoin:BC1Q...` of the owner's address, with the Reed-Solomon codewords of both blocks right. A drawable with one module wrong, anywhere (the test flips each of the
 * 1089 in turn), is a failure; a code that no longer reads is not shipped.
 */
class DonationQrTest {
    private val src = File("src").takeIf { it.isDirectory } ?: File("app/src")
    private val xml = File(src, "main/res/drawable/donate_qr.xml").readText()
    private val expectedText = "bitcoin:" + Donation.ADDRESS.uppercase()

    /** The dark modules of the drawable, without the margin: [size] x [size]. */
    private fun parse(text: String): Array<BooleanArray> {
        val viewport = Regex("""android:viewportWidth="(\d+)"""").find(text)!!.groupValues[1].toInt()
        assertEquals("square", viewport, Regex("""android:viewportHeight="(\d+)"""").find(text)!!.groupValues[1].toInt())
        assertEquals("one dp a module: the sheet scales it by whole modules", "${viewport}dp", Regex("""android:width="(\d+dp)"""").find(text)!!.groupValues[1])
        assertEquals("${viewport}dp", Regex("""android:height="(\d+dp)"""").find(text)!!.groupValues[1])
        val paths = Regex("""<path\b[^>]*?android:fillColor="([^"]+)"[^>]*?android:pathData="([^"]*)"""", RegexOption.DOT_MATCHES_ALL).findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        assertEquals("a background and the dark modules, nothing else drawn", 2, paths.size)
        assertEquals("#ECE7DD", paths[0].first)
        assertEquals("the background is the whole square", "M0,0h${viewport}v${viewport}h-${viewport}z", paths[0].second)
        assertEquals("#121212", paths[1].first)
        val dark = Array(viewport) { BooleanArray(viewport) }
        val run = Regex("""M(\d+),(\d+)h(\d+)v1h-(\d+)z""")
        for (m in run.findAll(paths[1].second)) {
            val (x, y, width, back) = m.destructured.toList().map { it.toInt() }
            assertEquals("a run goes out and back by the same width", width, back)
            assertTrue("a run inside the margin: $x,$y", x >= MARGIN && x + width <= viewport - MARGIN && y >= MARGIN && y < viewport - MARGIN)
            for (i in x until x + width) {
                assertTrue("a module drawn twice: $i,$y", !dark[y][i])
                dark[y][i] = true
            }
        }
        assertEquals("the path has runs and nothing else", "", paths[1].second.replace(run, "").trim())
        return Array(viewport - 2 * MARGIN) { r -> BooleanArray(viewport - 2 * MARGIN) { c -> dark[r + MARGIN][c + MARGIN] } }
    }

    private fun copyOf(g: Array<BooleanArray>) = Array(g.size) { g[it].clone() }

    // ---- the checks of a scanner ---------------------------------------------------------------------------------------------------------------

    private fun formatWord(data: Int): Int {
        var rem = data
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        return ((data shl 10) or rem) xor 0x5412
    }

    private fun isFunction(n: Int, r: Int, c: Int): Boolean =
        (r < 9 && c < 9) || (r < 9 && c >= n - 8) || (r >= n - 8 && c < 9) || r == 6 || c == 6 || (r in 24..28 && c in 24..28)

    private fun masked(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> (r / 2 + c / 3) % 2 == 0
        5 -> (r * c) % 2 + (r * c) % 3 == 0
        6 -> ((r * c) % 2 + (r * c) % 3) % 2 == 0
        else -> ((r + c) % 2 + (r * c) % 3) % 2 == 0
    }

    private val exp = IntArray(512)
    private val log = IntArray(256)

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if (x and 0x100 != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    private fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]

    /** The 18 error correction codewords of a block of version 4, level M (the generator polynomial of degree 18, over GF(256) with 0x11D). */
    private fun errorCodewords(data: IntArray): IntArray {
        var gen = intArrayOf(1)
        for (i in 0 until EC_PER_BLOCK) {
            val next = IntArray(gen.size + 1)
            for ((j, c) in gen.withIndex()) {
                next[j] = next[j] xor c
                next[j + 1] = next[j + 1] xor mul(c, exp[i])
            }
            gen = next
        }
        val rest = IntArray(EC_PER_BLOCK)
        for (b in data) {
            val factor = b xor rest[0]
            for (i in 0 until EC_PER_BLOCK - 1) rest[i] = rest[i + 1]
            rest[EC_PER_BLOCK - 1] = 0
            for (i in 0 until EC_PER_BLOCK) rest[i] = rest[i] xor mul(gen[i + 1], factor)
        }
        return rest
    }

    /** Everything wrong with the matrix [g] as a code of [expected] text, version 4, level M; empty when it is right. */
    private fun problems(g: Array<BooleanArray>, expected: String): List<String> {
        val out = mutableListOf<String>()
        val n = g.size
        if (n != SIZE) return listOf("the size is $n, not $SIZE (version 4)")
        fun at(x: Int, y: Int) = g[y][x]

        // The finder patterns and their light separators.
        for ((r0, c0) in listOf(0 to 0, 0 to n - 7, n - 7 to 0)) {
            for (dr in 0..6) for (dc in 0..6) {
                val want = dr == 0 || dr == 6 || dc == 0 || dc == 6 || (dr in 2..4 && dc in 2..4)
                if (g[r0 + dr][c0 + dc] != want) out += "finder at $r0,$c0 wrong at $dr,$dc"
            }
        }
        for (i in 0..7) {
            for ((r, c) in listOf(7 to i, i to 7, 7 to n - 1 - i, i to n - 8, n - 8 to i, n - 1 - i to 7)) if (g[r][c]) out += "separator dark at $r,$c"
        }
        // The timing lines, the alignment pattern and the dark module.
        for (i in 8..n - 9) {
            if (g[6][i] != (i % 2 == 0)) out += "timing row wrong at $i"
            if (g[i][6] != (i % 2 == 0)) out += "timing column wrong at $i"
        }
        for (dr in -2..2) for (dc in -2..2) {
            if (g[26 + dr][26 + dc] != (maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc)) != 1)) out += "alignment pattern wrong at $dr,$dc"
        }
        if (!at(8, n - 8)) out += "the dark module is light"

        // The two copies of the format bits.
        var one = 0
        var two = 0
        for (i in 0..14) {
            val (x1, y1) = when {
                i <= 5 -> 8 to i
                i == 6 -> 8 to 7
                i == 7 -> 8 to 8
                i == 8 -> 7 to 8
                else -> 14 - i to 8
            }
            val (x2, y2) = if (i <= 7) n - 1 - i to 8 else 8 to n - 15 + i
            if (at(x1, y1)) one = one or (1 shl i)
            if (at(x2, y2)) two = two or (1 shl i)
        }
        if (one != two) out += "the two copies of the format bits differ"
        // Error correction M is 0b00: the five data bits are 00 and the mask.
        val mask = (0..7).firstOrNull { formatWord(it) == one }
        if (mask == null) return out + "the format bits are not valid for level M and a mask"

        // The data, read through the mask in the zigzag of the standard.
        val bits = ArrayList<Boolean>()
        var upward = true
        var col = n - 1
        while (col > 0) {
            if (col == 6) col--
            for (i in 0 until n) {
                val r = if (upward) n - 1 - i else i
                for (c in intArrayOf(col, col - 1)) if (!isFunction(n, r, c)) bits += g[r][c] != masked(mask, r, c)
            }
            upward = !upward
            col -= 2
        }
        if (bits.size != TOTAL_CODEWORDS * 8 + 7) return out + "the code has ${bits.size} data modules"
        if (bits.drop(TOTAL_CODEWORDS * 8).any { it }) out += "a remainder bit is set"
        val cw = IntArray(TOTAL_CODEWORDS) { k -> (0 until 8).fold(0) { acc, b -> (acc shl 1) or (if (bits[k * 8 + b]) 1 else 0) } }
        val blocks = (0 until 2).map { b -> IntArray(DATA_PER_BLOCK) { k -> cw[2 * k + b] } }
        val stream = blocks.flatMap { it.toList() }.fold("") { acc, b -> acc + b.toString(2).padStart(8, '0') }
        if (stream.substring(0, 4) != "0100") out += "the mode is not byte"
        val length = stream.substring(4, 12).toInt(2)
        if (12 + 8 * length > stream.length) {
            out += "the length of the text, $length, goes past the data"
        } else {
            val text = String(ByteArray(length) { stream.substring(12 + 8 * it, 20 + 8 * it).toInt(2).toByte() }, Charsets.ISO_8859_1)
            if (text != expected) out += "the code says '$text', not '$expected'"
        }
        for ((b, block) in blocks.withIndex()) {
            val ec = errorCodewords(block)
            for (k in 0 until EC_PER_BLOCK) if (cw[2 * DATA_PER_BLOCK + 2 * k + b] != ec[k]) out += "error correction codeword $k of block $b is wrong"
        }
        return out
    }

    // ---- the tests -----------------------------------------------------------------------------------------------------------------------------

    @Test
    fun `the drawable is a square of 37 modules, version 4 with a margin of 2, and the code is right`() {
        val g = parse(xml)
        assertEquals("version 4 is 33 modules", SIZE, g.size)
        assertEquals("a square", g.size, g[0].size)
        assertEquals(emptyList<String>(), problems(g, expectedText))
    }

    @Test
    fun `the code carries the wallet link with the owner's address and nothing else`() {
        assertEquals("bitcoin:BC1QY9HKL6GDR279HHFSYMQFYFQY7QWL59AZLD2852", expectedText)
        assertEquals("bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852", Donation.ADDRESS)
        assertTrue("the drawable says what it carries", xml.contains("The donation QR code: $expectedText"))
        assertTrue("version 4, level M", xml.contains("version 4, error correction M"))
        val script = File(src, "../scripts/dev/qr_doacao.py").takeIf { it.isFile } ?: File("../scripts/dev/qr_doacao.py")
        if (script.isFile) {
            val text = script.readText()
            assertTrue(text.contains("ADDRESS = \"${Donation.ADDRESS}\""))
            assertTrue(text.contains("PAYLOAD = \"bitcoin:\" + ADDRESS.upper()"))
            assertTrue(text.contains("error=\"m\""))
            assertTrue(text.contains("MARGIN = 2"))
        }
    }

    @Test
    fun `the colours are the dark of the app on its ivory`() {
        assertTrue(xml.contains("android:fillColor=\"#ECE7DD\""))
        assertTrue(xml.contains("android:fillColor=\"#121212\""))
    }

    @Test
    fun `any single module wrong, in the finders, the timing, the format bits, the data or the error correction, is found`() {
        val g = parse(xml)
        var flips = 0
        for (r in g.indices) for (c in g.indices) {
            val bad = copyOf(g)
            bad[r][c] = !bad[r][c]
            flips++
            assertTrue("the module at row $r column $c flipped goes unnoticed", problems(bad, expectedText).isNotEmpty())
        }
        assertEquals(SIZE * SIZE, flips)
    }

    @Test
    fun `a code for another text is not this one`() {
        val g = parse(xml)
        assertTrue(problems(g, "bitcoin:BC1QY9HKL6GDR279HHFSYMQFYFQY7QWL59AZLD2853").isNotEmpty())
        assertTrue("the checker sees a drawable of another size", problems(Array(29) { BooleanArray(29) }, expectedText).isNotEmpty())
    }

    @Test
    fun `a margin run or a stray path in the drawable is refused`() {
        val inMargin = xml.replace("M2,2h7v1h-7z", "M0,2h9v1h-9z")
        assertThrows(AssertionError::class.java) { parse(inMargin) }
        val stray = xml.replace("</vector>", "    <path android:fillColor=\"#FF0000\" android:pathData=\"M0,0h1v1h-1z\" />\n</vector>")
        assertThrows(AssertionError::class.java) { parse(stray) }
    }

    private companion object {
        const val MARGIN = 2
        const val SIZE = 33
        const val TOTAL_CODEWORDS = 100
        const val DATA_PER_BLOCK = 32
        const val EC_PER_BLOCK = 18
    }
}
