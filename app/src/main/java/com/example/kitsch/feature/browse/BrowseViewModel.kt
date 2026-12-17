package com.example.kitsch.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kitsch.data.auth.EncryptedAuthTokenStore
import com.example.kitsch.data.repository.CatalogRepository
import com.example.kitsch.data.repository.LibraryRepository
import com.example.kitsch.data.settings.UserPreferencesStore
import com.example.kitsch.domain.model.BrowseSort
import com.example.kitsch.domain.model.GameSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

data class BrowseUiState(
    val games: List<GameSummary> = emptyList(),
    val installedGameIds: Set<Long> = emptySet(),
    val installedGameUrls: Set<String> = emptySet(),
    val ownedGameIds: Set<Long> = emptySet(),
    val ownedGameUrls: Set<String> = emptySet(),
    val selectedSort: BrowseSort = BrowseSort.POPULAR,
    val selectedTags: List<String> = emptyList(),
    val allowNsfwContent: Boolean = false,
    val hideAiGames: Boolean = false,
    val searchQuery: String = "",
    val isSearching: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val currentPage: Int = 1,
    val hasMorePages: Boolean = true,
    val showTagSheet: Boolean = false,
    val errorMessage: String? = null
) {
    fun isInstalled(game: GameSummary): Boolean {
        if (game.id > 0L && game.id in installedGameIds) return true
        val normalized = game.url.trim().lowercase().trimEnd('/')
        return normalized.isNotBlank() && normalized in installedGameUrls
    }

    fun isOwned(game: GameSummary): Boolean {
        if (game.id > 0L && game.id in ownedGameIds) return true
        val normalized = game.url.trim().lowercase().trimEnd('/')
        return normalized.isNotBlank() && normalized in ownedGameUrls
    }
}

sealed interface BrowseUiEvent {
    data object Refresh : BrowseUiEvent
    data object LoadNextPage : BrowseUiEvent
    data class SelectSort(val sort: BrowseSort) : BrowseUiEvent
    data class ToggleTag(val tagSlug: String) : BrowseUiEvent
    data class SetSingleTag(val tagSlug: String) : BrowseUiEvent
    data object ClearTags : BrowseUiEvent
    data class SearchQueryChanged(val query: String) : BrowseUiEvent
    data object OpenTagSheet : BrowseUiEvent
    data object DismissTagSheet : BrowseUiEvent
    data object ResetToDefault : BrowseUiEvent
}

