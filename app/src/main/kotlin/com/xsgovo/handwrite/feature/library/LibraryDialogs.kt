package com.xsgovo.handwrite.feature.library

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.R
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.LibraryFolder
import com.xsgovo.handwrite.core.model.NameProblem
import com.xsgovo.handwrite.core.model.NameResult

private enum class NoteAction { MENU, RENAME, MOVE, CREATE_FOLDER, PURGE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NoteActions(
    document: Document,
    folders: List<LibraryFolder>,
    viewModel: LibraryViewModel,
    onExport: (Long) -> Unit,
    dismiss: () -> Unit,
) {
    var action by rememberSaveable(document.id.value) { mutableStateOf(NoteAction.MENU) }
    val id = document.id
    val currentFolder = folders.find { it.id == document.folderId }
    when (action) {
        NoteAction.MENU -> ModalBottomSheet(onDismissRequest = dismiss) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                Text(
                    document.name.value,
                    Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    currentFolder?.name?.value ?: stringResource(R.string.library_unfiled),
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                if (document.trashedAtEpochMillis == null) {
                    ActionRow(R.string.library_rename, HandwriteIcons.Pen) { action = NoteAction.RENAME }
                    ActionRow(R.string.library_move, HandwriteIcons.FolderOpen) { action = NoteAction.MOVE }
                    ActionRow(R.string.library_export, HandwriteIcons.Download) { dismiss(); onExport(id.value) }
                    ActionRow(R.string.library_move_to_trash, HandwriteIcons.Delete, destructive = true) {
                        dismiss()
                        viewModel.trash(id)
                    }
                } else {
                    ActionRow(R.string.library_restore, HandwriteIcons.Undo) { dismiss(); viewModel.restore(id) }
                    ActionRow(R.string.library_delete_document, HandwriteIcons.Delete, destructive = true) {
                        action = NoteAction.PURGE
                    }
                }
            }
        }
        NoteAction.RENAME -> LibraryNameDialog(
            title = R.string.library_rename,
            initial = document.name.value,
            dismiss = dismiss,
        ) {
            dismiss()
            if (it != document.name) viewModel.rename(id, it)
        }
        NoteAction.MOVE -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(R.string.library_move)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FolderChoice(stringResource(R.string.library_unfiled), document.folderId == null) {
                        dismiss()
                        viewModel.move(id, null)
                    }
                    folders.forEach { folder ->
                        FolderChoice(folder.name.value, folder.id == document.folderId) {
                            dismiss()
                            viewModel.move(id, folder.id)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { action = NoteAction.CREATE_FOLDER }) {
                    Text(stringResource(R.string.library_create_folder))
                }
            },
            dismissButton = { CancelButton(dismiss) },
        )
        NoteAction.CREATE_FOLDER -> LibraryNameDialog(
            title = R.string.library_create_folder,
            folders = folders,
            dismiss = dismiss,
        ) {
            dismiss()
            viewModel.createFolder(it, id)
        }
        NoteAction.PURGE -> ConfirmRemoval(
            title = R.string.library_delete_dialog_title,
            message = stringResource(R.string.library_delete_dialog_message, document.name.value),
            dismiss = dismiss,
        ) { viewModel.purge(listOf(id)) }
    }
}

@Composable
private fun FolderChoice(name: String, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(name) },
        leadingContent = { HandwriteIcon(HandwriteIcons.FolderOpen, null) },
        trailingContent = { if (selected) HandwriteIcon(HandwriteIcons.Check, null) },
        modifier = Modifier.clickable(enabled = !selected, onClick = onClick),
    )
}

@Composable
private fun ActionRow(@StringRes title: Int, icon: ImageVector, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    ListItem(
        headlineContent = { Text(stringResource(title), color = color) },
        leadingContent = { HandwriteIcon(icon, null, tint = color) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun LibraryNameDialog(
    @StringRes title: Int,
    initial: String = "",
    folders: List<LibraryFolder>? = null,
    dismiss: () -> Unit,
    onConfirm: (DisplayName) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf(initial) }
    val result = DisplayName.create(input)
    val error = when {
        result is NameResult.Invalid -> when (result.problem) {
            NameProblem.BLANK -> stringResource(R.string.library_blank)
            NameProblem.TOO_LONG -> stringResource(R.string.library_too_long, DisplayName.MAX_CODE_POINTS)
            NameProblem.FORBIDDEN_CHARACTER -> stringResource(R.string.library_invalid)
        }
        result is NameResult.Valid && folders?.any { it.name.normalizedKey == result.name.normalizedKey } == true ->
            stringResource(R.string.library_folder_duplicate)
        else -> null
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(if (folders == null) R.string.library_document_name else R.string.library_folder_name)) },
                isError = error != null && input.isNotEmpty(),
                supportingText = { if (error != null && input.isNotEmpty()) Text(error) },
            )
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = { if (result is NameResult.Valid) onConfirm(result.name) },
            ) { Text(stringResource(R.string.library_save)) }
        },
        dismissButton = { CancelButton(dismiss) },
    )
}

@Composable
internal fun ConfirmRemoval(@StringRes title: Int, message: String, dismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(title)) },
        text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = { dismiss(); onConfirm() }) {
                Text(stringResource(R.string.library_action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { CancelButton(dismiss) },
    )
}

@Composable
private fun CancelButton(onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(R.string.library_action_cancel)) }
}
