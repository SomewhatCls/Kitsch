package de.nextinternet.kitsch.data.repository

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import de.nextinternet.kitsch.core.database.DownloadTaskDao
import de.nextinternet.kitsch.core.installer.ApkArchiveExtractor
import de.nextinternet.kitsch.core.installer.ApkExtractionResult
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.network.ItchHttpErrors
import de.nextinternet.kitsch.core.network.ItchHttpException
import de.nextinternet.kitsch.core.notifications.AppForegroundTracker
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.api.DownloadUrlResponse
import de.nextinternet.kitsch.data.api.ItchApiService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

@HiltWorker
class ApkDownloadWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val apiService: ItchApiService,
    private val okHttpClient: OkHttpClient,
    private val downloadTaskDao: DownloadTaskDao,
    private val apkInstaller: ApkInstaller,
    private val apkArchiveExtractor: ApkArchiveExtractor,
    private val appForegroundTracker: AppForegroundTracker,
    private val downloadNotificationManager: DownloadNotificationManager,
    private val activeDownloadRegistry: ActiveDownloadRegistry,
    private val json: Json
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        downloadNotificationManager.ensureChannels()
        val taskId = inputData.getString(KEY_TASK_ID)?.takeIf { it.isNotBlank() } ?: id.toString()
        val title = inputData.getString(KEY_TITLE) ?: "Game"
        return createForegroundInfo(workId = taskId, title = title)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val workId = inputData.getString(KEY_TASK_ID)?.takeIf { it.isNotBlank() } ?: id.toString()
        val gameId = inputData.getLong(KEY_GAME_ID, 0L)
        val gameUrl = inputData.getString(KEY_GAME_URL).orEmpty()
        val uploadId = inputData.getLong(KEY_UPLOAD_ID, 0L)
        val downloadKeyId = inputData.getLong(KEY_DOWNLOAD_KEY_ID, -1L).takeIf { it > 0L }
        val title = inputData.getString(KEY_TITLE) ?: "Game"
        val coverUrl = inputData.getString(KEY_COVER_URL)
        val filename = inputData.getString(KEY_FILENAME) ?: "game_$uploadId.apk"
        val buildId = inputData.getLong(KEY_BUILD_ID, -1L).takeIf { it > 0L }
        val channelName = inputData.getString(KEY_CHANNEL_NAME)
        val directUrl = inputData.getString(KEY_DIRECT_URL)?.takeIf { it.isNotBlank() }
        val directCookie = inputData.getString(KEY_DIRECT_COOKIE)?.takeIf { it.isNotBlank() }
        val directUserAgent = inputData.getString(KEY_DIRECT_USER_AGENT)?.takeIf { it.isNotBlank() }

        if (gameId <= 0L || (uploadId <= 0L && directUrl == null)) {
            activeDownloadRegistry.unregister(workId)
            return@withContext Result.success()
        }

        // 1. Prepare internal storage directory: context.filesDir/apks/
        val apksDir = File(appContext.filesDir, "apks").apply { mkdirs() }
        val safeName = buildSafeApkFilename(filename, gameId, uploadId)
        val tempDownloadFile = File(apksDir, "$safeName.part")
        val targetFile = File(apksDir, safeName)
        val unpackingFile = File(apksDir, "${targetFile.name}.unpacking")

        val existingTask = downloadTaskDao.getByWorkId(workId)
        if (existingTask == null || existingTask.status == "CANCELLED" || activeDownloadRegistry.isCancelled(workId)) {
            runCatching { tempDownloadFile.delete() }
            runCatching { unpackingFile.delete() }
            downloadNotificationManager.cancelProgress(workId)
            activeDownloadRegistry.unregister(workId)
            return@withContext Result.success()
        }

        val existingBytes = if (tempDownloadFile.exists()) tempDownloadFile.length().coerceAtLeast(0L) else 0L
        var knownTotalBytes = existingTask.totalBytes.coerceAtLeast(0L)

        downloadNotificationManager.ensureChannels()
        // Promote to foreground once at start with a valid monochrome status-bar icon.
        // Progress updates below use NotificationManager.notify() instead of re-invoking
        // setForeground(), avoiding ForegroundServiceStartNotAllowedException if backgrounded.
        val promoted = runCatching {
            setForeground(createForegroundInfo(workId = workId, title = title))
        }.isSuccess
        if (!promoted) {
            val initialPct = if (knownTotalBytes > 0L && existingBytes > 0L) {
                ((existingBytes * 100) / knownTotalBytes).toInt().coerceIn(0, 100)
            } else {
                -1
            }
            downloadNotificationManager.notifyProgress(
                workId = workId,
                title = title,
                progress = initialPct,
                downloadedBytes = existingBytes,
                totalBytes = knownTotalBytes
            )
        }

        try {
            downloadTaskDao.updateProgress(
                workId = workId,
                status = if (existingBytes > 0L) "DOWNLOADING" else "RESOLVING",
                bytesDownloaded = existingBytes,
                totalBytes = knownTotalBytes,
                updatedAtMillis = System.currentTimeMillis()
            )

            // 2. Streaming OkHttp client (avoids buffering large APKs into RAM)
            val downloadClient = okHttpClient.newBuilder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()

            val outcome = if (directUrl != null) {
                executeResumableRequest(
                    downloadClient = downloadClient,
                    url = directUrl,
                    targetFile = tempDownloadFile,
                    workId = workId,
                    title = title,
                    knownTotalBytes = knownTotalBytes,
                    onTotalBytesKnown = { knownTotalBytes = it },
                    cookie = directCookie,
                    userAgent = directUserAgent
                )
            } else {
                // Obtain a fresh itch.io download session UUID on each attempt/resume
                val session = apiService.createDownloadSession(gameId = gameId)
                if (session.uuid.isBlank()) {
                    error(session.errors?.joinToString(", ") ?: "Failed to create itch.io download session")
                }

                val uploadUrl = "https://api.itch.io/uploads/$uploadId/download".toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("download_session_uuid", session.uuid)
                    .apply {
                        if (downloadKeyId != null) {
                            addQueryParameter("download_key_id", downloadKeyId.toString())
                        }
                    }
                    .build()

                val initialRequest = Request.Builder().url(uploadUrl).build()
                // Do not auto-follow 3xx redirects from api.itch.io so we can capture the
                // signed CDN URL and request it with an HTTP Range header on resume.
                val noRedirectClient = downloadClient.newBuilder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .build()
                val initialCall = noRedirectClient.newCall(initialRequest)
                var redirectUrl: String? = null
                val initialOutcome = executeCancellableCall(initialCall, workId) { initialResponse ->
                    if (initialResponse.isRedirect) {
                        val location = initialResponse.header("Location")
                        redirectUrl = location?.let { initialResponse.request.url.resolve(it)?.toString() }
                        null
                    } else {
                        handleDownloadResponse(
                            response = initialResponse,
                            downloadClient = downloadClient,
                            targetFile = tempDownloadFile,
                            workId = workId,
                            title = title,
                            knownTotalBytes = knownTotalBytes,
                            onTotalBytesKnown = { knownTotalBytes = it }
                        )
                    }
                }
                initialOutcome ?: run {
                    val targetUrl = redirectUrl
                        ?: error("Download redirect missing Location header")
                    executeResumableRequest(
                        downloadClient = downloadClient,
                        url = targetUrl,
                        targetFile = tempDownloadFile,
                        workId = workId,
                        title = title,
                        knownTotalBytes = knownTotalBytes,
                        onTotalBytesKnown = { knownTotalBytes = it }
                    )
                }
            }

            when (outcome) {
                is DownloadOutcome.Cancelled -> {
                    runCatching { tempDownloadFile.delete() }
                    runCatching { unpackingFile.delete() }
                    downloadNotificationManager.cancelProgress(workId)
                    return@withContext Result.success()
                }
                is DownloadOutcome.Paused -> {
                    val isUserPaused = activeDownloadRegistry.isPaused(workId) ||
                        runCatching {
                            val current = downloadTaskDao.getByWorkId(workId)
                            current?.status == "PAUSED" && current.errorMessage == USER_PAUSED_MESSAGE
                        }.getOrDefault(false)
                    withContext(NonCancellable) {
                        downloadNotificationManager.cancelProgress(workId)
                        val savedBytes = tempDownloadFile.length().coerceAtLeast(0L)
                        downloadTaskDao.updatePaused(
                            workId = workId,
                            bytesDownloaded = savedBytes,
                            totalBytes = knownTotalBytes.coerceAtLeast(savedBytes),
                            errorMessage = if (isUserPaused) USER_PAUSED_MESSAGE else PAUSED_MESSAGE,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    }
                    if (isUserPaused) {
                        return@withContext Result.success()
                    }
                    if (isStopped) {
                        throw CancellationException("Download paused due to WorkManager stop")
                    }
                    return@withContext Result.retry()
                }
                is DownloadOutcome.NeedsWebCapture -> {
                    runCatching { tempDownloadFile.delete() }
                    runCatching { unpackingFile.delete() }
                    downloadNotificationManager.cancelProgress(workId)
                    downloadTaskDao.updateResult(
                        workId = workId,
                        status = STATUS_NEEDS_WEB_CAPTURE,
                        apkFilePath = null,
                        errorMessage = outcome.url,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    return@withContext Result.success()
                }
                DownloadOutcome.Completed -> Unit
            }

            // 3. Unpack ZIP archive if the download wrapped an APK inside a compressed archive
            val finalApkFile = when (
                val extraction = apkArchiveExtractor.prepareInstallableApk(
                    downloadedFile = tempDownloadFile,
                    outputApkFile = targetFile,
                    onUnpackingStarted = {
                        downloadTaskDao.updateProgress(
                            workId = workId,
                            status = "UNPACKING",
                            bytesDownloaded = tempDownloadFile.length(),
                            totalBytes = tempDownloadFile.length(),
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        downloadNotificationManager.notifyProgress(
                            workId = workId,
                            title = title,
                            progress = -1,
                            downloadedBytes = 0L,
                            totalBytes = 0L
                        )
                    }
                )
            ) {
                is ApkExtractionResult.Ready -> extraction.apkFile
                is ApkExtractionResult.Failure -> error(extraction.message)
            }

            downloadTaskDao.updateResult(
                workId = workId,
                status = "COMPLETED",
                apkFilePath = finalApkFile.absolutePath,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )
            downloadNotificationManager.cancelProgress(workId)

            if (appForegroundTracker.isInForeground) {
                // User is already in the app: launch the installer directly without posting a completion notification
                if (apkInstaller.canRequestPackageInstalls()) {
                    downloadTaskDao.updateResult(
                        workId = workId,
                        status = "INSTALLING",
                        apkFilePath = finalApkFile.absolutePath,
                        errorMessage = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                    apkInstaller.installApk(
                        apkFilePath = finalApkFile.absolutePath,
                        gameId = gameId,
                        gameUrl = gameUrl,
                        title = title,
                        coverUrl = coverUrl,
                        uploadId = uploadId,
                        buildId = buildId,
                        channelName = channelName
                    )
                    downloadTaskDao.updateResult(
                        workId = workId,
                        status = "COMPLETED",
                        apkFilePath = finalApkFile.absolutePath,
                        errorMessage = null,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
            } else {
                // User is outside the app: notify them that the download is ready to install
                downloadNotificationManager.notifyReadyToInstall(
                    workId = workId,
                    gameId = gameId,
                    gameUrl = gameUrl,
                    title = title,
                    coverUrl = coverUrl,
                    uploadId = uploadId,
                    buildId = buildId,
                    channelName = channelName,
                    apkFilePath = finalApkFile.absolutePath
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            // WorkManager stopped the coroutine (network lost, OS preemption, user pause, or user cancel).
            // Preserve the .part file and mark PAUSED unless the user explicitly cancelled.
            withContext(NonCancellable) {
                downloadNotificationManager.cancelProgress(workId)
                val currentTask = runCatching { downloadTaskDao.getByWorkId(workId) }.getOrNull()
                if (currentTask == null || currentTask.status == "CANCELLED") {
                    runCatching { tempDownloadFile.delete() }
                } else {
                    val isUserPaused = activeDownloadRegistry.isPaused(workId) ||
                        (currentTask.status == "PAUSED" && currentTask.errorMessage == USER_PAUSED_MESSAGE)
                    val savedBytes = tempDownloadFile.length().coerceAtLeast(0L)
                    runCatching {
                        downloadTaskDao.updatePaused(
                            workId = workId,
                            bytesDownloaded = savedBytes,
                            totalBytes = knownTotalBytes.coerceAtLeast(savedBytes),
                            errorMessage = if (isUserPaused) USER_PAUSED_MESSAGE else PAUSED_MESSAGE,
                            updatedAtMillis = System.currentTimeMillis()
                        )
                    }
                }
            }
            throw e
        } catch (e: ItchHttpException) {
            if (e.statusCode == 429 || e.statusCode in 500..599) {
                withContext(NonCancellable) {
                    downloadNotificationManager.cancelProgress(workId)
                    val savedBytes = tempDownloadFile.length().coerceAtLeast(0L)
                    downloadTaskDao.updatePaused(
                        workId = workId,
                        bytesDownloaded = savedBytes,
                        totalBytes = knownTotalBytes.coerceAtLeast(savedBytes),
                        errorMessage = e.message ?: PAUSED_MESSAGE,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
                Result.retry()
            } else {
                if (e.statusCode == 404) {
                    runCatching { tempDownloadFile.delete() }
                }
                runCatching { unpackingFile.delete() }
                downloadNotificationManager.cancelProgress(workId)
                downloadTaskDao.updateResult(
                    workId = workId,
                    status = "FAILED",
                    apkFilePath = null,
                    errorMessage = e.message ?: "Download failed",
                    updatedAtMillis = System.currentTimeMillis()
                )
                Result.success()
            }
        } catch (e: IOException) {
            // Transient connectivity loss (Wi-Fi dropped, socket reset, DNS/timeout),
            // WorkManager coroutine cancellation aborting the OkHttp Call, user pause, or user cancel.
            withContext(NonCancellable) {
                downloadNotificationManager.cancelProgress(workId)
                val currentTask = runCatching { downloadTaskDao.getByWorkId(workId) }.getOrNull()
                if (currentTask == null || currentTask.status == "CANCELLED" || activeDownloadRegistry.isCancelled(workId)) {
                    runCatching { tempDownloadFile.delete() }
                    return@withContext Result.success()
                }
                val isUserPaused = activeDownloadRegistry.isPaused(workId) ||
                    (currentTask.status == "PAUSED" && currentTask.errorMessage == USER_PAUSED_MESSAGE)
                val savedBytes = tempDownloadFile.length().coerceAtLeast(0L)
                downloadTaskDao.updatePaused(
                    workId = workId,
                    bytesDownloaded = savedBytes,
                    totalBytes = knownTotalBytes.coerceAtLeast(savedBytes),
                    errorMessage = if (isUserPaused) USER_PAUSED_MESSAGE else PAUSED_MESSAGE,
                    updatedAtMillis = System.currentTimeMillis()
                )
                if (isUserPaused) {
                    return@withContext Result.success()
                }
                // If WorkManager stopped this worker (e.g. network constraint lost), rethrow
                // CancellationException so WorkManager reschedules immediately with zero backoff
                // as soon as connectivity returns.
                if (isStopped) {
                    throw CancellationException("Download paused due to WorkManager stop", e)
                }
                Result.retry()
            }
        } catch (e: Exception) {
            runCatching { tempDownloadFile.delete() }
            runCatching { unpackingFile.delete() }
            downloadNotificationManager.cancelProgress(workId)
            downloadTaskDao.updateResult(
                workId = workId,
                status = "FAILED",
                apkFilePath = null,
                errorMessage = e.message ?: "Download failed",
                updatedAtMillis = System.currentTimeMillis()
            )
            // Return success so WorkManager's sequential queue continues to downstream downloads.
            Result.success()
        } finally {
            activeDownloadRegistry.unregister(workId)
        }
    }

    private sealed interface DownloadOutcome {
        data object Completed : DownloadOutcome
        data object Paused : DownloadOutcome
        data object Cancelled : DownloadOutcome
        data class NeedsWebCapture(val url: String) : DownloadOutcome
    }

    private suspend fun executeResumableRequest(
        downloadClient: OkHttpClient,
        url: String,
        targetFile: File,
        workId: String,
        title: String,
        knownTotalBytes: Long,
        onTotalBytesKnown: (Long) -> Unit,
        cookie: String? = null,
        userAgent: String? = null,
        allowRange: Boolean = true
    ): DownloadOutcome {
        val existingBytes = if (allowRange && targetFile.exists()) targetFile.length().coerceAtLeast(0L) else 0L
        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }
        if (cookie != null) {
            requestBuilder.header("Cookie", cookie)
        }
        if (userAgent != null) {
            requestBuilder.header("User-Agent", userAgent)
        }

        if (activeDownloadRegistry.isCancelled(workId)) {
            return DownloadOutcome.Cancelled
        }
        val call = downloadClient.newCall(requestBuilder.build())
        return executeCancellableCall(call, workId) { response ->
            if (response.code == 416 && existingBytes > 0L) {
                val remoteTotal = parseTotalBytesFromContentRange(response.header("Content-Range"))
                if (remoteTotal != null && existingBytes == remoteTotal) {
                    onTotalBytesKnown(remoteTotal)
                    return@executeCancellableCall DownloadOutcome.Completed
                }
                // File size changed or partial file is corrupt: restart cleanly from byte 0
                targetFile.delete()
                return@executeCancellableCall executeResumableRequest(
                    downloadClient = downloadClient,
                    url = url,
                    targetFile = targetFile,
                    workId = workId,
                    title = title,
                    knownTotalBytes = 0L,
                    onTotalBytesKnown = onTotalBytesKnown,
                    cookie = cookie,
                    userAgent = userAgent,
                    allowRange = false
                )
            }
            handleDownloadResponse(
                response = response,
                downloadClient = downloadClient,
                targetFile = targetFile,
                workId = workId,
                title = title,
                knownTotalBytes = knownTotalBytes,
                onTotalBytesKnown = onTotalBytesKnown,
                requestedRangeOffset = existingBytes
            )
        }
    }

    /**
     * Executes an OkHttp [Call] while binding its lifecycle to both [ActiveDownloadRegistry]
     * (user cancel) and the worker's coroutine [Job] (WorkManager stop / network loss).
     * Cancelling the call unblocks `call.execute()` / `input.read()` immediately instead of
     * hanging until `readTimeout` expires.
     */
    private suspend fun <T> executeCancellableCall(
        call: Call,
        workId: String,
        block: suspend (Response) -> T
    ): T {
        activeDownloadRegistry.register(workId) { call.cancel() }
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            call.cancel()
        }
        return try {
            call.execute().use { response ->
                block(response)
            }
        } finally {
            completionHandle?.dispose()
        }
    }

    private suspend fun handleDownloadResponse(
        response: Response,
        downloadClient: OkHttpClient,
        targetFile: File,
        workId: String,
        title: String,
        knownTotalBytes: Long,
        onTotalBytesKnown: (Long) -> Unit,
        requestedRangeOffset: Long = 0L
    ): DownloadOutcome {
        if (!response.isSuccessful) {
            throw ItchHttpErrors.mapOkHttpResponseError(response, "Download failed")
        }
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.contains("application/json", ignoreCase = true)) {
            val jsonBody = response.body.string()
            val parsed = json.decodeFromString(DownloadUrlResponse.serializer(), jsonBody)
            val signedUrl = parsed.url
            if (signedUrl.isBlank()) {
                error(parsed.errors?.joinToString(", ") ?: "No download URL returned")
            }
            return executeResumableRequest(
                downloadClient = downloadClient,
                url = signedUrl,
                targetFile = targetFile,
                workId = workId,
                title = title,
                knownTotalBytes = knownTotalBytes,
                onTotalBytesKnown = onTotalBytesKnown
            )
        }
        if (contentType.contains("text/html", ignoreCase = true)) {
            return DownloadOutcome.NeedsWebCapture(response.request.url.toString())
        }
        val isPartialContent = response.code == 206 && requestedRangeOffset > 0L
        if (isPartialContent) {
            val contentRange = parseContentRange(response.header("Content-Range"))
            val offsetMatches = contentRange != null && contentRange.start == requestedRangeOffset
            val totalMatches = contentRange?.total == null ||
                knownTotalBytes <= 0L ||
                contentRange.total == knownTotalBytes
            if (!offsetMatches || !totalMatches) {
                // Server returned an unexpected range or the remote file size changed since pause;
                // discard the partial file and restart cleanly from byte 0 to prevent corruption.
                runCatching { targetFile.delete() }
                return executeResumableRequest(
                    downloadClient = downloadClient,
                    url = response.request.url.toString(),
                    targetFile = targetFile,
                    workId = workId,
                    title = title,
                    knownTotalBytes = 0L,
                    onTotalBytesKnown = onTotalBytesKnown,
                    cookie = response.request.header("Cookie"),
                    userAgent = response.request.header("User-Agent"),
                    allowRange = false
                )
            }
        }
        return streamResponseToFile(
            response = response,
            targetFile = targetFile,
            workId = workId,
            title = title,
            append = isPartialContent,
            initialBytes = if (isPartialContent) requestedRangeOffset else 0L,
            knownTotalBytes = knownTotalBytes,
            onTotalBytesKnown = onTotalBytesKnown
        )
    }

    private suspend fun streamResponseToFile(
        response: Response,
        targetFile: File,
        workId: String,
        title: String,
        append: Boolean,
        initialBytes: Long,
        knownTotalBytes: Long,
        onTotalBytesKnown: (Long) -> Unit
    ): DownloadOutcome {
        val body = response.body
        val contentLength = body.contentLength().coerceAtLeast(0L)
        val totalBytes = when {
            append -> parseTotalBytesFromContentRange(response.header("Content-Range"))
                ?: if (contentLength > 0L) initialBytes + contentLength else knownTotalBytes
            contentLength > 0L -> contentLength
            else -> knownTotalBytes
        }.coerceAtLeast(0L)
        if (totalBytes > 0L) {
            onTotalBytesKnown(totalBytes)
        }

        var downloadedBytes = initialBytes
        var lastDbUpdateMs = 0L
        var lastNotifUpdateMs = 0L

        downloadTaskDao.updateProgress(
            workId = workId,
            status = "DOWNLOADING",
            bytesDownloaded = downloadedBytes,
            totalBytes = totalBytes,
            updatedAtMillis = System.currentTimeMillis()
        )
        downloadNotificationManager.notifyProgress(
            workId = workId,
            title = title,
            progress = if (totalBytes > 0L) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else -1,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes
        )

        body.byteStream().use { input ->
            FileOutputStream(targetFile, append).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (activeDownloadRegistry.isCancelled(workId)) {
                        output.flush()
                        return DownloadOutcome.Cancelled
                    }
                    if (activeDownloadRegistry.isPaused(workId)) {
                        output.flush()
                        return DownloadOutcome.Paused
                    }
                    if (isStopped) {
                        output.flush()
                        val dbStatus = downloadTaskDao.getByWorkId(workId)?.status
                        return if (dbStatus == null || dbStatus == "CANCELLED") {
                            DownloadOutcome.Cancelled
                        } else {
                            DownloadOutcome.Paused
                        }
                    }
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloadedBytes += read

                    val now = System.currentTimeMillis()
                    if (now - lastDbUpdateMs >= 450L) {
                        lastDbUpdateMs = now
                        downloadTaskDao.updateProgress(
                            workId = workId,
                            status = "DOWNLOADING",
                            bytesDownloaded = downloadedBytes,
                            totalBytes = totalBytes,
                            updatedAtMillis = now
                        )
                    }
                    if (now - lastNotifUpdateMs >= 500L) {
                        lastNotifUpdateMs = now
                        val pct = if (totalBytes > 0L) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else -1
                        downloadNotificationManager.notifyProgress(
                            workId = workId,
                            title = title,
                            progress = pct,
                            downloadedBytes = downloadedBytes,
                            totalBytes = totalBytes
                        )
                    }
                }
                output.flush()
            }
        }

        if (totalBytes > 0L && downloadedBytes < totalBytes) {
            throw IOException("Download ended prematurely ($downloadedBytes / $totalBytes bytes)")
        }

        downloadTaskDao.updateProgress(
            workId = workId,
            status = "DOWNLOADING",
            bytesDownloaded = downloadedBytes,
            totalBytes = if (totalBytes > 0L) totalBytes else downloadedBytes,
            updatedAtMillis = System.currentTimeMillis()
        )
        return DownloadOutcome.Completed
    }

    private fun createForegroundInfo(
        workId: String,
        title: String
    ): ForegroundInfo {
        val notificationId = downloadNotificationManager.progressNotificationId(workId)
        val notification = downloadNotificationManager.buildProgressNotification(
            workId = workId,
            title = title,
            progress = -1
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    internal data class ContentRangeInfo(
        val start: Long,
        val end: Long,
        val total: Long?
    )

    companion object {
        const val STATUS_NEEDS_WEB_CAPTURE = "NEEDS_WEB_CAPTURE"
        const val PAUSED_MESSAGE = "Paused · Waiting for connection"
        const val USER_PAUSED_MESSAGE = "Paused"
        const val KEY_TASK_ID = "task_id"
        const val KEY_GAME_ID = "game_id"
        const val KEY_GAME_URL = "game_url"
        const val KEY_UPLOAD_ID = "upload_id"
        const val KEY_DOWNLOAD_KEY_ID = "download_key_id"
        const val KEY_TITLE = "title"
        const val KEY_COVER_URL = "cover_url"
        const val KEY_FILENAME = "filename"
        const val KEY_BUILD_ID = "build_id"
        const val KEY_CHANNEL_NAME = "channel_name"
        const val KEY_DIRECT_URL = "direct_url"
        const val KEY_DIRECT_COOKIE = "direct_cookie"
        const val KEY_DIRECT_USER_AGENT = "direct_user_agent"

        internal fun buildSafeApkFilename(raw: String, gameId: Long, uploadId: Long): String {
            val candidate = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                ""
            } else {
                raw.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
            }
            val base = candidate.take(64).ifBlank { "game.apk" }
            val withExt = if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
            return "g${gameId}_u${uploadId}_$withExt"
        }

        internal fun parseContentRange(header: String?): ContentRangeInfo? {
            if (header.isNullOrBlank()) return null
            val trimmed = header.trim()
            if (!trimmed.startsWith("bytes ", ignoreCase = true)) return null
            val spec = trimmed.substring(6).trim()
            val rangePart = spec.substringBefore('/', "").trim()
            val totalPart = spec.substringAfter('/', "").trim()
            val start = rangePart.substringBefore('-', "").trim().toLongOrNull() ?: return null
            val end = rangePart.substringAfter('-', "").trim().toLongOrNull() ?: return null
            if (start < 0L || end < start) return null
            val total = if (totalPart == "*" || totalPart.isBlank()) {
                null
            } else {
                totalPart.toLongOrNull()?.takeIf { it > 0L } ?: return null
            }
            return ContentRangeInfo(start = start, end = end, total = total)
        }

        internal fun parseTotalBytesFromContentRange(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            val totalPart = header.substringAfter('/', "").trim()
            if (totalPart.isBlank() || totalPart == "*") return null
            return totalPart.toLongOrNull()?.takeIf { it > 0L }
        }
    }
}
