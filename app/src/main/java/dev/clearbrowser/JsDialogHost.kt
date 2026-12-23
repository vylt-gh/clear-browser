package dev.clearbrowser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.clearbrowser.core.engine.JsDialog

/**
 * Presents a page's `alert()`, `confirm()`, `prompt()`, or permission dialog.
 * Guarantees at-most-once settlement so a rapid tap + back/dismiss cannot
 * double-complete the underlying GeckoResult.
 */
@Composable
fun JsDialogHost(
    dialog: JsDialog,
    onDismiss: () -> Unit,
) {
    var input by remember(dialog) {
        mutableStateOf(dialog.defaultValue.orEmpty())
    }
    var answered by remember(dialog) { mutableStateOf(false) }

    fun dismissOnce() {
        if (answered) return
        answered = true
        try {
            dialog.onDismiss()
        } finally {
            onDismiss()
        }
    }

    fun acceptOnce(value: String?) {
        if (answered) return
        answered = true
        try {
            dialog.onAccept(value)
        } finally {
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = ::dismissOnce,
        title = {
            val titleText = dialog.title ?: if (dialog.hasInput) "This page is asking for input." else "Page message"
            Text(text = titleText)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                if (dialog.title != null || !dialog.hasInput) {
                    Text(text = dialog.message)
                }
                if (dialog.hasInput) {
                    if (dialog.title == null && dialog.message.isNotBlank()) {
                        Text(text = dialog.message)
                    }
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { acceptOnce(if (dialog.hasInput) input else null) }) {
                Text(dialog.confirmText)
            }
        },
        dismissButton = if (dialog.withCancel) {
            {
                TextButton(onClick = ::dismissOnce) {
                    Text(dialog.dismissText)
                }
            }
        } else {
            null
        },
    )
}
