package com.interviewpractice.app.feature.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.interviewpractice.app.core.designsystem.Spacing
import com.interviewpractice.app.domain.ai.ImageAttachment
import kotlinx.coroutines.launch

/**
 * Text input for asking a question directly, with clipboard paste for both text and images.
 *
 * Paste is an explicit button rather than keyboard content insertion. Gboard only offers image
 * paste to fields that advertise `commitContent` support, and even then it is the keyboard's
 * choice; reading the system clipboard on tap works with any keyboard and needs no unstable API.
 * The trade-off is that Gboard's own paste gesture still shows "does not support image pasting"
 * for this field — the button beside the field is the route that works.
 */
@Composable
fun SessionInputBar(
    onSubmit: (String, List<ImageAttachment>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    var attachment by remember { mutableStateOf<PastedImage?>(null) }
    var isPasting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val imageReader = remember { com.interviewpractice.app.core.ui.ClipboardImageReader() }

    Column(modifier = modifier.fillMaxWidth()) {
        attachment?.let { pasted ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = Spacing.sm),
            ) {
                Box {
                    Image(
                        bitmap = pasted.preview.asImageBitmap(),
                        contentDescription = "Attached image",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                Text(
                    text = "Image attached",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = Spacing.sm),
                )
                IconButton(onClick = { attachment = null }) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove image",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        notice?.let { message ->
            Text(
                text = message,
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
                    notice = null
                },
                placeholder = { Text("Ask, or paste text or a screenshot") },
                shape = MaterialTheme.shapes.medium,
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                trailingIcon = {
                    IconButton(
                        enabled = !isPasting,
                        onClick = {
                            notice = null
                            val clipText = clipboardManager.getText()?.text

                            if (!clipText.isNullOrBlank()) {
                                text = if (text.isBlank()) {
                                    clipText.trim()
                                } else {
                                    "$text ${clipText.trim()}"
                                }
                                return@IconButton
                            }

                            isPasting = true
                            scope.launch {
                                val image = imageReader.read(context)
                                val preview = image?.let { PastedImage.from(it) }
                                isPasting = false

                                if (preview != null) {
                                    attachment = preview
                                } else {
                                    notice = "Nothing to paste."
                                }
                            }
                        },
                    ) {
                        if (isPasting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = "Paste from clipboard",
                            )
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )

            IconButton(
                onClick = {
                    onSubmit(text, listOfNotNull(attachment?.attachment))
                    text = ""
                    attachment = null
                    notice = null
                },
                // An image alone is a valid question - "what is this" is implied by a pasted
                // screenshot of a coding problem.
                enabled = text.isNotBlank() || attachment != null,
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

/** A pasted image plus a decoded thumbnail for the preview strip. */
private data class PastedImage(
    val attachment: ImageAttachment,
    val preview: android.graphics.Bitmap,
) {
    companion object {
        fun from(attachment: ImageAttachment): PastedImage? {
            val bytes = android.util.Base64.decode(
                attachment.base64Data,
                android.util.Base64.NO_WRAP,
            )
            val bitmap = android.graphics.BitmapFactory
                .decodeByteArray(bytes, 0, bytes.size)
                ?: return null
            return PastedImage(attachment, bitmap)
        }
    }
}
