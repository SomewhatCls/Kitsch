package de.nextinternet.kitsch.feature.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.installer.InstallEventBus
import de.nextinternet.kitsch.core.installer.InstallOutcome
import de.nextinternet.kitsch.core.network.ItchHttpException
import de.nextinternet.kitsch.data.auth.EncryptedAuthTokenStore
import de.nextinternet.kitsch.data.repository.ActiveDownloadSnapshot
import de.nextinternet.kitsch.data.repository.ApkDownloadWorker
import de.nextinternet.kitsch.data.repository.DownloadRepository
import de.nextinternet.kitsch.data.repository.GameDetailRepository
import de.nextinternet.kitsch.data.repository.LibraryRepository
import de.nextinternet.kitsch.data.repository.UploadResolver
import de.nextinternet.kitsch.domain.model.CollectionSummary
import de.nextinternet.kitsch.domain.model.GameDetail
import de.nextinternet.kitsch.domain.model.GamePageTheme
import de.nextinternet.kitsch.domain.model.GameUpload
import de.nextinternet.kitsch.domain.model.InstallState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import javax.inject.Inject

sealed interface PendingExternalDownload {
    val host: String?

    data class Upload(
        val upload: GameUpload,
        val downloadKeyId: Long?,
        val isUpdate: Boolean,
        override val host: String? = upload.externalHost
    ) : PendingExternalDownload

    data class Captured(
        val event: GameDetailUiEvent.CapturedExternalDownload,
        override val host: String?
    ) : PendingExternalDownload
}

data class UploadPickerState(
    val uploads: List<GameUpload>,
    val recommendedUploadId: Long?,
    val downloadKeyId: Long?,
    val isUpdate: Boolean
)

data class GameDetailUiState(
    val gameUrl: String = "",
    val fallbackTitle: String = "",
    val fallbackCoverUrl: String? = null,
    val detail: GameDetail? = null,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val installState: InstallState = InstallState.Checking,
    val downloadSizeBytes: Long? = null,
    val installedSizeBytes: Long? = null,
    val isAuthenticated: Boolean = false,
    val collections: List<CollectionSummary> = emptyList(),
    val isLoadingCollections: Boolean = false,
    val collectionsError: String? = null,
    val showCollectionSheet: Boolean = false,
    val showCreateCollectionDialog: Boolean = false,
    val isCreatingCollection: Boolean = false,
    val createCollectionError: String? = null,
    val uploadPicker: UploadPickerState? = null,
    val pendingExternalDownload: PendingExternalDownload? = null,
    val isResolvingLink: Boolean = false,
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
    data class OpenDescriptionLink(val url: String) : GameDetailUiEvent
    data object OpenCollectionSheet : GameDetailUiEvent
    data object DismissCollectionSheet : GameDetailUiEvent
    data class AddToCollection(val collectionId: Long) : GameDetailUiEvent
    data object OpenCreateCollectionDialog : GameDetailUiEvent
    data object DismissCreateCollectionDialog : GameDetailUiEvent
    data class CreateCollectionAndAdd(val title: String, val isPrivate: Boolean) : GameDetailUiEvent
    data object PrimaryAction : GameDetailUiEvent
    data class SelectUpload(val upload: GameUpload) : GameDetailUiEvent
    data object DismissUploadPicker : GameDetailUiEvent
    data object PauseDownload : GameDetailUiEvent
    data object ResumeDownload : GameDetailUiEvent
    data object CancelDownload : GameDetailUiEvent
    data object Uninstall : GameDetailUiEvent
    data object ConfirmExternalDownload : GameDetailUiEvent
    data object DismissExternalDownload : GameDetailUiEvent
    data object ResumeRefreshOwnership : GameDetailUiEvent
    data object ClearSnackbar : GameDetailUiEvent
    data class CapturedExternalDownload(
        val url: String,
        val cookie: String?,
        val userAgent: String?,
        val filename: String,
        val contentLength: Long
    ) : GameDetailUiEvent
}

