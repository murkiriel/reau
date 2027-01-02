package com.reau.app.trips

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.TestGps
import android.os.Looper
import com.reau.app.service.Projection
import com.reau.app.service.ProjectionService
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow

/** The Android and the service that the trips see, as a test wants them: the trips are in "trips", under the folder given, and the ride log in "diag". [forget] puts back what is one for the whole app. */
internal class TestAndroid(files: File) {
    var gps: TestGps? = TestGps()

    /** Who asked where the app's files are; and when [broken], nobody is told. */
    var filesAskedOn: Thread? = null
    var broken = false
    val granted = mutableSetOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    val context: Context = object : ContextWrapper(null) {
        override fun getSystemService(name: String): Any? = gps.takeIf { name == Context.LOCATION_SERVICE }

        override fun checkSelfPermission(permission: String) = if (permission in granted) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED

        override fun getApplicationContext(): Context = this

        override fun getNoBackupFilesDir(): File = files

        override fun getCacheDir(): File = File(files, "cache")

        override fun getFilesDir(): File {
            filesAskedOn = Thread.currentThread()
            check(!broken)
            return files
        }
    }

    /** Made without its constructor, which is Android's own. */
    val looper: Looper by lazy {
        val type = Class.forName("sun.misc.Unsafe")
        val unsafe = type.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        type.getMethod("allocateInstance", Class::class.java).invoke(unsafe, Looper::class.java) as Looper
    }

    /** What the service says of the projection, which only it can say. */
    fun project(state: Projection) = flowOf(ProjectionService::class.java, "current").run { value = state }

    /** The kinds of foreground service that Android took it for. */
    fun accept(types: Int) = field(ProjectionService::class.java, "acceptedTypes").setInt(null, types)

    /** Something that the app's one [TripWatch] remembers. */
    fun ofWatch(name: String, value: Any?) = field(TripWatch::class.java, name).set(null, value)

    /** Until the trips' following of the settings has nothing more to do: what it began is over, with no recording watched any more. */
    suspend fun settle() {
        TripWatch.runs?.follow(com.reau.app.settings.REauSettings(tripHistory = false))
        val scope = field(TripWatch::class.java, "scope").get(null) as kotlinx.coroutines.CoroutineScope
        checkNotNull(scope.coroutineContext[kotlinx.coroutines.Job]).children.forEach { it.join() }
    }

    fun forget() {
        project(Projection())
        accept(0)
        for (name in listOf("runs", "kept")) ofWatch(name, null)
        ofWatch("settings", com.reau.app.settings.REauSettings())
        flowOf(TripWatch::class.java, "told").value = TripStatus()
    }

    private fun field(of: Class<*>, name: String) = of.getDeclaredField(name).apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private fun flowOf(of: Class<*>, name: String) = field(of, name).get(null) as MutableStateFlow<Any>
}
