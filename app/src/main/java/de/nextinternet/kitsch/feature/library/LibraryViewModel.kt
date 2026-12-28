package de.nextinternet.kitsch.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.installer.InstallEventBus
import de.nextinternet.kitsch.core.installer.InstallOutcome
import de.nextinternet.kitsch.core.network.ItchHttpException
import de.nextinternet.kitsch.data.auth.EncryptedAuthTokenStore
import de.nextinternet.kitsch.data.repository.AvailableGameUpdate
import de.nextinternet.kitsch.data.repository.CachedGameTags
import de.nextinternet.kitsch.data.repository.CachedGameThemes
import de.nextinternet.kitsch.data.repository.DownloadRepository
import de.nextinternet.kitsch.data.repository.LibraryRepository
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.domain.model.CollectionSummary
import de.nextinternet.kitsch.domain.model.GameSummary
import de.nextinternet.kitsch.domain.model.InstalledGameItem
import de.nextinternet.kitsch.domain.model.OwnedGameItem
import de.nextinternet.kitsch.feature.navigation.TabCategoryMemory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryTab(val label: String) {
    OWNED("Owned"),
    COLLECTIONS("Collections"),
    INSTALLED("Installed")
}

enum class LibrarySort(val label: String) {
    RECENT("Recent"),
    NAME("Name"),
    SIZE("Size")
}

