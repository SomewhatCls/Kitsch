package com.example.kitsch.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kitsch.core.database.DownloadTaskEntity
import com.example.kitsch.core.installer.ApkInstaller
import com.example.kitsch.core.installer.InstallEventBus
import com.example.kitsch.core.installer.InstallOutcome
import com.example.kitsch.data.auth.EncryptedAuthTokenStore
import com.example.kitsch.data.repository.ActiveDownloadSnapshot
import com.example.kitsch.data.repository.DownloadRepository
import com.example.kitsch.data.repository.GameDetailRepository
import com.example.kitsch.data.repository.LibraryRepository
import com.example.kitsch.data.repository.UploadResolver
import com.example.kitsch.domain.model.CollectionSummary
import com.example.kitsch.domain.model.GameDetail
import com.example.kitsch.domain.model.GameUpload
import com.example.kitsch.domain.model.InstallState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class GameDetailUiState(
    val gameUrl: String = "",
    val fallbackTitle: String = "",
    val fallbackCoverUrl: String? = null,
    val detail: GameDetail? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val installState: InstallState = InstallState.Checking,
    val collections: List<CollectionSummary> = emptyList(),
    val showCollectionSheet: Boolean = false,
    val snackbarMessage: String? = null
)

sealed interface GameDetailUiEvent {
    data class Load(
        val gameUrl: String,
        val gameId: Long,
        val title: String,
        val coverUrl: String?,
        val forceRefresh: Boolean = false
    ) : GameDetailUiEvent
    data object Refresh : GameDetailUiEvent
    data object OpenInCustomTab : GameDetailUiEvent
    data object OpenCollectionSheet : GameDetailUiEvent
    data object DismissCollectionSheet : GameDetailUiEvent
    data class AddToCollection(val collectionId: Long) : GameDetailUiEvent
    data object PrimaryAction : GameDetailUiEvent
    data object ResumeRefreshOwnership : GameDetailUiEvent
    data object ClearSnackbar : GameDetailUiEvent
}

sealed interface GameDetailEffect {
    data class OpenCustomTab(val url: String) : GameDetailEffect
    data class LaunchPackage(val packageName: String) : GameDetailEffect
    data class RequestInstallApk(
        val apkFilePath: String,
        val gameId: Long,
        val uploadId: Long,
        val buildId: Long?,
        val channelName: String?
    ) : GameDetailEffect
    data object RequestUnknownSourcesPermission : GameDetailEffect
    data object NavigateToAuth : GameDetailEffect
}

