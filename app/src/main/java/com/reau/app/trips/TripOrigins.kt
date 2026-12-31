package com.reau.app.trips

import java.io.File

/**
 * Where a trip came from, in [dir], each a small empty file beside that of the trip: [RECEIVED], it was opened from a GPX file of someone else and counts in none of the rider's numbers; [UNTIMED], that file had no
 * times, so nothing of its hours, how long it took or how fast it went may be said. Not the mark of a part of a ride ([TripPartials]). One trip of a copy that has them gets them back ([TripCopy]).
 */
internal class TripOrigins(private val dir: File) {
    /** Also true of an untimed one, which only comes that way. */
    fun isReceived(id: Long): Boolean = fileOf(id, RECEIVED).isFile || isUntimed(id)

    fun isUntimed(id: Long): Boolean = fileOf(id, UNTIMED).isFile

    /** The marks that the trip [id] has, as the ends of their files' names. */
    fun of(id: Long): List<String> = MARKS.filter { fileOf(id, it).isFile }

    /** Marks the trip [id] with [extension], one of [MARKS]; false when it could not be written. */
    fun mark(id: Long, extension: String): Boolean {
        dir.mkdirs()
        return fileOf(id, extension).writeWhole { }
    }

    fun erase(id: Long): Boolean = MARKS.map { fileOf(id, it).vanish() }.all { it }

    /** All of them; true when none is left. */
    fun eraseAll(): Boolean = files().map { it.vanish() }.all { it }

    fun bytes(): Long = files().sumOf { it.length() }

    private fun fileOf(id: Long, extension: String) = File(dir, "$id$extension")

    private fun files(): List<File> = dir.listFiles { file -> MARKS.any { it in file.name } }.orEmpty().toList()

    companion object {
        const val RECEIVED = ".received"
        const val UNTIMED = ".untimed"
        val MARKS = listOf(RECEIVED, UNTIMED)
    }
}

/** The starts of the trips recorded or restored as the rider's own, the newest first: the ones that the recorder may go on in and that the place of the bike may be of. */
internal fun TripStore.ownIds(): List<Long> = ids().filterNot(origins::isReceived)
