package de.nextinternet.kitsch.feature.auth

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.core.database.GameDetailDao
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.network.ItchHttpException
import de.nextinternet.kitsch.data.api.ItchUserDto
import de.nextinternet.kitsch.data.auth.AuthRepository
import de.nextinternet.kitsch.data.repository.LibraryBackupManager
import de.nextinternet.kitsch.data.settings.AppThemeMode
import de.nextinternet.kitsch.data.settings.UserPreferences
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.data.update.AppUpdateRepository
import de.nextinternet.kitsch.data.update.AppUpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class AuthUiState(
    val isAuthenticated: Boolean = false,
    val isLoading: Boolean = false,
    val user: ItchUserDto? = null,
    val isProfileOffline: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val canInstallUnknownApps: Boolean = false,
    val appVersionName: String = "",
    val appUpdateState: AppUpdateState = AppUpdateState.Idle,
    val errorMessage: String? = null,
    val snackbarMessage: String? = null
)

sealed interface AuthUiEvent {
    data object SignInWithOAuth : AuthUiEvent
    data class SignInWithApiKey(val apiKey: String) : AuthUiEvent
    data object RefreshProfile : AuthUiEvent
    data object SignOut : AuthUiEvent
    data object DismissError : AuthUiEvent
    data object ClearSnackbar : AuthUiEvent
    data object RefreshInstallPermission : AuthUiEvent
    data class SetGamePageRecoloring(val enabled: Boolean) : AuthUiEvent
    data class SetLibraryCardRecoloring(val enabled: Boolean) : AuthUiEvent
    data class SetCompactLibraryView(val enabled: Boolean) : AuthUiEvent
    data class SetThemeMode(val mode: AppThemeMode) : AuthUiEvent
    data class SetUseDynamicColor(val enabled: Boolean) : AuthUiEvent
    data class SetAllowNsfwContent(val enabled: Boolean) : AuthUiEvent
    data class SetNoAiOnly(val enabled: Boolean) : AuthUiEvent
    data class SetDownloadOnWifiOnly(val enabled: Boolean) : AuthUiEvent
    data class SetDeleteApkAfterInstall(val enabled: Boolean) : AuthUiEvent
    data class SetCheckForAppUpdatesOnStartup(val enabled: Boolean) : AuthUiEvent
    data object CheckForAppUpdates : AuthUiEvent
    data object OpenAppUpdateDialog : AuthUiEvent
    data object ClearCache : AuthUiEvent
    data class ExportLibrary(val uri: Uri) : AuthUiEvent
    data class ImportLibrary(val uri: Uri) : AuthUiEvent
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val userPreferencesStore: UserPreferencesStore,
    private val gameDetailDao: GameDetailDao,
    private val apkInstaller: ApkInstaller,
    private val libraryBackupManager: LibraryBackupManager,
    private val appUpdateRepository: AppUpdateRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthUiState(
            canInstallUnknownApps = apkInstaller.canRequestPackageInstalls(),
            appVersionName = appUpdateRepository.currentVersionName(),
            appUpdateState = appUpdateRepository.state.value
        )
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _launchAuthUrl = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val launchAuthUrl: SharedFlow<String> = _launchAuthUrl.asSharedFlow()

    private var hasFetchedFreshProfile = false

    init {
        viewModelScope.launch {
            appUpdateRepository.state.collect { updateState ->
                _uiState.update { it.copy(appUpdateState = updateState) }
            }
        }
        viewModelScope.launch {
            combine(
                authRepository.tokensFlow,
                authRepository.lastAuthError,
                userPreferencesStore.preferences
            ) { tokens, authError, prefs ->
                Triple(tokens.isAuthenticated, authError, prefs)
            }.collect { (isAuthed, authError, prefs) ->
                val wasAuthed = _uiState.value.isAuthenticated
                val cachedUser = if (isAuthed && !prefs.cachedProfileUsername.isNullOrBlank()) {
                    ItchUserDto(
                        username = prefs.cachedProfileUsername,
                        displayName = prefs.cachedProfileDisplayName,
                        coverUrl = prefs.cachedProfileAvatarUrl
                    )
                } else {
                    null
                }
                _uiState.update { state ->
                    state.copy(
                        isAuthenticated = isAuthed,
                        preferences = prefs,
                        errorMessage = authError ?: state.errorMessage,
                        user = when {
                            !isAuthed -> null
                            state.user != null -> state.user
                            else -> cachedUser
                        },
                        isProfileOffline = if (!isAuthed) false else state.isProfileOffline
                    )
                }
                if (!isAuthed) {
                    hasFetchedFreshProfile = false
                } else if (!wasAuthed || !hasFetchedFreshProfile) {
                    hasFetchedFreshProfile = true
                    refreshProfile(isManual = false)
                }
            }
        }
    }

