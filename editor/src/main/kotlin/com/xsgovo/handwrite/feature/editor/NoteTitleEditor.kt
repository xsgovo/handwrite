package com.xsgovo.handwrite.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.NameProblem
import com.xsgovo.handwrite.core.model.NameResult

@Composable
internal fun Modifier.clearTitleFocusOnPress(renaming: Boolean): Modifier {
    if (!renaming) return this
    val focus = LocalFocusManager.current
    return pointerInput(focus) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            focus.clearFocus()
        }
    }
}

@Composable
internal fun RowScope.NoteTitleEditor(initial: String, onFinish: (DisplayName?) -> Unit) {
    var input by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length)))
    }
    val requester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val result = DisplayName.create(input.text)
    val name = (result as? NameResult.Valid)?.name
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.editor_document_name)
    fun finish(value: DisplayName?) {
        focused = false
        onFinish(value)
    }

    BackHandler { finish(null) }
    CuteFlatIconButton(
        icon = HandwriteIcons.Close,
        contentDescription = stringResource(R.string.editor_action_cancel),
        onClick = { finish(null) },
    )
    Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
        BasicTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = label }
                .focusRequester(requester)
                .onFocusChanged {
                    if (it.isFocused) focused = true else if (focused) finish(name)
                },
            textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (name != null) finish(name) }),
        )
        HorizontalDivider(color = if (name == null) colors.error else colors.primary)
        if (result is NameResult.Invalid) {
            val message = when (result.problem) {
                NameProblem.BLANK -> stringResource(R.string.editor_name_blank)
                NameProblem.TOO_LONG -> stringResource(R.string.editor_name_too_long, DisplayName.MAX_CODE_POINTS)
                NameProblem.FORBIDDEN_CHARACTER -> stringResource(R.string.editor_name_invalid)
            }
            Text(message, color = colors.error, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
    CuteFlatIconButton(
        icon = HandwriteIcons.Check,
        contentDescription = stringResource(R.string.editor_save),
        enabled = name != null,
        onClick = { finish(name) },
    )
    LaunchedEffect(requester) { requester.requestFocus() }
}
