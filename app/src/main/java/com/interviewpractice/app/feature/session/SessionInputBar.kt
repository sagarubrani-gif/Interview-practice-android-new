package com.interviewpractice.app.feature.session

import android.content.ClipDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.interviewpractice.app.core.designsystem.Spacing

/**
 * Text input for asking a question directly, alongside the live listening flow.
 *
 * Includes an explicit paste action. Long-press paste already works in any text field, but a
 * visible button matters here because the common case is pasting a job description or a question
 * copied from elsewhere while mid-session, one-handed.
 *
 * Image paste is deliberately not wired up yet: the AI provider layer currently sends text-only
 * messages, so accepting an image would mean silently dropping it. The button reports what it
 * found instead, which is honest about the current limitation rather than pretending to work.
 */
@Composable
fun SessionInputBar(
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current

    var pasteNotice by remember { mutableStateOf<String?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        pasteNotice?.let { notice ->
            Text(
                text = notice,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Spacing.xs),
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    pasteNotice = null
                },
                placeholder = { Text("Ask or paste a question") },
                shape = MaterialTheme.shapes.medium,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                trailingIcon = {
                    IconButton(
                        onClick = {
                            pasteNotice = pasteFromClipboard(
                                clipboardText = clipboardManager.getText()?.text,
                                hasImage = clipboardHasImage(context),
                                onText = { pasted ->
                                    text = if (text.isBlank()) pasted else "$text $pasted"
                                },
                            )
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentPaste,
                            contentDescription = "Paste from clipboard",
                        )
                    }
                },
                modifier = Modifier.weight(1f),
            )

            IconButton(
                onClick = {
                    onSubmit(text)
                    text = ""
                    pasteNotice = null
                },
                enabled = text.isNotBlank(),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = "Ask",
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * Reads the clipboard, appending any text found.
 *
 * @return a short notice to show the user, or null when text was pasted successfully.
 */
private fun pasteFromClipboard(
    clipboardText: String?,
    hasImage: Boolean,
    onText: (String) -> Unit,
): String? {
    if (!clipboardText.isNullOrBlank()) {
        onText(clipboardText.trim())
        return null
    }

    if (hasImage) {
        return "Images can't be sent yet — only text questions are supported for now."
    }

    return "Clipboard is empty."
}

/** Whether the clipboard currently holds an image, so the user gets a real explanation. */
private fun clipboardHasImage(context: android.content.Context): Boolean {
    val manager = context.getSystemService(android.content.ClipboardManager::class.java)
        ?: return false
    val description = manager.primaryClipDescription ?: return false
    return description.hasMimeType("image/*") ||
        description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)
}
