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
import de.nextinternet.kitsch.core.notifications.AppForegroundTracker
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.api.DownloadUrlResponse
import de.nextinternet.kitsch.data.api.ItchApiService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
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
    private val json: Json
) : CoroutineWorker(appContext, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo {
        downloadNotificationManager.ensureChannels()
        val title = inputData.getString(KEY_TITLE) ?: "Game"
        return createForegroundInfo(workId = id.toString(), title = title)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val workId = id.toString()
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
            return@withContext Result.failure()
        }

        downloadNotificationManager.ensureChannels()
        // Promote to foreground once at start with a valid monochrome status-bar icon.
        // Progress updates below use NotificationManager.notify() instead of re-invoking
        // setForeground(), avoiding ForegroundServiceStartNotAllowedException if backgrounded.
        val promoted = runCatching {
            setForeground(createForegroundInfo(workId = workId, title = title))
        }.isSuccess
        if (!promoted) {
            downloadNotificationManager.notifyProgress(
                workId = workId,
                title = title,
                progress = -1,
                downloadedBytes = 0L,
                totalBytes = 0L
            )
        }

        try {
            downloadTaskDao.updateProgress(
                workId = workId,
                status = "RESOLVING",
                bytesDownloaded = 0L,
                totalBytes = 0L,
                updatedAtMillis = System.currentTimeMillis()
            )

            // 1. Prepare internal storage directory: context.filesDir/apks/
            val apksDir = File(appContext.filesDir, "apks").apply { mkdirs() }
            val safeName = buildSafeApkFilename(filename, gameId, uploadId)
            val tempDownloadFile = File(apksDir, "$safeName.part")
            val targetFile = File(apksDir, safeName)

            // 2. Streaming OkHttp client (avoids buffering large APKs into RAM)
            val downloadClient = okHttpClient.newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

            val outcome = if (directUrl != null) {
                val requestBuilder = Request.Builder().url(directUrl)
                if (directCookie != null) {
                    requestBuilder.header("Cookie", directCookie)
                }
                if (directUserAgent != null) {
                    requestBuilder.header("User-Agent", directUserAgent)
                }
                downloadClient.newCall(requestBuilder.build()).execute().use { response ->
                    handleDownloadResponse(
                        response = response,
                        downloadClient = downloadClient,
                        targetFile = tempDownloadFile,
                        workId = workId,
                        title = title
                    )
                }
            } else {
                // Obtain itch.io download session UUID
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
                downloadClient.newCall(initialRequest).execute().use { initialResponse ->
                    handleDownloadResponse(
                        response = initialResponse,
                        downloadClient = downloadClient,
                        targetFile = tempDownloadFile,
                        workId = workId,
                        title = title
                    )
                }
            }

            when (outcome) {
                is DownloadOutcome.Cancelled -> {
                    tempDownloadFile.delete()
                    downloadNotificationManager.cancelProgress(workId)
                    return@withContext Result.failure()
                }
                is DownloadOutcome.NeedsWebCapture -> {
                    tempDownloadFile.delete()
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
        } catch (e: Exception) {
            downloadNotificationManager.cancelProgress(workId)
            downloadTaskDao.updateResult(
                workId = workId,
                status = "FAILED",
                apkFilePath = null,
                errorMessage = e.message ?: "Download failed",
                updatedAtMillis = System.currentTimeMillis()
            )
            Result.failure()
        }
    }

    private sealed interface DownloadOutcome {
        data object Completed : DownloadOutcome
        data object Cancelled : DownloadOutcome
        data class NeedsWebCapture(val url: String) : DownloadOutcome
    }

    private suspend fun handleDownloadResponse(
        response: Response,
        downloadClient: OkHttpClient,
        targetFile: File,
        workId: String,
        title: String
    ): DownloadOutcome {
        if (!response.isSuccessful) {
            error("Download failed (HTTP ${response.code})")
        }
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.contains("application/json", ignoreCase = true)) {
            val jsonBody = response.body.string()
            val parsed = json.decodeFromString(DownloadUrlResponse.serializer(), jsonBody)
            val signedUrl = parsed.url
            if (signedUrl.isBlank()) {
                error(parsed.errors?.joinToString(", ") ?: "No download URL returned")
            }
            val cdnRequest = Request.Builder().url(signedUrl).build()
            return downloadClient.newCall(cdnRequest).execute().use { cdnResponse ->
                if (!cdnResponse.isSuccessful) {
                    error("Download failed (HTTP ${cdnResponse.code})")
                }
                val cdnContentType = cdnResponse.header("Content-Type").orEmpty()
                if (cdnContentType.contains("text/html", ignoreCase = true)) {
                    DownloadOutcome.NeedsWebCapture(cdnResponse.request.url.toString())
                } else {
                    val ok = streamResponseToFile(
                        response = cdnResponse,
                        targetFile = targetFile,
                        workId = workId,
                        title = title
                    )
                    if (ok) DownloadOutcome.Completed else DownloadOutcome.Cancelled
                }
            }
        }
        if (contentType.contains("text/html", ignoreCase = true)) {
            return DownloadOutcome.NeedsWebCapture(response.request.url.toString())
        }
        val ok = streamResponseToFile(
            response = response,
            targetFile = targetFile,
            workId = workId,
            title = title
        )
        return if (ok) DownloadOutcome.Completed else DownloadOutcome.Cancelled
    }

    private fun buildSafeApkFilename(raw: String, gameId: Long, uploadId: Long): String {
        val candidate = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            ""
        } else {
            raw.substringAfterLast('/').replace(Regex("[^a-zA-Z0-9._-]"), "_")
        }
        val base = candidate.take(64).ifBlank { "game.apk" }
        val withExt = if (base.endsWith(".apk", ignoreCase = true)) base else "$base.apk"
        return "g${gameId}_u${uploadId}_$withExt"
    }

    private suspend fun streamResponseToFile(
        response: Response,
        targetFile: File,
        workId: String,
        title: String
    ): Boolean {
        val body = response.body
        val totalBytes = body.contentLength().coerceAtLeast(0L)
        var downloadedBytes = 0L
        var lastDbUpdateMs = 0L
        var lastNotifUpdateMs = 0L

        downloadTaskDao.updateProgress(
            workId = workId,
            status = "DOWNLOADING",
            bytesDownloaded = 0L,
            totalBytes = totalBytes,
            updatedAtMillis = System.currentTimeMillis()
        )
        downloadNotificationManager.notifyProgress(
            workId = workId,
            title = title,
            progress = if (totalBytes > 0L) 0 else -1,
            downloadedBytes = 0L,
            totalBytes = totalBytes
        )

        body.byteStream().use { input ->
            targetFile.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (isStopped) {
                        targetFile.delete()
                        downloadNotificationManager.cancelProgress(workId)
                        downloadTaskDao.updateResult(
                            workId = workId,
                            status = "CANCELLED",
                            apkFilePath = null,
                            errorMessage = "Download cancelled",
                            updatedAtMillis = System.currentTimeMillis()
                        )
                        return false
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
                        val pct = if (totalBytes > 0L) ((downloadedBytes * 100) / totalBytes).toInt() else -1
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

        downloadTaskDao.updateProgress(
            workId = workId,
            status = "DOWNLOADING",
            bytesDownloaded = downloadedBytes,
            totalBytes = if (totalBytes > 0L) totalBytes else downloadedBytes,
            updatedAtMillis = System.currentTimeMillis()
        )
        return true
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

    companion object {
        const val STATUS_NEEDS_WEB_CAPTURE = "NEEDS_WEB_CAPTURE"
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
    }
}
