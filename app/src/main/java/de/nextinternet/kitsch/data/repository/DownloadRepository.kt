package de.nextinternet.kitsch.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.workDataOf
import de.nextinternet.kitsch.core.database.DownloadTaskDao
import de.nextinternet.kitsch.core.database.DownloadTaskEntity
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.settings.UserPreferencesStore
import de.nextinternet.kitsch.domain.model.GameUpload
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/**
 * Coordinates immediate in-process cancellation of the currently running download
 * without cancelling WorkManager's sequential unique work chain (which would
 * otherwise cascade-cancel downstream queued downloads).
 */
@Singleton
class ActiveDownloadRegistry @Inject constructor() {
    private val activeCancels = ConcurrentHashMap<String, () -> Unit>()
    private val cancelledWorkIds = ConcurrentHashMap.newKeySet<String>()
    private val pausedWorkIds = ConcurrentHashMap.newKeySet<String>()

    fun register(workId: String, onCancel: () -> Unit) {
        activeCancels[workId] = onCancel
        if (workId in cancelledWorkIds || workId in pausedWorkIds) {
            activeCancels.remove(workId)?.invoke()
        }
    }

    fun unregister(workId: String) {
        activeCancels.remove(workId)
        cancelledWorkIds.remove(workId)
        pausedWorkIds.remove(workId)
    }

    fun cancel(workId: String) {
        pausedWorkIds.remove(workId)
        cancelledWorkIds.add(workId)
        activeCancels.remove(workId)?.invoke()
    }

    fun pause(workId: String) {
        pausedWorkIds.add(workId)
        activeCancels.remove(workId)?.invoke()
    }

    fun isCancelled(workId: String): Boolean = workId in cancelledWorkIds

    fun isPaused(workId: String): Boolean = workId in pausedWorkIds

    fun cancelAll() {
        val callbacks = activeCancels.values.toList()
        activeCancels.clear()
        cancelledWorkIds.clear()
        pausedWorkIds.clear()
        callbacks.forEach { runCatching { it() } }
    }

    /**
     * Aborts any in-flight HTTP call without marking it user-cancelled or user-paused, so the
     * worker saves its .part progress and transitions cleanly to PAUSED on network loss.
     */
    fun pauseAllActive() {
        val callbacks = activeCancels.values.toList()
        activeCancels.clear()
        callbacks.forEach { runCatching { it() } }
    }
}