sealed interface GameDetailEffect {
    data class OpenCustomTab(val url: String) : GameDetailEffect
    data class OpenDownloadCaptureWebView(val url: String) : GameDetailEffect
    data class LaunchPackage(val packageName: String) : GameDetailEffect
    data class UninstallPackage(val packageName: String) : GameDetailEffect
    data class RequestInstallApk(
        val apkFilePath: String,
        val gameId: Long,
        val uploadId: Long,
        val buildId: Long?,
        val channelName: String?
    ) : GameDetailEffect
    data object RequestUnknownSourcesPermission : GameDetailEffect
    data object RequestNotificationPermission : GameDetailEffect
    data object NavigateToAuth : GameDetailEffect
    data class NavigateToGame(
        val gameUrl: String,
        val gameId: Long,
        val title: String,
        val coverUrl: String?,
        val pageTheme: GamePageTheme?
    ) : GameDetailEffect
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
    private var uploadsResolvedForGameId: Long = -1L
    private var cachedUploads: List<GameUpload> = emptyList()
    private var latestDownloadTask: DownloadTaskEntity? = null
    private var downloadObserveJob: Job? = null
    private var linkResolveJob: Job? = null
    private var resolvingLinkUrl: String? = null
    private var awaitingPurchaseReturn: Boolean = false
    private var confirmedExternalForGameId: Long? = null

