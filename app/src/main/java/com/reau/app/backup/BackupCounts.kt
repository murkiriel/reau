package com.reau.app.backup

import android.content.Context
import com.reau.app.bikes.BikeCopy
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperStore
import com.reau.app.card.motion.MotionReaders
import com.reau.app.trips.TripStore
import com.reau.app.trips.TripWatch

/** How many of each a backup has: one made now, or the file that is being looked at. */
internal data class BackupCounts(val trips: Int, val bikes: Int, val pictures: Int) {
    constructor(summary: BackupSummary) : this(summary.trips, summary.bikes, summary.pictures.good)

    companion object {
        /** What a backup made now would have, by what goes in it: nothing of it is written. Not for the main thread. */
        fun of(app: Context): BackupCounts {
            val pictures = BackupPictures(WallpaperImaging.galleryOf(app), WallpaperExamples.entryIds, PictureLook({ false }, { false })) {
                WallpaperStore(it, WallpaperImaging, decoder = MotionReaders)
            }
            return of(TripWatch.store(app), pictures.entries())
        }

        /** The same of the trips and motorcycles of [store], with the files of the pictures: one too short to be a trip does not go, nor does a motorcycle that nothing tells from another. */
        fun of(store: TripStore, pictures: List<BackupEntry>): BackupCounts =
            BackupCounts(store.entries().size, store.book?.all().orEmpty().count(BikeCopy::has), picturesIn(pictures))

        /** Works out ahead what a backup takes longest in before its first trip ([BikeCopy.ready]). Not for the main thread; [goOn] throws when nobody waits for it. */
        fun ready(app: Context, goOn: () -> Unit) {
            TripWatch.store(app).book?.let { BikeCopy.ready(it, goOn) }
        }

        /** Each picture has its framing in the file, whatever else it has. */
        fun picturesIn(entries: List<BackupEntry>): Int = entries.count { it.name.endsWith("/${WallpaperStore.PARAMS}") }
    }
}