@Singleton
class DownloadRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadTaskDao: DownloadTaskDao,
    private val userPreferencesStore: UserPreferencesStore,
    private val downloadNotificationManager: DownloadNotificationManager,
    private val activeDownloadRegistry: ActiveDownloadRegistry,
    private val apkInstaller: ApkInstaller
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val connectivityManager: ConnectivityManager? by lazy {
        context.getSystemService(ConnectivityManager::class.java)
    }
    private val queueMutex = Mutex()
    private val workInputsByTaskId = ConcurrentHashMap<String, Data>()
    private val networkMonitorRegistered = AtomicBoolean(false)
    @Volatile
    private var hasPausedDownloads = false
    @Volatile
    private var activeNetworkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var reconnectDebounceJob: Job? = null
    @Volatile
    private var lastForegroundRecoveryMs: Long = 0L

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
        val taskId = UUID.randomUUID().toString()
        val inputData = workDataOf(
            ApkDownloadWorker.KEY_TASK_ID to taskId,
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
        workInputsByTaskId[taskId] = inputData
        val request = buildDownloadRequest(inputData, networkType)

        queueMutex.withLock {
            val existingActiveTasks = downloadTaskDao.getAll().filter { it.status in ACTIVE_STATUSES }
            existingActiveTasks
                .filter { it.gameId == gameId }
                .forEach { previous -> cancelTaskForReplacement(previous) }
            val hasOtherActive = existingActiveTasks.any { it.gameId != gameId }

            downloadTaskDao.upsert(
                DownloadTaskEntity(
                    workId = taskId,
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
                    workId = taskId,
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
        }
        taskId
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
        val taskId = UUID.randomUUID().toString()
        val inputData = workDataOf(
            ApkDownloadWorker.KEY_TASK_ID to taskId,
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
        workInputsByTaskId[taskId] = inputData
        val request = buildDownloadRequest(inputData, networkType)

        queueMutex.withLock {
            val existingActiveTasks = downloadTaskDao.getAll().filter { it.status in ACTIVE_STATUSES }
            existingActiveTasks
                .filter { it.gameId == gameId }
                .forEach { previous -> cancelTaskForReplacement(previous) }
            val hasOtherActive = existingActiveTasks.any { it.gameId != gameId }

            downloadTaskDao.upsert(
                DownloadTaskEntity(
                    workId = taskId,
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
                    workId = taskId,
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
        }
        taskId
    }

    /**
     * Monitors default network connectivity only while at least one download is active or paused,
     * unregistering the callback immediately when the queue is idle for zero idle battery overhead.
     */
    fun registerNetworkMonitor(scope: CoroutineScope) {
        if (!networkMonitorRegistered.compareAndSet(false, true)) return
        val cm = connectivityManager ?: return
        scope.launch(Dispatchers.IO) {
            downloadTaskDao.observeAll()
                .map { tasks ->
                    val hasActive = tasks.any { it.status in ACTIVE_STATUSES }
                    val hasAutoResumablePaused = tasks.any {
                        it.status == "PAUSED" && it.errorMessage != ApkDownloadWorker.USER_PAUSED_MESSAGE
                    }
                    hasActive to hasAutoResumablePaused
                }
                .distinctUntilChanged()
                .collect { (hasActive, hasPaused) ->
                    hasPausedDownloads = hasPaused
                    if (hasActive && activeNetworkCallback == null) {
                        val callback = object : ConnectivityManager.NetworkCallback() {
                            override fun onAvailable(network: Network) {
                                if (hasPausedDownloads) {
                                    scheduleAutoResume(scope)
                                }
                            }

                            override fun onCapabilitiesChanged(
                                network: Network,
                                networkCapabilities: NetworkCapabilities
                            ) {
                                if (hasPausedDownloads &&
                                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                                ) {
                                    scheduleAutoResume(scope)
                                }
                            }

                            override fun onLost(network: Network) {
                                reconnectDebounceJob?.cancel()
                                if (cm.activeNetwork == null) {
                                    activeDownloadRegistry.pauseAllActive()
                                }
                            }
                        }
                        if (runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess) {
                            activeNetworkCallback = callback
                        }
                    } else if (!hasActive && activeNetworkCallback != null) {
                        reconnectDebounceJob?.cancel()
                        activeNetworkCallback?.let { cb ->
                            runCatching { cm.unregisterNetworkCallback(cb) }
                        }
                        activeNetworkCallback = null
                    }
                }
        }
    }

    private fun scheduleAutoResume(scope: CoroutineScope) {
        reconnectDebounceJob?.cancel()
        reconnectDebounceJob = scope.launch(Dispatchers.IO) {
            // Brief settle delay so DNS and routing are ready on reconnect.
            delay(1_200.milliseconds)
            if (hasPausedDownloads) {
                resumePausedDownloads()
            }
        }
    }

    suspend fun resumePausedDownloads() = withContext(Dispatchers.IO) {
        val wifiOnly = userPreferencesStore.currentPreferences().downloadOnWifiOnly
        if (!isNetworkSatisfied(wifiOnly)) return@withContext
        val tasks = downloadTaskDao.getAll()
        if (tasks.any { it.status in IN_FLIGHT_STATUSES }) return@withContext
        val paused = tasks.firstOrNull {
            it.status == "PAUSED" && it.errorMessage != ApkDownloadWorker.USER_PAUSED_MESSAGE
        } ?: return@withContext
        resumeDownload(paused.workId)
    }

    /**
     * Called when Kitsch returns to the foreground. Detects downloads that stalled in the
     * background (e.g., frozen TCP socket under Doze, OS-killed worker, or WorkManager
     * exponential retry backoff) and resumes them immediately without requiring manual
     * stop/restart.
     */
    suspend fun recoverStalledOrPausedDownloads() = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastForegroundRecoveryMs < FOREGROUND_RECOVERY_COOLDOWN_MS) return@withContext
        lastForegroundRecoveryMs = now

        val tasks = downloadTaskDao.getAll()
        if (tasks.none { it.status in ACTIVE_STATUSES }) return@withContext

        val wifiOnly = userPreferencesStore.currentPreferences().downloadOnWifiOnly
        if (!isNetworkSatisfied(wifiOnly)) return@withContext

        val queueWorkInfos = runCatching {
            workManager.getWorkInfosForUniqueWork(DOWNLOAD_QUEUE_WORK_NAME).get()
        }.getOrDefault(emptyList())
        val hasRunningWork = queueWorkInfos.any { it.state == WorkInfo.State.RUNNING }

        val inFlight = tasks.filter { it.status in IN_FLIGHT_STATUSES }
        if (inFlight.isNotEmpty()) {
            if (!hasRunningWork) {
                // Worker stopped or was killed by Android while backgrounded without updating Room.
                for (task in inFlight) {
                    val partFile = partialFileFor(task)
                    val savedBytes = if (partFile.exists()) {
                        partFile.length().coerceAtLeast(task.bytesDownloaded)
                    } else {
                        0L
                    }
                    downloadTaskDao.updatePaused(
                        workId = task.workId,
                        bytesDownloaded = savedBytes,
                        totalBytes = task.totalBytes.coerceAtLeast(savedBytes),
                        errorMessage = ApkDownloadWorker.PAUSED_MESSAGE,
                        updatedAtMillis = now
                    )
                }
                resumePausedDownloads()
                return@withContext
            }

            // WorkManager still reports RUNNING, but check whether the TCP stream stalled
            // silently in the background (normal active streams update updatedAtMillis every ~450ms).
            val stalledStream = inFlight.firstOrNull { task ->
                (task.status == "DOWNLOADING" || task.status == "RESOLVING") &&
                    (now - task.updatedAtMillis) >= STALLED_STREAM_THRESHOLD_MS
            }
            if (stalledStream != null) {
                // Abort the frozen OkHttp Call so input.read() unblocks and flushes .part,
                // then immediately replace the WorkManager chain to start a fresh Range request.
                activeDownloadRegistry.pauseAllActive()
                delay(400.milliseconds)
                val refreshed = downloadTaskDao.getByWorkId(stalledStream.workId)
                if (refreshed != null &&
                    (refreshed.status == "PAUSED" || refreshed.status == "DOWNLOADING" || refreshed.status == "RESOLVING") &&
                    refreshed.errorMessage != ApkDownloadWorker.USER_PAUSED_MESSAGE
                ) {
                    val partFile = partialFileFor(refreshed)
                    val savedBytes = if (partFile.exists()) {
                        partFile.length().coerceAtLeast(refreshed.bytesDownloaded)
                    } else {
                        0L
                    }
                    downloadTaskDao.updatePaused(
                        workId = refreshed.workId,
                        bytesDownloaded = savedBytes,
                        totalBytes = refreshed.totalBytes.coerceAtLeast(savedBytes),
                        errorMessage = ApkDownloadWorker.PAUSED_MESSAGE,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    resumeDownload(refreshed.workId)
                }
                return@withContext
            }
            return@withContext
        }

        // No task is in-flight: resume any auto-paused download or kick a QUEUED task that is
        // sitting in WorkManager backoff/Doze deferral.
        if (!hasRunningWork) {
            val autoPaused = tasks.firstOrNull {
                it.status == "PAUSED" && it.errorMessage != ApkDownloadWorker.USER_PAUSED_MESSAGE
            }
            if (autoPaused != null) {
                resumeDownload(autoPaused.workId)
                return@withContext
            }
            val stuckQueued = tasks.firstOrNull { it.status == "QUEUED" }
            if (stuckQueued != null) {
                resumeDownload(stuckQueued.workId)
            }
        }
    }

    /**
     * Resumes a PAUSED download (preserving its `.part` file via HTTP Range) or restarts
     * a FAILED/CANCELLED download immediately.
     */
    suspend fun resumeDownload(taskId: String): Result<Unit> = withContext(Dispatchers.IO) {
        queueMutex.withLock {
            val task = downloadTaskDao.getByWorkId(taskId)
                ?: return@withLock Result.failure(IllegalStateException("Download task not found"))
            if (task.status in IN_FLIGHT_STATUSES) {
                return@withLock Result.success(Unit)
            }

            val wifiOnly = userPreferencesStore.currentPreferences().downloadOnWifiOnly
            if (!isNetworkSatisfied(wifiOnly)) {
                val msg = if (wifiOnly) "Waiting for Wi-Fi connection" else "No internet connection"
                return@withLock Result.failure(IllegalStateException(msg))
            }

            val inputData = resolveInputData(task)
                ?: return@withLock Result.failure(
                    IllegalStateException("Please restart this download from the game page.")
                )

            val partFile = partialFileFor(task)
            val savedBytes = if (partFile.exists()) {
                partFile.length().coerceAtLeast(task.bytesDownloaded)
            } else {
                0L
            }
            val totalBytes = task.totalBytes.coerceAtLeast(savedBytes)
            val networkType = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED

            activeDownloadRegistry.unregister(taskId)
            downloadTaskDao.updateProgress(
                workId = taskId,
                status = "QUEUED",
                bytesDownloaded = savedBytes,
                totalBytes = totalBytes,
                updatedAtMillis = System.currentTimeMillis()
            )

            val allTasks = downloadTaskDao.getAll()
            val hasRunningOther = allTasks.any { it.workId != taskId && it.status in IN_FLIGHT_STATUSES }

            if (hasRunningOther) {
                val request = buildDownloadRequest(inputData, networkType)
                workManager.enqueueUniqueWork(
                    DOWNLOAD_QUEUE_WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    request
                )
            } else {
                // Rebuild the sequential chain with ExistingWorkPolicy.REPLACE so WorkManager's
                // GreedyScheduler starts immediately instead of waiting on a stalled retry job.
                val headRequest = buildDownloadRequest(inputData, networkType)
                val remainingQueued = allTasks.filter { it.workId != taskId && it.status == "QUEUED" }
                val pct = if (totalBytes > 0L && savedBytes > 0L) {
                    ((savedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                } else {
                    -1
                }
                downloadNotificationManager.notifyProgress(
                    workId = taskId,
                    title = task.title,
                    progress = pct,
                    downloadedBytes = savedBytes,
                    totalBytes = totalBytes
                )
                var continuation = workManager.beginUniqueWork(
                    DOWNLOAD_QUEUE_WORK_NAME,
                    ExistingWorkPolicy.REPLACE,
                    headRequest
                )
                for (queued in remainingQueued) {
                    val queuedInput = resolveInputData(queued) ?: continue
                    continuation = continuation.then(buildDownloadRequest(queuedInput, networkType))
                }
                continuation.enqueue()
            }
            Result.success(Unit)
        }
    }

    suspend fun pauseDownload(workId: String) = withContext(Dispatchers.IO) {
        val task = downloadTaskDao.getByWorkId(workId) ?: return@withContext
        if (task.status !in setOf("QUEUED", "RESOLVING", "DOWNLOADING")) return@withContext
        val partFile = partialFileFor(task)
        val savedBytes = if (partFile.exists()) {
            partFile.length().coerceAtLeast(task.bytesDownloaded)
        } else {
            task.bytesDownloaded
        }
        downloadTaskDao.updatePaused(
            workId = workId,
            bytesDownloaded = savedBytes,
            totalBytes = task.totalBytes.coerceAtLeast(savedBytes),
            errorMessage = ApkDownloadWorker.USER_PAUSED_MESSAGE,
            updatedAtMillis = System.currentTimeMillis()
        )
        activeDownloadRegistry.pause(workId)
        downloadNotificationManager.cancelProgress(workId)

        val hasRemainingInFlight = downloadTaskDao.getAll().any {
            it.workId != workId && it.status in IN_FLIGHT_STATUSES
        }
        if (!hasRemainingInFlight) {
            runCatching { workManager.cancelUniqueWork(DOWNLOAD_QUEUE_WORK_NAME) }
        }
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
        sweepOrphanedApkFiles(retainedFileNames = emptySet())
    }

    /**
     * Reconciles downloads that were mid-flight when the app process was killed (force-stop,
     * crash, or dead battery) and sweeps any orphaned APK/archive/temp files from internal storage.
     */
    suspend fun reconcileInterruptedDownloads() = withContext(Dispatchers.IO) {
        val tasks = downloadTaskDao.getAll()
        val now = System.currentTimeMillis()
        val deleteApkAfterInstall = runCatching {
            userPreferencesStore.currentPreferences().deleteApkAfterInstall
        }.getOrDefault(true)
        val queueWorkInfos = runCatching {
            workManager.getWorkInfosForUniqueWork(DOWNLOAD_QUEUE_WORK_NAME).get()
        }.getOrDefault(emptyList())
        val hasRunningWork = queueWorkInfos.any { it.state == WorkInfo.State.RUNNING }

        val retainedFileNames = mutableSetOf<String>()

        for (task in tasks) {
            when (task.status) {
                "INSTALLED" -> {
                    deletePartialFile(task)
                    val path = task.apkFilePath
                    if (!path.isNullOrBlank()) {
                        val file = File(path)
                        if (deleteApkAfterInstall) {
                            runCatching { file.delete() }
                            downloadTaskDao.markInstalledByApkPath(
                                apkFilePath = path,
                                apkFilePathAfter = null,
                                updatedAtMillis = now
                            )
                        } else if (file.exists() && file.length() > 0L) {
                            retainedFileNames.add(file.name)
                        }
                    }
                }

                "FAILED", "CANCELLED", ApkDownloadWorker.STATUS_NEEDS_WEB_CAPTURE -> {
                    deletePartialFile(task)
                    task.apkFilePath?.let { path ->
                        runCatching { File(path).delete() }
                    }
                }

                "COMPLETED", "INSTALLING" -> {
                    deletePartialFile(task)
                    val path = task.apkFilePath
                    val file = if (!path.isNullOrBlank()) File(path) else null
                    if (file == null || !file.exists() || file.length() <= 0L) {
                        file?.let { runCatching { it.delete() } }
                        downloadTaskDao.updateResult(
                            workId = task.workId,
                            status = "FAILED",
                            apkFilePath = null,
                            errorMessage = "Downloaded file is no longer available.",
                            updatedAtMillis = now
                        )
                    } else if (task.status == "INSTALLING" && apkInstaller.isApkAlreadyInstalled(file)) {
                        if (deleteApkAfterInstall) {
                            runCatching { file.delete() }
                        } else {
                            retainedFileNames.add(file.name)
                        }
                        downloadTaskDao.markInstalledByApkPath(
                            apkFilePath = path!!,
                            apkFilePathAfter = if (deleteApkAfterInstall) null else path,
                            updatedAtMillis = now
                        )
                    } else {
                        if (task.status == "INSTALLING") {
                            downloadTaskDao.updateResult(
                                workId = task.workId,
                                status = "COMPLETED",
                                apkFilePath = path,
                                errorMessage = null,
                                updatedAtMillis = now
                            )
                        }
                        retainedFileNames.add(file.name)
                    }
                }

                "QUEUED", "RESOLVING", "DOWNLOADING", "PAUSED", "UNPACKING" -> {
                    if (hasRunningWork) {
                        retainedFileNames.add(partialFileFor(task).name)
                        retainedFileNames.add(unpackingFileFor(task).name)
                        continue
                    }
                    // Any in-progress unpacking file cannot be resumed after process death.
                    runCatching { unpackingFileFor(task).delete() }

                    val canResume = resolveInputData(task) != null
                    if (!canResume) {
                        deletePartialFile(task)
                        task.apkFilePath?.let { path -> runCatching { File(path).delete() } }
                        downloadNotificationManager.cancelProgress(task.workId)
                        downloadTaskDao.updateResult(
                            workId = task.workId,
                            status = "FAILED",
                            apkFilePath = null,
                            errorMessage = "Download was interrupted and can't be resumed. Please download again.",
                            updatedAtMillis = now
                        )
                    } else {
                        val partFile = partialFileFor(task)
                        val savedBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
                        if (savedBytes > 0L) {
                            retainedFileNames.add(partFile.name)
                        }
                        if (task.status in INTERRUPTIBLE_STATUSES) {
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
            }
        }

        if (!hasRunningWork) {
            sweepOrphanedApkFiles(retainedFileNames)
            resumePausedDownloads()
        }
    }

    private fun buildDownloadRequest(inputData: Data, networkType: NetworkType): OneTimeWorkRequest =
        OneTimeWorkRequestBuilder<ApkDownloadWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(
                BackoffPolicy.LINEAR,
                WorkRequest.MIN_BACKOFF_MILLIS,
                TimeUnit.MILLISECONDS
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(networkType)
                    .build()
            )
            .setInputData(inputData)
            .build()

    private fun resolveInputData(task: DownloadTaskEntity): Data? {
        workInputsByTaskId[task.workId]?.let { return it }
        if (task.uploadId <= 0L) return null
        return workDataOf(
            ApkDownloadWorker.KEY_TASK_ID to task.workId,
            ApkDownloadWorker.KEY_GAME_ID to task.gameId,
            ApkDownloadWorker.KEY_GAME_URL to task.gameUrl,
            ApkDownloadWorker.KEY_UPLOAD_ID to task.uploadId,
            ApkDownloadWorker.KEY_DOWNLOAD_KEY_ID to -1L,
            ApkDownloadWorker.KEY_TITLE to task.title,
            ApkDownloadWorker.KEY_COVER_URL to task.coverUrl,
            ApkDownloadWorker.KEY_FILENAME to task.filename,
            ApkDownloadWorker.KEY_BUILD_ID to (task.buildId ?: -1L),
            ApkDownloadWorker.KEY_CHANNEL_NAME to task.channelName
        )
    }

    private fun isNetworkSatisfied(wifiOnly: Boolean): Boolean {
        val cm = connectivityManager ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(activeNetwork) ?: return false
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (wifiOnly && !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) {
            return false
        }
        return true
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

    private fun unpackingFileFor(task: DownloadTaskEntity): File {
        val apksDir = File(context.filesDir, "apks")
        val safeName = ApkDownloadWorker.buildSafeApkFilename(task.filename, task.gameId, task.uploadId)
        return File(apksDir, "$safeName.unpacking")
    }

    private fun deletePartialFile(task: DownloadTaskEntity) {
        runCatching { partialFileFor(task).delete() }
        runCatching { unpackingFileFor(task).delete() }
    }

    private fun sweepOrphanedApkFiles(retainedFileNames: Set<String>) {
        val apksDir = File(context.filesDir, "apks")
        if (!apksDir.exists()) return
        apksDir.listFiles()?.forEach { file ->
            if (file.name !in retainedFileNames) {
                runCatching { file.deleteRecursively() }
            }
        }
    }

    private companion object {
        const val DOWNLOAD_QUEUE_WORK_NAME = "apk_download_queue"
        private const val FOREGROUND_RECOVERY_COOLDOWN_MS = 2_000L
        private const val STALLED_STREAM_THRESHOLD_MS = 15_000L
        val ACTIVE_STATUSES = setOf("QUEUED", "RESOLVING", "DOWNLOADING", "PAUSED", "UNPACKING", "INSTALLING")
        val IN_FLIGHT_STATUSES = setOf("RESOLVING", "DOWNLOADING", "UNPACKING", "INSTALLING")
        val INTERRUPTIBLE_STATUSES = setOf("RESOLVING", "DOWNLOADING", "UNPACKING")
    }
}
