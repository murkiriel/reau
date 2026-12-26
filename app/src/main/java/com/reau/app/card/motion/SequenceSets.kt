package com.reau.app.card.motion

/** What a sequence parameter set says of the pictures (ITU-T H.264 and H.265, clauses 7.3): their size, cropped, and the pixels' shape. */
internal object SequenceSets {
    class Size(val width: Int, val height: Int, val shape: Pair<Int, Int>)

    private const val START_CODE_BYTES = 4

    private val PIXEL_SHAPES = listOf(
        1 to 1, 1 to 1, 12 to 11, 10 to 11, 16 to 11, 40 to 33, 24 to 11, 20 to 11, 32 to 11,
        80 to 33, 18 to 11, 15 to 11, 64 to 33, 160 to 99, 4 to 3, 3 to 2, 2 to 1,
    )
    private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

    /** The size (cropped) and the pixels' shape of an H.264 sequence parameter set, with its start code. */
    fun avcSize(sps: ByteArray): Size {
        val r = BitReader(sps, START_CODE_BYTES + 1, escaped = true)
        val profile = r.bits(8)
        r.skip(16)
        r.ue()
        val chroma = if (profile in HIGH_PROFILES) highProfile(r) else 1
        r.ue()
        pictureOrder(r)
        r.ue()
        r.skip(1)
        val across = r.ue() + 1
        val down = r.ue() + 1
        val fields = 2 - r.bit()
        if (fields == 2) r.skip(1)
        r.skip(1)
        val crop = if (r.bit() == 1) IntArray(4) { r.ue() } else IntArray(4)
        val cropX = if (chroma == 1 || chroma == 2) 2 else 1
        val cropY = (if (chroma == 1) 2 else 1) * fields
        val shape = pixelShape(r)
        return Size(across * 16 - cropX * (crop[0] + crop[1]), down * fields * 16 - cropY * (crop[2] + crop[3]), shape)
    }

    /** What the high profiles add: the chroma format (0 also for colour planes coded apart), the depths and the scaling lists. */
    private fun highProfile(r: BitReader): Int {
        var chroma = r.ue()
        if (chroma == 3 && r.bit() == 1) chroma = 0
        r.ue()
        r.ue()
        r.skip(1)
        if (r.bit() == 1) {
            for (i in 0 until if (chroma == 3) 12 else 8) if (r.bit() == 1) scalingList(r, if (i < 6) 16 else 64)
        }
        return chroma
    }

    private fun pictureOrder(r: BitReader) {
        val order = r.ue()
        if (order == 0) r.ue()
        if (order == 1) {
            r.skip(1)
            r.se()
            r.se()
            repeat(r.ue().coerceAtMost(256)) { r.se() }
        }
    }

    /** The video usability information, when there: its first field is the pixels' shape. */
    private fun pixelShape(r: BitReader): Pair<Int, Int> {
        if (r.bit() == 0 || r.bit() == 0) return 1 to 1
        val idc = r.bits(8)
        return if (idc == 255) r.bits(16) to r.bits(16) else PIXEL_SHAPES.getOrElse(idc) { 1 to 1 }
    }

    private fun scalingList(r: BitReader, size: Int) {
        var last = 8
        var next = 8
        for (i in 0 until size) {
            if (next != 0) next = (last + r.se() + 256) % 256
            if (next != 0) last = next
        }
    }

    /** The size (cropped) of an H.265 sequence parameter set, with its start code. */
    fun hevcSize(sps: ByteArray): Size {
        val r = BitReader(sps, START_CODE_BYTES + 2, escaped = true)
        r.skip(4)
        val layers = r.bits(3)
        r.skip(1)
        r.skip(96) // the general profile, tier and level
        val profiles = BooleanArray(layers)
        val levels = BooleanArray(layers)
        for (i in 0 until layers) {
            profiles[i] = r.bit() == 1
            levels[i] = r.bit() == 1
        }
        if (layers > 0) r.skip(2 * (8 - layers))
        for (i in 0 until layers) {
            if (profiles[i]) r.skip(88)
            if (levels[i]) r.skip(8)
        }
        r.ue()
        val chroma = r.ue()
        if (chroma == 3) r.skip(1)
        val width = r.ue()
        val height = r.ue()
        val crop = if (r.bit() == 1) IntArray(4) { r.ue() } else IntArray(4)
        val cropX = if (chroma == 1 || chroma == 2) 2 else 1
        val cropY = if (chroma == 1) 2 else 1
        return Size(width - cropX * (crop[0] + crop[1]), height - cropY * (crop[2] + crop[3]), 1 to 1)
    }
}
