package io.legado.app.feature.explore

import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.legado.app.domain.usecase.SearchAlbumsUseCase
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Stable
data class AlbumItem(
    val url: String, val title: String, val host: String, val cover: String?, val intro: String
)

@Stable
data class AlbumSearchUiState(
    val query: String = "",
    val keyword: String = "",
    val page: Int = 0,
    val albums: ImmutableList<AlbumItem> = persistentListOf(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val more: Boolean = false,
) {
    fun append(items: List<AlbumItem>): AlbumSearchUiState {
        val merged = (albums + items).distinctBy { it.url }.toImmutableList()
        val added = merged.size > albums.size
        return copy(albums = merged, page = if (added) page + 1 else page,
            loading = false, failed = false, more = added)
    }
}

sealed interface AlbumSearchIntent {
    data class Edit(val text: String) : AlbumSearchIntent
    data class Submit(val text: String) : AlbumSearchIntent
    data object Next : AlbumSearchIntent
    data object Retry : AlbumSearchIntent
}

class AlbumSearchViewModel(private val search: SearchAlbumsUseCase) : ViewModel() {
    private val state = MutableStateFlow(AlbumSearchUiState())
    val uiState = state.asStateFlow()
    private var job: Job? = null

    fun onIntent(intent: AlbumSearchIntent) {
        val current = state.value
        when (intent) {
            is AlbumSearchIntent.Edit -> {
                if (intent.text.isEmpty()) {
                    job?.cancel()
                    state.value = AlbumSearchUiState()
                } else state.update { it.copy(query = intent.text) }
                return
            }
            is AlbumSearchIntent.Submit -> {
                val key = intent.text.trim()
                if (key.isEmpty() || current.loading && current.keyword == key) return
                job?.cancel()
                state.value = AlbumSearchUiState(query = key, keyword = key)
            }
            AlbumSearchIntent.Next -> if (!current.more || current.loading || current.failed) return
            AlbumSearchIntent.Retry -> if (!current.failed || current.loading) return
        }
        val request = state.value
        state.update { it.copy(loading = true, failed = false) }
        job = viewModelScope.launch {
            try {
                val items = search(request.keyword, request.page + 1).map {
                    AlbumItem(it.bookUrl, it.name, it.author, it.coverUrl, it.intro.orEmpty().trim())
                }
                ensureActive()
                state.update { it.append(items) }
            } catch (_: Exception) {
                ensureActive()
                state.update { it.copy(loading = false, failed = true) }
            }
        }
    }
}