@HiltViewModel
class GameDetailViewModel @Inject constructor(
    private val gameDetailRepository: GameDetailRepository,
    private val libraryRepository: LibraryRepository,
    private val downloadRepository: DownloadRepository,
    private val uploadResolver: UploadResolver,
    private val tokenStore: EncryptedAuthTokenStore,
    private val apkInstaller: ApkInstaller,
    private val installEventBus: InstallEventBus
) : ViewModel() {

    private val _uiState = MutableStateFlow(GameDetailUiState())
    val uiState: StateFlow<GameDetailUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<GameDetailEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<GameDetailEffect> = _effects.asSharedFlow()

    private var lastLoadedGameId: Long = 0L
    private var cachedUploads: List<GameUpload> = emptyList()
    private var latestDownloadTask: DownloadTaskEntity? = null
    private var downloadObserveJob: Job? = null
    private var awaitingPurchaseReturn: Boolean = false

    init {
        viewModelScope.launch {
            installEventBus.events.collect { outcome ->
                val currentId = _uiState.value.detail?.gameId ?: lastLoadedGameId
                if (outcome is InstallOutcome.Success && outcome.gameId == currentId) {
                    _uiState.update { it.copy(snackbarMessage = "Installed successfully!") }
                    recomputeInstallState()
                } else if (outcome is InstallOutcome.Failure && outcome.gameId == currentId) {
                    _uiState.update { it.copy(snackbarMessage = outcome.message) }
                }
            }
        }
    }

    fun onEvent(event: GameDetailUiEvent) {
        when (event) {
            is GameDetailUiEvent.Load -> loadGame(
                gameUrl = event.gameUrl,
                gameId = event.gameId,
                title = event.title,
                coverUrl = event.coverUrl,
                forceRefresh = event.forceRefresh
            )
            GameDetailUiEvent.Refresh -> {
                val state = _uiState.value
                if (state.gameUrl.isNotBlank()) {
                    loadGame(
                        gameUrl = state.gameUrl,
                        gameId = state.detail?.gameId ?: lastLoadedGameId,
                        title = state.detail?.title ?: state.fallbackTitle,
                        coverUrl = state.detail?.coverUrl ?: state.fallbackCoverUrl,
                        forceRefresh = true
                    )
                }
            }
            GameDetailUiEvent.OpenInCustomTab -> {
                val url = _uiState.value.detail?.url ?: _uiState.value.gameUrl
                if (url.isNotBlank()) {
                    _effects.tryEmit(GameDetailEffect.OpenCustomTab(url))
                }
            }
            GameDetailUiEvent.OpenCollectionSheet -> openCollectionSheet()
            GameDetailUiEvent.DismissCollectionSheet -> {
                _uiState.update { it.copy(showCollectionSheet = false) }
            }
            is GameDetailUiEvent.AddToCollection -> addGameToCollection(event.collectionId)
            GameDetailUiEvent.PrimaryAction -> handlePrimaryAction()
            GameDetailUiEvent.ResumeRefreshOwnership -> handleResume()
            GameDetailUiEvent.ClearSnackbar -> _uiState.update { it.copy(snackbarMessage = null) }
        }
    }

    private fun loadGame(
        gameUrl: String,
        gameId: Long,
        title: String,
        coverUrl: String?,
        forceRefresh: Boolean
    ) {
        if (!forceRefresh && _uiState.value.gameUrl == gameUrl && _uiState.value.detail != null) {
            return
        }
        lastLoadedGameId = gameId
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    gameUrl = gameUrl,
                    fallbackTitle = title,
                    fallbackCoverUrl = coverUrl,
                    isLoading = true,
                    errorMessage = null,
                    installState = InstallState.Checking
                )
            }
            gameDetailRepository.getGameDetail(
                gameUrl = gameUrl,
                fallbackGameId = gameId,
                fallbackTitle = title,
                fallbackCoverUrl = coverUrl,
                forceRefresh = forceRefresh
            ).onSuccess { detail ->
                lastLoadedGameId = detail.gameId
                _uiState.update {
                    it.copy(
                        detail = detail,
                        isLoading = false,
                        errorMessage = null
                    )
                }
                observeDownloadsForGame(detail.gameId)
                resolveUploadsAndInstallState(detail)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = error.message ?: "Unable to load game details"
                    )
                }
            }
        }
    }

    private fun observeDownloadsForGame(gameId: Long) {
        if (gameId <= 0L) return
        downloadObserveJob?.cancel()
        downloadObserveJob = viewModelScope.launch {
            downloadRepository.observeLatestForGame(gameId).collect { task ->
                latestDownloadTask = task
                recomputeInstallState()
            }
        }
    }

    private fun resolveUploadsAndInstallState(detail: GameDetail) {
        viewModelScope.launch {
            val isAuthed = tokenStore.currentTokens.value.isAuthenticated
            if (isAuthed && detail.gameId > 0L) {
                val downloadKeyId = libraryRepository.getCachedDownloadKeyId(detail.gameId)
                cachedUploads = libraryRepository
                    .fetchAndroidUploads(gameId = detail.gameId, downloadKeyId = downloadKeyId)
                    .getOrDefault(emptyList())
            } else {
                cachedUploads = emptyList()
            }
            recomputeInstallState()
        }
    }

    private suspend fun recomputeInstallState() {
        val detail = _uiState.value.detail ?: return
        val isAuthed = tokenStore.currentTokens.value.isAuthenticated
        val downloadKeyId = if (detail.gameId > 0L) {
            libraryRepository.getCachedDownloadKeyId(detail.gameId)
        } else {
            null
        }
        val installed = libraryRepository.getInstalledSnapshot(detail.gameId, detail.url)
        val task = latestDownloadTask
        val downloadSnapshot = task?.let {
            ActiveDownloadSnapshot(
                status = it.status,
                bytesDownloaded = it.bytesDownloaded,
                totalBytes = it.totalBytes,
                apkFilePath = it.apkFilePath,
                apkFileExists = !it.apkFilePath.isNullOrBlank() && File(it.apkFilePath).exists(),
                uploadId = it.uploadId
            )
        }
        val priceLabel = if (detail.isFree) {
            "Free"
        } else {
            "${detail.priceCurrency ?: "USD"} ${"%.2f".format(detail.priceAmount ?: 0.0)}"
        }

        val resolved = uploadResolver.resolveInstallState(
            isAuthenticated = isAuthed,
            isFree = detail.isFree,
            priceLabel = priceLabel,
            gameUrl = detail.url,
            downloadKeyId = downloadKeyId,
            androidUploads = cachedUploads,
            activeDownload = downloadSnapshot,
            installed = installed
        )
        _uiState.update { it.copy(installState = resolved) }
    }

    private fun handlePrimaryAction() {
        val detail = _uiState.value.detail ?: return
        when (val state = _uiState.value.installState) {
            is InstallState.NotOwned -> {
                awaitingPurchaseReturn = true
                _effects.tryEmit(GameDetailEffect.OpenCustomTab(state.purchaseUrl))
            }
            InstallState.SignInRequired -> {
                _effects.tryEmit(GameDetailEffect.NavigateToAuth)
            }
            InstallState.NoAndroidApk -> {
                _effects.tryEmit(GameDetailEffect.OpenCustomTab(detail.url))
            }
            is InstallState.DownloadAvailable -> {
                viewModelScope.launch {
                    runCatching {
                        downloadRepository.enqueueDownload(
                            gameId = detail.gameId,
                            gameUrl = detail.url,
                            title = detail.title,
                            coverUrl = detail.coverUrl,
                            upload = state.upload,
                            downloadKeyId = state.downloadKeyId
                        )
                    }.onSuccess {
                        _uiState.update { it.copy(snackbarMessage = "Downloading ${state.upload.filename}...") }
                    }.onFailure { error ->
                        _uiState.update { it.copy(snackbarMessage = error.message ?: "Unable to start download") }
                    }
                }
            }
            is InstallState.UpdateAvailable -> {
                viewModelScope.launch {
                    runCatching {
                        downloadRepository.enqueueDownload(
                            gameId = detail.gameId,
                            gameUrl = detail.url,
                            title = detail.title,
                            coverUrl = detail.coverUrl,
                            upload = state.upload,
                            downloadKeyId = state.downloadKeyId
                        )
                    }.onSuccess {
                        _uiState.update { it.copy(snackbarMessage = "Downloading update...") }
                    }.onFailure { error ->
                        _uiState.update { it.copy(snackbarMessage = error.message ?: "Unable to start update") }
                    }
                }
            }
            is InstallState.ReadyToInstall -> {
                if (!apkInstaller.canRequestPackageInstalls()) {
                    _effects.tryEmit(GameDetailEffect.RequestUnknownSourcesPermission)
                    return
                }
                viewModelScope.launch {
                    _uiState.update { it.copy(installState = InstallState.Installing) }
                    try {
                        apkInstaller.installApk(
                            apkFilePath = state.apkFilePath,
                            gameId = detail.gameId,
                            gameUrl = detail.url,
                            title = detail.title,
                            coverUrl = detail.coverUrl,
                            uploadId = state.upload.id,
                            buildId = state.upload.buildId,
                            channelName = state.upload.channelName
                        ).onFailure { error ->
                            _uiState.update { it.copy(snackbarMessage = error.message ?: "Install failed") }
                        }
                    } finally {
                        recomputeInstallState()
                    }
                }
            }
            is InstallState.Installed -> {
                _effects.tryEmit(GameDetailEffect.LaunchPackage(state.packageName))
            }
            InstallState.Checking, is InstallState.Downloading, InstallState.Installing -> Unit
        }
    }

    private fun handleResume() {
        val detail = _uiState.value.detail ?: return
        viewModelScope.launch {
            if (awaitingPurchaseReturn && tokenStore.currentTokens.value.isAuthenticated) {
                awaitingPurchaseReturn = false
                libraryRepository.fetchOwnedGames()
            }
            resolveUploadsAndInstallState(detail)
        }
    }

    private fun openCollectionSheet() {
        _uiState.update { it.copy(showCollectionSheet = true) }
        if (tokenStore.currentTokens.value.isAuthenticated) {
            viewModelScope.launch {
                libraryRepository.fetchCollections().onSuccess { list ->
                    _uiState.update { it.copy(collections = list) }
                }
            }
        }
    }

    private fun addGameToCollection(collectionId: Long) {
        val gameId = _uiState.value.detail?.gameId ?: return
        if (gameId <= 0L) return
        viewModelScope.launch {
            _uiState.update { it.copy(showCollectionSheet = false) }
            libraryRepository.addGameToCollection(collectionId = collectionId, gameId = gameId)
                .onSuccess {
                    _uiState.update { it.copy(snackbarMessage = "Added to collection") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(snackbarMessage = err.message ?: "Could not add to collection") }
                }
        }
    }
}
