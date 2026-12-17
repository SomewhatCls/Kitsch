package de.nextinternet.kitsch.data.repository

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import de.nextinternet.kitsch.core.database.DownloadTaskDao
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.domain.model.GameUpload
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadTaskDao: DownloadTaskDao,
    private val userPreferencesStore: UserPreferencesStore,
    private val downloadNotificationManager: DownloadNotificationManager
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    fun observeAllDownloads(): Flow<List<DownloadTaskEntity>> = downloadTaskDao.observeAll()

    fun observeLatestForGame(gameId: Long): Flow<DownloadTaskEntity?> =
        downloadTaskDao.observeLatestByGameId(gameId)

    suspend fun enqueueDownload(
        gameId: Long,
        gameUrl: String,
        title: String,
        coverUrl: String?,
        upload: GameUpload,
        downloadKeyId: Long?
    ): String = withContext(Dispatchers.IO) {
        val wifiOnly = userPreferencesStore.currentPreferences().downloadOnWifiOnly
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<ApkDownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .setInputData(
                workDataOf(
                    ApkDownloadWorker.KEY_GAME_ID to gameId,
                    ApkDownloadWorker.KEY_GAME_URL to gameUrl,
                    ApkDownloadWorker.KEY_UPLOAD_ID to upload.id,
                    ApkDownloadWorker.KEY_DOWNLOAD_KEY_ID to (downloadKeyId ?: -1L),
                    ApkDownloadWorker.KEY_TITLE to title,
                    ApkDownloadWorker.KEY_COVER_URL to coverUrl,
                    ApkDownloadWorker.KEY_FILENAME to upload.filename,
                    ApkDownloadWorker.KEY_BUILD_ID to (upload.buildId ?: -1L),
                    ApkDownloadWorker.KEY_CHANNEL_NAME to upload.channelName
                )
            )
            .build()

        val workId = request.id.toString()
        downloadTaskDao.upsert(
            DownloadTaskEntity(
                workId = workId,
                gameId = gameId,
                gameUrl = gameUrl,
                title = title,
                coverUrl = coverUrl,
                uploadId = upload.id,
                filename = upload.filename,
                buildId = upload.buildId,
                channelName = upload.channelName,
                status = "QUEUED",
                bytesDownloaded = 0L,
                totalBytes = upload.sizeBytes,
                apkFilePath = null,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

        downloadNotificationManager.notifyProgress(
            workId = workId,
            title = title,
            progress = -1,
            downloadedBytes = 0L,
            totalBytes = upload.sizeBytes
        )

        workManager.enqueueUniqueWork(
            "download_game_$gameId",
            ExistingWorkPolicy.REPLACE,
            request
        )
        workId
    }

    suspend fun enqueueDirectDownload(
        gameId: Long,
        gameUrl: String,
        title: String,
        coverUrl: String?,
        directUrl: String,
        filename: String,
        uploadId: Long = 0L,
        buildId: Long? = null,
        channelName: String? = null,
        expectedBytes: Long = 0L,
        cookie: String? = null,
        userAgent: String? = null
    ): String = withContext(Dispatchers.IO) {
        val wifiOnly = userPreferencesStore.currentPreferences().downloadOnWifiOnly
        val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<ApkDownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .setInputData(
                workDataOf(
                    ApkDownloadWorker.KEY_GAME_ID to gameId,
                    ApkDownloadWorker.KEY_GAME_URL to gameUrl,
                    ApkDownloadWorker.KEY_UPLOAD_ID to uploadId,
                    ApkDownloadWorker.KEY_TITLE to title,
                    ApkDownloadWorker.KEY_COVER_URL to coverUrl,
                    ApkDownloadWorker.KEY_FILENAME to filename,
                    ApkDownloadWorker.KEY_BUILD_ID to (buildId ?: -1L),
                    ApkDownloadWorker.KEY_CHANNEL_NAME to channelName,
                    ApkDownloadWorker.KEY_DIRECT_URL to directUrl,
                    ApkDownloadWorker.KEY_DIRECT_COOKIE to cookie,
                    ApkDownloadWorker.KEY_DIRECT_USER_AGENT to userAgent
                )
            )
            .build()

        val workId = request.id.toString()
        downloadTaskDao.upsert(
            DownloadTaskEntity(
                workId = workId,
                gameId = gameId,
                gameUrl = gameUrl,
                title = title,
                coverUrl = coverUrl,
                uploadId = uploadId,
                filename = filename,
                buildId = buildId,
                channelName = channelName,
                status = "QUEUED",
                bytesDownloaded = 0L,
                totalBytes = expectedBytes.coerceAtLeast(0L),
                apkFilePath = null,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
        )

        downloadNotificationManager.notifyProgress(
            workId = workId,
            title = title,
            progress = -1,
            downloadedBytes = 0L,
            totalBytes = expectedBytes.coerceAtLeast(0L)
        )

        workManager.enqueueUniqueWork(
            "download_game_$gameId",
            ExistingWorkPolicy.REPLACE,
            request
        )
        workId
    }

    suspend fun cancelDownload(workId: String) = withContext(Dispatchers.IO) {
        runCatching { workManager.cancelWorkById(UUID.fromString(workId)) }
        downloadNotificationManager.cancelProgress(workId)
        downloadNotificationManager.cancelReadyToInstall(workId)
        downloadTaskDao.updateResult(
            workId = workId,
            status = "CANCELLED",
            apkFilePath = null,
            errorMessage = "Cancelled by user",
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun removeTask(workId: String) = withContext(Dispatchers.IO) {
        downloadNotificationManager.cancelProgress(workId)
        downloadNotificationManager.cancelReadyToInstall(workId)
        val task = downloadTaskDao.getByWorkId(workId)
        task?.apkFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        downloadTaskDao.deleteByWorkId(workId)
    }

    suspend fun clearAllTasks() = withContext(Dispatchers.IO) {
        val tasks = downloadTaskDao.getAll()
        for (task in tasks) {
            if (task.status in ACTIVE_STATUSES) {
                runCatching { workManager.cancelWorkById(UUID.fromString(task.workId)) }
            }
            downloadNotificationManager.cancelProgress(task.workId)
            downloadNotificationManager.cancelReadyToInstall(task.workId)
            task.apkFilePath?.let { path ->
                runCatching { File(path).delete() }
            }
        }
        downloadTaskDao.deleteAll()
    }

    private companion object {
        val ACTIVE_STATUSES = setOf("QUEUED", "RESOLVING", "DOWNLOADING", "UNPACKING", "INSTALLING")
    }
}
