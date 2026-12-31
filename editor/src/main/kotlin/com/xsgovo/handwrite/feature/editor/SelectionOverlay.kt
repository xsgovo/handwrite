package com.xsgovo.handwrite.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.ImageElement

@Composable
internal fun LassoState.Overlay(edit: EditSelection, elements: ElementsFor, saveText: (TextDraft, String) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val selected = selection
    val target = slot
    val image = selected?.image?.let(::preview)
    val imageRect = if (target != null) image?.screenRect(target.transform) else null
    val frame = crop
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val outline = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 4.dp.toPx())))
            if (lastPoint != null) {
                drawPath(path, color.copy(alpha = 0.10f))
                drawPath(path, color, style = outline)
            }
            if (imageRect != null && image != null) {
                val box = imageRect.translate(offset)
                rotate(image.rotation, box.center) {
                    if (frame != null) {
                        clipRect(frame.left, frame.top, frame.right, frame.bottom, ClipOp.Difference) {
                            drawRect(Color.Black.copy(alpha = 0.46f), box.topLeft, box.size)
                        }
                        drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(2.dp.toPx()))
                        frame.corners().forEach { corner ->
                            drawCircle(Color.White, 10.dp.toPx(), corner)
                            drawCircle(color, 7.dp.toPx(), corner)
                        }
                    } else {
                        drawRect(color, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
                    }
                }
            } else if (selected != null) {
                val box = selected.bounds.translate(offset).inflate(4.dp.toPx())
                drawRect(color.copy(alpha = 0.10f), box.topLeft, box.size)
                drawRect(color, box.topLeft, box.size, style = outline)
            }
        }
        if (selected != null && target != null && !moving && image == selected.image) {
            val anchor = Offset(selected.bounds.center.x, selected.bounds.top)
            Surface(
                modifier = Modifier.anchored(anchor, above = true),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shadowElevation = 4.dp,
            ) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    if (frame != null) {
                        Text(stringResource(R.string.editor_crop_hint), Modifier.padding(start = 12.dp))
                        CuteFlatIconButton(onClick = { finishCrop(edit, true) }, icon = HandwriteIcons.Check,
                            contentDescription = stringResource(R.string.editor_apply_edit))
                        CuteFlatIconButton(onClick = { finishCrop(edit, false) }, icon = HandwriteIcons.Close,
                            contentDescription = stringResource(R.string.editor_selection_dismiss))
                    } else {
                        if (image != null) {
                            val images = elements(target).filterIsInstance<ImageElement>()
                            val index = images.indexOfFirst { it.id == image.id }
                            CuteFlatIconButton(onClick = ::beginCrop, icon = HandwriteIcons.Crop,
                                contentDescription = stringResource(R.string.editor_crop), enabled = pending == null)
                            if (images.size > 1) {
                                for (direction in listOf(1, -1)) {
                                    val neighbor = images.getOrNull(index + direction)
                                    CuteFlatIconButton(
                                        onClick = { neighbor?.let { changeLayer(it, edit) } },
                                        icon = HandwriteIcons.ArrowBack,
                                        modifier = Modifier.rotate(90f * direction),
                                        enabled = neighbor != null && pending == null,
                                        contentDescription = stringResource(
                                            if (direction > 0) R.string.editor_layer_up else R.string.editor_layer_down,
                                        ),
                                    )
                                }
                            }
                        }
                        if (selected.text != null) {
                            CuteFlatIconButton(onClick = ::editText, icon = HandwriteIcons.Pen,
                                contentDescription = stringResource(R.string.editor_edit_text))
                        }
                        CuteFlatIconButton(
                            onClick = { edit(SelectionEdit(selected.elements, emptyList())) { }; clear() },
                            icon = HandwriteIcons.Delete, enabled = pending == null,
                            contentDescription = stringResource(R.string.editor_selection_delete),
                        )
                        CuteFlatIconButton(onClick = ::clear, icon = HandwriteIcons.Close,
                            contentDescription = stringResource(R.string.editor_selection_dismiss))
                    }
                }
            }
        }
        draft?.let { input ->
            TextInput(input) { text ->
                if (text != null) saveText(input, text)
                draft = null
            }
        }
    }
}
