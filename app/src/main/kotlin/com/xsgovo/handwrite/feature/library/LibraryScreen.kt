package com.xsgovo.handwrite.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.xsgovo.handwrite.R
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.CuteIconBadge
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.DocumentId
import kotlinx.coroutines.launch

private val NEW_NOTE_INSET = 16.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryRoute(
    welcome: Boolean,
    onNewDocument: (Long?) -> Unit,
    onOpenDocument: (Long) -> Unit,
    onExport: (Long) -> Unit,
    onSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val query by viewModel.query.collectAsState()
    val order by viewModel.order.collectAsState()
    val writing by viewModel.busy.collectAsState()
    val resources = LocalResources.current
    val snackbar = remember { SnackbarHostState() }
    val grid = rememberLazyGridState()
    val focus = LocalFocusManager.current
    var menuId by rememberSaveable { mutableStateOf<Long?>(null) }
    var purgeIds by rememberSaveable { mutableStateOf<LongArray?>(null) }
    val firstUse = welcome && state.location == LibraryLocation.All && !state.hasDocuments && state.folders.isEmpty()

    val drawer = rememberDrawerState(DrawerValue.Closed)
    var expanded by rememberSaveable { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }

    fun closeDrawer() {
        if (drawer.isOpen) scope.launch { drawer.close() }
    }

    fun select(target: LibraryLocation) {
        closeDrawer()
        searching = false
        focus.clearFocus()
        viewModel.select(target)
        grid.requestScrollToItem(0)
    }

    fun changeQuery(value: String) {
        viewModel.query.value = value
        grid.requestScrollToItem(0)
    }

    fun clearSearch() {
        changeQuery("")
        searching = false
        focus.clearFocus()
    }

    fun toggleSearch() {
        if (searching || query.isNotEmpty()) clearSearch() else searching = true
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { snackbar.showSnackbar(resources.getString(it)) }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        val sidebarWidth = (maxWidth * 0.27f).coerceIn(212.dp, 284.dp)
        val sidebarVisible = wide && expanded
        val showSearch = !sidebarVisible && (searching || query.isNotEmpty())
        val canGoBack = showSearch || query.isNotEmpty() || state.location != LibraryLocation.All
        BackHandler(enabled = (wide || !drawer.isOpen) && canGoBack) {
            if (showSearch || query.isNotEmpty()) clearSearch() else select(LibraryLocation.All)
        }
        val main: @Composable () -> Unit = {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.surface,
                floatingActionButton = {
                    if (!state.inTrash && !state.loading && !state.failed) {
                        Box(Modifier.padding(end = NEW_NOTE_INSET, bottom = NEW_NOTE_INSET)) {
                            NewNoteButton(firstUse) {
                                clearSearch()
                                onNewDocument(state.folderId)
                            }
                        }
                    }
                },
                snackbarHost = { SnackbarHost(snackbar) },
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding)) {
                    if (wide) {
                        LibrarySidebar(
                            state, viewModel, ::select, onSettings, ::closeDrawer,
                            fullWidth = sidebarWidth,
                            expanded = expanded,
                            onToggle = {
                                focus.clearFocus()
                                searching = false
                                expanded = !expanded
                            },
                        ) { showField ->
                            if (showField) {
                                LibrarySearch(query, ::changeQuery, ::clearSearch)
                            } else {
                                Box(Modifier.sizeIn(minHeight = 56.dp), contentAlignment = Alignment.Center) {
                                    CuteFlatIconButton(
                                        ::toggleSearch, HandwriteIcons.Search,
                                        stringResource(R.string.library_search), selected = showSearch,
                                    )
                                }
                            }
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                    }
                    Column(Modifier.weight(1f)) {
                        LibraryHeader(
                            state = state,
                            order = order,
                            wide = wide,
                            filtered = query.isNotBlank(),
                            writing = writing,
                            onMenu = {
                                focus.clearFocus()
                                scope.launch { drawer.open() }
                            },
                            onSearch = ::toggleSearch,
                            onOrder = {
                                viewModel.order.value = it
                                grid.requestScrollToItem(0)
                            },
                            onEmptyTrash = { purgeIds = state.documents.map { it.id.value }.toLongArray() },
                        )
                        AnimatedVisibility(visible = showSearch) {
                            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                                LibrarySearch(query, ::changeQuery, ::clearSearch, requestFocus = searching)
                            }
                        }
                        LibraryGrid(
                            state = state,
                            grid = grid,
                            thumbnails = viewModel.thumbnails,
                            firstUse = firstUse,
                            enabled = !writing,
                            onRetry = viewModel::retryLoad,
                            onOpen = onOpenDocument,
                            onMore = { menuId = it },
                        )
                    }
                }
            }
        }
        if (wide) {
            main()
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                drawerContent = {
                    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        LibrarySidebar(
                            state, viewModel, ::select,
                            onSettings = { closeDrawer(); onSettings() },
                            onClose = ::closeDrawer,
                        )
                    }
                },
                content = main,
            )
        }
    }

    menuId?.let { id ->
        state.documents.find { it.id.value == id }?.let { document ->
            NoteActions(document, state.folders, viewModel, onExport, dismiss = { menuId = null })
        }
    }
    purgeIds?.let { ids ->
        ConfirmRemoval(
            title = R.string.library_empty_trash,
            message = stringResource(R.string.library_empty_trash_message, ids.size),
            dismiss = { purgeIds = null },
        ) { viewModel.purge(ids.map(::DocumentId)) }
    }
}

