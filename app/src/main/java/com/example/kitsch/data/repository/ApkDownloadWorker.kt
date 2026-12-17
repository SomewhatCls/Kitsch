package com.example.kitsch.data.repository

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.kitsch.core.database.DownloadTaskDao
import com.example.kitsch.core.installer.ApkInstaller
import com.example.kitsch.data.api.DownloadUrlResponse
import com.example.kitsch.data.api.ItchApiService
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
    private val json: Json
) : CoroutineWorker(appContext, params) {

    private val notificationManager: NotificationManager by lazy {
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        val title = inputData.getString(KEY_TITLE) ?: "Game APK"
        return createForegroundInfo(title = title, workIdHash = id.toString().hashCode())
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val workId = id.toString()
        val workIdHash = workId.hashCode()
        val notificationId = notificationIdFor(workIdHash)
        val gameId = inputData.getLong(KEY_GAME_ID, 0L)
        val gameUrl = inputData.getString(KEY_GAME_URL).orEmpty()
        val uploadId = inputData.getLong(KEY_UPLOAD_ID, 0L)
        val downloadKeyId = inputData.getLong(KEY_DOWNLOAD_KEY_ID, -1L).takeIf { it > 0L }
        val title = inputData.getString(KEY_TITLE) ?: "Game"
        val coverUrl = inputData.getString(KEY_COVER_URL)
        val filename = inputData.getString(KEY_FILENAME) ?: "game_$uploadId.apk"
        val buildId = inputData.getLong(KEY_BUILD_ID, -1L).takeIf { it > 0L }
        val channelName = inputData.getString(KEY_CHANNEL_NAME)

        if (gameId <= 0L || uploadId <= 0L) {
            return@withContext Result.failure()
        }

        ensureNotificationChannel()
        // Promote to foreground once at start with a valid monochrome status-bar icon.
        // Progress updates below use NotificationManager.notify() instead of re-invoking
        // setForeground(), avoiding ForegroundServiceStartNotAllowedException if backgrounded.
        val foregroundStarted = runCatching {
            setForeground(createForegroundInfo(title = title, workIdHash = workIdHash))
        }.isSuccess

        try {
            downloadTaskDao.updateProgress(
                workId = workId,
                status = "RESOLVING",
                bytesDownloaded = 0L,
                totalBytes = 0L,
                updatedAtMillis = System.currentTimeMillis()
            )

            // 1. Obtain download session UUID
            val session = apiService.createDownloadSession(gameId = gameId)
            if (session.uuid.isBlank()) {
                error(session.errors?.joinToString(", ") ?: "Failed to create itch.io download session")
            }

            // 2. Prepare internal storage directory: context.filesDir/apks/
            val apksDir = File(appContext.filesDir, "apks").apply { mkdirs() }
            val safeName = filename.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val targetFile = File(apksDir, "g${gameId}_u${uploadId}_$safeName")

            // 3. Request /uploads/{uploadId}/download directly via streaming OkHttp.
            // itch.io usually responds with a 302 redirect straight to the signed APK binary
            // on Cloudflare R2/S3 (hundreds of MB), or occasionally JSON {"url": "..."}.
            // Streaming directly avoids buffering the entire APK into RAM as a JSON String.
            val downloadClient = okHttpClient.newBuilder()
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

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
            val completed = downloadClient.newCall(initialRequest).execute().use { initialResponse ->
                if (!initialResponse.isSuccessful) {
                    error("APK download failed (HTTP ${initialResponse.code})")
                }
                val contentType = initialResponse.header("Content-Type").orEmpty()
                if (contentType.contains("application/json", ignoreCase = true)) {
                    val jsonBody = initialResponse.body.string()
                    val parsed = json.decodeFromString(DownloadUrlResponse.serializer(), jsonBody)
                    val signedUrl = parsed.url
                    if (signedUrl.isBlank()) {
                        error(parsed.errors?.joinToString(", ") ?: "No signed download URL returned")
                    }
                    val cdnRequest = Request.Builder().url(signedUrl).build()
                    downloadClient.newCall(cdnRequest).execute().use { cdnResponse ->
                        if (!cdnResponse.isSuccessful) {
                            error("APK download failed (HTTP ${cdnResponse.code})")
                        }
                        streamResponseToFile(
                            response = cdnResponse,
                            targetFile = targetFile,
                            workId = workId,
                            title = title,
                            foregroundStarted = foregroundStarted,
                            notificationId = notificationId
                        )
                    }
                } else {
                    streamResponseToFile(
                        response = initialResponse,
                        targetFile = targetFile,
                        workId = workId,
                        title = title,
                        foregroundStarted = foregroundStarted,
                        notificationId = notificationId
                    )
                }
            }

            if (!completed) {
                return@withContext Result.failure()
            }

            downloadTaskDao.updateResult(
                workId = workId,
                status = "COMPLETED",
                apkFilePath = targetFile.absolutePath,
                errorMessage = null,
                updatedAtMillis = System.currentTimeMillis()
            )

            // Automatically launch system installer right after download finishes
            if (apkInstaller.canRequestPackageInstalls()) {
                downloadTaskDao.updateResult(
                    workId = workId,
                    status = "INSTALLING",
                    apkFilePath = targetFile.absolutePath,
                    errorMessage = null,
                    updatedAtMillis = System.currentTimeMillis()
                )
                apkInstaller.installApk(
                    apkFilePath = targetFile.absolutePath,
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
                    apkFilePath = targetFile.absolutePath,
                    errorMessage = null,
                    updatedAtMillis = System.currentTimeMillis()
                )
            }
            Result.success()
        } catch (e: Exception) {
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

    private suspend fun streamResponseToFile(
        response: Response,
        targetFile: File,
        workId: String,
        title: String,
        foregroundStarted: Boolean,
        notificationId: Int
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

        body.byteStream().use { input ->
            targetFile.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (isStopped) {
                        targetFile.delete()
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
                    if (now - lastDbUpdateMs >= 250L) {
                        lastDbUpdateMs = now
                        downloadTaskDao.updateProgress(
                            workId = workId,
                            status = "DOWNLOADING",
                            bytesDownloaded = downloadedBytes,
                            totalBytes = totalBytes,
                            updatedAtMillis = now
                        )
                    }
                    if (foregroundStarted && now - lastNotifUpdateMs >= 600L) {
                        lastNotifUpdateMs = now
                        val pct = if (totalBytes > 0L) ((downloadedBytes * 100) / totalBytes).toInt() else -1
                        runCatching {
                            if (notificationManager.areNotificationsEnabled()) {
                                notificationManager.notify(
                                    notificationId,
                                    buildDownloadNotification(
                                        title = title,
                                        progress = pct,
                                        downloadedBytes = downloadedBytes,
                                        totalBytes = totalBytes
                                    )
                                )
                            }
                        }
                    }
                }
                output.flush()
            }
        }

        downloadTaskDao.updateProgress(
            workId = workId,
            status = "COMPLETED",
            bytesDownloaded = downloadedBytes,
            totalBytes = if (totalBytes > 0L) totalBytes else downloadedBytes,
            updatedAtMillis = System.currentTimeMillis()
        )
        return true
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Game Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress notifications for game APK downloads"
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildDownloadNotification(
        title: String,
        progress: Int,
        downloadedBytes: Long = 0L,
        totalBytes: Long = 0L
    ): Notification {
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $title")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (progress in 0..100 && totalBytes > 0L) {
            builder.setProgress(100, progress, false)
            builder.setContentText("${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)}")
        } else if (downloadedBytes > 0L) {
            builder.setProgress(0, 0, true)
            builder.setContentText(formatMegabytes(downloadedBytes))
        } else {
            builder.setProgress(0, 0, true)
            builder.setContentText("Preparing download...")
        }
        return builder.build()
    }

    private fun formatMegabytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return "${"%.1f".format(mb)} MB"
    }

    private fun createForegroundInfo(
        title: String,
        workIdHash: Int
    ): ForegroundInfo {
        val notificationId = notificationIdFor(workIdHash)
        val notification = buildDownloadNotification(title = title, progress = -1)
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

    private fun notificationIdFor(workIdHash: Int): Int = 4000 + (workIdHash and 0x7FFF)

    companion object {
        const val CHANNEL_ID = "kitsch_downloads"
        const val KEY_GAME_ID = "game_id"
        const val KEY_GAME_URL = "game_url"
        const val KEY_UPLOAD_ID = "upload_id"
        const val KEY_DOWNLOAD_KEY_ID = "download_key_id"
        const val KEY_TITLE = "title"
        const val KEY_COVER_URL = "cover_url"
        const val KEY_FILENAME = "filename"
        const val KEY_BUILD_ID = "build_id"
        const val KEY_CHANNEL_NAME = "channel_name"
    }
}
