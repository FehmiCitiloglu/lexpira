package com.lexpira.feature.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lexpira.core.common.i18n.currentStrings
import com.lexpira.core.common.preferences.LibrarySort
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.document.DocumentId
import com.lexpira.core.document.DocumentRepository
import com.lexpira.core.document.LibraryDocument
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: DocumentRepository,
    private val preferencesStore: UserPreferencesStore,
) : ViewModel() {

    data class UiState(
        val documents: List<LibraryDocument> = emptyList(),
        val sort: LibrarySort = LibrarySort.RECENTLY_OPENED,
        val searchQuery: String = "",
        val isLoading: Boolean = true,
        val message: String? = null,
    )

    private val searchQuery = MutableStateFlow("")
    private val message = MutableStateFlow<String?>(null)
    private val copyImports = MutableStateFlow(true)

    val uiState: StateFlow<UiState> = combine(
        combine(
            preferencesStore.preferences,
            searchQuery,
        ) { prefs, query -> prefs to query }
            .flatMapLatest { (prefs, query) ->
                copyImports.value = prefs.copyImportedDocuments
                val docs = if (query.isBlank()) {
                    repository.observeLibrary(prefs.librarySort)
                } else {
                    repository.search(query)
                }
                combine(docs, message) { list, msg ->
                    Triple(list, prefs.librarySort, msg)
                }
            },
        searchQuery,
    ) { (docs, sort, msg), query ->
        UiState(
            documents = docs,
            sort = sort,
            searchQuery = query,
            isLoading = false,
            message = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UiState(),
    )

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setSort(sort: LibrarySort) {
        viewModelScope.launch { preferencesStore.setLibrarySort(sort) }
    }

    fun importFromUri(uri: Uri, onImported: (String) -> Unit = {}) {
        viewModelScope.launch {
            when (val result = repository.importFromUri(uri, copyToStorage = copyImports.value)) {
                is com.lexpira.core.common.AppResult.Ok -> {
                    message.value = null
                    onImported(result.value.id.value)
                }
                is com.lexpira.core.common.AppResult.Err -> {
                    val strings = preferencesStore.currentStrings()
                    message.value = result.error.toUserMessage(strings.library.importFailedFallback)
                }
            }
        }
    }

    fun delete(documentId: String) {
        viewModelScope.launch {
            repository.delete(DocumentId(documentId))
        }
    }

    fun clearMessage() {
        message.value = null
    }

    private fun com.lexpira.core.common.AppError.toUserMessage(fallback: String): String = when (this) {
        is com.lexpira.core.common.AppError.DocumentCorrupted -> message
        is com.lexpira.core.common.AppError.DocumentProtected -> message
        is com.lexpira.core.common.AppError.PermissionRevoked -> message
        is com.lexpira.core.common.AppError.Storage -> message
        else -> fallback
    }
}