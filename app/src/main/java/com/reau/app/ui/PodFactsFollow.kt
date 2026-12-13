package com.reau.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reau.app.pod.PodFacts
import com.reau.app.pod.PodReadings
import com.reau.app.pod.PodStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the pod said (its version and serial) and whether one is kept, for "Dados da moto" of the pod mode. The pod's store (the Keystore's preferences) is opened here, off the main thread, only with the pod mode
 * in force ([podMode]), so the screen knows whether a pod is kept; the dash mode never opens it.
 */
@Composable
internal fun rememberPodFacts(context: Context, podMode: Boolean): PodFacts {
    LaunchedEffect(podMode) {
        if (podMode) withContext(Dispatchers.IO) { runCatching { PodStore.open(context.applicationContext) } }
    }
    return PodReadings.shared.state.collectAsStateWithLifecycle().value
}
