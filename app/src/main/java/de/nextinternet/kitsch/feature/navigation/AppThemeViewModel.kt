package de.nextinternet.kitsch.feature.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.nextinternet.kitsch.data.settings.UserPreferences
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.data.update.AppReleaseInfo
import de.nextinternet.kitsch.data.update.AppUpdateRepository
import de.nextinternet.kitsch.data.update.AppUpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppThemeViewModel @Inject constructor(
    private val userPreferencesStore: UserPreferencesStore,
    private val appUpdateRepository: AppUpdateRepository
) : ViewModel() {

    private val _isPreferencesLoaded = MutableStateFlow(false)
    val isPreferencesLoaded: StateFlow<Boolean> = _isPreferencesLoaded.asStateFlow()

    val preferences: StateFlow<UserPreferences> = userPreferencesStore.preferences
        .onEach { _isPreferencesLoaded.value = true }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = UserPreferences()
        )

    val appUpdateState: StateFlow<AppUpdateState> = appUpdateRepository.state
    val showUpdateDialog: StateFlow<Boolean> = appUpdateRepository.showUpdateDialog
    val currentAppVersion: String = appUpdateRepository.currentVersionName()

    fun shouldShowPermissionsOnboarding(
        prefs: UserPreferences,
        currentVersion: Int = UserPreferences.CURRENT_PERMISSIONS_ONBOARDING_VERSION
    ): Boolean {
        val canInstall = appUpdateRepository.canRequestPackageInstalls()
        if (!canInstall) return true

        // Existing install upgrading from before onboarding existed: mandatory install
        // permission is already granted, so skip onboarding unless permissions changed.
        if (prefs.completedPermissionsVersion == 0 && currentVersion <= 1) {
            return false
        }
        return prefs.completedPermissionsVersion < currentVersion
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            userPreferencesStore.setHasCompletedOnboarding(
                completed = true,
                permissionsVersion = UserPreferences.CURRENT_PERMISSIONS_ONBOARDING_VERSION
            )
        }
    }

    fun checkForAppUpdatesOnStartup() {
        appUpdateRepository.checkForUpdatesOnStartupIfEnabled()
    }

    fun canRequestPackageInstalls(): Boolean = appUpdateRepository.canRequestPackageInstalls()

    fun downloadAndInstallUpdate(release: AppReleaseInfo) {
        appUpdateRepository.downloadAndInstall(release)
    }

    fun installPendingUpdate() {
        appUpdateRepository.installPendingUpdate()
    }

    fun cancelUpdateDownload() {
        appUpdateRepository.cancelDownload()
    }

    fun dismissUpdateDialog() {
        appUpdateRepository.dismissUpdateDialog()
    }

    fun skipCurrentUpdate() {
        appUpdateRepository.skipCurrentUpdate()
    }
}
