package com.example.kitsch.feature.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.kitsch.data.settings.UserPreferences
import com.example.kitsch.data.settings.UserPreferencesStore
import com.example.kitsch.data.update.AppReleaseInfo
import com.example.kitsch.data.update.AppUpdateRepository
import com.example.kitsch.data.update.AppUpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class AppThemeViewModel @Inject constructor(
    userPreferencesStore: UserPreferencesStore,
    private val appUpdateRepository: AppUpdateRepository
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = userPreferencesStore.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserPreferences()
        )

    val appUpdateState: StateFlow<AppUpdateState> = appUpdateRepository.state
    val showUpdateDialog: StateFlow<Boolean> = appUpdateRepository.showUpdateDialog
    val currentAppVersion: String = appUpdateRepository.currentVersionName()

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
