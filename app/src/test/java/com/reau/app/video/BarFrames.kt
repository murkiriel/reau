package com.reau.app.video

/**
 * Synthetic 64×40 looks of Android Auto 18.3 for the tests of the bar: a varied picture with the floating bar at the right or the left. The colours of the
 * bar and of the assistant's star are values read off the small copy of real recordings (numbers only).
 */
internal object BarFrames {
    const val DAY_MAP = 0xFFFFFF
    const val DAY_APP = 0xECEEED
    const val NIGHT_MAP = 0x0C0F0E
    const val NIGHT_APP = 0x1D1F1E

    /** The star's cells as (column in the bar, row, colour): by day and by night. */
    val DAY_STAR = listOf(
        Triple(3, 34, 0xE7D1D1), Triple(4, 34, 0xE3D2DC), Triple(3, 35, 0xADB289), Triple(4, 35, 0x569AF4), Triple(3, 36, 0xCAE4D2),
    )
    val NIGHT_STAR = listOf(
        Triple(3, 34, 0x291C1C), Triple(4, 34, 0x422732), Triple(3, 35, 0x878755), Triple(4, 35, 0x377BD9), Triple(3, 36, 0x17291B),
    )

    /** The grey star of an assistant not ready, by day, with the cell at each side of its middle. */
    val GREY_STAR = listOf(
        Triple(3, 34, 0xE0E3E2), Triple(4, 34, 0xD7D9D7), Triple(2, 35, 0xE9EBE9), Triple(3, 35, 0xB0B3B1), Triple(4, 35, 0xA8ABA9), Triple(5, 35, 0xE4E6E6),
        Triple(3, 36, 0xE1E3E2), Triple(4, 36, 0xD6D8D8),
    )

    fun put(rgba: ByteArray, x: Int, y: Int, colour: Int) {
        val at = (y * PictureLook.SAMPLE_W + x) * 4
        rgba[at] = (colour shr 16).toByte()
        rgba[at + 1] = (colour shr 8).toByte()
        rgba[at + 2] = colour.toByte()
        rgba[at + 3] = -1
    }

    /** A picture of many colours, as a map or a list is in the small copy. */
    fun busy(): ByteArray {
        val rgba = ByteArray(PictureLook.SAMPLE_W * PictureLook.SAMPLE_H * 4)
        for (y in 0 until PictureLook.SAMPLE_H) {
            for (x in 0 until PictureLook.SAMPLE_W) put(rgba, x, y, ((x * 7 + y * 13) % 200 + 30) * 0x010101)
        }
        return rgba
    }

    fun frame(colour: Int, right: Boolean = true, star: List<Triple<Int, Int, Int>> = DAY_STAR, picture: ByteArray = busy()): ByteArray {
        val base = if (right) 56 else 0
        for (y in 0 until PictureLook.SAMPLE_H) {
            for (x in base..base + 7) put(picture, x, y, colour)
        }
        for ((x, y, c) in star) put(picture, base + x, y, c)
        return picture
    }
}
