package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.data.api.ItchBuildDto
import de.nextinternet.kitsch.data.api.ItchUploadDto
import de.nextinternet.kitsch.domain.model.InstallState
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
    fun `filterAndroidApkUploads recognizes traits p_android and excludes external links and html embeds`() {
        val uploads = listOf(
            ItchUploadDto(
                id = 10,
                gameId = 20,
                filename = "play-store-link",
                traits = listOf("p_android"),
                storage = "external"
            ),
            ItchUploadDto(
                id = 11,
                gameId = 20,
                filename = "web-build.zip",
                traits = listOf("p_android"),
                type = "html"
            ),
            ItchUploadDto(
                id = 12,
                gameId = 20,
                filename = "game-butler-android",
                traits = listOf("p_android"),
                storage = "build",
                size = 80_000
            ),
            ItchUploadDto(
                id = 13,
                gameId = 20,
                filename = "game-demo.apk",
                traits = listOf("p_android"),
                demo = true,
                size = 50_000
            ),
            ItchUploadDto(
                id = 14,
                gameId = 20,
                filename = "game-full.apk",
                traits = listOf("p_android"),
                demo = false,
                size = 90_000
            )
        )

        val filtered = resolver.filterAndroidApkUploads(uploads)
        assertEquals(4, filtered.size)
        assertEquals(14L, filtered[0].id) // full hosted APK first
        assertEquals(13L, filtered[1].id) // demo hosted APK second
        assertEquals(12L, filtered[2].id) // butler build with p_android trait third
        assertEquals(10L, filtered[3].id) // external Android download last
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

    @Test
    fun `marks external storage uploads and classifies external download hosts`() {
        val uploads = resolver.filterAndroidApkUploads(
            listOf(
                ItchUploadDto(
                    id = 10,
                    gameId = 1,
                    filename = "https://www.youngnaughty.net/dl/game.apk",
                    displayName = "Android APK",
                    storage = "external",
                    traits = listOf("p_android")
                ),
                ItchUploadDto(
                    id = 11,
                    gameId = 1,
                    filename = "hosted_game.apk",
                    storage = "hosted",
                    pAndroid = true
                )
            )
        )
        assertEquals(2, uploads.size)
        val hosted = uploads.first { it.id == 11L }
        val external = uploads.first { it.id == 10L }
        assertEquals(false, hosted.isExternal)
        assertEquals(null, hosted.externalHost)
        assertEquals(true, external.isExternal)
        assertEquals("youngnaughty.net", external.externalHost)

        assertEquals(false, UploadResolver.isExternalDownloadUrl("https://cdn.itch.zone/upload/game.apk"))
        assertEquals(false, UploadResolver.isExternalDownloadUrl("https://itch.io/download/123"))
        assertEquals(false, UploadResolver.isExternalDownloadUrl("https://w3g3a5v6.ssl.hwcdn.net/file.apk"))
        assertEquals(true, UploadResolver.isExternalDownloadUrl("https://youngnaughty.net/game.apk"))
        assertEquals(true, UploadResolver.isExternalDownloadUrl("https://pub-12345.r2.dev/game.apk"))
    }

    @Test
    fun `findUpdateUpload does not false-positive when user installed a secondary android upload`() {
        val uploads = resolver.filterAndroidApkUploads(
            listOf(
                ItchUploadDto(
                    id = 100,
                    gameId = 1,
                    filename = "game-universal.apk",
                    size = 50_000_000,
                    pAndroid = true,
                    buildId = 500
                ),
                ItchUploadDto(
                    id = 101,
                    gameId = 1,
                    filename = "game-arm64.apk",
                    size = 30_000_000,
                    pAndroid = true,
                    buildId = 500
                )
            )
        )

        // Installed upload 101 (not the largest/first upload), same build -> no update
        assertEquals(
            null,
            resolver.findUpdateUpload(
                androidUploads = uploads,
                installedUploadId = 101L,
                installedBuildId = 500L
            )
        )

        // Installed upload 101, older build -> update points to upload 101
        val update = resolver.findUpdateUpload(
            androidUploads = uploads,
            installedUploadId = 101L,
            installedBuildId = 450L
        )
        assertEquals(101L, update?.id)

        // Installed old upload 99 that was deleted and replaced by 100/101 -> update points to preferred (100)
        val replaced = resolver.findUpdateUpload(
            androidUploads = uploads,
            installedUploadId = 99L,
            installedBuildId = null
        )
        assertEquals(100L, replaced?.id)
    }
}
