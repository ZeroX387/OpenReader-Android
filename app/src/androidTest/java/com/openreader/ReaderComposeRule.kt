package com.openreader

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import kotlinx.coroutines.test.StandardTestDispatcher

// The default unconfined test dispatcher can resume recomposition on the
// worker that finished parsing or pagination. Queue continuations for the
// Compose test clock instead, so layout cannot race draw or disposal.
@OptIn(ExperimentalTestApi::class)
internal fun readerComposeRule() =
    createEmptyComposeRule(effectContext = StandardTestDispatcher())
