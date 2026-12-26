package com.reau.app.card

/**
 * The gallery of the wallpaper's pictures, as the rider left it, with no Android and no file in it: the pictures of his own ([users], the newest first, each named `u1`, `u2`…), the
 * ones he marked to be shown ([marked]: one is a fixed picture, two or more are the slides), the one the preview and "Ajustar a imagem" look at ([focus]) and the [interval] of the
 * slides. Each picture of his own has a number kept with it ([numbers], the one in "Sua imagem N"): it never changes, whichever other picture is removed, and a new one takes the highest number
 * ever used plus one ([topNumber]). The built-in examples are always in the gallery, after the rider's own, each named `x_` and its own name ([exampleId]); they take a place in the folder only when the rider
 * first marks or looks at one. Every name is a plain word (`[a-z0-9_]`), since it is also the name of the picture's folder.
 */
@Suppress("TooManyFunctions") // one small pure step per thing the rider does to the marks, and the reading and the writing of the file
data class WallpaperGalleryState(
    val users: List<String> = emptyList(),
    val marked: Set<String> = emptySet(),
    val focus: String? = null,
    val interval: SlideInterval = SlideInterval.DEFAULT,
    val nextUser: Int = 1,
    val numbers: Map<String, Int> = emptyMap(),
    val topNumber: Int = 0,
) {
    /** Every picture of the gallery in the order it is shown and played: the rider's own, then the examples ([examples], their names as [exampleId] makes them). */
    fun order(examples: List<String>): List<String> = users + examples

    /** The marked pictures in the gallery's order, those the gallery no longer has left out: the slides, in the order they come. */
    fun playlist(examples: List<String>): List<String> = order(examples).filter { it in marked }

    /**
     * The place of [id] among the slides, from 1, to be shown on its mark; null when it is not one of them, and for anything but slides (with one marked picture or none there is no order to show).
     */
    fun slideNumberOf(id: String, examples: List<String>): Int? {
        val slides = playlist(examples)
        return if (slides.size >= 2) slides.indexOf(id).takeIf { it >= 0 }?.plus(1) else null
    }

    /** The name for the next picture of the rider's own, and the state that has counted it (it is in the gallery only when [withUser] says so). */
    fun reserved(): Pair<WallpaperGalleryState, String> = copy(nextUser = nextUser + 1) to "$USER_PREFIX$nextUser"

    /** With [id] among the rider's own, the newest, and numbered with the highest number ever used plus one. */
    fun withUser(id: String): WallpaperGalleryState {
        if (id in users) return this
        // Never past the largest a file may carry: a file with a number at the limit does not make the count overflow.
        val number = minOf(maxOf(topNumber, numbers.values.maxOrNull() ?: 0), MAX_NUMBER - 1) + 1
        return copy(users = listOf(id) + users, numbers = numbers + (id to number), topNumber = number)
    }

    /** The number shown with the rider's own picture [id] ("Sua imagem N"); the same for as long as the picture is in the gallery. */
    fun numberOf(id: String): Int = numbers[id] ?: (users.size - users.indexOf(id)).coerceAtLeast(1)

    /** [id] marked if it was not, not marked if it was; looking at it when it is now marked. */
    fun toggled(id: String): WallpaperGalleryState =
        if (id in marked) copy(marked = marked - id) else copy(marked = marked + id, focus = id)

    /** [id] is a picture just taken: it is the one marked when there were none or one (it takes the place of the fixed picture), and joins the slides when two or more were marked; looked at either way. */
    fun adopted(id: String): WallpaperGalleryState =
        withUser(id).let { if (it.marked.size >= 2) it.copy(marked = it.marked + id, focus = id) else it.onlyMarked(id) }

    /**
     * [new] (the same moving picture cut again) in the place of [old]: same place among the rider's own, same number, marked and looked at as [old] was. With [old] no longer in the gallery,
     * [new] is a picture just taken ([adopted]).
     */
    fun replaced(old: String, new: String): WallpaperGalleryState {
        if (old !in users) return adopted(new)
        return copy(
            users = users.map { if (it == old) new else it }, marked = if (old in marked) marked - old + new else marked,
            focus = if (focus == old) new else focus, numbers = numbers - old + (new to numberOf(old)),
        )
    }

    /** Only [id] marked (the rider chose that picture to be the wallpaper), and looked at. */
    fun onlyMarked(id: String): WallpaperGalleryState = copy(marked = setOf(id), focus = id)

    /** No picture marked nor looked at: the wallpaper goes back to the default one, and the preview shows it. The pictures stay in the gallery. */
    fun unmarkedAll(): WallpaperGalleryState = copy(marked = emptySet(), focus = null)

    fun focused(id: String): WallpaperGalleryState = copy(focus = id)

    fun withInterval(value: SlideInterval): WallpaperGalleryState = copy(interval = value)

    /** Without [id]: not among the rider's own, not marked, not looked at (the first marked picture, if any, is looked at instead). */
    fun without(id: String): WallpaperGalleryState {
        val left = copy(users = users - id, marked = marked - id, numbers = numbers - id)
        return if (focus == id) left.copy(focus = left.marked.firstOrNull()) else left
    }

    /** The state with only what the gallery knows ([examples] and the rider's own): a name that is not a plain word, or of a picture it does not have, is dropped. */
    fun checked(examples: List<String>): WallpaperGalleryState {
        val goodUsers = users.filter(::isUserId).distinct()
        val known = goodUsers + examples
        val highest = goodUsers.maxOfOrNull { it.removePrefix(USER_PREFIX).toIntOrNull() ?: 0 } ?: 0
        val (kept, top) = numbered(goodUsers)
        return copy(
            users = goodUsers, marked = marked.filter { it in known }.toSet(), focus = focus?.takeIf { it in known }, nextUser = maxOf(nextUser, highest + 1),
            numbers = kept, topNumber = top,
        )
    }

    // The numbers of [goodUsers] (the newest first): the ones kept stay, and a picture that has none (from before the numbers were kept) takes the next, the oldest first, so that those
    // already there are numbered in the order they were shown in.
    private fun numbered(goodUsers: List<String>): Pair<Map<String, Int>, Int> {
        val own = numbers.filterKeys { it in goodUsers }.filterValues { it > 0 }
        var top = maxOf(topNumber, own.values.maxOrNull() ?: 0).coerceAtMost(MAX_NUMBER)
        val given = goodUsers.reversed().filter { it !in own }.associateWith { (++top).coerceAtMost(MAX_NUMBER) }
        return (own + given) to top
    }

    /** The text kept in the gallery's file: a version tag and one line for each field, always in the same order. */
    fun serialized(): String = listOf(
        VERSION,
        "users=${users.joinToString(",")}",
        "marked=${marked.joinToString(",")}",
        "focus=${focus.orEmpty()}",
        "interval=${interval.seconds}",
        "next=$nextUser",
        "numbers=${users.mapNotNull { id -> numbers[id]?.let { "$id:$it" } }.joinToString(",")}",
        "top=$topNumber",
    ).joinToString("\n")

    companion object {
        private const val VERSION = "gallery-v1"
        const val USER_PREFIX = "u"
        const val EXAMPLE_PREFIX = "x_"

        /** The largest number a picture is given (a number kept in a file past it is brought down to it). */
        const val MAX_NUMBER = 999_999

        private val USER_ID = Regex("u[0-9]{1,6}")
        private val ANY_ID = Regex("[a-z0-9_]{1,40}")

        fun isUserId(id: String): Boolean = USER_ID.matches(id)

        /** Whether [id] is a name this gallery could have given (so it is safe as a folder's name). */
        fun isId(id: String): Boolean = ANY_ID.matches(id)

        /** The gallery's name for the built-in example [name]. */
        fun exampleId(name: String): String = EXAMPLE_PREFIX + name

        fun isExample(id: String): Boolean = id.startsWith(EXAMPLE_PREFIX)

        /** Whether [text] is a list of this version at all (whole or not). */
        fun isList(text: String): Boolean = text.lineSequence().first().trim() == VERSION

        /** The state in [text] (what [serialized] wrote); the empty gallery for a text of another version, empty, or that does not read. A field that does not read is its default. */
        fun parse(text: String?): WallpaperGalleryState {
            val lines = text?.lines()?.map { it.trim() }.orEmpty()
            if (text == null || !isList(text)) return WallpaperGalleryState()
            val fields = lines.drop(1).mapNotNull { line -> line.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            fun names(key: String) = fields[key].orEmpty().split(',').filter { it.isNotEmpty() && isId(it) }
            return WallpaperGalleryState(
                users = names("users"),
                marked = names("marked").toSet(),
                focus = fields["focus"]?.takeIf { isId(it) },
                interval = SlideInterval.ofSeconds(fields["interval"]?.toIntOrNull()),
                nextUser = fields["next"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                numbers = fields["numbers"].orEmpty().split(',').mapNotNull { pair ->
                    val part = pair.split(':').takeIf { it.size == 2 && isUserId(it[0]) }
                    part?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { part[0] to it.coerceAtMost(MAX_NUMBER) }
                }.toMap(),
                topNumber = fields["top"]?.toIntOrNull()?.coerceIn(0, MAX_NUMBER) ?: 0,
            )
        }
    }
}

/** What the settings' picture is when the gallery has [marked] pictures marked: the rider's own ([com.reau.app.settings.REauSettings.OWN_CARD]) while any is, the default one when none is any more (the rider took the last mark off). */
fun cardImageFor(marked: Boolean, current: String?): String? = when {
    marked -> com.reau.app.settings.REauSettings.OWN_CARD
    current == com.reau.app.settings.REauSettings.OWN_CARD -> com.reau.app.settings.REauSettings.DEFAULT_CARD
    else -> current
}
