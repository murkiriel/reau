package com.reau.app.backup

import android.content.Context
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperStore
import com.reau.app.card.motion.MotionReaders
import com.reau.app.trips.TripWatch

/** How many of each a backup has: one made now, or the file that is being looked at. */
internal data class BackupCounts(val trips: Int, val bikes: Int, val pictures: Int) {
    constructor(summary: BackupSummary) : this(summary.trips, summary.bikes, summary.pictures.good)

    companion object {
        /** What a backup made now would have, by the names of what goes in it: nothing of it is read whole. Not for the main thread. */
        fun of(app: Context): BackupCounts {
            val trips = TripWatch.store(app)
            val pictures = BackupPictures(WallpaperImaging.galleryOf(app), WallpaperExamples.entryIds, PictureLook({ false }, { false })) {
                WallpaperStore(it, WallpaperImaging, decoder = MotionReaders)
            }
            return BackupCounts(trips.ids().size, trips.book?.all().orEmpty().size, picturesIn(pictures.entries()))
        }

        /** Each picture has its framing in the file, whatever else it has. */
        fun picturesIn(entries: List<BackupEntry>): Int = entries.count { it.name.endsWith("/${WallpaperStore.PARAMS}") }
    }
}
