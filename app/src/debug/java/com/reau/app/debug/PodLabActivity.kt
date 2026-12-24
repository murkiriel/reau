package com.reau.app.debug

import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.core.content.ContextCompat
import com.reau.app.pod.AndroidPodTransport
import com.reau.app.pod.PodClockFormat
import com.reau.app.pod.PodPermissions
import com.reau.app.pod.PodStore
import com.reau.app.settings.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Debug builds only: the pod's lab screen ([PodLabScreen]). Opened from the row of "Tripper Pod instead of the dash" in Settings, which shows its button only with the switch on;
 * if it is opened with the switch off it says so and does nothing. The Bluetooth permissions are asked here, at run time, and only here: when the switch is on and the screen is open. The
 * link is the lab's own: it ends with the screen.
 */
class PodLabActivity : ComponentActivity() {
    private var transport: AndroidPodTransport? = null
    private val missing = MutableStateFlow<List<String>>(emptyList())

    private val asker = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshMissing() }

    private fun refreshMissing() {
        missing.value = PodPermissions.missing(Build.VERSION.SDK_INT) { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val on = SettingsStore.open(this).load().tripperPodInUse()
        val store = PodStore.open(this)
        val link = AndroidPodTransport(this, store)
        transport = link
        val model = PodLabModel(link, store, clockFormat = { PodClockFormat.ofPhone(DateFormat.is24HourFormat(this)) })
        link.observer = model
        refreshMissing()
        if (on && missing.value.isNotEmpty() && savedInstanceState == null) asker.launch(missing.value.toTypedArray())
        setContent {
            val absent = missing.collectAsState().value
            PodLabScreen(
                model,
                PodLabEnvironment(on, absent, PodPermissions.needsLocationSwitch(Build.VERSION.SDK_INT)) { asker.launch(absent.toTypedArray()) },
                onBack = { finish() },
            )
        }
    }

    override fun onDestroy() {
        transport?.let {
            it.stopScan()
            it.disconnect()
            it.listener = null
            it.observer = null
        }
        super.onDestroy()
    }
}
