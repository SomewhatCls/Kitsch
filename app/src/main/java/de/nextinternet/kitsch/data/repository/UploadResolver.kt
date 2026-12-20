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
    val buildId: Long? = null,
    val errorMessage: String? = null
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
        val candidates = uploads
            .asSequence()
            .filter { dto ->
                val isApkFile = dto.filename.endsWith(".apk", ignoreCase = true) ||
                    dto.displayName?.endsWith(".apk", ignoreCase = true) == true
                if (!isApkFile && dto.type?.lowercase() in NON_INSTALLABLE_TYPES) {
                    return@filter false
                }
                val isExternal = dto.storage.equals("external", ignoreCase = true) ||
                    dto.filename.startsWith("http://", ignoreCase = true) ||
                    dto.filename.startsWith("https://", ignoreCase = true)
                if (isExternal && isUnfetchableExternalUrl(dto.filename)) {
                    return@filter false
                }
                val hasAndroidTrait = dto.traits.any { it.equals("p_android", ignoreCase = true) }
                val hasAndroidChannel = dto.channelName?.contains("android", ignoreCase = true) == true
                dto.pAndroid || hasAndroidTrait || isApkFile || hasAndroidChannel
            }
            .toList()

        // If at least one directly fetchable upload exists (itch-hosted or direct external),
        // exclude web-gated file-locker links (e.g. Drive, MediaFire, Gofile) since they are
        // not directly fetchable and only add noise to the picker.
        val hasDirectlyFetchable = candidates.any { dto ->
            val isExternal = dto.storage.equals("external", ignoreCase = true) ||
                dto.filename.startsWith("http://", ignoreCase = true) ||
                dto.filename.startsWith("https://", ignoreCase = true)
            !isExternal || !isWebGatedExternalUrl(dto.filename)
        }
        val relevantCandidates = if (hasDirectlyFetchable) {
            candidates.filterNot { dto ->
                val isExternal = dto.storage.equals("external", ignoreCase = true) ||
                    dto.filename.startsWith("http://", ignoreCase = true) ||
                    dto.filename.startsWith("https://", ignoreCase = true)
                isExternal && isWebGatedExternalUrl(dto.filename)
            }
        } else {
            candidates
        }

        return relevantCandidates
            .asSequence()
            .sortedWith(
                compareBy<ItchUploadDto> {
                    it.storage.equals("external", ignoreCase = true) ||
                        it.filename.startsWith("http://", ignoreCase = true) ||
                        it.filename.startsWith("https://", ignoreCase = true)
                }
                    .thenBy { isWebGatedExternalUrl(it.filename) }
                    .thenByDescending {
                        it.filename.endsWith(".apk", ignoreCase = true) ||
                            it.displayName?.endsWith(".apk", ignoreCase = true) == true
                    }
                    .thenBy { it.demo }
                    .thenBy { isX86OnlyUpload(it.filename, it.displayName) }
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
                    externalHost = if (isExternal) extractHost(dto.filename) else null,
                    isDemo = dto.demo
                )
            }
            .toList()
    }

    /**
     * Returns the ID of the upload to highlight as "Recommended" when multiple Android
     * uploads are presented in the picker, or null if none can be confidently recommended
     * (e.g. all options are demos or web-gated external links).
     */
    fun recommendedUploadId(uploads: List<GameUpload>): Long? {
        if (uploads.size <= 1) return null
        val top = uploads.first()
        if (top.isDemo) return null
        if (top.isExternal && isWebGatedExternalUrl(top.filename)) return null
        return top.id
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
                status = activeDownload.status,
                progress = progress,
                bytesDownloaded = activeDownload.bytesDownloaded,
                totalBytes = activeDownload.totalBytes,
                statusMessage = activeDownload.errorMessage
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
            val downloadedUpload = androidUploads.firstOrNull { it.id == activeDownload.uploadId }
                ?: preferredUpload
            return InstallState.ReadyToInstall(
                upload = downloadedUpload,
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

        /**
         * Hosts that are never fetchable as native APK downloads (app stores, paywalls,
         * social pages, and client-side JS-decrypted lockers like MEGA).
         */
        private val UNFETCHABLE_EXTERNAL_HOSTS = setOf(
            "play.google.com",
            "apps.apple.com",
            "itunes.apple.com",
            "store.steampowered.com",
            "amazon.com",
            "galaxy.store",
            "appgallery.huawei.com",
            "patreon.com",
            "subscribestar.adult",
            "subscribestar.com",
            "ko-fi.com",
            "boosty.to",
            "gumroad.com",
            "fanbox.cc",
            "discord.gg",
            "discord.com",
            "twitter.com",
            "x.com",
            "youtube.com",
            "youtu.be",
            "mega.nz",
            "mega.co.nz"
        )

        /**
         * File-locker hosts that serve HTML landing pages, anti-bot gates, or JS download
         * flows rather than direct binary streams. Excluded whenever at least one directly
         * fetchable upload exists for the game.
         */
        private val WEB_GATED_EXTERNAL_HOSTS = setOf(
            "drive.google.com",
            "docs.google.com",
            "mediafire.com",
            "gofile.io",
            "onedrive.live.com",
            "1drv.ms",
            "terabox.com",
            "1024terabox.com",
            "teraboxapp.com",
            "wetransfer.com",
            "workupload.com",
            "krakenfiles.com",
            "send.cm",
            "vikingfile.com",
            "qiwi.gg",
            "ranoz.gg",
            "buzzheavier.com"
        )

        private val X86_ABI_REGEX = Regex("""(?i)(^|[^a-z0-9])x86(_64)?([^a-z0-9]|$)""")
        private val ARM_OR_UNIVERSAL_REGEX = Regex("""(?i)(arm64|armeabi|v8a|v7a|universal)""")

        private fun matchesHostSet(host: String, hostSet: Set<String>): Boolean {
            return hostSet.any { blocked -> host == blocked || host.endsWith(".$blocked") }
        }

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

        fun isUnfetchableExternalUrl(url: String?): Boolean {
            val host = extractHost(url) ?: return false
            return matchesHostSet(host, UNFETCHABLE_EXTERNAL_HOSTS)
        }

        fun isWebGatedExternalUrl(url: String?): Boolean {
            val host = extractHost(url) ?: return false
            if (matchesHostSet(host, WEB_GATED_EXTERNAL_HOSTS)) return true
            val lowered = url.orEmpty().lowercase()
            if (host == "dropbox.com" || host.endsWith(".dropbox.com")) {
                return !lowered.contains("dl=1") && !lowered.contains("raw=1")
            }
            if (host == "pixeldrain.com" || host.endsWith(".pixeldrain.com")) {
                return !lowered.contains("/api/file/")
            }
            return false
        }

        internal fun isX86OnlyUpload(filename: String, displayName: String?): Boolean {
            val combined = "$filename ${displayName.orEmpty()}"
            return X86_ABI_REGEX.containsMatchIn(combined) && !ARM_OR_UNIVERSAL_REGEX.containsMatchIn(combined)
        }
    }
}
