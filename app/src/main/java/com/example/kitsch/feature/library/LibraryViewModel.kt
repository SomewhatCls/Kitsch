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
    val updateGameIds: Set<Long> = emptySet(),
    val errorMessage: String? = null
)

sealed interface LibraryUiEvent {
    data class SelectTab(val tab: LibraryTab) : LibraryUiEvent
    data object Refresh : LibraryUiEvent
    data class OpenCollection(val collection: CollectionSummary) : LibraryUiEvent
    data object CloseCollection : LibraryUiEvent
    data object CheckUpdates : LibraryUiEvent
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
            libraryRepository.observeInstalledGames().collect { installed ->
                _uiState.update { it.copy(installedGames = installed) }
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
                _uiState.update { it.copy(selectedTab = event.tab) }
                if (event.tab != LibraryTab.INSTALLED && _uiState.value.isAuthenticated) {
                    refreshRemoteLibrary(isPullRefresh = false)
                }
            }
            LibraryUiEvent.Refresh -> {
                if (_uiState.value.selectedTab == LibraryTab.INSTALLED) {
                    checkForUpdates()
                } else {
                    refreshRemoteLibrary(isPullRefresh = true)
                }
            }
            is LibraryUiEvent.OpenCollection -> openCollection(event.collection)
            LibraryUiEvent.CloseCollection -> {
                _uiState.update { it.copy(selectedCollection = null, collectionGames = emptyList()) }
            }
            LibraryUiEvent.CheckUpdates -> checkForUpdates()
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
            val withUpdates = mutableSetOf<Long>()
            for (game in installed) {
                if (libraryRepository.checkWharfUpdate(game)) {
                    withUpdates.add(game.gameId)
                }
            }
            _uiState.update { it.copy(isRefreshing = false, updateGameIds = withUpdates) }
        }
    }
}
