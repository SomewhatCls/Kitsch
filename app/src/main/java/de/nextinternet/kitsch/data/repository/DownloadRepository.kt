package de.nextinternet.kitsch.data.repository

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates immediate in-process cancellation of the currently running download
 * without cancelling WorkManager's sequential unique work chain (which would
 * otherwise cascade-cancel downstream queued downloads).
 */
@Singleton
class ActiveDownloadRegistry @Inject constructor() {
    private val activeCancels = ConcurrentHashMap<String, () -> Unit>()
    private val cancelledWorkIds = ConcurrentHashMap.newKeySet<String>()

    fun register(workId: String, onCancel: () -> Unit) {
        activeCancels[workId] = onCancel
        if (workId in cancelledWorkIds) {
            activeCancels.remove(workId)?.invoke()
        }
    }

    fun unregister(workId: String) {
        activeCancels.remove(workId)
        cancelledWorkIds.remove(workId)
    }

    fun cancel(workId: String) {
        cancelledWorkIds.add(workId)
        activeCancels.remove(workId)?.invoke()
    }

    fun isCancelled(workId: String): Boolean = workId in cancelledWorkIds

    fun cancelAll() {
        val callbacks = activeCancels.values.toList()
        activeCancels.clear()
        cancelledWorkIds.clear()
        callbacks.forEach { runCatching { it() } }
    }
}

@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadTaskDao: DownloadTaskDao,
    private val userPreferencesStore: UserPreferencesStore,
    private val downloadNotificationManager: DownloadNotificationManager,
    private val activeDownloadRegistry: ActiveDownloadRegistry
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

        val existingActiveTasks = downloadTaskDao.getAll().filter { it.status in ACTIVE_STATUSES }
        existingActiveTasks
            .filter { it.gameId == gameId }
            .forEach { previous -> cancelTaskForReplacement(previous) }
        val hasOtherActive = existingActiveTasks.any { it.gameId != gameId }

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

        if (!hasOtherActive) {
            downloadNotificationManager.notifyProgress(
                workId = workId,
                title = title,
                progress = -1,
                downloadedBytes = 0L,
                totalBytes = upload.sizeBytes
            )
        }

        workManager.enqueueUniqueWork(
            DOWNLOAD_QUEUE_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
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

        val existingActiveTasks = downloadTaskDao.getAll().filter { it.status in ACTIVE_STATUSES }
        existingActiveTasks
            .filter { it.gameId == gameId }
            .forEach { previous -> cancelTaskForReplacement(previous) }
        val hasOtherActive = existingActiveTasks.any { it.gameId != gameId }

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

        if (!hasOtherActive) {
            downloadNotificationManager.notifyProgress(
                workId = workId,
                title = title,
                progress = -1,
                downloadedBytes = 0L,
                totalBytes = expectedBytes.coerceAtLeast(0L)
            )
        }

        workManager.enqueueUniqueWork(
            DOWNLOAD_QUEUE_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
        workId
    }

    suspend fun cancelDownload(workId: String) = withContext(Dispatchers.IO) {
        val task = downloadTaskDao.getByWorkId(workId)
        downloadTaskDao.updateResult(
            workId = workId,
            status = "CANCELLED",
            apkFilePath = null,
            errorMessage = "Cancelled by user",
            updatedAtMillis = System.currentTimeMillis()
        )
        activeDownloadRegistry.cancel(workId)
        downloadNotificationManager.cancelProgress(workId)
        downloadNotificationManager.cancelReadyToInstall(workId)
        task?.let { deletePartialFile(it) }

        // Only cancel the WorkManager unique chain when no other active/queued tasks remain;
        // otherwise let the cancelled worker exit with Result.success() so downstream items run.
        val hasRemainingActive = downloadTaskDao.getAll().any {
            it.workId != workId && it.status in ACTIVE_STATUSES
        }
        if (!hasRemainingActive) {
            runCatching { workManager.cancelUniqueWork(DOWNLOAD_QUEUE_WORK_NAME) }
        }
    }

    suspend fun removeTask(workId: String) = withContext(Dispatchers.IO) {
        downloadNotificationManager.cancelProgress(workId)
        downloadNotificationManager.cancelReadyToInstall(workId)
        val task = downloadTaskDao.getByWorkId(workId)
        task?.apkFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        task?.let { deletePartialFile(it) }
        downloadTaskDao.deleteByWorkId(workId)
    }

    suspend fun clearAllTasks() = withContext(Dispatchers.IO) {
        activeDownloadRegistry.cancelAll()
        runCatching { workManager.cancelUniqueWork(DOWNLOAD_QUEUE_WORK_NAME) }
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
            deletePartialFile(task)
        }
        downloadTaskDao.deleteAll()
    }

    /**
     * Reconciles downloads that were mid-flight when the app process was killed.
     * If WorkManager has queued the task for retry (e.g. waiting for network), reflect
     * it as PAUSED with its preserved partial byte count instead of appearing stuck.
     */
    suspend fun reconcileInterruptedDownloads() = withContext(Dispatchers.IO) {
        val tasks = downloadTaskDao.getAll()
        val now = System.currentTimeMillis()
        for (task in tasks) {
            if (task.status !in INTERRUPTIBLE_STATUSES) continue
            val workInfo = runCatching {
                workManager.getWorkInfoById(UUID.fromString(task.workId)).get()
            }.getOrNull()
            if (workInfo?.state == WorkInfo.State.RUNNING) continue

            val partFile = partialFileFor(task)
            val savedBytes = if (partFile.exists()) {
                partFile.length().coerceAtLeast(task.bytesDownloaded)
            } else {
                task.bytesDownloaded
            }
            if (workInfo?.state == WorkInfo.State.ENQUEUED || workInfo?.state == WorkInfo.State.BLOCKED) {
                downloadTaskDao.updatePaused(
                    workId = task.workId,
                    bytesDownloaded = savedBytes,
                    totalBytes = task.totalBytes.coerceAtLeast(savedBytes),
                    errorMessage = ApkDownloadWorker.PAUSED_MESSAGE,
                    updatedAtMillis = now
                )
            }
        }
    }

    private suspend fun cancelTaskForReplacement(task: DownloadTaskEntity) {
        downloadTaskDao.updateResult(
            workId = task.workId,
            status = "CANCELLED",
            apkFilePath = null,
            errorMessage = "Replaced by new download",
            updatedAtMillis = System.currentTimeMillis()
        )
        activeDownloadRegistry.cancel(task.workId)
        downloadNotificationManager.cancelProgress(task.workId)
        downloadNotificationManager.cancelReadyToInstall(task.workId)
        deletePartialFile(task)
    }

    private fun partialFileFor(task: DownloadTaskEntity): File {
        val apksDir = File(context.filesDir, "apks")
        val safeName = ApkDownloadWorker.buildSafeApkFilename(task.filename, task.gameId, task.uploadId)
        return File(apksDir, "$safeName.part")
    }

    private fun deletePartialFile(task: DownloadTaskEntity) {
        runCatching { partialFileFor(task).delete() }
    }

    private companion object {
        const val DOWNLOAD_QUEUE_WORK_NAME = "apk_download_queue"
        val ACTIVE_STATUSES = setOf("QUEUED", "RESOLVING", "DOWNLOADING", "PAUSED", "UNPACKING", "INSTALLING")
        val INTERRUPTIBLE_STATUSES = setOf("RESOLVING", "DOWNLOADING")
    }
}
