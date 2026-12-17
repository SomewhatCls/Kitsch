package com.example.kitsch.data.repository

import com.example.kitsch.data.api.ItchUploadDto
import com.example.kitsch.domain.model.GameUpload
import com.example.kitsch.domain.model.InstallState
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveDownloadSnapshot(
    val status: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val apkFilePath: String?,
    val apkFileExists: Boolean,
    val uploadId: Long
)

data class InstalledSnapshot(
    val packageName: String,
    val uploadId: Long,
    val buildId: Long?,
    val installedVersion: String?,
    val isPresentOnDevice: Boolean
)

@Singleton
class UploadResolver @Inject constructor() {

    fun filterAndroidApkUploads(uploads: List<ItchUploadDto>): List<GameUpload> {
        return uploads
            .asSequence()
            .filter { dto ->
                dto.pAndroid || dto.filename.endsWith(".apk", ignoreCase = true)
            }
            .map { dto ->
                GameUpload(
                    id = dto.id,
                    gameId = dto.gameId,
                    filename = dto.filename,
                    displayName = dto.displayName?.takeIf { it.isNotBlank() } ?: dto.filename,
                    sizeBytes = dto.size,
                    isAndroid = dto.pAndroid || dto.filename.endsWith(".apk", ignoreCase = true),
                    channelName = dto.channelName,
                    buildId = dto.buildId ?: dto.build?.id,
                    userVersion = dto.build?.userVersion,
                    updatedAt = dto.updatedAt ?: dto.build?.updatedAt
                )
            }
            .sortedWith(
                compareByDescending<GameUpload> { it.filename.endsWith(".apk", ignoreCase = true) }
                    .thenByDescending { it.buildId ?: 0L }
                    .thenByDescending { it.sizeBytes }
            )
            .toList()
    }

    fun resolveInstallState(
        isAuthenticated: Boolean,
        isFree: Boolean,
        priceLabel: String,
        gameUrl: String,
        downloadKeyId: Long?,
        androidUploads: List<GameUpload>,
        activeDownload: ActiveDownloadSnapshot?,
        installed: InstalledSnapshot?
    ): InstallState {
        // 1. Active install staging or active download takes top priority
        if (activeDownload != null && activeDownload.status == "INSTALLING") {
            return InstallState.Installing
        }
        if (activeDownload != null && activeDownload.status in ACTIVE_DOWNLOAD_STATUSES) {
            val progress = if (activeDownload.totalBytes > 0L && activeDownload.status == "DOWNLOADING") {
                (activeDownload.bytesDownloaded.toFloat() / activeDownload.totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
            return InstallState.Downloading(
                progress = progress,
                bytesDownloaded = activeDownload.bytesDownloaded,
                totalBytes = activeDownload.totalBytes
            )
        }

        val preferredUpload = androidUploads.firstOrNull()

        // 2. Completed APK sitting on disk ready to install
        if (activeDownload != null &&
            activeDownload.status == "COMPLETED" &&
            activeDownload.apkFileExists &&
            !activeDownload.apkFilePath.isNullOrBlank() &&
            preferredUpload != null &&
            (installed == null || !installed.isPresentOnDevice || installed.uploadId != activeDownload.uploadId)
        ) {
            return InstallState.ReadyToInstall(
                upload = preferredUpload,
                apkFilePath = activeDownload.apkFilePath
            )
        }

        // 3. Installed on device (check if update is available)
        if (installed != null && installed.isPresentOnDevice) {
            val remoteBuildId = preferredUpload?.buildId
            val hasNewerBuild = preferredUpload != null &&
                remoteBuildId != null &&
                installed.buildId != null &&
                remoteBuildId > installed.buildId
            val hasNewerUpload = preferredUpload != null &&
                (remoteBuildId == null || installed.buildId == null) &&
                installed.uploadId > 0L &&
                preferredUpload.id != installed.uploadId

            if (hasNewerBuild || hasNewerUpload) {
                return InstallState.UpdateAvailable(
                    upload = preferredUpload,
                    downloadKeyId = downloadKeyId,
                    packageName = installed.packageName,
                    installedBuildId = installed.buildId
                )
            }
            return InstallState.Installed(
                packageName = installed.packageName,
                installedVersion = installed.installedVersion
            )
        }

        // 4. Paid game not owned -> hand off to Chrome Custom Tab
        if (!isFree && downloadKeyId == null) {
            return InstallState.NotOwned(
                purchaseUrl = gameUrl,
                priceLabel = priceLabel
            )
        }

        // 5. Need OAuth sign-in to resolve uploads
        if (!isAuthenticated) {
            return InstallState.SignInRequired
        }

        // 6. Ready to download if an Android upload exists
        if (preferredUpload == null) {
            return InstallState.NoAndroidApk
        }

        return InstallState.DownloadAvailable(
            upload = preferredUpload,
            downloadKeyId = downloadKeyId
        )
    }

    companion object {
        private val ACTIVE_DOWNLOAD_STATUSES = setOf("QUEUED", "RESOLVING", "DOWNLOADING")
    }
}
