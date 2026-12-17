package de.nextinternet.kitsch

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import de.nextinternet.kitsch.core.designsystem.KitschTheme
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.auth.AuthRepository
import de.nextinternet.kitsch.data.repository.LibraryRepository
import de.nextinternet.kitsch.data.settings.AppThemeMode
import de.nextinternet.kitsch.feature.navigation.AppThemeViewModel
import de.nextinternet.kitsch.feature.navigation.KitschApp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    @Inject
    lateinit var apkInstaller: ApkInstaller

    @Inject
    lateinit var downloadNotificationManager: DownloadNotificationManager

    @Inject
    lateinit var libraryRepository: LibraryRepository

    private var openDownloadsSignal by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        handleIncomingIntent(intent)
        setContent {
            val themeViewModel: AppThemeViewModel = hiltViewModel()
            val prefs by themeViewModel.preferences.collectAsStateWithLifecycle()
            val darkTheme = when (prefs.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.LIGHT -> false
                AppThemeMode.DARK -> true
            }
            KitschTheme(
                darkTheme = darkTheme,
                dynamicColor = prefs.useDynamicColor
            ) {
                KitschApp(
                    themeViewModel = themeViewModel,
                    openDownloadsSignal = openDownloadsSignal
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            libraryRepository.syncInstalledGames()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        handleOAuthIntent(intent)
        when (intent.action) {
            DownloadNotificationManager.ACTION_OPEN_DOWNLOADS -> {
                openDownloadsSignal++
            }
            DownloadNotificationManager.ACTION_INSTALL_DOWNLOADED_APK -> {
                openDownloadsSignal++
                handleInstallNotificationIntent(intent)
            }
        }
    }

    private fun handleOAuthIntent(intent: Intent) {
        val data = intent.data ?: return
        if (data.scheme == "kitsch" && data.host == "oauth" && data.path == "/callback") {
            intent.data = null
            lifecycleScope.launch {
                authRepository.handleOAuthCallback(data)
            }
        }
    }

    private fun handleInstallNotificationIntent(intent: Intent) {
        val workId = intent.getStringExtra(DownloadNotificationManager.EXTRA_WORK_ID)
        if (!workId.isNullOrBlank()) {
            downloadNotificationManager.cancelReadyToInstall(workId)
        }
        val apkPath = intent.getStringExtra(DownloadNotificationManager.EXTRA_APK_PATH)
        if (apkPath.isNullOrBlank()) return

        if (!apkInstaller.canRequestPackageInstalls()) {
            val manageIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:$packageName".toUri()
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(manageIntent) }
            return
        }

        val gameId = intent.getLongExtra(DownloadNotificationManager.EXTRA_GAME_ID, 0L)
        val gameUrl = intent.getStringExtra(DownloadNotificationManager.EXTRA_GAME_URL).orEmpty()
        val title = intent.getStringExtra(DownloadNotificationManager.EXTRA_TITLE).orEmpty()
        val coverUrl = intent.getStringExtra(DownloadNotificationManager.EXTRA_COVER_URL)
        val uploadId = intent.getLongExtra(DownloadNotificationManager.EXTRA_UPLOAD_ID, 0L)
        val buildId = if (intent.hasExtra(DownloadNotificationManager.EXTRA_BUILD_ID)) {
            intent.getLongExtra(DownloadNotificationManager.EXTRA_BUILD_ID, 0L)
        } else {
            null
        }
        val channelName = intent.getStringExtra(DownloadNotificationManager.EXTRA_CHANNEL_NAME)

        lifecycleScope.launch {
            apkInstaller.installApk(
                apkFilePath = apkPath,
                gameId = gameId,
                gameUrl = gameUrl,
                title = title,
                coverUrl = coverUrl,
                uploadId = uploadId,
                buildId = buildId,
                channelName = channelName
            )
        }
    }
}
