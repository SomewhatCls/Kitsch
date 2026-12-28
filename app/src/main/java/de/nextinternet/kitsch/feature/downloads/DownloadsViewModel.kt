package de.nextinternet.kitsch.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.installer.InstallEventBus
import de.nextinternet.kitsch.core.installer.InstallOutcome
import de.nextinternet.kitsch.data.repository.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadsUiState(
    val tasks: List<DownloadTaskEntity> = emptyList(),
    val snackbarMessage: String? = null
)

sealed interface DownloadsUiEvent {
    data class InstallTask(val task: DownloadTaskEntity) : DownloadsUiEvent
    data class PauseTask(val workId: String) : DownloadsUiEvent
    data class ResumeTask(val task: DownloadTaskEntity) : DownloadsUiEvent
    data class CancelTask(val workId: String) : DownloadsUiEvent
    data class RemoveTask(val workId: String) : DownloadsUiEvent
    data object ClearAll : DownloadsUiEvent
    data object ClearSnackbar : DownloadsUiEvent
}

sealed interface DownloadsEffect {
    data object RequestUnknownSourcesPermission : DownloadsEffect
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val downloadRepository: DownloadRepository,
    private val apkInstaller: ApkInstaller,
    private val installEventBus: InstallEventBus
) : ViewModel() {

    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<DownloadsEffect>(extraBufferCapacity = 2)
    val effects: SharedFlow<DownloadsEffect> = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            downloadRepository.observeAllDownloads().collect { list ->
                _uiState.update { it.copy(tasks = list) }
            }
        }
        viewModelScope.launch {
            installEventBus.events.collect { outcome ->
                val message = when (outcome) {
                    is InstallOutcome.Success -> "Installed ${outcome.packageName}"
                    is InstallOutcome.Failure -> outcome.message
                }
                _uiState.update { it.copy(snackbarMessage = message) }
            }
        }
    }

    fun onEvent(event: DownloadsUiEvent) {
        when (event) {
            is DownloadsUiEvent.InstallTask -> installTask(event.task)
            is DownloadsUiEvent.PauseTask -> {
                viewModelScope.launch { downloadRepository.pauseDownload(event.workId) }
            }
            is DownloadsUiEvent.ResumeTask -> {
                viewModelScope.launch {
                    downloadRepository.resumeDownload(event.task.workId).onFailure { error ->
                        _uiState.update {
                            it.copy(snackbarMessage = error.message ?: "Unable to resume download")
                        }
                    }
                }
            }
            is DownloadsUiEvent.CancelTask -> {
                viewModelScope.launch { downloadRepository.cancelDownload(event.workId) }
            }
            is DownloadsUiEvent.RemoveTask -> {
                viewModelScope.launch { downloadRepository.removeTask(event.workId) }
            }
            DownloadsUiEvent.ClearAll -> {
                viewModelScope.launch { downloadRepository.clearAllTasks() }
            }
            DownloadsUiEvent.ClearSnackbar -> {
                _uiState.update { it.copy(snackbarMessage = null) }
            }
        }
    }

    private fun installTask(task: DownloadTaskEntity) {
        if (!apkInstaller.canRequestPackageInstalls()) {
            _effects.tryEmit(DownloadsEffect.RequestUnknownSourcesPermission)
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
