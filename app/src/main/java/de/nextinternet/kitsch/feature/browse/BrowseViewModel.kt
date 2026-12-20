package de.nextinternet.kitsch.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.data.auth.EncryptedAuthTokenStore
import de.nextinternet.kitsch.data.repository.CatalogRepository
import de.nextinternet.kitsch.data.repository.LibraryRepository
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.domain.model.BrowsePriceFilter
import de.nextinternet.kitsch.domain.model.BrowseSort
import de.nextinternet.kitsch.domain.model.GameSummary
import de.nextinternet.kitsch.feature.navigation.TabCategoryMemory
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

data class CategoryFeedState(
    val games: List<GameSummary> = emptyList(),
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val currentPage: Int = 1,
    val hasMorePages: Boolean = true,
    val errorMessage: String? = null,
    val hasLoaded: Boolean = false
)

data class BrowseUiState(
    val games: List<GameSummary> = emptyList(),
    val categoryFeeds: Map<BrowseSort, CategoryFeedState> = emptyMap(),
    val installedGameIds: Set<Long> = emptySet(),
    val installedGameUrls: Set<String> = emptySet(),
    val ownedGameIds: Set<Long> = emptySet(),
    val ownedGameUrls: Set<String> = emptySet(),
    val selectedSort: BrowseSort = BrowseSort.POPULAR,
    val selectedTags: List<String> = emptyList(),
    val priceFilter: BrowsePriceFilter = BrowsePriceFilter.ALL,
    val allowNsfwContent: Boolean = false,
    val noAiOnly: Boolean = false,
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
    val hasActiveFilters: Boolean
        get() = selectedTags.isNotEmpty() || priceFilter != BrowsePriceFilter.ALL

    val isCategoryMode: Boolean
        get() = !isSearching && !hasActiveFilters

    fun feedFor(sort: BrowseSort): CategoryFeedState =
        categoryFeeds[sort] ?: CategoryFeedState()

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
    data class LoadNextPage(val sort: BrowseSort? = null) : BrowseUiEvent
    data class SelectSort(val sort: BrowseSort) : BrowseUiEvent
    data class SelectPriceFilter(val priceFilter: BrowsePriceFilter) : BrowseUiEvent
    data class ToggleTag(val tagSlug: String) : BrowseUiEvent
    data class SetSingleTag(val tagSlug: String) : BrowseUiEvent
    data object ClearTags : BrowseUiEvent
    data object ClearFilters : BrowseUiEvent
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
    private val userPreferencesStore: UserPreferencesStore,
    private val tabCategoryMemory: TabCategoryMemory
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        BrowseUiState(selectedSort = tabCategoryMemory.browseSort)
    )
    val uiState: StateFlow<BrowseUiState> = _uiState.asStateFlow()

    private var filteredLoadJob: Job? = null
    private var filteredNextPageJob: Job? = null
    private val categoryLoadJobs = mutableMapOf<BrowseSort, Job>()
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
                userPreferencesStore.noAiOnly
            ) { allowNsfw, noAiOnly -> allowNsfw to noAiOnly }
                .distinctUntilChanged()
                .collect { (allowNsfw, noAiOnly) ->
                    val current = _uiState.value
                    val changed = hasInitialized && (
                        current.allowNsfwContent != allowNsfw ||
                            current.noAiOnly != noAiOnly
                        )
                    if (changed) {
                        categoryLoadJobs.values.forEach { it.cancel() }
                        categoryLoadJobs.clear()
                    }
                    _uiState.update { state ->
                        val cleanedTags = if (allowNsfw) {
                            state.selectedTags
                        } else {
                            state.selectedTags.filterNot { it == "nsfw" || it == "adult" }
                        }
                        state.copy(
                            allowNsfwContent = allowNsfw,
                            noAiOnly = noAiOnly,
                            selectedTags = cleanedTags,
                            categoryFeeds = if (changed) emptyMap() else state.categoryFeeds
                        )
                    }
                    if (!hasInitialized || changed) {
                        hasInitialized = true
                        val updated = _uiState.value
                        if (!updated.isCategoryMode) {
                            loadFilteredInitialPage(isRefresh = false)
                        } else {
                            loadCategoryInitialPage(updated.selectedSort, isRefresh = false)
                        }
                    }
                }
        }
    }

    fun onEvent(event: BrowseUiEvent) {
        when (event) {
            BrowseUiEvent.Refresh -> {
                val state = _uiState.value
                if (!state.isCategoryMode) {
                    loadFilteredInitialPage(isRefresh = true)
                } else {
                    loadCategoryInitialPage(state.selectedSort, isRefresh = true)
                }
            }
            is BrowseUiEvent.LoadNextPage -> {
                val state = _uiState.value
                val targetSort = event.sort
                if (targetSort != null) {
                    loadCategoryNextPage(targetSort)
                } else if (state.isCategoryMode) {
                    loadCategoryNextPage(state.selectedSort)
                } else {
                    loadFilteredNextPage()
                }
            }
            is BrowseUiEvent.SelectSort -> {
                tabCategoryMemory.browseSort = event.sort
                val state = _uiState.value
                val leavingFiltered = !state.isCategoryMode || state.searchQuery.isNotBlank()
                if (state.selectedSort != event.sort || leavingFiltered) {
                    searchDebounceJob?.cancel()
                    _uiState.update {
                        it.copy(
                            selectedSort = event.sort,
                            selectedTags = emptyList(),
                            priceFilter = BrowsePriceFilter.ALL,
                            searchQuery = "",
                            isSearching = false
                        )
                    }
                    loadCategoryInitialPage(event.sort, isRefresh = false)
                }
            }
            is BrowseUiEvent.SelectPriceFilter -> {
                if (_uiState.value.priceFilter != event.priceFilter) {
                    _uiState.update { it.copy(priceFilter = event.priceFilter) }
                    val updated = _uiState.value
                    if (updated.isCategoryMode) {
                        loadCategoryInitialPage(updated.selectedSort, isRefresh = false)
                    } else {
                        loadFilteredInitialPage(isRefresh = false)
                    }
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
                    val updated = _uiState.value
                    if (updated.isCategoryMode) {
                        loadCategoryInitialPage(updated.selectedSort, isRefresh = false)
                    } else {
                        loadFilteredInitialPage(isRefresh = false)
                    }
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
                    loadFilteredInitialPage(isRefresh = false)
                }
            }
            BrowseUiEvent.ClearTags -> {
                if (_uiState.value.selectedTags.isNotEmpty()) {
                    _uiState.update { it.copy(selectedTags = emptyList()) }
                    val updated = _uiState.value
                    if (updated.isCategoryMode) {
                        loadCategoryInitialPage(updated.selectedSort, isRefresh = false)
                    } else {
                        loadFilteredInitialPage(isRefresh = false)
                    }
                }
            }
            BrowseUiEvent.ClearFilters -> {
                if (_uiState.value.hasActiveFilters) {
                    _uiState.update {
                        it.copy(
                            selectedTags = emptyList(),
                            priceFilter = BrowsePriceFilter.ALL
                        )
                    }
                    val updated = _uiState.value
                    if (updated.isCategoryMode) {
                        loadCategoryInitialPage(updated.selectedSort, isRefresh = false)
                    } else {
                        loadFilteredInitialPage(isRefresh = false)
                    }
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
        tabCategoryMemory.browseSort = BrowseSort.POPULAR
        _uiState.update {
            it.copy(
                selectedSort = BrowseSort.POPULAR,
                selectedTags = emptyList(),
                priceFilter = BrowsePriceFilter.ALL,
                searchQuery = "",
                isSearching = false,
                showTagSheet = false
            )
        }
        loadCategoryInitialPage(BrowseSort.POPULAR, isRefresh = false)
    }

    private fun handleSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed == _uiState.value.searchQuery) return
        _uiState.update { it.copy(searchQuery = trimmed, isSearching = trimmed.isNotBlank()) }
        searchDebounceJob?.cancel()
        if (trimmed.isBlank()) {
            val state = _uiState.value
            if (!state.isCategoryMode) {
                loadFilteredInitialPage(isRefresh = false)
            } else {
                loadCategoryInitialPage(state.selectedSort, isRefresh = false)
            }
            return
        }
        searchDebounceJob = viewModelScope.launch {
            delay(350.milliseconds)
            loadFilteredInitialPage(isRefresh = false)
        }
    }

    private fun updateCategoryFeed(
        sort: BrowseSort,
        transform: (CategoryFeedState) -> CategoryFeedState
    ) {
        _uiState.update { state ->
            val current = state.categoryFeeds[sort] ?: CategoryFeedState()
            state.copy(categoryFeeds = state.categoryFeeds + (sort to transform(current)))
        }
    }

    private fun loadCategoryInitialPage(sort: BrowseSort, isRefresh: Boolean) {
        val existing = _uiState.value.categoryFeeds[sort]
        if (!isRefresh && existing != null && (existing.hasLoaded || existing.isLoading)) {
            return
        }
        categoryLoadJobs[sort]?.cancel()
        categoryLoadJobs[sort] = viewModelScope.launch {
            val allowNsfw = _uiState.value.allowNsfwContent
            val noAiOnly = _uiState.value.noAiOnly
            updateCategoryFeed(sort) { feed ->
                feed.copy(
                    games = if (isRefresh) feed.games else emptyList(),
                    isLoading = !isRefresh,
                    isRefreshing = isRefresh,
                    errorMessage = null,
                    currentPage = 1,
                    hasMorePages = true
                )
            }
            val result = catalogRepository.fetchBrowsePage(
                sort = sort,
                tagSlugs = emptyList(),
                page = 1,
                allowNsfw = allowNsfw,
                noAiOnly = noAiOnly
            )
            result.onSuccess { items ->
                val uniqueItems = items.distinctBy { it.url }
                updateCategoryFeed(sort) { feed ->
                    feed.copy(
                        games = uniqueItems,
                        isLoading = false,
                        isRefreshing = false,
                        currentPage = 1,
                        hasMorePages = uniqueItems.size >= 24,
                        errorMessage = null,
                        hasLoaded = true
                    )
                }
            }.onFailure { error ->
                updateCategoryFeed(sort) { feed ->
                    feed.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = error.message ?: "Unable to load games"
                    )
                }
            }
        }
    }

    private fun loadCategoryNextPage(sort: BrowseSort) {
        val feed = _uiState.value.feedFor(sort)
        if (feed.isLoading || feed.isRefreshing || feed.isLoadingMore || !feed.hasMorePages) return
        val nextPage = feed.currentPage + 1
        val allowNsfw = _uiState.value.allowNsfwContent
        val noAiOnly = _uiState.value.noAiOnly
        viewModelScope.launch {
            updateCategoryFeed(sort) { it.copy(isLoadingMore = true) }
            val result = catalogRepository.fetchBrowsePage(
                sort = sort,
                tagSlugs = emptyList(),
                page = nextPage,
                allowNsfw = allowNsfw,
                noAiOnly = noAiOnly
            )
            result.onSuccess { newItems ->
                updateCategoryFeed(sort) { current ->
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
                updateCategoryFeed(sort) { it.copy(isLoadingMore = false) }
            }
        }
    }

    private fun loadFilteredInitialPage(isRefresh: Boolean) {
        filteredLoadJob?.cancel()
        filteredNextPageJob?.cancel()
        filteredLoadJob = viewModelScope.launch {
            val state = _uiState.value
            _uiState.update {
                it.copy(
                    games = if (isRefresh) it.games else emptyList(),
                    isLoading = !isRefresh,
                    isRefreshing = isRefresh,
                    isLoadingMore = false,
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
                    priceFilter = state.priceFilter
                )
            } else {
                catalogRepository.fetchBrowsePage(
                    sort = state.selectedSort,
                    tagSlugs = state.selectedTags,
                    page = 1,
                    allowNsfw = state.allowNsfwContent,
                    priceFilter = state.priceFilter,
                    noAiOnly = state.noAiOnly
                )
            }
            result.onSuccess { items ->
                val uniqueItems = items.distinctBy { it.url }
                _uiState.update {
                    it.copy(
                        games = uniqueItems,
                        isLoading = false,
                        isRefreshing = false,
                        currentPage = 1,
                        hasMorePages = uniqueItems.size >= 24,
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

    private fun loadFilteredNextPage() {
        val state = _uiState.value
        if (state.isLoading || state.isRefreshing || state.isLoadingMore || !state.hasMorePages) return
        val nextPage = state.currentPage + 1
        filteredNextPageJob?.cancel()
        filteredNextPageJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true) }
            val result = if (state.isSearching && state.searchQuery.isNotBlank()) {
                catalogRepository.searchAndroidGames(
                    query = state.searchQuery,
                    page = nextPage,
                    allowNsfw = state.allowNsfwContent,
                    priceFilter = state.priceFilter
                )
            } else {
                catalogRepository.fetchBrowsePage(
                    sort = state.selectedSort,
                    tagSlugs = state.selectedTags,
                    page = nextPage,
                    allowNsfw = state.allowNsfwContent,
                    priceFilter = state.priceFilter,
                    noAiOnly = state.noAiOnly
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