    init {
        viewModelScope.launch {
            tokenStore.tokensFlow.collect { tokens ->
                val wasAuthed = _uiState.value.isAuthenticated
                val authed = tokens.isAuthenticated
                if (!authed) {
                    libraryRepository.clearOwnedKeysCache()
                }
                _uiState.update { state ->
                    state.copy(
                        isAuthenticated = authed,
                        collections = if (authed) state.collections else emptyList(),
                        collectionsError = if (authed) state.collectionsError else null
                    )
                }
                if (authed && !wasAuthed) {
                    _uiState.value.detail?.let { resolveUploadsAndInstallState(it) }
                }
            }
        }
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
            is GameDetailUiEvent.OpenDescriptionLink -> handleDescriptionLink(event.url)
            GameDetailUiEvent.OpenCollectionSheet -> openCollectionSheet()
            GameDetailUiEvent.DismissCollectionSheet -> {
                _uiState.update { it.copy(showCollectionSheet = false) }
            }
            is GameDetailUiEvent.AddToCollection -> addGameToCollection(event.collectionId)
            GameDetailUiEvent.OpenCreateCollectionDialog -> {
                _uiState.update {
                    it.copy(
                        showCreateCollectionDialog = true,
                        createCollectionError = null
                    )
                }
            }
            GameDetailUiEvent.DismissCreateCollectionDialog -> {
                _uiState.update {
                    it.copy(
                        showCreateCollectionDialog = false,
                        isCreatingCollection = false,
                        createCollectionError = null
                    )
                }
            }
            is GameDetailUiEvent.CreateCollectionAndAdd -> {
                createCollectionAndAdd(event.title, event.isPrivate)
            }
            GameDetailUiEvent.PrimaryAction -> handlePrimaryAction()
            is GameDetailUiEvent.SelectUpload -> handleSelectUpload(event.upload)
            GameDetailUiEvent.DismissUploadPicker -> {
                _uiState.update { it.copy(uploadPicker = null) }
            }
            GameDetailUiEvent.PauseDownload -> handlePauseDownload()
            GameDetailUiEvent.ResumeDownload -> handleResumeDownload()
            GameDetailUiEvent.CancelDownload -> handleCancelDownload()
            GameDetailUiEvent.Uninstall -> handleUninstall()
            GameDetailUiEvent.ConfirmExternalDownload -> confirmExternalDownload()
            GameDetailUiEvent.DismissExternalDownload -> {
                _uiState.update { it.copy(pendingExternalDownload = null) }
            }
            GameDetailUiEvent.ResumeRefreshOwnership -> handleResume()
            GameDetailUiEvent.ClearSnackbar -> _uiState.update { it.copy(snackbarMessage = null) }
            is GameDetailUiEvent.CapturedExternalDownload -> handleCapturedExternalDownload(event)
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
        uploadsResolvedForGameId = -1L
        cachedUploads = emptyList()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    gameUrl = gameUrl,
                    fallbackTitle = title,
                    fallbackCoverUrl = coverUrl,
                    isLoading = true,
                    errorMessage = null,
                    installState = InstallState.Checking,
                    downloadSizeBytes = null,
                    installedSizeBytes = null,
                    uploadPicker = null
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
                if (task != null &&
                    task.status == ApkDownloadWorker.STATUS_NEEDS_WEB_CAPTURE &&
                    !task.errorMessage.isNullOrBlank()
                ) {
                    val webUrl = task.errorMessage
                    downloadRepository.removeTask(task.workId)
                    latestDownloadTask = null
                    recomputeInstallState()
                    _effects.tryEmit(GameDetailEffect.OpenDownloadCaptureWebView(webUrl))
                } else {
                    latestDownloadTask = task
                    recomputeInstallState()
                }
            }
        }
    }

    private fun resolveUploadsAndInstallState(detail: GameDetail) {
        viewModelScope.launch {
            val isAuthed = tokenStore.currentTokens.value.isAuthenticated
            if (isAuthed && detail.gameId > 0L) {
                libraryRepository.ensureOwnedKeysLoaded()
                val downloadKeyId = libraryRepository.getCachedDownloadKeyId(detail.gameId)
                val uploadsResult = libraryRepository
                    .fetchAndroidUploads(gameId = detail.gameId, downloadKeyId = downloadKeyId)
                cachedUploads = uploadsResult.getOrDefault(emptyList())
                val failure = uploadsResult.exceptionOrNull()
                if ((failure as? ItchHttpException)?.shouldAbortBatch == true) {
                    _uiState.update { it.copy(snackbarMessage = failure.message) }
                }
            } else {
                cachedUploads = emptyList()
            }
            uploadsResolvedForGameId = detail.gameId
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
                uploadId = it.uploadId,
                buildId = it.buildId,
                errorMessage = it.errorMessage
            )
        }
        val priceLabel = if (detail.isFree) {
            "Free"
        } else {
            "${detail.priceCurrency ?: "USD"} ${"%.2f".format(detail.priceAmount ?: 0.0)}"
        }

        val rawResolved = uploadResolver.resolveInstallState(
            isAuthenticated = isAuthed,
            isFree = detail.isFree,
            priceLabel = priceLabel,
            gameUrl = detail.url,
            downloadKeyId = downloadKeyId,
            androidUploads = cachedUploads,
            activeDownload = downloadSnapshot,
            installed = installed
        )
        // Avoid flashing "Open on itch.io" or "Buy" before the initial uploads/ownership
        // fetch has completed for this game.
        val resolved = if (
            uploadsResolvedForGameId != detail.gameId &&
            (rawResolved is InstallState.NoAndroidApk || rawResolved is InstallState.NotOwned)
        ) {
            InstallState.Checking
        } else {
            rawResolved
        }
        val sizeBytes = cachedUploads.firstOrNull()?.sizeBytes?.takeIf { it > 0L }
            ?: task?.totalBytes?.takeIf { it > 0L }
        val installedBytes = installed?.let {
            withContext(Dispatchers.IO) {
                libraryRepository.getInstalledPackageSizeBytes(it.packageName)
            }.takeIf { bytes -> bytes > 0L }
        }
        _uiState.update {
            it.copy(
                installState = resolved,
                downloadSizeBytes = sizeBytes,
                installedSizeBytes = installedBytes
            )
        }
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
                _effects.tryEmit(GameDetailEffect.OpenDownloadCaptureWebView(detail.url))
            }
            is InstallState.DownloadAvailable -> {
                if (cachedUploads.size > 1) {
                    _uiState.update {
                        it.copy(
                            uploadPicker = UploadPickerState(
                                uploads = cachedUploads,
                                recommendedUploadId = uploadResolver.recommendedUploadId(cachedUploads),
                                downloadKeyId = state.downloadKeyId,
                                isUpdate = false
                            )
                        )
                    }
                } else {
                    initiateUploadDownload(
                        detail = detail,
                        upload = state.upload,
                        downloadKeyId = state.downloadKeyId,
                        isUpdate = false
                    )
                }
            }
            is InstallState.UpdateAvailable -> {
                initiateUploadDownload(
                    detail = detail,
                    upload = state.upload,
                    downloadKeyId = state.downloadKeyId,
                    isUpdate = true
                )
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
            is InstallState.Downloading -> {
                when (state.status) {
                    "PAUSED" -> handleResumeDownload()
                    "DOWNLOADING", "QUEUED", "RESOLVING" -> handlePauseDownload()
                }
            }
            InstallState.Checking, InstallState.Installing -> Unit
        }
    }

    private fun handleSelectUpload(upload: GameUpload) {
        val detail = _uiState.value.detail ?: return
        val picker = _uiState.value.uploadPicker
        _uiState.update { it.copy(uploadPicker = null) }
        initiateUploadDownload(
            detail = detail,
            upload = upload,
            downloadKeyId = picker?.downloadKeyId,
            isUpdate = picker?.isUpdate ?: false
        )
    }

    private fun initiateUploadDownload(
        detail: GameDetail,
        upload: GameUpload,
        downloadKeyId: Long?,
        isUpdate: Boolean
    ) {
        if (upload.isExternal) {
            _uiState.update {
                it.copy(
                    pendingExternalDownload = PendingExternalDownload.Upload(
                        upload = upload,
                        downloadKeyId = downloadKeyId,
                        isUpdate = isUpdate
                    )
                )
            }
        } else {
            startUploadDownload(
                detail = detail,
                upload = upload,
                downloadKeyId = downloadKeyId,
                isUpdate = isUpdate
            )
        }
    }

    private fun handlePauseDownload() {
        val workId = latestDownloadTask?.workId ?: return
        viewModelScope.launch {
            downloadRepository.pauseDownload(workId)
        }
    }

    private fun handleResumeDownload() {
        val workId = latestDownloadTask?.workId ?: return
        viewModelScope.launch {
            downloadRepository.resumeDownload(workId).onFailure { error ->
                _uiState.update {
                    it.copy(snackbarMessage = error.message ?: "Unable to resume download")
                }
            }
        }
    }

    private fun handleCancelDownload() {
        val workId = latestDownloadTask?.workId ?: return
        viewModelScope.launch {
            downloadRepository.cancelDownload(workId)
            _uiState.update { it.copy(snackbarMessage = "Download cancelled") }
        }
    }

    private fun handleUninstall() {
        val packageName = when (val state = _uiState.value.installState) {
            is InstallState.Installed -> state.packageName
            is InstallState.UpdateAvailable -> state.packageName
            else -> null
        } ?: return
        if (packageName.isNotBlank()) {
            _effects.tryEmit(GameDetailEffect.UninstallPackage(packageName))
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
        val authed = tokenStore.currentTokens.value.isAuthenticated
        _uiState.update {
            it.copy(
                showCollectionSheet = true,
                isAuthenticated = authed,
                isLoadingCollections = authed,
                collectionsError = null
            )
        }
        if (authed) {
            viewModelScope.launch {
                libraryRepository.fetchCollections()
                    .onSuccess { list ->
                        _uiState.update {
                            it.copy(
                                collections = list,
                                isLoadingCollections = false,
                                collectionsError = null
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(
                                isLoadingCollections = false,
                                collectionsError = err.message ?: "Could not load collections"
                            )
                        }
                    }
            }
        }
    }

    private fun confirmExternalDownload() {
        val pending = _uiState.value.pendingExternalDownload ?: return
        val detail = _uiState.value.detail ?: return
        _uiState.update { it.copy(pendingExternalDownload = null) }
        confirmedExternalForGameId = detail.gameId
        when (pending) {
            is PendingExternalDownload.Upload -> startUploadDownload(
                detail = detail,
                upload = pending.upload,
                downloadKeyId = pending.downloadKeyId,
                isUpdate = pending.isUpdate
            )
            is PendingExternalDownload.Captured -> enqueueCapturedDownload(detail, pending.event)
        }
    }

    private fun startUploadDownload(
        detail: GameDetail,
        upload: GameUpload,
        downloadKeyId: Long?,
        isUpdate: Boolean
    ) {
        _effects.tryEmit(GameDetailEffect.RequestNotificationPermission)
        viewModelScope.launch {
            runCatching {
                downloadRepository.enqueueDownload(
                    gameId = detail.gameId,
                    gameUrl = detail.url,
                    title = detail.title,
                    coverUrl = detail.coverUrl,
                    upload = upload,
                    downloadKeyId = downloadKeyId
                )
            }.onSuccess {
                val message = if (isUpdate) "Downloading update..." else "Downloading ${detail.title}..."
                _uiState.update { it.copy(snackbarMessage = message) }
            }.onFailure { error ->
                val fallback = if (isUpdate) "Unable to start update" else "Unable to start download"
                _uiState.update { it.copy(snackbarMessage = error.message ?: fallback) }
            }
        }
    }

    private fun handleCapturedExternalDownload(event: GameDetailUiEvent.CapturedExternalDownload) {
        val detail = _uiState.value.detail ?: return
        val isExternal = UploadResolver.isExternalDownloadUrl(event.url)
        if (isExternal && confirmedExternalForGameId != detail.gameId) {
            _uiState.update {
                it.copy(
                    pendingExternalDownload = PendingExternalDownload.Captured(
                        event = event,
                        host = UploadResolver.extractHost(event.url)
                    )
                )
            }
            return
        }
        enqueueCapturedDownload(detail, event)
    }

    private fun enqueueCapturedDownload(
        detail: GameDetail,
        event: GameDetailUiEvent.CapturedExternalDownload
    ) {
        val preferredUpload = cachedUploads.firstOrNull()
        _effects.tryEmit(GameDetailEffect.RequestNotificationPermission)
        viewModelScope.launch {
            runCatching {
                downloadRepository.enqueueDirectDownload(
                    gameId = detail.gameId.takeIf { it > 0L } ?: lastLoadedGameId.takeIf { it > 0L }
                        ?: detail.url.hashCode().toLong().and(0x7FFFFFFFL).coerceAtLeast(1L),
                    gameUrl = detail.url,
                    title = detail.title,
                    coverUrl = detail.coverUrl,
                    directUrl = event.url,
                    filename = event.filename,
                    uploadId = preferredUpload?.id ?: 0L,
                    buildId = preferredUpload?.buildId,
                    channelName = preferredUpload?.channelName,
                    expectedBytes = event.contentLength,
                    cookie = event.cookie,
                    userAgent = event.userAgent
                )
            }.onSuccess {
                _uiState.update { it.copy(snackbarMessage = "Downloading ${detail.title}...") }
            }.onFailure { error ->
                _uiState.update { it.copy(snackbarMessage = error.message ?: "Unable to start download") }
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

    private fun createCollectionAndAdd(title: String, isPrivate: Boolean) {
        if (_uiState.value.isCreatingCollection) return
        val gameId = _uiState.value.detail?.gameId?.takeIf { it > 0L }
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingCollection = true, createCollectionError = null) }
            libraryRepository.createCollection(
                title = title,
                isPrivate = isPrivate,
                gameId = gameId
            ).onSuccess { created ->
                _uiState.update { state ->
                    val updatedCollections = listOf(created) +
                        state.collections.filterNot { it.id == created.id }
                    val msg = if (gameId != null) {
                        "Created \"${created.title}\" and added game"
                    } else {
                        "Created \"${created.title}\""
                    }
                    state.copy(
                        collections = updatedCollections,
                        isCreatingCollection = false,
                        showCreateCollectionDialog = false,
                        showCollectionSheet = false,
                        createCollectionError = null,
                        snackbarMessage = msg
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreatingCollection = false,
                        createCollectionError = err.message ?: "Could not create collection"
                    )
                }
            }
        }
    }

    private fun handleDescriptionLink(rawUrl: String) {
        val canonicalProjectUrl = extractCanonicalItchProjectUrl(rawUrl)
        if (canonicalProjectUrl == null) {
            _effects.tryEmit(GameDetailEffect.OpenCustomTab(rawUrl))
            return
        }

        val currentCanonical = extractCanonicalItchProjectUrl(
            _uiState.value.detail?.url ?: _uiState.value.gameUrl
        )
        if (currentCanonical != null && currentCanonical.equals(canonicalProjectUrl, ignoreCase = true)) {
            return
        }

        if (linkResolveJob?.isActive == true && resolvingLinkUrl == canonicalProjectUrl) {
            return
        }

        linkResolveJob?.cancel()
        resolvingLinkUrl = canonicalProjectUrl
        linkResolveJob = viewModelScope.launch {
            _uiState.update { it.copy(isResolvingLink = true) }
            try {
                val result = gameDetailRepository.getGameDetail(gameUrl = canonicalProjectUrl)
                val linkedDetail = result.getOrNull()
                val isAndroidGame = linkedDetail != null &&
                    linkedDetail.gameId > 0L &&
                    linkedDetail.platforms.any { it.equals("Android", ignoreCase = true) }

                if (isAndroidGame) {
                    _effects.tryEmit(
                        GameDetailEffect.NavigateToGame(
                            gameUrl = canonicalProjectUrl,
                            gameId = linkedDetail.gameId,
                            title = linkedDetail.title,
                            coverUrl = linkedDetail.coverUrl,
                            pageTheme = linkedDetail.pageTheme
                        )
                    )
                } else {
                    _effects.tryEmit(GameDetailEffect.OpenCustomTab(rawUrl))
                }
            } finally {
                if (resolvingLinkUrl == canonicalProjectUrl) {
                    resolvingLinkUrl = null
                    _uiState.update { it.copy(isResolvingLink = false) }
                }
            }
        }
    }

    companion object {
        private val NON_CREATOR_ITCH_SUBDOMAINS = setOf(
            "www",
            "api",
            "static",
            "img",
            "cdn",
            "ssl",
            "blog",
            "docs",
            "support"
        )

        /**
         * Returns the normalized canonical project URL (`https://<creator>.itch.io/<slug>`)
         * if [rawUrl] points directly to an itch.io project page, or `null` for external sites,
         * creator homepages, devlogs, purchase pages, comments, etc.
         */
        fun extractCanonicalItchProjectUrl(rawUrl: String): String? {
            val trimmed = rawUrl.trim()
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null

            val host = uri.host?.lowercase() ?: return null
            if (!host.endsWith(".itch.io")) return null
            val subdomain = host.removeSuffix(".itch.io")
            if (subdomain.isBlank() || subdomain.contains('.') || subdomain in NON_CREATOR_ITCH_SUBDOMAINS) {
                return null
            }

            val segments = uri.path.orEmpty()
                .split('/')
                .filter { it.isNotBlank() }
            if (segments.size != 1) return null

            val slug = segments[0]
            if (slug.endsWith(".xml", ignoreCase = true) || slug.endsWith(".json", ignoreCase = true)) {
                return null
            }

            return "https://$host/$slug"
        }
    }
}
