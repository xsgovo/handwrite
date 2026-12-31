package com.xsgovo.handwrite.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.rendering.PageText

internal class TextDraft(
    val pageId: PageId?,
    val index: Int,
    val origin: LogicalPoint,
    val width: Int,
    val fontSize: Int,
    val color: Int,
    val original: TextElement?,
) {
    private val initial = original?.text.orEmpty()
    var value by mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    var visibleHeight by mutableIntStateOf(0)
    var saving by mutableStateOf(false)

    // 空行也需要排版高度和光标。占位字符仅存在于本次预览。
    val preview by derivedStateOf {
        val content = value.text.ifBlank { value.text + "\u200B" }
        PageText(original?.copy(text = content) ?: TextElement(
            ElementId(0), pageId ?: PageId(0), 0, origin, width, fontSize, color, content,
        ))
    }

    fun matches(slot: CanvasSlot) = if (pageId != null) pageId == slot.pageId else index == slot.index

    fun lift(transform: CanvasPageTransform): Float {
        if (visibleHeight == 0) return 0f
        val frame = preview.frame(transform)
        val bottom = if (frame.angle == 0f) {
            frame.rect.top + preview.cursorBottom(value.selection.end) * transform.scale
        } else frame.bounds.bottom
        return (bottom + fontSize * transform.scale * 0.5f - visibleHeight).coerceAtLeast(0f)
    }

    fun placeCursor(point: Offset, transform: CanvasPageTransform, padding: Float): Boolean {
        val frame = preview.frame(transform)
        val local = frame.local(point + Offset(0f, lift(transform)))
        if (!frame.rect.inflate(padding).contains(local)) return false
        val relative = (local - frame.rect.topLeft) / transform.scale
        val offset = preview.offsetAt(relative.x, relative.y).coerceIn(0, value.text.length)
        value = value.copy(selection = TextRange(offset))
        return true
    }
}

private fun PageText.frame(transform: CanvasPageTransform): ObjectFrame {
    val start = transform.pageRect.topLeft + Offset(element.origin.x.toFloat(), element.origin.y.toFloat()) * transform.scale
    return ObjectFrame(Rect(start, start + Offset(width, height) * transform.scale), element.rotation)
}

internal fun TextElement.screenRect(transform: CanvasPageTransform) = PageText(this).frame(transform).rect

internal fun CanvasSlot.textDraft(at: Offset, color: Int, original: TextElement?): TextDraft {
    val page = transform.pageSize
    val point = transform.toLogical(at)
    val size = original?.fontSize ?: (page.width / 36).coerceAtLeast(1)
    val x = point.x.coerceIn(0, (page.width - size * 4).coerceAtLeast(0))
    val y = point.y.coerceIn(0, (page.height - size * 2).coerceAtLeast(0))
    return TextDraft(pageId, index, original?.origin ?: LogicalPoint(x, y), original?.width ?: (page.width - x),
        size, original?.argb ?: color, original)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextInput(
    draft: TextDraft,
    transform: CanvasPageTransform?,
    onFinish: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val finish by rememberUpdatedState(onFinish)
    val page by rememberUpdatedState(transform)
    BackHandler { finish() }
    val imeVisible = WindowInsets.isImeVisible
    var keyboardShown by remember(draft) { mutableStateOf(false) }
    LaunchedEffect(imeVisible) {
        if (imeVisible) keyboardShown = true else if (keyboardShown) finish()
    }
    // 由画布绘制文字和光标，这里仅连接软键盘、实体键盘和输入法的组合文本。
    BasicTextField(
        value = draft.value,
        onValueChange = { draft.value = it },
        modifier = Modifier.size(1.dp).focusRequester(requester).drawWithContent { },
    )
    Box(
        Modifier.fillMaxSize().imePadding().onSizeChanged { draft.visibleHeight = it.height }
            .pointerInput(draft) {
                detectTapGestures { point ->
                    if (page?.let { draft.placeCursor(point, it, 10.dp.toPx()) } == true) {
                        keyboard?.show()
                    } else finish()
                }
            },
    )
    LaunchedEffect(draft) {
        requester.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(draft) {
        onDispose { finish() }
    }
}