data class PendingExternalLibraryUpdate(
    val game: InstalledGameItem,
    val update: AvailableGameUpdate
)

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.INSTALLED,
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val searchQuery: String = "",
    val selectedTags: List<String> = emptyList(),
    val selectedSort: LibrarySort = LibrarySort.RECENT,
    val sortAscending: Boolean = false,
    val showFilterSheet: Boolean = false,
    val ownedGames: List<OwnedGameItem> = emptyList(),
    val collections: List<CollectionSummary> = emptyList(),
    val selectedCollection: CollectionSummary? = null,
    val collectionGames: List<GameSummary> = emptyList(),
    val showCreateCollectionDialog: Boolean = false,
    val isCreatingCollection: Boolean = false,
    val createCollectionError: String? = null,
    val showAddGamesSheet: Boolean = false,
    val isAddingGamesToCollection: Boolean = false,
    val addGamesError: String? = null,
    val selectedCollectionIds: Set<Long> = emptySet(),
    val isDeletingCollections: Boolean = false,
    val installedGames: List<InstalledGameItem> = emptyList(),
    val selectedPackageNames: Set<String> = emptySet(),
    val expandedLibraryView: Boolean = true,
    val enableLibraryCardRecoloring: Boolean = true,
    val cachedGameThemes: CachedGameThemes = CachedGameThemes(),
    val cachedGameTags: CachedGameTags = CachedGameTags(),
    val isCheckingAllUpdates: Boolean = false,
    val checkingUpdateGameIds: Set<Long> = emptySet(),
    val availableUpdates: Map<Long, AvailableGameUpdate> = emptyMap(),
    val activeUpdateTasks: Map<Long, DownloadTaskEntity> = emptyMap(),
    val pendingExternalUpdate: PendingExternalLibraryUpdate? = null,
    val showPullToRefreshHint: Boolean = false,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
) {
    val isCollectionSelectionMode: Boolean
        get() = selectedCollectionIds.isNotEmpty()

    val isSelectionMode: Boolean
        get() = selectedPackageNames.isNotEmpty() || selectedCollectionIds.isNotEmpty()

    val selectedCount: Int
        get() = if (isCollectionSelectionMode) selectedCollectionIds.size else selectedPackageNames.size

    val selectedStorageBytes: Long
        get() = installedGames
            .asSequence()
            .filter { it.packageName in selectedPackageNames }
            .sumOf { it.installedSizeBytes }

    val availableGamesForCollection: List<CollectionCandidateGame>
        get() {
            val byId = LinkedHashMap<Long, CollectionCandidateGame>()
            for (game in installedGames) {
                if (game.gameId <= 0L) continue
                byId[game.gameId] = CollectionCandidateGame(
                    gameId = game.gameId,
                    title = game.title,
                    coverUrl = game.coverUrl,
                    sourceLabel = "Installed"
                )
            }
            for (owned in ownedGames) {
                val id = owned.game.id
                if (id <= 0L) continue
                val existing = byId[id]
                if (existing != null) {
                    byId[id] = existing.copy(
                        coverUrl = existing.coverUrl ?: owned.game.coverUrl,
                        sourceLabel = "Installed · Owned"
                    )
                } else {
                    byId[id] = CollectionCandidateGame(
                        gameId = id,
                        title = owned.game.title,
                        coverUrl = owned.game.coverUrl,
                        sourceLabel = "Owned"
                    )
                }
            }
            return byId.values.sortedBy { it.title.lowercase() }
        }

    val availableLibraryTags: List<String>
        get() {
            val tags = LinkedHashSet<String>()
            for (game in installedGames) {
                tags.addAll(cachedGameTags.resolve(game.gameId, game.gameUrl))
            }
            for (owned in ownedGames) {
                tags.addAll(cachedGameTags.resolve(owned.game.id, owned.game.url))
            }
            for (game in collectionGames) {
                tags.addAll(cachedGameTags.resolve(game.id, game.url))
            }
            return tags.sorted()
        }

    val displayedInstalledGames: List<InstalledGameItem>
        get() {
            val query = searchQuery.trim()
            val filtered = installedGames.filter { game ->
                val gameTags = cachedGameTags.resolve(game.gameId, game.gameUrl)
                val matchesQuery = query.isBlank() ||
                    game.title.contains(query, ignoreCase = true) ||
                    game.packageName.contains(query, ignoreCase = true) ||
                    gameTags.any { it.contains(query, ignoreCase = true) }
                val matchesTags = selectedTags.isEmpty() ||
                    selectedTags.all { tag -> tag in gameTags }
                matchesQuery && matchesTags
            }
            return when (selectedSort) {
                LibrarySort.RECENT -> if (sortAscending) filtered.reversed() else filtered
                LibrarySort.NAME -> if (sortAscending) {
                    filtered.sortedBy { it.title.lowercase() }
                } else {
                    filtered.sortedByDescending { it.title.lowercase() }
                }
                LibrarySort.SIZE -> if (sortAscending) {
                    filtered.sortedWith(
                        compareBy<InstalledGameItem> { it.installedSizeBytes }
                            .thenBy { it.title.lowercase() }
                    )
                } else {
                    filtered.sortedWith(
                        compareByDescending<InstalledGameItem> { it.installedSizeBytes }
                            .thenBy { it.title.lowercase() }
                    )
                }
            }
        }

    val displayedOwnedGames: List<OwnedGameItem>
        get() {
            val query = searchQuery.trim()
            val installedSizes = installedGames.associate { it.gameId to it.installedSizeBytes }
            val filtered = ownedGames.filter { item ->
                val game = item.game
                val gameTags = cachedGameTags.resolve(game.id, game.url)
                val matchesQuery = query.isBlank() ||
                    game.title.contains(query, ignoreCase = true) ||
                    game.author.contains(query, ignoreCase = true) ||
                    gameTags.any { it.contains(query, ignoreCase = true) }
                val matchesTags = selectedTags.isEmpty() ||
                    selectedTags.all { tag -> tag in gameTags }
                matchesQuery && matchesTags
            }
            return when (selectedSort) {
                LibrarySort.RECENT -> if (sortAscending) filtered.reversed() else filtered
                LibrarySort.NAME -> if (sortAscending) {
                    filtered.sortedBy { it.game.title.lowercase() }
                } else {
                    filtered.sortedByDescending { it.game.title.lowercase() }
                }
                LibrarySort.SIZE -> if (sortAscending) {
                    filtered.sortedWith(
                        compareBy<OwnedGameItem> { installedSizes[it.game.id] ?: 0L }
                            .thenBy { it.game.title.lowercase() }
                    )
                } else {
                    filtered.sortedWith(
                        compareByDescending<OwnedGameItem> { installedSizes[it.game.id] ?: 0L }
                            .thenBy { it.game.title.lowercase() }
                    )
                }
            }
        }

    val displayedCollectionGames: List<GameSummary>
        get() {
            val query = searchQuery.trim()
            val installedSizes = installedGames.associate { it.gameId to it.installedSizeBytes }
            val filtered = collectionGames.filter { game ->
                val gameTags = cachedGameTags.resolve(game.id, game.url)
                val matchesQuery = query.isBlank() ||
                    game.title.contains(query, ignoreCase = true) ||
                    game.author.contains(query, ignoreCase = true) ||
                    gameTags.any { it.contains(query, ignoreCase = true) }
                val matchesTags = selectedTags.isEmpty() ||
                    selectedTags.all { tag -> tag in gameTags }
                matchesQuery && matchesTags
            }
            return when (selectedSort) {
                LibrarySort.RECENT -> if (sortAscending) filtered.reversed() else filtered
                LibrarySort.NAME -> if (sortAscending) {
                    filtered.sortedBy { it.title.lowercase() }
                } else {
                    filtered.sortedByDescending { it.title.lowercase() }
                }
                LibrarySort.SIZE -> if (sortAscending) {
                    filtered.sortedWith(
                        compareBy<GameSummary> { installedSizes[it.id] ?: 0L }
                            .thenBy { it.title.lowercase() }
                    )
                } else {
                    filtered.sortedWith(
                        compareByDescending<GameSummary> { installedSizes[it.id] ?: 0L }
                            .thenBy { it.title.lowercase() }
                    )
                }
            }
        }
}

