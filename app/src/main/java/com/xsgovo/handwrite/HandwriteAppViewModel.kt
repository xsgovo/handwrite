package com.xsgovo.handwrite

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.document.SettingsRepository
import com.xsgovo.handwrite.core.model.AppSettings
import com.xsgovo.handwrite.feature.library.LibraryThumbnails
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
internal class HandwriteAppViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val documents: DocumentRepository,
    thumbnails: LibraryThumbnails,
) : ViewModel() {
    init {
        viewModelScope.launch { thumbnails.preload() }
    }

    val settings: StateFlow<AppSettings?> = settingsRepository.settings.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        null,
    )

    suspend fun lastDocument(settings: AppSettings): Long? {
        val id = settings.lastOpenedDocumentId ?: return null
        // 启动时仅查询元数据。读取失败时让文档库显示加载结果，保留原记录供下次重试。
        return documents.observeDocument(id).catch { emit(null) }.first()?.id?.value
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            settingsRepository.update { it.copy(hasCompletedOnboarding = true) }
        }
    }
}
