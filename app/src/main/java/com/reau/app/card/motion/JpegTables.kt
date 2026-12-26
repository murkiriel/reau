package com.reau.app.card.motion

import java.io.ByteArrayOutputStream

/**
 * The pictures of a Motion JPEG file often come with no Huffman tables, which the format then takes to be the standard ones (ITU-T T.81, annex K, tables K.3 to K.6): they are put back
 * before a picture is handed to the phone.
 */
internal object JpegTables {
    private const val MARK = 0xFF
    private const val HUFFMAN = 0xC4
    private const val SCAN = 0xDA

    /** [jpeg] with the standard tables before its scan, when it brings none; as it is otherwise, or when it is not read as a JPEG. */
    fun completed(jpeg: ByteArray): ByteArray {
        val at = scanWithoutTables(jpeg)
        if (at < 0) return jpeg
        return ByteArrayOutputStream(jpeg.size + STANDARD.size).run {
            write(jpeg, 0, at)
            write(STANDARD)
            write(jpeg, at, jpeg.size - at)
            toByteArray()
        }
    }

    /** Where the scan starts in a picture that says no table before it; -1 otherwise. */
    private fun scanWithoutTables(jpeg: ByteArray): Int {
        var at = 2
        while (at + 4 <= jpeg.size && jpeg[at].toInt() and 0xFF == MARK) {
            when (jpeg[at + 1].toInt() and 0xFF) {
                HUFFMAN -> break
                SCAN -> return at
                MARK -> at++ // a fill byte
                else -> at += 2 + jpeg.big(at + 2, 2).toInt()
            }
        }
        return -1
    }

    private fun hex(text: String): ByteArray = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** One DHT segment with the four tables: for each, its class and number, how many codes of each length from 1 to 16 bits, and the values. */
    private val STANDARD: ByteArray by lazy {
        val luminanceDc = "00" + "00010501010101010100000000000000" + "000102030405060708090a0b"
        val chrominanceDc = "01" + "00030101010101010101010000000000" + "000102030405060708090a0b"
        val luminanceAc = "10" + "0002010303020403050504040000017d" +
            "01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a434445464748494a53" +
            "5455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9ca" +
            "d2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa"
        val chrominanceAc = "11" + "00020102040403040705040400010277" +
            "000102031104052131061241510761711322328108144291a1b1c109233352f0156272d10a162434e125f11718191a262728292a35363738393a434445464748494a" +
            "535455565758595a636465666768696a737475767778797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7" +
            "c8c9cad2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa"
        val tables = hex(luminanceDc + luminanceAc + chrominanceDc + chrominanceAc)
        byteArrayOf(MARK.toByte(), HUFFMAN.toByte(), (tables.size + 2 shr 8).toByte(), (tables.size + 2).toByte()) + tables
    }
}