sealed interface LibraryUiEvent {
    data class SelectTab(val tab: LibraryTab) : LibraryUiEvent
    data class SearchQueryChanged(val query: String) : LibraryUiEvent
    data class SelectSort(val sort: LibrarySort) : LibraryUiEvent
    data object ToggleSortDirection : LibraryUiEvent
    data class ToggleTag(val tag: String) : LibraryUiEvent
    data object ClearTags : LibraryUiEvent
    data object OpenFilterSheet : LibraryUiEvent
    data object DismissFilterSheet : LibraryUiEvent
    data object DismissPullToRefreshHint : LibraryUiEvent
    data object Refresh : LibraryUiEvent
    data object SyncInstalled : LibraryUiEvent
    data class ToggleSelectPackage(val packageName: String) : LibraryUiEvent
    data object SelectAllInstalled : LibraryUiEvent
    data class ToggleSelectCollection(val collectionId: Long) : LibraryUiEvent
    data object SelectAllCollections : LibraryUiEvent
    data object DeleteSelectedCollections : LibraryUiEvent
    data object DeleteOpenCollection : LibraryUiEvent
    data object ClearSelection : LibraryUiEvent
    data class OpenCollection(val collection: CollectionSummary) : LibraryUiEvent
    data object CloseCollection : LibraryUiEvent
    data object OpenCreateCollectionDialog : LibraryUiEvent
    data object DismissCreateCollectionDialog : LibraryUiEvent
    data class CreateCollection(
        val title: String,
        val isPrivate: Boolean,
        val gameIds: List<Long> = emptyList()
    ) : LibraryUiEvent
    data object OpenAddGamesSheet : LibraryUiEvent
    data object DismissAddGamesSheet : LibraryUiEvent
    data class AddGamesToSelectedCollection(val gameIds: List<Long>) : LibraryUiEvent
    data object CheckUpdates : LibraryUiEvent
    data class CheckGameUpdate(val game: InstalledGameItem) : LibraryUiEvent
    data class UpdateGame(val game: InstalledGameItem) : LibraryUiEvent
    data object UpdateAll : LibraryUiEvent
    data class InstallUpdateTask(val task: DownloadTaskEntity) : LibraryUiEvent
    data object ConfirmExternalUpdate : LibraryUiEvent
    data object DismissExternalUpdate : LibraryUiEvent
    data class ReportUninstallBatchResult(val packagesWithBytes: Map<String, Long>) : LibraryUiEvent
    data object ClearSnackbar : LibraryUiEvent
}

