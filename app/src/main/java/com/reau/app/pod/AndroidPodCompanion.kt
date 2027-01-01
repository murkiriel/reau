package com.reau.app.pod

import android.bluetooth.le.ScanFilter
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.annotation.RequiresApi
import androidx.core.content.edit

/**
 * The reads of the companion-device service that need only a context, so the service (the ride log's line) and the screen use the same ones. Without the service
 * ([PackageManager.FEATURE_COMPANION_DEVICE_SETUP]) there is nothing to read.
 */
internal object PodCompanionCheck {
    internal fun manager(context: Context): CompanionDeviceManager? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)) {
            context.getSystemService(CompanionDeviceManager::class.java)
        } else {
            null
        }

    fun supported(context: Context): Boolean = manager(context) != null

    /** Whether REau has any association. Android 13 changed the call; before it the list of addresses is read only for its size (never kept or logged). */
    fun associated(context: Context): Boolean {
        val manager = manager(context) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            manager.myAssociations.isNotEmpty()
        } else {
            @Suppress("DEPRECATION")
            manager.associations.isNotEmpty()
        }
    }

    /** The request: one device that offers the Pod's service, the same filter as the scan of [AndroidPodTransport]. */
    fun request(): AssociationRequest {
        val scan = ScanFilter.Builder().setServiceUuid(ParcelUuid(PodGatt.SERVICE_UUID)).build()
        return AssociationRequest.Builder().addDeviceFilter(BluetoothLeDeviceFilter.Builder().setScanFilter(scan).build()).setSingleDevice(true).build()
    }
}

/**
 * The Android side of [PodCompanionPort]: the system's search for the Pod and its window. The window is an [IntentSender] that only an activity can start: [launch] starts it
 * (the activity's own launcher) and the activity tells how it ended with [chooserAnswered]. Each search is one [PodAssociationRun], which makes the offer count once and the end once.
 * Android 13 and later have the call with an executor, the earlier ones with a handler.
 */
internal class AndroidPodCompanion(private val context: Context, private val launch: (IntentSender) -> Unit) : PodCompanionPort {
    @Volatile private var run: PodAssociationRun<IntentSender>? = null

    override val supported: Boolean get() = PodCompanionCheck.supported(context)

    override fun associated(): Boolean = PodCompanionCheck.associated(context)

    @Suppress("DEPRECATION", "TooGenericExceptionCaught") // the call of Android 12 and earlier; whatever the system throws is a failed attempt, not a crash
    override fun associate(opened: () -> Unit, done: (PodBackOutcome) -> Unit) {
        val manager = context.getSystemService(CompanionDeviceManager::class.java)
        if (manager == null) return done(PodBackOutcome.FAILED)
        run?.cancel()
        val mine = PodAssociationRun(launch, opened, done)
        run = mine
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                manager.associate(PodCompanionCheck.request(), context.mainExecutor, Callback33(mine))
            } else {
                manager.associate(PodCompanionCheck.request(), Callback(mine), Handler(Looper.getMainLooper()))
            }
        } catch (_: Exception) {
            mine.failed()
        }
    }

    override fun abandon() {
        run?.cancel()
    }

    /** The window ended with [resultCode] (the activity's launcher gives it). False when no search was waiting for it (the app was recreated meanwhile, or the search ended before): nothing was heard. */
    fun chooserAnswered(resultCode: Int): Boolean {
        val waiting = run?.takeUnless { it.finished } ?: return false
        waiting.answered(resultCode)
        return true
    }

    /** Android 12 and earlier: the window is offered with [onDeviceFound]; nothing was found, or it timed out, with [onFailure]. */
    private open class Callback(val run: PodAssociationRun<IntentSender>) : CompanionDeviceManager.Callback() {
        @Deprecated("the older name of the window's offer", ReplaceWith("onAssociationPending"))
        override fun onDeviceFound(chooserLauncher: IntentSender) = run.offered(chooserLauncher)

        override fun onFailure(error: CharSequence?) = run.nothingFound()
    }

    /** Android 13 and later: the window's offer has its own name, and the end of the association too; the run makes the offer count once whichever name the system calls. */
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class Callback33(run: PodAssociationRun<IntentSender>) : Callback(run) {
        override fun onAssociationPending(intentSender: IntentSender) = run.offered(intentSender)

        override fun onAssociationCreated(associationInfo: AssociationInfo) = run.created()
    }
}

/** The refusal kept in a small file of its own: nothing private in it. */
internal class PodBackPrefs(private val prefs: SharedPreferences) : PodBackMemory {
    override var refused: Boolean
        get() = prefs.getBoolean(KEY, false)
        set(value) = prefs.edit { putBoolean(KEY, value) }

    companion object {
        private const val FILE = "pod_back"
        private const val KEY = "refused"

        fun open(context: Context) = PodBackPrefs(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
