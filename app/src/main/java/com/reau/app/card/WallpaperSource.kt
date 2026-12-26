package com.reau.app.card

/** What a picture of the gallery is, for the words the screens use for it: a still picture, a video, or an animation (a GIF, an animated WebP or an animated PNG). */
enum class WallpaperKind {
    IMAGE, VIDEO, GIF;

    companion object {
        /** The kind of a moving picture by its [mime] type ([com.reau.app.card.motion.MotionProbe.mime]): the animations REau reads itself are `image/`, everything else is a video. */
        fun ofMime(mime: String): WallpaperKind = if (mime.startsWith("image/")) GIF else VIDEO
    }
}

/**
 * What is kept beside a moving picture once it is converted (`source.txt`): its [kind], the [address] of the rider's original (null when there is none to open again), and the piece
 * ([startMs], [lengthMs]) and framing ([params]) used, so it can be cut again from the original. The original is not copied to be kept. The [address] may tell a file's name: it is never
 * written to a log nor to the diagnostics' zip, and [toString] leaves it out.
 */
data class WallpaperSource(
    val kind: WallpaperKind,
    val address: String? = null,
    val startMs: Long = 0L,
    val lengthMs: Long = 0L,
    val params: WallpaperParams = WallpaperParams.DEFAULT,
) {
    fun serialized(): String = listOf(
        VERSION,
        "kind=${kind.name}",
        "address=${address?.takeIf { '\n' !in it && '\r' !in it }.orEmpty()}",
        "start=$startMs",
        "length=$lengthMs",
        "frame=" + params.serialized(),
    ).joinToString("\n")

    override fun toString(): String = "WallpaperSource($kind, $startMs+$lengthMs ms)"

    companion object {
        private const val VERSION = "source-v1"

        /** What [serialized] wrote; null for a text of another version, empty or damaged at its first line. A field that does not read is its default. */
        fun parse(text: String?): WallpaperSource? {
            val lines = text?.split('\n').orEmpty()
            if (lines.firstOrNull()?.trim() != VERSION) return null
            val fields = lines.drop(1).mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return WallpaperSource(
                kind = WallpaperKind.entries.firstOrNull { it.name == fields["kind"] && it != WallpaperKind.IMAGE } ?: WallpaperKind.VIDEO,
                address = fields["address"]?.trim()?.takeIf { it.isNotEmpty() },
                startMs = fields["start"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                lengthMs = fields["length"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                params = WallpaperParams.parse(fields["frame"]),
            )
        }
    }
}

/**
 * The addresses being read right now (a choice or a re-cut being copied), so that the permission to read one is not given back under the copy's feet. Kept for the process, like
 * [WallpaperCutting].
 */
object WallpaperHeld {
    private val held = HashMap<String, Int>()

    @Synchronized
    fun hold(address: String) {
        held[address] = (held[address] ?: 0) + 1
    }

    @Synchronized
    fun done(address: String) {
        val left = (held[address] ?: return) - 1
        if (left > 0) held[address] = left else held.remove(address)
    }

    @Synchronized
    fun holds(address: String): Boolean = address in held
}
