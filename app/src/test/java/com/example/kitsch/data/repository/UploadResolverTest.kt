package com.example.kitsch.data.repository

import com.example.kitsch.data.api.ItchBuildDto
import com.example.kitsch.data.api.ItchUploadDto
import com.example.kitsch.domain.model.InstallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UploadResolverTest {

    private val resolver = UploadResolver()

    @Test
    fun `filterAndroidApkUploads filters non-Android builds and prioritizes apk over zip`() {
        val uploads = listOf(
            ItchUploadDto(id = 1, gameId = 10, filename = "game-win64.zip", pAndroid = false, size = 50_000),
            ItchUploadDto(id = 2, gameId = 10, filename = "game-linux.tar.gz", pAndroid = false, size = 40_000),
            ItchUploadDto(id = 3, gameId = 10, filename = "game-android-assets.zip", pAndroid = true, size = 20_000),
            ItchUploadDto(
                id = 4,
                gameId = 10,
                filename = "game-v1.2.apk",
                pAndroid = true,
                size = 35_000,
                build = ItchBuildDto(id = 200, version = 2, userVersion = "1.2")
            ),
            ItchUploadDto(
                id = 5,
                gameId = 10,
                filename = "game-v1.0.apk",
                pAndroid = false, // extension fallback
                size = 30_000,
                buildId = 100
            )
        )

        val filtered = resolver.filterAndroidApkUploads(uploads)
        assertEquals(3, filtered.size)
        assertEquals(4L, filtered[0].id) // highest buildId APK first
        assertEquals(5L, filtered[1].id) // second APK
        assertEquals(3L, filtered[2].id) // Android zip last
    }

    @Test
    fun `resolveInstallState maps NotOwned, Download, Downloading, ReadyToInstall, UpdateAvailable, and Play`() {
        val upload = resolver.filterAndroidApkUploads(
            listOf(
                ItchUploadDto(id = 42, gameId = 10, filename = "cool.apk", pAndroid = true, buildId = 500)
            )
        )

        // Paid & not owned -> NotOwned
        val notOwned = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = false,
            priceLabel = "$4.99",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = null,
            installed = null
        )
        assertTrue(notOwned is InstallState.NotOwned)

        // Free & authenticated -> DownloadAvailable
        val downloadAvailable = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = true,
            priceLabel = "Free",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = null,
            installed = null
        )
        assertTrue(downloadAvailable is InstallState.DownloadAvailable)

        // Active download -> Downloading
        val downloading = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = true,
            priceLabel = "Free",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = ActiveDownloadSnapshot(
                status = "DOWNLOADING",
                bytesDownloaded = 500,
                totalBytes = 1000,
                apkFilePath = null,
                apkFileExists = false,
                uploadId = 42
            ),
            installed = null
        )
        assertTrue(downloading is InstallState.Downloading)
        assertEquals(0.5f, (downloading as InstallState.Downloading).progress!!, 0.001f)

        // Completed file on disk -> ReadyToInstall
        val readyToInstall = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = true,
            priceLabel = "Free",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = ActiveDownloadSnapshot(
                status = "COMPLETED",
                bytesDownloaded = 1000,
                totalBytes = 1000,
                apkFilePath = "/files/apks/cool.apk",
                apkFileExists = true,
                uploadId = 42
            ),
            installed = null
        )
        assertTrue(readyToInstall is InstallState.ReadyToInstall)

        // Installed older buildId -> UpdateAvailable
        val updateAvailable = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = true,
            priceLabel = "Free",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = null,
            installed = InstalledSnapshot(
                packageName = "com.dev.cool",
                uploadId = 42,
                buildId = 400,
                installedVersion = "1.0",
                isPresentOnDevice = true
            )
        )
        assertTrue(updateAvailable is InstallState.UpdateAvailable)

        // Installed matching buildId -> Installed (Play)
        val installed = resolver.resolveInstallState(
            isAuthenticated = true,
            isFree = true,
            priceLabel = "Free",
            gameUrl = "https://dev.itch.io/cool",
            downloadKeyId = null,
            androidUploads = upload,
            activeDownload = null,
            installed = InstalledSnapshot(
                packageName = "com.dev.cool",
                uploadId = 42,
                buildId = 500,
                installedVersion = "1.2",
                isPresentOnDevice = true
            )
        )
        assertTrue(installed is InstallState.Installed)
        assertEquals("com.dev.cool", (installed as InstallState.Installed).packageName)
    }
}