@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val catalogRepository: CatalogRepository,
    private val libraryRepository: LibraryRepository,
    private val tokenStore: EncryptedAuthTokenStore,
    private val userPreferencesStore: UserPreferencesStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(BrowseUiState())
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var hasInitialized = false

    init {
        viewModelScope.launch {
            libraryRepository.observeInstalledGames().collect { installed ->
                _uiState.update { state ->
                    state.copy(
                        installedGameIds = installed.map { it.gameId }.filter { it > 0L }.toSet(),
                        installedGameUrls = installed.map { it.gameUrl.trim().lowercase().trimEnd('/') }
                            .filter { it.isNotBlank() }
                            .toSet()
                    )
                }
            }
        }
        viewModelScope.launch {
            libraryRepository.ownedGamesFlow.collect { owned ->
                _uiState.update { state ->
                    state.copy(
                        ownedGameIds = owned.gameIds,
                        ownedGameUrls = owned.normalizedUrls
                    )
                }
            }
        }
        viewModelScope.launch {
            tokenStore.tokensFlow.collect { tokens ->
                if (tokens.isAuthenticated) {
                    libraryRepository.ensureOwnedKeysLoaded()
                } else {
                    libraryRepository.clearOwnedKeysCache()
                }
            }
        }
        viewModelScope.launch {
            combine(
                userPreferencesStore.allowNsfwContent,
                userPreferencesStore.hideAiGames
            ) { allowNsfw, hideAi -> allowNsfw to hideAi }
                .distinctUntilChanged()
                .collect { (allowNsfw, hideAi) ->
                    val current = _uiState.value
                    val changed = hasInitialized &&
                        (current.allowNsfwContent != allowNsfw || current.hideAiGames != hideAi)
                    _uiState.update { state ->
                        val cleanedTags = if (allowNsfw) {
                            state.selectedTags
                        } else {
                            state.selectedTags.filterNot { it == "nsfw" || it == "adult" }
                        }
                        state.copy(
                            allowNsfwContent = allowNsfw,
                            hideAiGames = hideAi,
                            selectedTags = cleanedTags
                        )
                    }
                    if (!hasInitialized || changed) {
                        hasInitialized = true
                        loadInitialPage(isRefresh = false)
                    }
                }
        }
    }

    fun onEvent(event: BrowseUiEvent) {
        when (event) {
            BrowseUiEvent.Refresh -> loadInitialPage(isRefresh = true)
            BrowseUiEvent.LoadNextPage -> loadNextPage()
            is BrowseUiEvent.SelectSort -> {
                if (_uiState.value.selectedSort != event.sort || _uiState.value.selectedTags.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            selectedSort = event.sort,
                            selectedTags = emptyList(),
                            searchQuery = "",
                            isSearching = false
                        )
                    }
                    loadInitialPage(isRefresh = false)
                }
            }
            is BrowseUiEvent.ToggleTag -> {
                val slug = event.tagSlug.trim().lowercase().removePrefix("tag-")
                if (slug.isNotBlank()) {
                    _uiState.update { current ->
                        val updated = if (slug in current.selectedTags) {
                            current.selectedTags - slug
                        } else {
                            current.selectedTags + slug
                        }
                        current.copy(
                            selectedTags = updated,
                            searchQuery = "",
                            isSearching = false
                        )
                    }
                    loadInitialPage(isRefresh = false)
                }
            }
            is BrowseUiEvent.SetSingleTag -> {
                val slug = event.tagSlug.trim().lowercase().removePrefix("tag-")
                if (slug.isNotBlank()) {
                    _uiState.update {
                        it.copy(
                            selectedTags = listOf(slug),
                            showTagSheet = false,
                            searchQuery = "",
                            isSearching = false
                        )
                    }
                    loadInitialPage(isRefresh = false)
                }
            }
            BrowseUiEvent.ClearTags -> {
                if (_uiState.value.selectedTags.isNotEmpty()) {
                    _uiState.update { it.copy(selectedTags = emptyList()) }
                    loadInitialPage(isRefresh = false)
                }
            }
            is BrowseUiEvent.SearchQueryChanged -> handleSearchQuery(event.query)
            BrowseUiEvent.OpenTagSheet -> _uiState.update { it.copy(showTagSheet = true) }
            BrowseUiEvent.DismissTagSheet -> _uiState.update { it.copy(showTagSheet = false) }
            BrowseUiEvent.ResetToDefault -> resetToDefault()
        }
    }

    private fun resetToDefault() {
        searchDebounceJob?.cancel()
        val state = _uiState.value
        val needsReload = state.selectedSort != BrowseSort.POPULAR ||
            state.selectedTags.isNotEmpty() ||
            state.searchQuery.isNotBlank() ||
            state.isSearching
        _uiState.update {
            it.copy(
                selectedSort = BrowseSort.POPULAR,
                selectedTags = emptyList(),
                searchQuery = "",
                isSearching = false,
                showTagSheet = false
            )
        }
        if (needsReload) {
            loadInitialPage(isRefresh = false)
        }
    }

    private fun handleSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed == _uiState.value.searchQuery) return
        _uiState.update { it.copy(searchQuery = trimmed, isSearching = trimmed.isNotBlank()) }
        searchDebounceJob?.cancel()
        searchDebounceJob = viewModelScope.launch {
            delay(350.milliseconds)
            loadInitialPage(isRefresh = false)
        }
    }

    private fun loadInitialPage(isRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val state = _uiState.value
            _uiState.update {
                it.copy(
                    games = if (isRefresh) it.games else emptyList(),
                    isLoading = !isRefresh,
                    isRefreshing = isRefresh,
                    errorMessage = null,
                    currentPage = 1,
                    hasMorePages = true
                )
            }
            val result = if (state.isSearching && state.searchQuery.isNotBlank()) {
                catalogRepository.searchAndroidGames(
                    query = state.searchQuery,
                    page = 1,
                    allowNsfw = state.allowNsfwContent,
                    hideAiGames = state.hideAiGames
                )
            } else {
                catalogRepository.fetchBrowsePage(
                    sort = state.selectedSort,
                    tagSlugs = state.selectedTags,
                    page = 1,
                    allowNsfw = state.allowNsfwContent,
                    hideAiGames = state.hideAiGames
                )
            }
            result.onSuccess { items ->
                _uiState.update {
                    it.copy(
                        games = items,
                        isLoading = false,
                        isRefreshing = false,
                        currentPage = 1,
                        hasMorePages = items.size >= 24,
                        errorMessage = null
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = error.message ?: "Unable to load games"
                    )
                }
            }
        }
    }

    private fun loadNextPage() {
        val state = _uiState.value
        if (state.isLoading || state.isRefreshing || state.isLoadingMore || !state.hasMorePages) return
        val nextPage = state.currentPage + 1
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val result = if (state.isSearching && state.searchQuery.isNotBlank()) {
                catalogRepository.searchAndroidGames(
                    query = state.searchQuery,
                    page = nextPage,
                    allowNsfw = state.allowNsfwContent,
                    hideAiGames = state.hideAiGames
                )
            } else {
                catalogRepository.fetchBrowsePage(
                    sort = state.selectedSort,
                    tagSlugs = state.selectedTags,
                    page = nextPage,
                    allowNsfw = state.allowNsfwContent,
                    hideAiGames = state.hideAiGames
                )
            }
            result.onSuccess { newItems ->
                _uiState.update { current ->
                    val existingUrls = current.games.mapTo(HashSet()) { it.url }
                    val uniqueNew = newItems.filter { it.url !in existingUrls }
                    current.copy(
                        games = current.games + uniqueNew,
                        currentPage = nextPage,
                        isLoadingMore = false,
                        hasMorePages = uniqueNew.isNotEmpty()
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingMore = false) }
            }
        }
    }
}
