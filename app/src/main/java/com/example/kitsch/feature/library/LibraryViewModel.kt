package com.example.kitsch.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kitsch.data.auth.EncryptedAuthTokenStore
import com.example.kitsch.data.repository.LibraryRepository
import com.example.kitsch.domain.model.CollectionSummary
import com.example.kitsch.domain.model.GameSummary
import com.example.kitsch.domain.model.InstalledGameItem
import com.example.kitsch.domain.model.OwnedGameItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryTab(val label: String) {
    OWNED("Owned"),
    COLLECTIONS("Collections"),
    INSTALLED("Installed")
}

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.INSTALLED,
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val ownedGames: List<OwnedGameItem> = emptyList(),
    val collections: List<CollectionSummary> = emptyList(),
    val selectedCollection: CollectionSummary? = null,
    val collectionGames: List<GameSummary> = emptyList(),
    val installedGames: List<InstalledGameItem> = emptyList(),
    val selectedPackageNames: Set<String> = emptySet(),
    val updateGameIds: Set<Long> = emptySet(),
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
) {
    val isSelectionMode: Boolean
        get() = selectedPackageNames.isNotEmpty()
}

sealed interface LibraryUiEvent {
    data class SelectTab(val tab: LibraryTab) : LibraryUiEvent
    data object Refresh : LibraryUiEvent
    data object SyncInstalled : LibraryUiEvent
    data class ToggleSelectPackage(val packageName: String) : LibraryUiEvent
    data object SelectAllInstalled : LibraryUiEvent
    data object ClearSelection : LibraryUiEvent
    data class OpenCollection(val collection: CollectionSummary) : LibraryUiEvent
    data object CloseCollection : LibraryUiEvent
    data object CheckUpdates : LibraryUiEvent
    data object ClearSnackbar : LibraryUiEvent
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val tokenStore: EncryptedAuthTokenStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            libraryRepository.syncInstalledGames()
        }
        viewModelScope.launch {
            libraryRepository.observeInstalledGames().collect { installed ->
                val validPackages = installed.map { it.packageName }.toSet()
                _uiState.update { state ->
                    state.copy(
                        installedGames = installed,
                        selectedPackageNames = state.selectedPackageNames.intersect(validPackages)
                    )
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
                _uiState.update {
                    it.copy(
                        selectedTab = event.tab,
                        selectedPackageNames = emptySet()
                    )
                }
                if (event.tab == LibraryTab.INSTALLED) {
                    viewModelScope.launch { libraryRepository.syncInstalledGames() }
                } else if (_uiState.value.isAuthenticated) {
                    refreshRemoteLibrary(isPullRefresh = false)
                }
            }
            LibraryUiEvent.Refresh -> {
                if (_uiState.value.selectedTab == LibraryTab.INSTALLED) {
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
                    state.copy(selectedPackageNames = next)
                }
            }
            LibraryUiEvent.SelectAllInstalled -> {
                _uiState.update { state ->
                    val all = state.installedGames.map { it.packageName }.toSet()
                    val next = if (state.selectedPackageNames.size == all.size) emptySet() else all
                    state.copy(selectedPackageNames = next)
                }
            }
            LibraryUiEvent.ClearSelection -> {
                _uiState.update { it.copy(selectedPackageNames = emptySet()) }
            }
            is LibraryUiEvent.OpenCollection -> openCollection(event.collection)
            LibraryUiEvent.CloseCollection -> {
                _uiState.update { it.copy(selectedCollection = null, collectionGames = emptyList()) }
            }
            LibraryUiEvent.CheckUpdates -> checkForUpdates()
            LibraryUiEvent.ClearSnackbar -> _uiState.update { it.copy(snackbarMessage = null) }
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

    private fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val installed = _uiState.value.installedGames
            val isAuthed = _uiState.value.isAuthenticated
            val withUpdates = mutableSetOf<Long>()
            for (game in installed) {
                if (libraryRepository.checkForGameUpdate(game, isAuthenticated = isAuthed)) {
                    withUpdates.add(game.gameId)
                }
            }
            val message = when {
                installed.isEmpty() -> null
                withUpdates.isEmpty() -> "All games are up to date"
                withUpdates.size == 1 -> "1 update available"
                else -> "${withUpdates.size} updates available"
            }
            _uiState.update {
                it.copy(
                    isRefreshing = false,
                    updateGameIds = withUpdates,
                    snackbarMessage = message
                )
            }
        }
    }
}
