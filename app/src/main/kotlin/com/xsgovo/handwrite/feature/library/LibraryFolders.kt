package com.xsgovo.handwrite.feature.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.R
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.LibraryFolder

private const val SIDEBAR_MILLIS = 280
private val RAIL_WIDTH = 72.dp

private enum class FolderAction { CREATE, RENAME, DELETE }

@Composable
internal fun LibrarySidebar(
    state: LibraryUiState,
    viewModel: LibraryViewModel,
    onSelect: (LibraryLocation) -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
    fullWidth: Dp = Dp.Unspecified,
    expanded: Boolean = true,
    onToggle: (() -> Unit)? = null,
    search: @Composable (Boolean) -> Unit = {},
) {
    val list = rememberLazyListState()
    val railList = rememberLazyListState()
    var action by rememberSaveable { mutableStateOf<FolderAction?>(null) }
    var targetId by rememberSaveable { mutableStateOf<Long?>(null) }
    val target = state.folders.find { it.id.value == targetId }
    val colors = MaterialTheme.colorScheme
    val folderIndex = state.folders.indexOfFirst { it.id.value == state.folderId }
    LaunchedEffect(folderIndex, state.location, expanded) {
        if (expanded && folderIndex >= 0) {
            val index = folderIndex + 4
            if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
        }
    }
    // 文字和搜索框按展开宽度排版，仅改变侧栏的可见宽度。
    val bounds = if (onToggle == null) Modifier.fillMaxWidth() else {
        val width by animateDpAsState(
            if (expanded) fullWidth else RAIL_WIDTH, tween(SIDEBAR_MILLIS), label = "SidebarWidth",
        )
        Modifier.width(width).clipToBounds().wrapContentWidth(Alignment.Start, unbounded = true).width(fullWidth)
    }
    Column(bounds.fillMaxHeight().background(colors.surfaceContainerLow).padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onToggle != null) {
                CuteFlatIconButton(
                    onToggle, HandwriteIcons.Sidebar,
                    stringResource(if (expanded) R.string.library_close_sidebar else R.string.library_open_sidebar),
                )
            } else {
                HandwriteIcon(HandwriteIcons.NoteDocument, null, Modifier.padding(horizontal = 10.dp), size = 26.dp, tint = colors.primary)
            }
            AnimatedVisibility(visible = expanded, enter = fadeIn(), exit = fadeOut()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.library_title), Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    CuteFlatIconButton(onSettings, HandwriteIcons.Settings, stringResource(R.string.library_settings))
                }
            }
        }
        Crossfade(expanded, animationSpec = tween(SIDEBAR_MILLIS), label = "SidebarLabels") { showLabels ->
            Column(if (showLabels) Modifier.fillMaxWidth() else Modifier.width(RAIL_WIDTH - 24.dp)) {
                search(showLabels)
                LazyColumn(
                    state = if (showLabels) list else railList,
                    contentPadding = PaddingValues(vertical = 12.dp),
                ) {
                    item {
                        CategoryRow(state, LibraryLocation.All, stringResource(R.string.library_all), HandwriteIcons.PageManager, onSelect, showLabels)
                    }
                    item {
                        CategoryRow(state, LibraryLocation.Unfiled, stringResource(R.string.library_unfiled), HandwriteIcons.NoteDocument, onSelect, showLabels)
                    }
                    item {
                        CategoryRow(state, LibraryLocation.Trash, stringResource(R.string.library_trash), HandwriteIcons.Delete, onSelect, showLabels)
                    }
                    if (!showLabels && onToggle != null) {
                        item {
                            HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), color = colors.outlineVariant)
                            CuteFlatIconButton(
                                onToggle, HandwriteIcons.FolderOpen, stringResource(R.string.library_folder),
                                selected = state.folderId != null,
                            )
                        }
                        item {
                            CuteFlatIconButton(
                                { action = FolderAction.CREATE }, HandwriteIcons.Add, stringResource(R.string.library_create_folder),
                            )
                        }
                        item {
                            CuteFlatIconButton(onSettings, HandwriteIcons.Settings, stringResource(R.string.library_settings))
                        }
                        return@LazyColumn
                    }
                    item {
                        HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), color = colors.outlineVariant)
                        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.library_folder), Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall, color = colors.onSurfaceVariant,
                            )
                            CuteFlatIconButton(
                                onClick = { action = FolderAction.CREATE },
                                icon = HandwriteIcons.Add,
                                contentDescription = stringResource(R.string.library_create_folder),
                            )
                        }
                    }
                    items(state.folders, key = { it.id.value }) { folder ->
                        CategoryRow(
                            state, LibraryLocation.Folder(folder.id.value), folder.name.value, HandwriteIcons.FolderOpen, onSelect,
                        ) {
                            FolderMenu(folder) {
                                targetId = folder.id.value
                                action = it
                            }
                        }
                    }
                }
            }
        }
    }
    val dismiss = { action = null }
    when (action) {
        FolderAction.CREATE -> LibraryNameDialog(
            title = R.string.library_create_folder,
            folders = state.folders,
            dismiss = dismiss,
        ) { dismiss(); onClose(); viewModel.createFolder(it) }
        FolderAction.RENAME -> if (target != null) {
            LibraryNameDialog(
                title = R.string.library_rename_folder,
                initial = target.name.value,
                folders = state.folders.filterNot { it.id == target.id },
                dismiss = dismiss,
            ) { dismiss(); viewModel.renameFolder(target, it) }
        }
        FolderAction.DELETE -> if (target != null) {
            ConfirmRemoval(
                title = R.string.library_delete_folder,
                message = stringResource(R.string.library_delete_folder_message, target.name.value),
                dismiss = dismiss,
            ) { viewModel.deleteFolder(target) }
        }
        null -> Unit
    }
}

@Composable
private fun CategoryRow(
    state: LibraryUiState,
    location: LibraryLocation,
    label: String,
    icon: ImageVector,
    onSelect: (LibraryLocation) -> Unit,
    showLabels: Boolean = true,
    menu: (@Composable () -> Unit)? = null,
) {
    val selected = location == state.location
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (selected) colors.primaryContainer else Color.Transparent)
            .selectable(selected = selected) { onSelect(location) }
            .padding(start = 14.dp, end = if (menu == null) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HandwriteIcon(icon, if (showLabels) null else label, size = 20.dp, tint = foreground)
        if (!showLabels) return@Row
        Text(
            label, Modifier.weight(1f).padding(horizontal = 10.dp), color = foreground,
            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            state.counts.getOrDefault(location, 0).toString(),
            style = MaterialTheme.typography.bodySmall,
            color = foreground.copy(alpha = 0.72f),
        )
        menu?.invoke()
    }
}

@Composable
private fun FolderMenu(folder: LibraryFolder, onAction: (FolderAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        CuteFlatIconButton(
            onClick = { expanded = true },
            icon = HandwriteIcons.MoreVert,
            iconSize = 18.dp,
            contentDescription = stringResource(R.string.library_more, folder.name.value),
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_rename_folder)) },
                onClick = { expanded = false; onAction(FolderAction.RENAME) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.library_delete_folder)) },
                onClick = { expanded = false; onAction(FolderAction.DELETE) },
            )
        }
    }
}