@Composable
private fun LibraryHeader(
    state: LibraryUiState,
    order: LibraryOrder,
    wide: Boolean,
    filtered: Boolean,
    writing: Boolean,
    onMenu: () -> Unit,
    onSearch: () -> Unit,
    onOrder: (LibraryOrder) -> Unit,
    onEmptyTrash: () -> Unit,
) {
    val title = when (state.location) {
        LibraryLocation.All -> stringResource(R.string.library_all)
        LibraryLocation.Unfiled -> stringResource(R.string.library_unfiled)
        LibraryLocation.Trash -> stringResource(R.string.library_trash)
        is LibraryLocation.Folder -> state.folders.find { it.id.value == state.folderId }?.name?.value
            ?: stringResource(R.string.library_folder)
    }
    Row(
        Modifier.fillMaxWidth().sizeIn(minHeight = if (wide) 80.dp else 64.dp)
            .padding(horizontal = if (wide) 24.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!wide) {
            CuteFlatIconButton(onMenu, HandwriteIcons.Menu, stringResource(R.string.library_open_sidebar))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            title, Modifier.weight(1f),
            style = if (wide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        AnimatedVisibility(visible = !wide && (state.hasDocuments || filtered)) {
            CuteFlatIconButton(onSearch, HandwriteIcons.Search, stringResource(R.string.library_search))
        }
        if (state.inTrash) {
            if (state.hasDocuments && !filtered) {
                TextButton(enabled = !writing && state.documents.isNotEmpty(), onClick = onEmptyTrash) {
                    Text(stringResource(R.string.library_empty_trash), color = MaterialTheme.colorScheme.error)
                }
            }
        } else if (state.hasDocuments) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { expanded = true }) {
                    Text(stringResource(order.label))
                    HandwriteIcon(HandwriteIcons.ChevronDown, null, size = 18.dp)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    LibraryOrder.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(stringResource(option.label)) },
                            trailingIcon = { if (order == option) HandwriteIcon(HandwriteIcons.Check, null) },
                            onClick = { expanded = false; onOrder(option) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibrarySearch(
    query: String,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    requestFocus: Boolean = false,
) {
    val requester = remember { FocusRequester() }
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier.fillMaxWidth().focusRequester(requester),
        shape = CircleShape,
        textStyle = MaterialTheme.typography.bodyMedium,
        singleLine = true,
        leadingIcon = { HandwriteIcon(HandwriteIcons.Search, null, size = 20.dp) },
        placeholder = {
            Text(
                stringResource(R.string.library_search), style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingIcon = if (query.isEmpty() && !requestFocus) null else {
            { CuteFlatIconButton(onClear, HandwriteIcons.Close, stringResource(R.string.library_clear_search)) }
        },
    )
    if (requestFocus) LaunchedEffect(Unit) { requester.requestFocus() }
}

@Composable
private fun LibraryGrid(
    state: LibraryUiState,
    grid: LazyGridState,
    thumbnails: LibraryThumbnails,
    firstUse: Boolean,
    enabled: Boolean,
    onRetry: () -> Unit,
    onOpen: (Long) -> Unit,
    onMore: (Long) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val margin = if (maxWidth >= 500.dp) 24.dp else 16.dp
        val cardWidth = when {
            maxWidth < 360.dp -> 132.dp
            maxWidth < 500.dp -> 152.dp
            maxWidth < 600.dp -> 136.dp
            else -> maxOf(148.dp, maxWidth / 7)
        }
        when {
            state.loading -> CircularProgressIndicator()
            state.failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.library_load_failed))
                TextButton(onClick = onRetry) { Text(stringResource(R.string.library_retry)) }
            }
            !state.hasDocuments -> EmptyLibrary(firstUse, state.location)
            state.documents.isEmpty() -> Text(stringResource(R.string.library_no_results))
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(cardWidth),
                state = grid,
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (maxWidth >= 600.dp) 28.dp else 18.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
                contentPadding = PaddingValues(
                    start = margin, end = margin, top = 6.dp, bottom = if (state.inTrash) 28.dp else 116.dp + NEW_NOTE_INSET,
                ),
            ) {
                items(state.documents, key = { it.id.value }) { document ->
                    LibraryDocumentCard(
                        document = document,
                        thumbnails = thumbnails,
                        enabled = enabled,
                        onOpen = { onOpen(document.id.value) },
                        onMore = { onMore(document.id.value) },
                        modifier = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary(welcome: Boolean, location: LibraryLocation) {
    val (title, hint) = when {
        welcome -> R.string.library_welcome_title to R.string.library_welcome_hint
        location == LibraryLocation.Trash -> R.string.library_trash_empty to R.string.library_trash_hint
        location != LibraryLocation.All -> R.string.library_no_notes to R.string.library_folder_hint
        else -> R.string.library_empty_title to R.string.library_empty_hint
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(24.dp)
            .padding(bottom = if (location == LibraryLocation.Trash) 0.dp else 88.dp + NEW_NOTE_INSET),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CuteIconBadge(
            imageVector = when {
                welcome -> HandwriteIcons.Pen
                location == LibraryLocation.Trash -> HandwriteIcons.Delete
                location == LibraryLocation.All -> HandwriteIcons.NoteDocument
                else -> HandwriteIcons.FolderOpen
            },
            contentDescription = null,
            size = 88.dp,
            iconSize = 42.dp,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Text(
            stringResource(title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            stringResource(hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NewNoteButton(welcome: Boolean, onClick: () -> Unit) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        modifier = Modifier.sizeIn(minWidth = 168.dp, minHeight = 72.dp),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        HandwriteIcon(if (welcome) HandwriteIcons.Pen else HandwriteIcons.Add, null, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(if (welcome) R.string.library_start_writing else R.string.library_new_document),
            style = MaterialTheme.typography.titleLarge,
        )
    }
}
