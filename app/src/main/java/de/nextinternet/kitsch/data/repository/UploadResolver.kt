package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.data.api.ItchUploadDto
import de.nextinternet.kitsch.domain.model.GameUpload
import de.nextinternet.kitsch.domain.model.InstallState
import javax.inject.Inject
import javax.inject.Singleton

data class ActiveDownloadSnapshot(
    val status: String,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val apkFilePath: String?,
    val apkFileExists: Boolean,
    val uploadId: Long,
    val buildId: Long? = null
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
                val isApkFile = dto.filename.endsWith(".apk", ignoreCase = true) ||
                    dto.displayName?.endsWith(".apk", ignoreCase = true) == true
                if (!isApkFile && dto.type?.lowercase() in NON_INSTALLABLE_TYPES) {
                    return@filter false
                }
                val hasAndroidTrait = dto.traits.any { it.equals("p_android", ignoreCase = true) }
                val hasAndroidChannel = dto.channelName?.contains("android", ignoreCase = true) == true
                dto.pAndroid || hasAndroidTrait || isApkFile || hasAndroidChannel
            }
            .sortedWith(
                compareBy<ItchUploadDto> { it.storage.equals("external", ignoreCase = true) }
                    .thenByDescending {
                        it.filename.endsWith(".apk", ignoreCase = true) ||
                            it.displayName?.endsWith(".apk", ignoreCase = true) == true
                    }
                    .thenBy { it.demo }
                    .thenByDescending { it.buildId ?: it.build?.id ?: 0L }
                    .thenByDescending { it.size }
                    .thenByDescending { it.id }
            )
            .map { dto ->
                val isExternal = dto.storage.equals("external", ignoreCase = true) ||
                    dto.filename.startsWith("http://", ignoreCase = true) ||
                    dto.filename.startsWith("https://", ignoreCase = true)
                GameUpload(
                    id = dto.id,
                    gameId = dto.gameId,
                    filename = dto.filename,
                    displayName = dto.displayName?.takeIf { it.isNotBlank() } ?: dto.filename,
                    sizeBytes = dto.size,
                    isAndroid = true,
                    channelName = dto.channelName,
                    buildId = dto.buildId ?: dto.build?.id,
                    userVersion = dto.build?.userVersion,
                    updatedAt = dto.updatedAt ?: dto.build?.updatedAt,
                    isExternal = isExternal,
                    externalHost = if (isExternal) extractHost(dto.filename) else null
                )
            }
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
            val progress = if (
                activeDownload.totalBytes > 0L &&
                (activeDownload.status == "DOWNLOADING" || activeDownload.status == "PAUSED")
            ) {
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
        val isNewerDownloadedBuild = activeDownload?.buildId != null &&
            installed?.buildId != null &&
            activeDownload.buildId > installed.buildId
        if (activeDownload != null &&
            activeDownload.status == "COMPLETED" &&
            activeDownload.apkFileExists &&
            !activeDownload.apkFilePath.isNullOrBlank() &&
            preferredUpload != null &&
            (installed == null || !installed.isPresentOnDevice || installed.uploadId != activeDownload.uploadId || isNewerDownloadedBuild)
        ) {
            return InstallState.ReadyToInstall(
                upload = preferredUpload,
                apkFilePath = activeDownload.apkFilePath
            )
        }

        // 3. Installed on device (check if update is available)
        if (installed != null && installed.isPresentOnDevice) {
            val updateUpload = findUpdateUpload(
                androidUploads = androidUploads,
                installedUploadId = installed.uploadId,
                installedBuildId = installed.buildId
            )
            if (updateUpload != null) {
                return InstallState.UpdateAvailable(
                    upload = updateUpload,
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

    /**
     * Determines whether an installed game has a genuine update among [androidUploads].
     * Prefers matching the exact upload ID the user installed so games with multiple
     * Android APKs (e.g. different ABIs or editions) do not trigger false update loops.
     */
    fun findUpdateUpload(
        androidUploads: List<GameUpload>,
        installedUploadId: Long,
        installedBuildId: Long?
    ): GameUpload? {
        if (androidUploads.isEmpty()) return null

        val matchingUpload = if (installedUploadId > 0L) {
            androidUploads.firstOrNull { it.id == installedUploadId }
        } else {
            null
        }
        if (matchingUpload != null) {
            val remoteBuildId = matchingUpload.buildId
            return if (remoteBuildId != null && installedBuildId != null && remoteBuildId > installedBuildId) {
                matchingUpload
            } else {
                null
            }
        }

        val preferred = androidUploads.firstOrNull() ?: return null
        val remoteBuildId = preferred.buildId
        val hasUpdate = when {
            remoteBuildId != null && installedBuildId != null -> remoteBuildId > installedBuildId
            installedUploadId > 0L -> preferred.id != installedUploadId
            else -> false
        }
        return if (hasUpdate) preferred else null
    }

    companion object {
        private val ACTIVE_DOWNLOAD_STATUSES = setOf("QUEUED", "RESOLVING", "DOWNLOADING", "PAUSED", "UNPACKING")
        private val NON_INSTALLABLE_TYPES = setOf(
            "html",
            "soundtrack",
            "book",
            "video",
            "documentation",
            "assets",
            "graphical_assets",
            "audio_assets",
            "mods"
        )
        private val ITCH_HOST_SUFFIXES = listOf("itch.io", "itch.zone", "hwcdn.net")

        fun extractHost(url: String?): String? {
            if (url.isNullOrBlank()) return null
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                return null
            }
            return runCatching {
                java.net.URI(url).host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            }.getOrNull()
        }

        fun isExternalDownloadUrl(url: String?): Boolean {
            val host = extractHost(url) ?: return false
            return ITCH_HOST_SUFFIXES.none { suffix ->
                host == suffix || host.endsWith(".$suffix")
            }
        }
    }
}
