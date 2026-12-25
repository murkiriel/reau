package com.reau.app.data

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The recording files the recorders hold open: [RecordingsSpace] never removes them. A recorder only adds and removes here, which never waits, so it may be
 * done on the thread that reads or sends.
 */
internal object OpenRecordings {
    private val paths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** [files] are being written (or are about to be): no cleanup removes them until [release], however long since their last write. */
    fun hold(vararg files: File) {
        files.forEach { paths.add(it.absolutePath) }
    }

    fun release(vararg files: File) {
        files.forEach { paths.remove(it.absolutePath) }
    }

    fun holds(file: File): Boolean = file.absolutePath in paths
}