    fun onEvent(event: AuthUiEvent) {
        when (event) {
            AuthUiEvent.SignInWithOAuth -> startOAuth()
            is AuthUiEvent.SignInWithApiKey -> signInWithApiKey(event.apiKey)
            AuthUiEvent.RefreshProfile -> refreshProfile(isManual = true)
            AuthUiEvent.SignOut -> signOut()
            AuthUiEvent.DismissError -> {
                authRepository.clearError()
                _uiState.update { it.copy(errorMessage = null) }
            }
            AuthUiEvent.ClearSnackbar -> {
                _uiState.update { it.copy(snackbarMessage = null) }
            }
            AuthUiEvent.RefreshInstallPermission -> {
                _uiState.update {
                    it.copy(canInstallUnknownApps = apkInstaller.canRequestPackageInstalls())
                }
            }
            is AuthUiEvent.SetGamePageRecoloring -> {
                viewModelScope.launch {
                    userPreferencesStore.setGamePageRecoloring(event.enabled)
                }
            }
            is AuthUiEvent.SetLibraryCardRecoloring -> {
                viewModelScope.launch {
                    userPreferencesStore.setLibraryCardRecoloring(event.enabled)
                }
            }
            is AuthUiEvent.SetCompactLibraryView -> {
                viewModelScope.launch {
                    userPreferencesStore.setCompactLibraryView(event.enabled)
                }
            }
            is AuthUiEvent.SetThemeMode -> {
                viewModelScope.launch {
                    userPreferencesStore.setThemeMode(event.mode)
                }
            }
            is AuthUiEvent.SetUseDynamicColor -> {
                viewModelScope.launch {
                    userPreferencesStore.setUseDynamicColor(event.enabled)
                }
            }
            is AuthUiEvent.SetAllowNsfwContent -> {
                viewModelScope.launch {
                    userPreferencesStore.setAllowNsfwContent(event.enabled)
                }
            }
            is AuthUiEvent.SetNoAiOnly -> {
                viewModelScope.launch {
                    userPreferencesStore.setNoAiOnly(event.enabled)
                }
            }
            is AuthUiEvent.SetDownloadOnWifiOnly -> {
                viewModelScope.launch {
                    userPreferencesStore.setDownloadOnWifiOnly(event.enabled)
                }
            }
            is AuthUiEvent.SetDeleteApkAfterInstall -> {
                viewModelScope.launch {
                    userPreferencesStore.setDeleteApkAfterInstall(event.enabled)
                }
            }
            is AuthUiEvent.SetCheckForAppUpdatesOnStartup -> {
                viewModelScope.launch {
                    userPreferencesStore.setCheckForAppUpdatesOnStartup(event.enabled)
                }
            }
            AuthUiEvent.CheckForAppUpdates -> {
                appUpdateRepository.checkForUpdatesManually()
            }
            AuthUiEvent.OpenAppUpdateDialog -> {
                appUpdateRepository.openUpdateDialog()
            }
            AuthUiEvent.ClearCache -> {
                viewModelScope.launch {
                    withContext(Dispatchers.IO) {
                        gameDetailDao.deleteAll()
                    }
                    _uiState.update { it.copy(snackbarMessage = "Cache cleared") }
                }
            }
            is AuthUiEvent.ExportLibrary -> exportLibrary(event.uri)
            is AuthUiEvent.ImportLibrary -> importLibrary(event.uri)
        }
    }

    private fun exportLibrary(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val (jsonText, count) = libraryBackupManager.exportToJson()
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: error("Unable to open destination file")
                    output.use { stream ->
                        stream.write(jsonText.toByteArray(Charsets.UTF_8))
                    }
                    count
                }
            }.onSuccess { count ->
                val label = if (count == 1) "1 game" else "$count games"
                _uiState.update { it.copy(snackbarMessage = "Exported $label") }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(snackbarMessage = error.message ?: "Failed to export library")
                }
            }
        }
    }

    private fun importLibrary(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("Unable to read selected file")
                    val rawJson = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    libraryBackupManager.importFromJson(rawJson)
                }
            }.onSuccess { count ->
                val label = if (count == 1) "1 game" else "$count games"
                _uiState.update { it.copy(snackbarMessage = "Imported $label") }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(snackbarMessage = error.message ?: "Invalid backup file")
                }
            }
        }
    }

    private fun startOAuth() {
        viewModelScope.launch {
            val url = authRepository.createOAuthAuthorizationUrl()
            _launchAuthUrl.emit(url)
        }
    }

    private fun signInWithApiKey(apiKey: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            authRepository.savePersonalApiKey(apiKey)
                .onSuccess { user ->
                    hasFetchedFreshProfile = true
                    userPreferencesStore.setCachedProfile(
                        username = user.username,
                        displayName = user.displayName,
                        avatarUrl = user.resolvedAvatarUrl
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = true,
                            user = user,
                            isProfileOffline = false,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(isLoading = false, errorMessage = error.message ?: "Failed to verify API key.")
                    }
                }
        }
    }

    private fun refreshProfile(isManual: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            authRepository.fetchProfile()
                .onSuccess { user ->
                    userPreferencesStore.setCachedProfile(
                        username = user.username,
                        displayName = user.displayName,
                        avatarUrl = user.resolvedAvatarUrl
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            user = user,
                            isProfileOffline = false,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { error ->
                    val isHttpError = error is ItchHttpException
                    _uiState.update { state ->
                        val hasCached = state.user != null
                        state.copy(
                            isLoading = false,
                            isProfileOffline = hasCached && !isHttpError,
                            errorMessage = if (hasCached && !isHttpError) null else error.message,
                            snackbarMessage = when {
                                isHttpError && isManual -> error.message
                                hasCached && isManual -> "Offline · Unable to refresh profile"
                                else -> state.snackbarMessage
                            }
                        )
                    }
                }
        }
    }

    private fun signOut() {
        viewModelScope.launch {
            hasFetchedFreshProfile = false
            authRepository.signOut()
            userPreferencesStore.clearCachedProfile()
            _uiState.update {
                it.copy(
                    isAuthenticated = false,
                    user = null,
                    isProfileOffline = false,
                    errorMessage = null
                )
            }
        }
    }
}
