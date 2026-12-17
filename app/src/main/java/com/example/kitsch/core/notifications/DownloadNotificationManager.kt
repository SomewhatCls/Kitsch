package com.example.kitsch.core.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.example.kitsch.MainActivity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadNotificationManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val notificationManager: NotificationManager by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    fun ensureChannels() {
        val progressChannel = NotificationChannel(
            PROGRESS_CHANNEL_ID,
            "Game Downloads",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Progress notifications for active game downloads"
            setShowBadge(false)
        }
        val completeChannel = NotificationChannel(
            COMPLETE_CHANNEL_ID,
            "Ready to Install",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifications when a game finishes downloading and is ready to install"
        }
        notificationManager.createNotificationChannel(progressChannel)
        notificationManager.createNotificationChannel(completeChannel)
    }

    fun progressNotificationId(workId: String): Int = 4000 + (workId.hashCode() and 0x3FFF)

    fun completeNotificationId(workId: String): Int = 20400 + (workId.hashCode() and 0x3FFF)

    fun buildProgressNotification(
        workId: String,
        title: String,
        progress: Int,
        downloadedBytes: Long = 0L,
        totalBytes: Long = 0L
    ): Notification {
        ensureChannels()
        val openDownloadsIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_DOWNLOADS
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            progressNotificationId(workId),
            openDownloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, PROGRESS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $title")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)

        if (progress in 0..100 && totalBytes > 0L) {
            builder.setProgress(100, progress, false)
            builder.setContentText("${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)}")
        } else if (downloadedBytes > 0L) {
            builder.setProgress(0, 0, true)
            builder.setContentText(formatMegabytes(downloadedBytes))
        } else {
            builder.setProgress(0, 0, true)
            builder.setContentText("Starting download...")
        }
        return builder.build()
    }

    fun notifyProgress(
        workId: String,
        title: String,
        progress: Int,
        downloadedBytes: Long,
        totalBytes: Long
    ) {
        runCatching {
            if (!notificationManager.areNotificationsEnabled()) return
            notificationManager.notify(
                progressNotificationId(workId),
                buildProgressNotification(
                    workId = workId,
                    title = title,
                    progress = progress,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes
                )
            )
        }
    }

    fun cancelProgress(workId: String) {
        runCatching {
            notificationManager.cancel(progressNotificationId(workId))
        }
    }

    fun notifyReadyToInstall(
        workId: String,
        gameId: Long,
        gameUrl: String,
        title: String,
        coverUrl: String?,
        uploadId: Long,
        buildId: Long?,
        channelName: String?,
        apkFilePath: String
    ) {
        runCatching {
            ensureChannels()
            if (!notificationManager.areNotificationsEnabled()) return

            val installIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_INSTALL_DOWNLOADED_APK
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_WORK_ID, workId)
                putExtra(EXTRA_GAME_ID, gameId)
                putExtra(EXTRA_GAME_URL, gameUrl)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_COVER_URL, coverUrl)
                putExtra(EXTRA_UPLOAD_ID, uploadId)
                if (buildId != null) putExtra(EXTRA_BUILD_ID, buildId)
                putExtra(EXTRA_CHANNEL_NAME, channelName)
                putExtra(EXTRA_APK_PATH, apkFilePath)
            }

            val notifId = completeNotificationId(workId)
            val pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                installIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, COMPLETE_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText("Download complete · Tap to install")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .build()

            notificationManager.notify(notifId, notification)
        }
    }

    fun cancelReadyToInstall(workId: String) {
        runCatching {
            notificationManager.cancel(completeNotificationId(workId))
        }
    }

    private fun formatMegabytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return "${"%.1f".format(mb)} MB"
    }

    companion object {
        const val PROGRESS_CHANNEL_ID = "kitsch_downloads"
        const val COMPLETE_CHANNEL_ID = "kitsch_download_complete"

        const val ACTION_OPEN_DOWNLOADS = "de.nextinternet.kitsch.ACTION_OPEN_DOWNLOADS"
        const val ACTION_INSTALL_DOWNLOADED_APK = "de.nextinternet.kitsch.ACTION_INSTALL_DOWNLOADED_APK"

        const val EXTRA_WORK_ID = "extra_notif_work_id"
        const val EXTRA_GAME_ID = "extra_notif_game_id"
        const val EXTRA_GAME_URL = "extra_notif_game_url"
        const val EXTRA_TITLE = "extra_notif_title"
        const val EXTRA_COVER_URL = "extra_notif_cover_url"
        const val EXTRA_UPLOAD_ID = "extra_notif_upload_id"
        const val EXTRA_BUILD_ID = "extra_notif_build_id"
        const val EXTRA_CHANNEL_NAME = "extra_notif_channel_name"
        const val EXTRA_APK_PATH = "extra_notif_apk_path"
    }
}