sealed interface LibraryEffect {
    data object RequestUnknownSourcesPermission : LibraryEffect
    data object NavigateToAuth : LibraryEffect
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val apkInstaller: ApkInstaller,
    private val installEventBus: InstallEventBus,
    private val tokenStore: EncryptedAuthTokenStore,
    private val userPreferencesStore: UserPreferencesStore,
    private val tabCategoryMemory: TabCategoryMemory
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LibraryUiState(selectedTab = tabCategoryMemory.libraryTab)
    )
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<LibraryEffect>(extraBufferCapacity = 2)
    val effects: SharedFlow<LibraryEffect> = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            userPreferencesStore.preferences.collect { prefs ->
                val persistedSort = LibrarySort.entries
                    .firstOrNull { it.name == prefs.librarySort }
                    ?: LibrarySort.RECENT
                _uiState.update {
                    it.copy(
                        expandedLibraryView = !prefs.compactLibraryView,
                        enableLibraryCardRecoloring = prefs.enableLibraryCardRecoloring,
                        selectedSort = persistedSort,
                        sortAscending = prefs.librarySortAscending,
                        showPullToRefreshHint = !prefs.hasSeenLibraryPullToRefreshHint
                    )
                }
                if (prefs.enableLibraryCardRecoloring) {
                    viewModelScope.launch { libraryRepository.backfillMissingInstalledThemes() }
                }
            }
        }
        viewModelScope.launch {
            libraryRepository.observeCachedGameMetadata().collect { metadata ->
                _uiState.update {
                    it.copy(
                        cachedGameThemes = metadata.themes,
                        cachedGameTags = metadata.tags
                    )
                }
            }
        }
        viewModelScope.launch {
            libraryRepository.syncInstalledGames()
        }
        viewModelScope.launch {
            combine(
                libraryRepository.observeInstalledGames(),
                libraryRepository.observeCachedUpdates()
            ) { installed, cachedUpdates ->
                installed to cachedUpdates
            }.collect { (installed, cachedUpdates) ->
                val validPackages = installed.map { it.packageName }.toSet()
                val validGameIds = installed.map { it.gameId }.toSet()
                _uiState.update { state ->
                    state.copy(
                        installedGames = installed,
                        selectedPackageNames = state.selectedPackageNames.intersect(validPackages),
                        availableUpdates = cachedUpdates.filterKeys { it in validGameIds }
                    )
                }
            }
        }
        viewModelScope.launch {
            downloadRepository.observeAllDownloads().collect { tasks ->
                val relevantStatuses = setOf(
                    "QUEUED",
                    "RESOLVING",
                    "DOWNLOADING",
                    "PAUSED",
                    "UNPACKING",
                    "INSTALLING",
                    "COMPLETED"
                )
                val latestByGame = LinkedHashMap<Long, DownloadTaskEntity>()
                for (task in tasks) {
                    if (task.gameId > 0L && task.status in relevantStatuses && !latestByGame.containsKey(task.gameId)) {
                        latestByGame[task.gameId] = task
                    }
                }
                _uiState.update { it.copy(activeUpdateTasks = latestByGame) }
            }
        }
        viewModelScope.launch {
            installEventBus.events.collect { outcome ->
                when (outcome) {
                    is InstallOutcome.Success -> {
                        if (outcome.gameId == de.nextinternet.kitsch.core.installer.InstallResultReceiver.SELF_UPDATE_GAME_ID) {
                            return@collect
                        }
                        libraryRepository.syncInstalledGames()
                        _uiState.update { state ->
                            val shouldNotifyUpdate = outcome.isUpdate || outcome.gameId in state.availableUpdates
                            val updatedTitle = state.installedGames.firstOrNull {
                                it.packageName == outcome.packageName ||
                                    (outcome.gameId > 0L && it.gameId == outcome.gameId)
                            }?.title
                            state.copy(
                                availableUpdates = state.availableUpdates - outcome.gameId,
                                snackbarMessage = if (shouldNotifyUpdate) {
                                    "Updated ${updatedTitle ?: outcome.packageName}"
                                } else {
                                    state.snackbarMessage
                                }
                            )
                        }
                    }
                    is InstallOutcome.Failure -> {
                        _uiState.update { it.copy(snackbarMessage = outcome.message) }
                    }
                }
            }
        }
        viewModelScope.launch {
            tokenStore.tokensFlow.collect { tokens ->
                val isAuthed = tokens.isAuthenticated
                _uiState.update { it.copy(isAuthenticated = isAuthed) }
                if (isAuthed) {
                    refreshRemoteLibrary(isPullRefresh = false)
                } else {
                    _uiState.update {
                        it.copy(
                            ownedGames = emptyList(),
                            collections = emptyList(),
                            selectedCollection = null,
                            collectionGames = emptyList()
                        )
                    }
                }
            }
        }
    }

    fun onEvent(event: LibraryUiEvent) {
        when (event) {
            is LibraryUiEvent.SelectTab -> {
                tabCategoryMemory.libraryTab = event.tab
                _uiState.update {
                    it.copy(
                        selectedTab = event.tab,
                        selectedPackageNames = emptySet(),
                        selectedCollectionIds = emptySet()
                    )
                }
                if (event.tab == LibraryTab.INSTALLED) {
                    viewModelScope.launch { libraryRepository.syncInstalledGames() }
                } else if (_uiState.value.isAuthenticated) {
                    refreshRemoteLibrary(isPullRefresh = false)
                }
            }
            is LibraryUiEvent.SearchQueryChanged -> {
                _uiState.update { it.copy(searchQuery = event.query) }
            }
            is LibraryUiEvent.SelectSort -> {
                val current = _uiState.value
                val nextAscending = if (current.selectedSort == event.sort) {
                    !current.sortAscending
                } else {
                    event.sort == LibrarySort.NAME
                }
                _uiState.update {
                    it.copy(
                        selectedSort = event.sort,
                        sortAscending = nextAscending
                    )
                }
                viewModelScope.launch {
                    userPreferencesStore.setLibrarySort(event.sort.name, nextAscending)
                }
            }
            LibraryUiEvent.ToggleSortDirection -> {
                val current = _uiState.value
                val nextAscending = !current.sortAscending
                _uiState.update { it.copy(sortAscending = nextAscending) }
                viewModelScope.launch {
                    userPreferencesStore.setLibrarySort(current.selectedSort.name, nextAscending)
                }
            }
            is LibraryUiEvent.ToggleTag -> {
                val normalized = event.tag
                    .trim()
                    .lowercase()
                    .removePrefix("#")
                    .replace(Regex("[^a-z0-9]+"), "-")
                    .trim('-')
                if (normalized.isNotBlank()) {
                    _uiState.update { state ->
                        val next = if (normalized in state.selectedTags) {
                            state.selectedTags - normalized
                        } else {
                            state.selectedTags + normalized
                        }
                        state.copy(selectedTags = next)
                    }
                }
            }
            LibraryUiEvent.ClearTags -> {
                _uiState.update { it.copy(selectedTags = emptyList()) }
            }
            LibraryUiEvent.OpenFilterSheet -> {
                _uiState.update { it.copy(showFilterSheet = true) }
            }
            LibraryUiEvent.DismissFilterSheet -> {
                _uiState.update { it.copy(showFilterSheet = false) }
            }
            LibraryUiEvent.DismissPullToRefreshHint -> {
                _uiState.update { it.copy(showPullToRefreshHint = false) }
                viewModelScope.launch {
                    userPreferencesStore.setHasSeenLibraryPullToRefreshHint(true)
                }
            }
            LibraryUiEvent.Refresh -> {
                if (_uiState.value.showPullToRefreshHint) {
                    _uiState.update { it.copy(showPullToRefreshHint = false) }
                    viewModelScope.launch {
                        userPreferencesStore.setHasSeenLibraryPullToRefreshHint(true)
                    }
                }
                val openCollection = _uiState.value.selectedCollection
                if (openCollection != null) {
                    openCollection(openCollection)
                } else if (_uiState.value.selectedTab == LibraryTab.INSTALLED) {
                    viewModelScope.launch { libraryRepository.syncInstalledGames() }
                    checkForUpdates()
                } else {
                    refreshRemoteLibrary(isPullRefresh = true)
                }
            }
            LibraryUiEvent.SyncInstalled -> {
                viewModelScope.launch { libraryRepository.syncInstalledGames() }
            }
            is LibraryUiEvent.ToggleSelectPackage -> {
                _uiState.update { state ->
                    val next = if (event.packageName in state.selectedPackageNames) {
                        state.selectedPackageNames - event.packageName
                    } else {
                        state.selectedPackageNames + event.packageName
                    }
                    state.copy(selectedPackageNames = next, selectedCollectionIds = emptySet())
                }
            }
            LibraryUiEvent.SelectAllInstalled -> {
                _uiState.update { state ->
                    val scopePackages = if (state.selectedCollection != null) {
                        val collectionIds = state.collectionGames.map { it.id }.toSet()
                        state.installedGames
                            .filter { it.gameId in collectionIds }
                            .map { it.packageName }
                            .toSet()
                    } else {
                        state.installedGames.map { it.packageName }.toSet()
                    }
                    val next = if (state.selectedPackageNames.size == scopePackages.size &&
                        scopePackages.isNotEmpty()
                    ) {
                        emptySet()
                    } else {
                        scopePackages
                    }
                    state.copy(selectedPackageNames = next, selectedCollectionIds = emptySet())
                }
            }
            is LibraryUiEvent.ToggleSelectCollection -> {
                _uiState.update { state ->
                    val next = if (event.collectionId in state.selectedCollectionIds) {
                        state.selectedCollectionIds - event.collectionId
                    } else {
                        state.selectedCollectionIds + event.collectionId
                    }
                    state.copy(selectedCollectionIds = next, selectedPackageNames = emptySet())
                }
            }
            LibraryUiEvent.SelectAllCollections -> {
                _uiState.update { state ->
                    val all = state.collections.map { it.id }.toSet()
                    val next = if (state.selectedCollectionIds.size == all.size) emptySet() else all
                    state.copy(selectedCollectionIds = next, selectedPackageNames = emptySet())
                }
            }
            LibraryUiEvent.DeleteSelectedCollections -> deleteSelectedCollections()
            LibraryUiEvent.DeleteOpenCollection -> deleteOpenCollection()
            LibraryUiEvent.ClearSelection -> {
                _uiState.update {
                    it.copy(selectedPackageNames = emptySet(), selectedCollectionIds = emptySet())
                }
            }
            is LibraryUiEvent.OpenCollection -> openCollection(event.collection)
            LibraryUiEvent.CloseCollection -> {
                _uiState.update {
                    it.copy(
                        selectedCollection = null,
                        collectionGames = emptyList(),
                        selectedPackageNames = emptySet()
                    )
                }
            }
            LibraryUiEvent.OpenCreateCollectionDialog -> {
                _uiState.update {
                    it.copy(
                        showCreateCollectionDialog = true,
                        createCollectionError = null
                    )
                }
            }
            LibraryUiEvent.DismissCreateCollectionDialog -> {
                _uiState.update {
                    it.copy(
                        showCreateCollectionDialog = false,
                        isCreatingCollection = false,
                        createCollectionError = null
                    )
                }
            }
            is LibraryUiEvent.CreateCollection -> {
                createCollection(event.title, event.isPrivate, event.gameIds)
            }
            LibraryUiEvent.OpenAddGamesSheet -> {
                _uiState.update {
                    it.copy(
                        showAddGamesSheet = true,
                        addGamesError = null
                    )
                }
            }
            LibraryUiEvent.DismissAddGamesSheet -> {
                _uiState.update {
                    it.copy(
                        showAddGamesSheet = false,
                        isAddingGamesToCollection = false,
                        addGamesError = null
                    )
                }
            }
            is LibraryUiEvent.AddGamesToSelectedCollection -> {
                addGamesToSelectedCollection(event.gameIds)
            }
            LibraryUiEvent.CheckUpdates -> checkForUpdates()
            is LibraryUiEvent.CheckGameUpdate -> checkForSingleGameUpdate(event.game)
            is LibraryUiEvent.UpdateGame -> startUpdateForGame(event.game)
            LibraryUiEvent.UpdateAll -> startAllUpdates()
            is LibraryUiEvent.InstallUpdateTask -> installTask(event.task)
            LibraryUiEvent.ConfirmExternalUpdate -> {
                val pending = _uiState.value.pendingExternalUpdate ?: return
                _uiState.update { it.copy(pendingExternalUpdate = null) }
                enqueueUpdateDownload(pending.game, pending.update)
            }
            LibraryUiEvent.DismissExternalUpdate -> {
                _uiState.update { it.copy(pendingExternalUpdate = null) }
            }
            is LibraryUiEvent.ReportUninstallBatchResult -> {
                reportUninstallBatchResult(event.packagesWithBytes)
            }
            LibraryUiEvent.ClearSnackbar -> _uiState.update { it.copy(snackbarMessage = null) }
        }
    }

    private fun reportUninstallBatchResult(packagesWithBytes: Map<String, Long>) {
        if (packagesWithBytes.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.syncInstalledGames()
            var uninstalledCount = 0
            var freedBytes = 0L
            for ((pkg, bytes) in packagesWithBytes) {
                if (!libraryRepository.isPackageInstalled(pkg)) {
                    uninstalledCount++
                    freedBytes += bytes
                }
            }
            if (uninstalledCount > 0) {
                val gameLabel = if (uninstalledCount == 1) "1 game" else "$uninstalledCount games"
                val message = if (freedBytes > 0L) {
                    "Uninstalled $gameLabel · Freed ${formatStorageSize(freedBytes)}"
                } else {
                    "Uninstalled $gameLabel"
                }
                _uiState.update { it.copy(snackbarMessage = message) }
            }
        }
    }

    private fun refreshRemoteLibrary(isPullRefresh: Boolean) {
        if (!_uiState.value.isAuthenticated) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isPullRefresh,
                    isRefreshing = isPullRefresh,
                    errorMessage = null
                )
            }
            val ownedResult = libraryRepository.fetchOwnedGames()
            val collectionsResult = libraryRepository.fetchCollections()
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    isRefreshing = false,
                    ownedGames = ownedResult.getOrDefault(state.ownedGames),
                    collections = collectionsResult.getOrDefault(state.collections),
                    errorMessage = ownedResult.exceptionOrNull()?.message
                        ?: collectionsResult.exceptionOrNull()?.message
                )
            }
        }
    }

    private fun openCollection(collection: CollectionSummary) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(selectedCollection = collection, isLoading = true, errorMessage = null)
            }
            libraryRepository.fetchCollectionGames(collection.id)
                .onSuccess { games ->
                    _uiState.update { it.copy(collectionGames = games, isLoading = false) }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isLoading = false, errorMessage = error.message) }
                }
        }
    }

    private fun createCollection(
        title: String,
        isPrivate: Boolean,
        gameIds: List<Long> = emptyList()
    ) {
        if (_uiState.value.isCreatingCollection) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingCollection = true, createCollectionError = null) }
            libraryRepository.createCollection(
                title = title,
                isPrivate = isPrivate,
                gameIds = gameIds
            )
                .onSuccess { created ->
                    _uiState.update { state ->
                        val updated = listOf(created) +
                            state.collections.filterNot { it.id == created.id }
                        val msg = if (created.gamesCount > 0) {
                            val noun = if (created.gamesCount == 1) "game" else "games"
                            "Created \"${created.title}\" with ${created.gamesCount} $noun"
                        } else {
                            "Created \"${created.title}\""
                        }
                        state.copy(
                            collections = updated,
                            isCreatingCollection = false,
                            showCreateCollectionDialog = false,
                            createCollectionError = null,
                            snackbarMessage = msg
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isCreatingCollection = false,
                            createCollectionError = error.message ?: "Could not create collection"
                        )
                    }
                }
        }
    }

    private fun addGamesToSelectedCollection(gameIds: List<Long>) {
        val collection = _uiState.value.selectedCollection ?: return
        if (_uiState.value.isAddingGamesToCollection || gameIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingGamesToCollection = true, addGamesError = null) }
            libraryRepository.addGamesToCollection(
                collectionId = collection.id,
                gameIds = gameIds
            ).onSuccess { addedCount ->
                val refreshedGames = libraryRepository.fetchCollectionGames(collection.id)
                    .getOrNull()
                _uiState.update { state ->
                    val nextGames = refreshedGames ?: state.collectionGames
                    val nextCount = maxOf(
                        collection.gamesCount + addedCount,
                        nextGames.size
                    )
                    val updatedCollection = collection.copy(gamesCount = nextCount)
                    val noun = if (addedCount == 1) "game" else "games"
                    state.copy(
                        selectedCollection = updatedCollection,
                        collectionGames = nextGames,
                        collections = state.collections.map {
                            if (it.id == collection.id) updatedCollection else it
                        },
                        isAddingGamesToCollection = false,
                        showAddGamesSheet = false,
                        addGamesError = null,
                        snackbarMessage = "Added $addedCount $noun to \"${collection.title}\""
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isAddingGamesToCollection = false,
                        addGamesError = error.message ?: "Could not add games to collection"
                    )
                }
            }
        }
    }

    private fun deleteSelectedCollections() {
        val ids = _uiState.value.selectedCollectionIds
        if (ids.isEmpty() || _uiState.value.isDeletingCollections) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingCollections = true) }
            libraryRepository.deleteCollections(ids)
                .onSuccess { deletedIds ->
                    _uiState.update { state ->
                        val count = deletedIds.size
                        val noun = if (count == 1) "collection" else "collections"
                        val clearedSelectedCollection =
                            if (state.selectedCollection?.id in deletedIds) null else state.selectedCollection
                        state.copy(
                            collections = state.collections.filterNot { it.id in deletedIds },
                            selectedCollection = clearedSelectedCollection,
                            collectionGames = if (clearedSelectedCollection == null) emptyList() else state.collectionGames,
                            selectedCollectionIds = state.selectedCollectionIds - deletedIds,
                            isDeletingCollections = false,
                            snackbarMessage = "Deleted $count $noun"
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isDeletingCollections = false,
                            snackbarMessage = error.message ?: "Could not delete collection"
                        )
                    }
                }
        }
    }

    private fun deleteOpenCollection() {
        val collection = _uiState.value.selectedCollection ?: return
        if (_uiState.value.isDeletingCollections) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingCollections = true) }
            libraryRepository.deleteCollections(setOf(collection.id))
                .onSuccess {
                    _uiState.update { state ->
                        state.copy(
                            collections = state.collections.filterNot { it.id == collection.id },
                            selectedCollection = null,
                            collectionGames = emptyList(),
                            selectedCollectionIds = state.selectedCollectionIds - collection.id,
                            selectedPackageNames = emptySet(),
                            isDeletingCollections = false,
                            snackbarMessage = "Deleted \"${collection.title}\""
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            isDeletingCollections = false,
                            snackbarMessage = error.message ?: "Could not delete collection"
                        )
                    }
                }
        }
    }

    private fun checkForUpdates() {
        if (_uiState.value.isCheckingAllUpdates) return
        viewModelScope.launch {
            val installed = _uiState.value.installedGames
            val isAuthed = _uiState.value.isAuthenticated
            val batchIds = installed.map { it.gameId }.toSet()
            _uiState.update {
                it.copy(
                    isRefreshing = true,
                    isCheckingAllUpdates = true,
                    checkingUpdateGameIds = it.checkingUpdateGameIds + batchIds
                )
            }
            var foundCount = 0
            var failedCount = 0
            var firstError: Throwable? = null
            try {
                for (game in installed) {
                    val result = libraryRepository.checkForGameUpdate(game, isAuthenticated = isAuthed)
                    result.onSuccess { update ->
                        if (update != null) foundCount++
                        _uiState.update { state ->
                            val nextUpdates = if (update != null) {
                                state.availableUpdates + (game.gameId to update)
                            } else {
                                state.availableUpdates - game.gameId
                            }
                            state.copy(
                                checkingUpdateGameIds = state.checkingUpdateGameIds - game.gameId,
                                availableUpdates = nextUpdates
                            )
                        }
                    }.onFailure { error ->
                        failedCount++
                        val isBatchAbort = (error as? ItchHttpException)?.shouldAbortBatch == true
                        if (firstError == null || isBatchAbort) {
                            firstError = error
                        }
                        _uiState.update { state ->
                            state.copy(
                                checkingUpdateGameIds = state.checkingUpdateGameIds - game.gameId
                            )
                        }
                    }
                    if ((result.exceptionOrNull() as? ItchHttpException)?.shouldAbortBatch == true) {
                        break
                    }
                }
                val abortError = firstError?.takeIf { (it as? ItchHttpException)?.shouldAbortBatch == true }
                val message = when {
                    installed.isEmpty() -> null
                    abortError != null -> abortError.message
                    failedCount > 0 && foundCount == 0 -> {
                        firstError?.message ?: "Couldn't check for updates. Check your connection and try again."
                    }
                    failedCount > 0 -> {
                        val noun = if (foundCount == 1) "update" else "updates"
                        "$foundCount $noun available ($failedCount couldn't be checked)"
                    }
                    foundCount == 0 -> "All games are up to date"
                    foundCount == 1 -> "1 update available"
                    else -> "$foundCount updates available"
                }
                _uiState.update { it.copy(snackbarMessage = message) }
            } finally {
                _uiState.update {
                    it.copy(
                        isRefreshing = false,
                        isCheckingAllUpdates = false,
                        checkingUpdateGameIds = it.checkingUpdateGameIds - batchIds
                    )
                }
            }
        }
    }

    private fun checkForSingleGameUpdate(game: InstalledGameItem) {
        if (game.gameId in _uiState.value.checkingUpdateGameIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds + game.gameId) }
            val result = try {
                libraryRepository.checkForGameUpdate(
                    installed = game,
                    isAuthenticated = _uiState.value.isAuthenticated
                )
            } finally {
                _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds - game.gameId) }
            }
            result.onSuccess { update ->
                _uiState.update { state ->
                    val nextUpdates = if (update != null) {
                        state.availableUpdates + (game.gameId to update)
                    } else {
                        state.availableUpdates - game.gameId
                    }
                    val message = if (update != null) {
                        "Update available for ${game.title}"
                    } else {
                        "${game.title} is up to date"
                    }
                    state.copy(
                        availableUpdates = nextUpdates,
                        snackbarMessage = message
                    )
                }
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(
                        snackbarMessage = error.message ?: "Couldn't check for updates for ${game.title}"
                    )
                }
            }
        }
    }

    private fun startUpdateForGame(game: InstalledGameItem) {
        val cachedUpdate = _uiState.value.availableUpdates[game.gameId] ?: return
        if (!apkInstaller.canRequestPackageInstalls()) {
            _effects.tryEmit(LibraryEffect.RequestUnknownSourcesPermission)
            return
        }
        val ageMs = System.currentTimeMillis() - cachedUpdate.checkedAtMillis
        if (ageMs < LibraryRepository.UPDATE_REVERIFY_THRESHOLD_MS) {
            proceedWithUpdate(game, cachedUpdate)
            return
        }
        if (game.gameId in _uiState.value.checkingUpdateGameIds) return
        viewModelScope.launch {
            _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds + game.gameId) }
            val result = try {
                libraryRepository.checkForGameUpdate(
                    installed = game,
                    isAuthenticated = _uiState.value.isAuthenticated
                )
            } finally {
                _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds - game.gameId) }
            }
            result.onSuccess { freshUpdate ->
                if (freshUpdate != null) {
                    proceedWithUpdate(game, freshUpdate)
                } else {
                    _uiState.update {
                        it.copy(snackbarMessage = "${game.title} is already up to date")
                    }
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        snackbarMessage = error.message ?: "Couldn't verify update for ${game.title}"
                    )
                }
            }
        }
    }

    private fun proceedWithUpdate(game: InstalledGameItem, update: AvailableGameUpdate) {
        val upload = update.upload
        if (upload == null) {
            if (!_uiState.value.isAuthenticated) {
                _effects.tryEmit(LibraryEffect.NavigateToAuth)
            } else {
                _uiState.update { it.copy(snackbarMessage = "Open game page to update") }
            }
            return
        }
        if (upload.isExternal) {
            _uiState.update {
                it.copy(pendingExternalUpdate = PendingExternalLibraryUpdate(game = game, update = update))
            }
            return
        }
        enqueueUpdateDownload(game, update)
    }

    private fun startAllUpdates() {
        val state = _uiState.value
        if (state.availableUpdates.isEmpty()) return
        if (!apkInstaller.canRequestPackageInstalls()) {
            _effects.tryEmit(LibraryEffect.RequestUnknownSourcesPermission)
            return
        }
        viewModelScope.launch {
            val gamesById = _uiState.value.installedGames.associateBy { it.gameId }
            val isAuthed = _uiState.value.isAuthenticated
            val now = System.currentTimeMillis()
            val candidateEntries = _uiState.value.availableUpdates.entries.toList()

            var startedCount = 0
            var skippedExternal = 0
            var alreadyUpToDateCount = 0
            var needsAuth = false
            var firstExternal: PendingExternalLibraryUpdate? = null
            var abortError: Throwable? = null

            for ((gameId, cachedUpdate) in candidateEntries) {
                val game = gamesById[gameId] ?: continue
                val existingTask = _uiState.value.activeUpdateTasks[gameId]
                if (existingTask != null && existingTask.status != "COMPLETED") continue

                val resolvedUpdate = if (now - cachedUpdate.checkedAtMillis < LibraryRepository.UPDATE_REVERIFY_THRESHOLD_MS) {
                    cachedUpdate
                } else {
                    _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds + gameId) }
                    val verifyResult = try {
                        libraryRepository.checkForGameUpdate(game, isAuthenticated = isAuthed)
                    } finally {
                        _uiState.update { it.copy(checkingUpdateGameIds = it.checkingUpdateGameIds - gameId) }
                    }
                    if (verifyResult.isFailure) {
                        val err = verifyResult.exceptionOrNull()
                        if ((err as? ItchHttpException)?.shouldAbortBatch == true) {
                            abortError = err
                            break
                        }
                        continue
                    }
                    val fresh = verifyResult.getOrNull()
                    if (fresh == null) {
                        alreadyUpToDateCount++
                        continue
                    }
                    fresh
                }

                val upload = resolvedUpdate.upload
                if (upload == null) {
                    if (!isAuthed) needsAuth = true
                    continue
                }
                if (upload.isExternal) {
                    skippedExternal++
                    if (firstExternal == null) {
                        firstExternal = PendingExternalLibraryUpdate(game, resolvedUpdate)
                    }
                    continue
                }
                enqueueUpdateDownload(game, resolvedUpdate)
                startedCount++
            }
            when {
                abortError != null -> {
                    _uiState.update { it.copy(snackbarMessage = abortError.message) }
                }
                startedCount > 0 && skippedExternal > 0 -> {
                    _uiState.update {
                        it.copy(
                            snackbarMessage = "Updating $startedCount game(s). Tap external updates individually to confirm."
                        )
                    }
                }
                startedCount > 0 -> {
                    val label = if (startedCount == 1) "1 game" else "$startedCount games"
                    _uiState.update { it.copy(snackbarMessage = "Updating $label") }
                }
                skippedExternal > 0 && firstExternal != null -> {
                    _uiState.update { it.copy(pendingExternalUpdate = firstExternal) }
                }
                alreadyUpToDateCount > 0 -> {
                    _uiState.update { it.copy(snackbarMessage = "All games are already up to date") }
                }
                needsAuth -> _effects.tryEmit(LibraryEffect.NavigateToAuth)
            }
        }
    }

    private fun enqueueUpdateDownload(game: InstalledGameItem, update: AvailableGameUpdate) {
        val upload = update.upload ?: return
        viewModelScope.launch {
            runCatching {
                downloadRepository.enqueueDownload(
                    gameId = game.gameId,
                    gameUrl = game.gameUrl,
                    title = game.title,
                    coverUrl = game.coverUrl,
                    upload = upload,
                    downloadKeyId = update.downloadKeyId
                )
            }.onFailure { error ->
                _uiState.update {
                    it.copy(snackbarMessage = error.message ?: "Failed to start update")
                }
            }
        }
    }

    private fun installTask(task: DownloadTaskEntity) {
        if (!apkInstaller.canRequestPackageInstalls()) {
            _effects.tryEmit(LibraryEffect.RequestUnknownSourcesPermission)
            return
        }
        val path = task.apkFilePath
        if (path.isNullOrBlank()) {
            _uiState.update { it.copy(snackbarMessage = "APK file is no longer available.") }
            return
        }
        viewModelScope.launch {
            apkInstaller.installApk(
                apkFilePath = path,
                gameId = task.gameId,
                gameUrl = task.gameUrl,
                title = task.title,
                coverUrl = task.coverUrl,
                uploadId = task.uploadId,
                buildId = task.buildId,
                channelName = task.channelName
            ).onFailure { error ->
                _uiState.update { it.copy(snackbarMessage = error.message ?: "Install failed") }
            }
        }
    }
}
