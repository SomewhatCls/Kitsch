package de.nextinternet.kitsch.data.update

import android.content.Context
import de.nextinternet.kitsch.BuildConfig
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.installer.InstallEventBus
import de.nextinternet.kitsch.core.installer.InstallOutcome
import de.nextinternet.kitsch.core.installer.InstallResultReceiver
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersion: String) : AppUpdateState
    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(
        val release: AppReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkPath: String
    ) : AppUpdateState
    data class Installing(val release: AppReleaseInfo) : AppUpdateState
    data class Error(
        val message: String,
        val release: AppReleaseInfo? = null
    ) : AppUpdateState
}

@Singleton
class AppUpdateRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val apkInstaller: ApkInstaller,
    private val installEventBus: InstallEventBus,
    private val userPreferencesStore: UserPreferencesStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    @Volatile
    private var hasCheckedOnStartup = false
    private var downloadJob: Job? = null

    init {
        scope.launch {
            installEventBus.events.collect { outcome ->
                if (outcome is InstallOutcome.Failure && outcome.gameId == InstallResultReceiver.SELF_UPDATE_GAME_ID) {
                    val currentRelease = currentReleaseOrNull()
                    _state.value = AppUpdateState.Error(
                        message = outcome.message,
                        release = currentRelease
                    )
                }
            }
        }
    }

    fun currentVersionName(): String = BuildConfig.VERSION_NAME

    fun canRequestPackageInstalls(): Boolean = apkInstaller.canRequestPackageInstalls()

    fun checkForUpdatesOnStartupIfEnabled() {
        if (hasCheckedOnStartup) return
        hasCheckedOnStartup = true
        scope.launch {
            val prefs = runCatching { userPreferencesStore.currentPreferences() }.getOrNull() ?: return@launch
            if (!prefs.checkForAppUpdatesOnStartup) return@launch
            checkForUpdatesInternal(manual = false, skippedVersion = prefs.skippedAppUpdateVersion)
        }
    }

    fun checkForUpdatesManually() {
        scope.launch {
            checkForUpdatesInternal(manual = true, skippedVersion = null)
        }
    }

    fun openUpdateDialog() {
        if (currentReleaseOrNull() != null) {
            _showUpdateDialog.value = true
        }
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }

    fun skipCurrentUpdate() {
        val release = currentReleaseOrNull() ?: return
        _showUpdateDialog.value = false
        scope.launch {
            userPreferencesStore.setSkippedAppUpdateVersion(release.versionTag)
        }
    }

    fun downloadAndInstall(release: AppReleaseInfo) {
        val url = release.apkDownloadUrl
        if (url.isNullOrBlank()) {
            _state.value = AppUpdateState.Error(
                message = "This release does not include an APK download.",
                release = release
            )
            return
        }

        // If already downloaded for this version, install immediately
        val targetFile = targetApkFile(release)
        if (targetFile.exists() && targetFile.length() > 0L &&
            (release.apkSizeBytes <= 0L || targetFile.length() == release.apkSizeBytes)
        ) {
            installApkFile(release, targetFile)
            return
        }

        downloadJob?.cancel()
        downloadJob = scope.launch {
            try {
                _state.value = AppUpdateState.Downloading(
                    release = release,
                    downloadedBytes = 0L,
                    totalBytes = release.apkSizeBytes
                )

                val updatesDir = File(context.cacheDir, "app_updates").apply { mkdirs() }
                // Clean up older update APKs
                updatesDir.listFiles()?.forEach { file ->
                    if (file.name != targetFile.name) {
                        runCatching { file.delete() }
                    }
                }

                val partFile = File(updatesDir, "${targetFile.name}.part")
                if (partFile.exists()) runCatching { partFile.delete() }

                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/octet-stream")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Download failed (HTTP ${response.code})")
                    }
                    val body = response.body
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                    var downloaded = 0L
                    var lastEmitMillis = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMillis >= 120L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                    lastEmitMillis = now
                                    _state.value = AppUpdateState.Downloading(
                                        release = release,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes
                                    )
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }

                installApkFile(release, targetFile)
            } catch (e: CancellationException) {
                _state.value = AppUpdateState.UpdateAvailable(release)
                throw e
            } catch (e: Exception) {
                _state.value = AppUpdateState.Error(
                    message = e.message ?: "Failed to download update.",
                    release = release
                )
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        val release = currentReleaseOrNull()
        if (release != null) {
            _state.value = AppUpdateState.UpdateAvailable(release)
        }
    }

    fun installPendingUpdate() {
        val current = _state.value
        if (current is AppUpdateState.ReadyToInstall) {
            installApkFile(current.release, File(current.apkPath))
        }
    }

    private fun installApkFile(release: AppReleaseInfo, apkFile: File) {
        if (!apkInstaller.canRequestPackageInstalls()) {
            _state.value = AppUpdateState.ReadyToInstall(release = release, apkPath = apkFile.absolutePath)
            return
        }
        scope.launch {
            _state.value = AppUpdateState.Installing(release)
            apkInstaller.installSelfUpdateApk(apkFile.absolutePath)
                .onFailure { error ->
                    _state.value = AppUpdateState.Error(
                        message = error.message ?: "Unable to install update.",
                        release = release
                    )
                }
        }
    }

    private suspend fun checkForUpdatesInternal(manual: Boolean, skippedVersion: String?) {
        // Don't interrupt an active download or install
        val existing = _state.value
        if (existing is AppUpdateState.Downloading || existing is AppUpdateState.Installing) {
            if (manual) _showUpdateDialog.value = true
            return
        }

        if (manual) {
            _state.value = AppUpdateState.Checking
        }

        val result = fetchLatestRelease()
        result.onSuccess { release ->
            val currentVersion = BuildConfig.VERSION_NAME
            if (release != null && AppVersionComparator.isNewerVersion(release.normalizedVersion, currentVersion)) {
                val cachedApk = targetApkFile(release)
                _state.value = if (cachedApk.exists() && cachedApk.length() > 0L &&
                    (release.apkSizeBytes <= 0L || cachedApk.length() == release.apkSizeBytes)
                ) {
                    AppUpdateState.ReadyToInstall(release = release, apkPath = cachedApk.absolutePath)
                } else {
                    AppUpdateState.UpdateAvailable(release)
                }
                if (manual || skippedVersion != release.versionTag) {
                    _showUpdateDialog.value = true
                }
            } else {
                _state.value = AppUpdateState.UpToDate(currentVersion)
            }
        }.onFailure { error ->
            if (manual) {
                _state.value = AppUpdateState.Error(
                    message = error.message ?: "Unable to check for updates."
                )
            }
        }
    }

    private suspend fun fetchLatestRelease(): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (response.code == 404) {
                    // No published releases on GitHub yet
                    return@runCatching null
                }
                if (response.code == 403 || response.code == 429) {
                    error("GitHub rate limit reached. Try again later.")
                }
                if (!response.isSuccessful) {
                    error("Could not reach GitHub (HTTP ${response.code}).")
                }
                val body = response.body.string()
                val dto = json.decodeFromString(GitHubReleaseDto.serializer(), body)
                AppVersionComparator.toReleaseInfo(dto)
            }
        }
    }

    private fun targetApkFile(release: AppReleaseInfo): File {
        val safeVersion = release.normalizedVersion.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.cacheDir, "app_updates")
        return File(dir, "kitsch-$safeVersion.apk")
    }

    private fun currentReleaseOrNull(): AppReleaseInfo? = when (val s = _state.value) {
        is AppUpdateState.UpdateAvailable -> s.release
        is AppUpdateState.Downloading -> s.release
        is AppUpdateState.ReadyToInstall -> s.release
        is AppUpdateState.Installing -> s.release
        is AppUpdateState.Error -> s.release
        else -> null
    }
}
