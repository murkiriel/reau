package com.reau.app.backup

import android.content.Context
import android.graphics.BitmapFactory
import android.os.StatFs
import com.reau.app.BuildConfig
import com.reau.app.bikes.projectionOff
import com.reau.app.card.WallpaperExamples
import com.reau.app.card.WallpaperFrame
import com.reau.app.card.WallpaperImaging
import com.reau.app.card.WallpaperStore
import com.reau.app.card.motion.MotionReaders
import com.reau.app.dash.DashConfig
import com.reau.app.service.PrefsRingStep
import com.reau.app.service.PrefsZoom
import com.reau.app.settings.AppLanguage
import com.reau.app.settings.AppLanguages
import com.reau.app.settings.PanelChoice
import com.reau.app.settings.PanelQuestionStore
import com.reau.app.settings.SettingsStore
import com.reau.app.trips.TripWatch
import java.io.File

/** Gives [BackupDesk] what this phone has. */
internal object BackupAndroid {
    private const val FOLDER = "backup"

    /** The app's own folder, which nothing else reads: what was taken from a file waits there for the rider's yes, and for the end of it. */
    fun folderOf(app: Context): File = File(app.filesDir, FOLDER)

    fun deskOf(app: Context): BackupDesk {
        val dev = BuildConfig.DEBUG
        val settings = BackupSettings(app.getSharedPreferences(SettingsStore.FILE, Context.MODE_PRIVATE), dev) { SettingsStore.over(app, it) }
        val look = PictureLook(::isPhoto, ::isFrame)
        // A folder of pictures that is not the gallery's: it says nothing in the log.
        val pictures = BackupPictures(WallpaperImaging.galleryOf(app), WallpaperExamples.entryIds, look) {
            WallpaperStore(it, WallpaperImaging, decoder = MotionReaders)
        }
        val parts = BackupParts(settings, BackupChoices(choicesOf(app), dev), pictures, BackupTrips(TripWatch.store(app)))
        return BackupDesk(folderOf(app), parts, BackupPhone(BuildConfig.VERSION_NAME, dev, { projectionOff(app) }, { freeOn(app) }))
    }

    private fun choicesOf(app: Context): List<BackupChoice> {
        val trips = TripWatch.store(app).choices
        val panel = PanelQuestionStore.open(app)
        return listOf(
            BackupChoice.number("joystick_zoom", PrefsZoom(app)::percent),
            BackupChoice.number("ring_step", PrefsRingStep(app)::step),
            // Only that it was answered: a question that is still to be asked is asked.
            BackupChoice("panel_answered", get = { true.takeIf { panel.question() == PanelChoice.Question.DONE } }) {
                if (it == true) panel.answered()
                false
            },
            BackupChoice.flag("trips_solid", trips::solid),
            BackupChoice.flag("trips_moving", trips::moving),
            BackupChoice.flag("trips_full_hd", trips::fullHd),
            BackupChoice.flag("trips_places", trips::places),
            BackupChoice.flag("trips_signs", trips::signs, devOnly = true),
            BackupChoice.flag("trips_light", trips::light),
            BackupChoice.words("trips_picture_numbers", trips::pictureNumbers),
            BackupChoice.words("trips_video_numbers", trips::videoNumbers),
            BackupChoice("language", last = true, get = { AppLanguages.current(app).tag }) {
                it is String && AppLanguages.keep(app, AppLanguage.fromTag(it))
            },
        )
    }

    private fun freeOn(app: Context): Long = StatFs(app.filesDir.path).availableBytes

    private fun isPhoto(file: File): Boolean =
        sizeOf { BitmapFactory.decodeFile(file.path, it) }.toList().all { it in 1..WallpaperFrame.ORIGINAL_MAX_SIDE }

    private fun isFrame(bytes: ByteArray): Boolean =
        sizeOf { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) } == DashConfig.VIDEO_FRAME.let { it.width to it.height }

    /** The size that a picture says it has, with none of it drawn. */
    private fun sizeOf(read: (BitmapFactory.Options) -> Unit): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        read(options)
        return options.outWidth to options.outHeight
    }
}
