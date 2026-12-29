package com.reau.app.devtools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable

/** The release build's [FpsCounterRow] and [FpsCounterDialog] (the real ones are in `src/debug`): there is no counter of the test card's frames, and nothing runs.
 * Not restartable: Compose would otherwise make a class for each one's restart, and the audit of the release APK (`scripts/apk_audit.py`) refuses any class here but the stubs. */
@Suppress("UNUSED_PARAMETER")
@Composable
@NonRestartableComposable
fun FpsCounterRow(onOpen: () -> Unit) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
@NonRestartableComposable
fun FpsCounterDialog(onClose: () -> Unit) = Unit
