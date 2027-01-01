package com.xsgovo.handwrite.feature.library

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xsgovo.handwrite.R
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.document.SettingsRepository
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.DomainResult
import com.xsgovo.handwrite.core.model.FolderId
import com.xsgovo.handwrite.core.model.LibraryFolder
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.Serializable
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal enum class LibraryOrder(@StringRes val label: Int, val comparator: Comparator<Document>) {
    MODIFIED(R.string.library_modified, compareByDescending { it.modifiedAtEpochMillis }),
    CREATED(R.string.library_created, compareByDescending { it.createdAtEpochMillis }),
    NAME(R.string.library_name, compareBy { it.name.normalizedKey }),
}

internal sealed interface LibraryLocation : Serializable {
    data object All : LibraryLocation
    data object Unfiled : LibraryLocation
    data object Trash : LibraryLocation
    data class Folder(val id: Long) : LibraryLocation
}

internal data class LibraryUiState(
    val loading: Boolean = true,
    val failed: Boolean = false,
    val location: LibraryLocation = LibraryLocation.All,
    val folders: List<LibraryFolder> = emptyList(),
    val counts: Map<LibraryLocation, Int> = emptyMap(),
    val hasDocuments: Boolean = false,
    val documents: List<Document> = emptyList(),
) {
    val inTrash get() = location == LibraryLocation.Trash
    val folderId get() = (location as? LibraryLocation.Folder)?.id
}

@HiltViewModel
internal class LibraryViewModel @Inject constructor(
    private val repository: DocumentRepository,
    private val settings: SettingsRepository,
    val thumbnails: LibraryThumbnails,
    savedState: SavedStateHandle,
) : ViewModel() {
    val query = savedState.getMutableStateFlow("query", "")
    val order = savedState.getMutableStateFlow("order", LibraryOrder.MODIFIED)
    private val location = savedState.getMutableStateFlow<LibraryLocation>("location", LibraryLocation.All)
    private val writing = MutableStateFlow(false)
    val busy = writing.asStateFlow()
    private val retry = Channel<Unit>(Channel.CONFLATED)
    private val messages = Channel<Int>(Channel.BUFFERED)
    val effects = messages.receiveAsFlow()

    val state = combine(
        repository.observeDocuments(includeTrashed = true).onEach { documents ->
            viewModelScope.launch { thumbnails.removeMissing(documents) }
        },
        repository.observeFolders(), location, query, order,
    ) { documents, folders, selected, text, sort ->
        val key = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        val counts = mutableMapOf<LibraryLocation, Int>()
        val matching = mutableListOf<Document>()
        for (document in documents) {
            val folder = document.folderId
            val category = when {
                document.trashedAtEpochMillis != null -> LibraryLocation.Trash
                folder == null -> LibraryLocation.Unfiled
                else -> LibraryLocation.Folder(folder.value)
            }
            counts[category] = counts.getOrDefault(category, 0) + 1
            if (selected == category || (selected == LibraryLocation.All && category != LibraryLocation.Trash)) {
                matching += document
            }
        }
        counts[LibraryLocation.All] = documents.size - counts.getOrDefault(LibraryLocation.Trash, 0)
        val comparator = if (selected == LibraryLocation.Trash) {
            compareByDescending<Document> { it.trashedAtEpochMillis }
        } else sort.comparator
        LibraryUiState(
            loading = false,
            location = selected,
            folders = folders,
            counts = counts,
            hasDocuments = matching.isNotEmpty(),
            documents = matching.filter { key in it.name.normalizedKey }
                .sortedWith(comparator.thenByDescending { it.id.value }),
        )
    }.retryWhen { _, _ ->
        emit(LibraryUiState(loading = false, failed = true))
        retry.receive()
        emit(LibraryUiState())
        true
    }.flowOn(Dispatchers.Default).stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(), LibraryUiState(),
    )

    fun retryLoad() {
        retry.trySend(Unit)
    }

    fun select(target: LibraryLocation) {
        query.value = ""
        location.value = target
    }

    fun createFolder(name: DisplayName, moveId: DocumentId? = null) = write(R.string.library_folder_failed) {
        val result = repository.createFolder(name, moveId)
        if (result is DomainResult.Success) {
            select(LibraryLocation.Folder(result.value.value))
        }
        result
    }

    fun renameFolder(folder: LibraryFolder, name: DisplayName) = write(R.string.library_folder_failed) {
        repository.renameFolder(folder.id, name)
    }

    fun deleteFolder(folder: LibraryFolder) = write(R.string.library_folder_failed) {
        val result = repository.deleteFolder(folder.id)
        if (result is DomainResult.Success && location.value == LibraryLocation.Folder(folder.id.value)) {
            select(LibraryLocation.All)
        }
        result
    }

    fun move(id: DocumentId, folder: FolderId?) = write(R.string.library_move_failed) {
        val result = repository.moveDocument(id, folder)
        if (result is DomainResult.Success) messages.send(R.string.library_moved)
        result
    }

    fun rename(id: DocumentId, name: DisplayName) = write(R.string.library_rename_failed) {
        repository.renameDocument(id, name)
    }

    fun trash(id: DocumentId) = write(R.string.library_trash_failed) {
        val result = repository.trashDocument(id)
        if (result is DomainResult.Success) {
            settings.update { if (it.lastOpenedDocumentId == id) it.copy(lastOpenedDocumentId = null) else it }
            messages.send(R.string.library_trashed)
        }
        result
    }

    fun restore(id: DocumentId) = write(R.string.library_restore_failed) {
        val result = repository.restoreDocument(id)
        if (result is DomainResult.Success) messages.send(R.string.library_restored)
        result
    }

    fun purge(ids: List<DocumentId>) = write(R.string.library_delete_failed) {
        repository.purgeTrash(ids).also { result ->
            if (result is DomainResult.Success) thumbnails.remove(ids)
        }
    }

    private fun write(@StringRes error: Int, operation: suspend () -> DomainResult<*>) {
        if (writing.value) return
        viewModelScope.launch {
            writing.value = true
            try {
                if (operation() is DomainResult.Failure) messages.send(error)
            } finally {
                writing.value = false
            }
        }
    }
}
