package com.xsgovo.handwrite.feature.library

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.R
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.Document
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun LibraryDocumentCard(
    document: Document,
    thumbnails: LibraryThumbnails,
    enabled: Boolean,
    onOpen: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(9.dp)
    val more = stringResource(R.string.library_more, document.name.value)
    Column(
        modifier.fillMaxWidth().combinedClickable(
            enabled = enabled,
            onClick = if (document.trashedAtEpochMillis == null) onOpen else onMore,
            onLongClickLabel = more,
            onLongClick = onMore,
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(210f / 297f)
                .shadow(2.dp, shape)
                .clip(shape)
                .background(colors.surfaceContainer)
                .border(1.dp, colors.outlineVariant.copy(alpha = 0.45f), shape),
            contentAlignment = Alignment.Center,
        ) {
            key(document) {
                val image by produceState<Bitmap?>(thumbnails.peek(document)) {
                    if (value == null) value = thumbnails.load(document)
                }
                val preview = image
                if (preview != null) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        alignment = Alignment.TopCenter,
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    HandwriteIcon(HandwriteIcons.NoteDocument, null, size = 36.dp, tint = colors.outline)
                }
            }
        }
        Row(
            modifier = Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                document.name.value,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onMore, enabled = enabled, modifier = Modifier.size(24.dp)) {
                HandwriteIcon(HandwriteIcons.ChevronDown, more, size = 18.dp, tint = colors.onSurfaceVariant)
            }
        }
        val date = DATE_FORMAT.format(Instant.ofEpochMilli(document.trashedAtEpochMillis ?: document.modifiedAtEpochMillis))
        Text(
            if (document.trashedAtEpochMillis == null) date else stringResource(R.string.library_trashed_at, date),
            modifier = Modifier.padding(top = 3.dp),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant.copy(alpha = 0.76f),
            textAlign = TextAlign.Center,
        )
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/M/d").withZone(ZoneId.systemDefault())
