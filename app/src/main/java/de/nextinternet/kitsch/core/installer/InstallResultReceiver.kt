package de.nextinternet.kitsch.core.installer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import de.nextinternet.kitsch.core.database.CachedGameUpdateDao
import de.nextinternet.kitsch.core.database.DownloadTaskDao
import de.nextinternet.kitsch.core.database.GameDetailDao
import de.nextinternet.kitsch.core.database.InstalledGameDao
import de.nextinternet.kitsch.core.database.InstalledGameEntity
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

@AndroidEntryPoint
class InstallResultReceiver : BroadcastReceiver() {

    @Inject
    lateinit var installedGameDao: InstalledGameDao

    @Inject
    lateinit var gameDetailDao: GameDetailDao

    @Inject
    lateinit var downloadTaskDao: DownloadTaskDao

    @Inject
    lateinit var cachedGameUpdateDao: CachedGameUpdateDao

    @Inject
    lateinit var installEventBus: InstallEventBus

    @Inject
    lateinit var userPreferencesStore: UserPreferencesStore

    @Inject
    lateinit var apkInstaller: ApkInstaller

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_RESULT) return

        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val sessionId = intent.getIntExtra(
            PackageInstaller.EXTRA_SESSION_ID,
            intent.getIntExtra(EXTRA_SESSION_ID, -1)
        )
        val isSelfUpdate = intent.getBooleanExtra(EXTRA_IS_SELF_UPDATE, false)
        val gameId = intent.getLongExtra(EXTRA_GAME_ID, 0L)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmationIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmationIntent != null) {
                    apkInstaller.onPendingUserAction(
                        sessionId = sessionId,
                        gameId = gameId,
                        confirmationIntent = confirmationIntent
                    )
                } else {
                    apkInstaller.onSessionFinished(sessionId)
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val packageName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME)
                    ?: intent.getStringExtra(EXTRA_PACKAGE_NAME)
                    ?: ""
                val gameUrl = intent.getStringExtra(EXTRA_GAME_URL).orEmpty()
                val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                val coverUrl = intent.getStringExtra(EXTRA_COVER_URL)
                val uploadId = intent.getLongExtra(EXTRA_UPLOAD_ID, 0L)
                val buildId = if (intent.hasExtra(EXTRA_BUILD_ID)) intent.getLongExtra(EXTRA_BUILD_ID, 0L) else null
                val channelName = intent.getStringExtra(EXTRA_CHANNEL_NAME)
                val versionName = intent.getStringExtra(EXTRA_VERSION_NAME)
                val apkPath = intent.getStringExtra(EXTRA_APK_PATH)

                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        if (isSelfUpdate) {
                            if (!apkPath.isNullOrBlank()) {
                                runCatching { File(apkPath).delete() }
                            }
                            installEventBus.emit(
                                InstallOutcome.Success(
                                    gameId = SELF_UPDATE_GAME_ID,
                                    packageName = packageName,
                                    isUpdate = true
                                )
                            )
                        } else {
                            val existingInstalled = if (packageName.isNotBlank()) {
                                installedGameDao.getByPackageName(packageName)
                                    ?: if (gameId > 0L) installedGameDao.getByGameId(gameId) else null
                            } else {
                                null
                            }
                            val isUpdate = existingInstalled != null
                            if (packageName.isNotBlank()) {
                                val cachedThemeJson = gameDetailDao.getByUrl(gameUrl)?.pageThemeJson
                                    ?: existingInstalled?.pageThemeJson
                                installedGameDao.upsert(
                                    InstalledGameEntity(
                                        gameId = gameId,
                                        gameUrl = gameUrl,
                                        title = title,
                                        coverUrl = coverUrl,
                                        packageName = packageName,
                                        uploadId = uploadId,
                                        buildId = buildId,
                                        channelName = channelName,
                                        installedVersion = versionName,
                                        installedAtMillis = System.currentTimeMillis(),
                                        pageThemeJson = cachedThemeJson
                                    )
                                )
                            }
                            if (gameId > 0L) {
                                cachedGameUpdateDao.deleteByGameId(gameId)
                            }
                            val shouldDeleteApk = runCatching {
                                userPreferencesStore.currentPreferences().deleteApkAfterInstall
                            }.getOrDefault(true)
                            if (!apkPath.isNullOrBlank()) {
                                if (shouldDeleteApk) {
                                    runCatching { File(apkPath).delete() }
                                }
                                runCatching { File("$apkPath.part").delete() }
                                runCatching { File("$apkPath.unpacking").delete() }
                                downloadTaskDao.markInstalledByApkPath(
                                    apkFilePath = apkPath,
                                    apkFilePathAfter = if (shouldDeleteApk) null else apkPath,
                                    updatedAtMillis = System.currentTimeMillis()
                                )
                            }
                            installEventBus.emit(
                                InstallOutcome.Success(
                                    gameId = gameId,
                                    packageName = packageName,
                                    isUpdate = isUpdate
                                )
                            )
                        }
                    } finally {
                        apkInstaller.onSessionFinished(sessionId)
                        pendingResult.finish()
                    }
                }
            }

            else -> {
                val apkPath = intent.getStringExtra(EXTRA_APK_PATH)
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "Installation failed (status $status)"
                if (status == PackageInstaller.STATUS_FAILURE_INVALID && !apkPath.isNullOrBlank()) {
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            runCatching { File(apkPath).delete() }
                            runCatching { File("$apkPath.part").delete() }
                            runCatching { File("$apkPath.unpacking").delete() }
                            if (!isSelfUpdate) {
                                val matchingTasks = downloadTaskDao.getAll().filter { it.apkFilePath == apkPath }
                                val now = System.currentTimeMillis()
                                for (task in matchingTasks) {
                                    downloadTaskDao.updateResult(
                                        workId = task.workId,
                                        status = "FAILED",
                                        apkFilePath = null,
                                        errorMessage = "Downloaded APK is invalid or corrupted. Please download again.",
                                        updatedAtMillis = now
                                    )
                                }
                            }
                            installEventBus.emit(InstallOutcome.Failure(gameId = gameId, message = message))
                        } finally {
                            apkInstaller.onSessionFinished(sessionId)
                            pendingResult.finish()
                        }
                    }
                } else {
                    installEventBus.emit(InstallOutcome.Failure(gameId = gameId, message = message))
                    apkInstaller.onSessionFinished(sessionId)
                }
            }
        }
    }

    companion object {
        const val ACTION_INSTALL_RESULT = "de.nextinternet.kitsch.ACTION_INSTALL_RESULT"
        const val SELF_UPDATE_GAME_ID = -1L
        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_IS_SELF_UPDATE = "extra_is_self_update"
        const val EXTRA_GAME_ID = "extra_game_id"
        const val EXTRA_GAME_URL = "extra_game_url"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_COVER_URL = "extra_cover_url"
        const val EXTRA_UPLOAD_ID = "extra_upload_id"
        const val EXTRA_BUILD_ID = "extra_build_id"
        const val EXTRA_CHANNEL_NAME = "extra_channel_name"
        const val EXTRA_APK_PATH = "extra_apk_path"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_VERSION_NAME = "extra_version_name"
    }
}
