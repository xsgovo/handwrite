package com.xsgovo.handwrite.feature.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.rendering.PageText
import kotlin.math.roundToInt

internal data class TextDraft(
    val pageId: PageId?,
    val index: Int,
    val origin: LogicalPoint,
    val width: Int,
    val fontSize: Int,
    val color: Int,
    val anchor: Offset,
    val original: TextElement?,
)

internal fun TextElement.screenRect(transform: CanvasPageTransform): Rect {
    val text = PageText(this)
    val start = transform.pageRect.topLeft + Offset(origin.x.toFloat(), origin.y.toFloat()) * transform.scale
    return Rect(start, start + Offset(text.width, text.height) * transform.scale)
}

internal fun CanvasSlot.textDraft(at: Offset, color: Int, original: TextElement?): TextDraft {
    val page = transform.pageSize
    val point = transform.toLogical(at)
    val size = original?.fontSize ?: (page.width / 36).coerceAtLeast(1)
    val x = point.x.coerceIn(0, (page.width - size * 4).coerceAtLeast(0))
    val y = point.y.coerceIn(0, (page.height - size * 2).coerceAtLeast(0))
    return TextDraft(pageId, index, original?.origin ?: LogicalPoint(x, y), original?.width ?: (page.width - x),
        size, original?.argb ?: color, original?.screenRect(transform)?.topLeft ?: at, original)
}

internal fun Modifier.anchored(point: Offset, above: Boolean) = layout { measurable, constraints ->
    val child = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    val x = if (above) point.x.roundToInt() - child.width / 2 else point.x.roundToInt()
    val y = if (above) point.y.roundToInt() - child.height - 10.dp.roundToPx() else point.y.roundToInt()
    layout(constraints.maxWidth, constraints.maxHeight) {
        child.place(x.coerceIn(0, constraints.maxWidth - child.width), y.coerceIn(0, constraints.maxHeight - child.height))
    }
}

@Composable
internal fun TextInput(draft: TextDraft, onClose: (String?) -> Unit) {
    var value by remember(draft) { mutableStateOf(draft.original?.text.orEmpty()) }
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finish() = onClose(value.takeIf { it.isNotBlank() })
    BackHandler { finish() }
    Box(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.fillMaxSize().clickable { finish() })
        Surface(
            modifier = Modifier.anchored(draft.anchor, above = false).widthIn(max = 390.dp),
            shape = RoundedCornerShape(16.dp), shadowElevation = 6.dp,
        ) {
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = value, onValueChange = { value = it }, maxLines = 5,
                    placeholder = { Text(stringResource(R.string.editor_text_input)) },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).focusRequester(requester),
                )
                CuteFlatIconButton(onClick = { finish() }, icon = HandwriteIcons.Check,
                    contentDescription = stringResource(R.string.editor_apply_edit))
                CuteFlatIconButton(onClick = { onClose(null) }, icon = HandwriteIcons.Close,
                    contentDescription = stringResource(R.string.editor_selection_dismiss))
            }
        }
    }
    LaunchedEffect(draft) {
        requester.requestFocus()
        keyboard?.show()
    }
}
