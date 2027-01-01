package com.openreader

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
internal fun rememberGoogleRequest(): (() -> Unit) -> Unit {
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    pending?.let { action ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text("Google ML Kit") },
            text = { Text(uiString(R.string.ml_notice), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({
                pending = null
                GoogleSession.allow()
                action()
            }, Modifier.testTag("mlAllow")) { Text(uiString(R.string.ml_allow)) } },
            dismissButton = { TextButton({ pending = null }, Modifier.testTag("mlCancel")) {
                Text(uiString(R.string.ui_cancel))
            } })
    }
    return { action -> if (GoogleSession.allowed) action() else pending = action }
}
