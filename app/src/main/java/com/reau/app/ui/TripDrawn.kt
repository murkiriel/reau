package com.reau.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One preview drawn at a time: each has a picture of its own in memory, which an old phone cannot hold many of. */
private val drawing = Mutex()

/**
 * What [make] draws, once nothing else is being drawn; not at all when nobody waits for it by then. [make] is given what throws when nobody waits for it any more, to call between one step and the next.
 */
internal suspend fun <T> drawnAlone(make: (alive: () -> Unit) -> T): T = drawing.withLock {
    val here = coroutineContext
    here.ensureActive()
    make { here.ensureActive() }
}

/**
 * What [make] makes out of [keys], off the main thread: null until it is there, and again as soon as one of them is another. What was made out of the ones before is never taken for it, and what [make] is given throws
 * when nobody waits for it any more.
 */
@Composable
internal fun <T : Any> rememberMade(vararg keys: Any?, make: (alive: () -> Unit) -> T): T? = rememberOff(*keys) {
    val here = coroutineContext
    make { here.ensureActive() }
}

/** The same for a preview ([drawnAlone]). */
@Composable
internal fun <T : Any> rememberDrawn(vararg keys: Any?, make: (alive: () -> Unit) -> T): T? = rememberOff(*keys) { drawnAlone(make) }

@Composable
private fun <T : Any> rememberOff(vararg keys: Any?, make: suspend () -> T): T? {
    var made by remember(*keys) { mutableStateOf<T?>(null) }
    LaunchedEffect(*keys) { made = withContext(Dispatchers.IO) { make() } }
    return made
}
