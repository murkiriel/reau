package com.reau.app.devtools

import androidx.compose.runtime.Composable

/** The release build's [FpsCounterRow] and [FpsCounterDialog] (the real ones are in `src/debug`): there is no counter of the test card's frames, and nothing runs. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun FpsCounterRow(onOpen: () -> Unit) = Unit

@Suppress("UNUSED_PARAMETER")
@Composable
fun FpsCounterDialog(onClose: () -> Unit) = Unit
