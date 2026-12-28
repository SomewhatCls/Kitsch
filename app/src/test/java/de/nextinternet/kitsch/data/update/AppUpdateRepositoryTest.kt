package de.nextinternet.kitsch.data.update

import de.nextinternet.kitsch.core.installer.InstallEventBus
import de.nextinternet.kitsch.core.installer.InstallOutcome
import de.nextinternet.kitsch.core.installer.InstallResultReceiver
import de.nextinternet.kitsch.data.settings.UserPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

class AppUpdateRepositoryTest {

    private lateinit var tempCacheDir: File
    private lateinit var okHttpClient: OkHttpClient
    private val json = Json { ignoreUnknownKeys = true }

    private val apkDownloadHits = AtomicInteger(0)
    private var releaseResponseCode = 200
    private var releaseResponseBody = ""
    private val apkBytes = "FAKE_APK_PAYLOAD_1234567890".toByteArray()

    @Before
    fun setUp() {
        tempCacheDir = Files.createTempDirectory("kitsch_update_test").toFile()
        apkDownloadHits.set(0)
        releaseResponseCode = 200
        releaseResponseBody = buildReleaseJson(
            apkUrl = "https://mock.github.test/kitsch-1.0.1.apk",
            apkSize = apkBytes.size.toLong()
        )
        okHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                when (req.url.encodedPath) {
                    "/repos/TestOwner/Kitsch/releases/latest" -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(releaseResponseCode)
                        .message("Mock")
                        .body(releaseResponseBody.toResponseBody("application/json".toMediaType()))
                        .build()

                    "/kitsch-1.0.1.apk" -> {
                        apkDownloadHits.incrementAndGet()
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(apkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                            .build()
                    }

                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(404)
                        .message("Not Found")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                }
            }
            .build()
    }

    @After
    fun tearDown() {
        tempCacheDir.deleteRecursively()
    }

    @Test
    fun `manual check detects newer release and opens update dialog`() = runBlocking {
        val repo = createRepository(currentVersion = "1.0.0")

        repo.checkForUpdatesManually()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpdateAvailable }
        } as AppUpdateState.UpdateAvailable

        assertEquals("v1.0.1", state.release.versionTag)
        assertEquals("1.0.1", state.release.normalizedVersion)
        assertTrue(repo.showUpdateDialog.value)
    }

    @Test
    fun `manual check reports UpToDate when already on latest version`() = runBlocking {
        val repo = createRepository(currentVersion = "1.0.1")

        repo.checkForUpdatesManually()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpToDate }
        } as AppUpdateState.UpToDate

        assertEquals("1.0.1", state.currentVersion)
        assertFalse(repo.showUpdateDialog.value)
    }

    @Test
    fun `404 response with no published releases reports UpToDate`() = runBlocking {
        releaseResponseCode = 404
        releaseResponseBody = """{"message":"Not Found"}"""
        val repo = createRepository(currentVersion = "1.0.0")

        repo.checkForUpdatesManually()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpToDate }
        } as AppUpdateState.UpToDate

        assertEquals("1.0.0", state.currentVersion)
        assertFalse(repo.showUpdateDialog.value)
    }

    @Test
    fun `rate limit response reports Error on manual check`() = runBlocking {
        releaseResponseCode = 403
        releaseResponseBody = """{"message":"API rate limit exceeded"}"""
        val repo = createRepository(currentVersion = "1.0.0")

        repo.checkForUpdatesManually()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.Error }
        } as AppUpdateState.Error

        assertTrue(state.message.contains("rate limit", ignoreCase = true))
    }

    @Test
    fun `403 IP block response reports access blocked instead of rate limit`() = runBlocking {
        releaseResponseCode = 403
        releaseResponseBody = "<html><body>Access denied</body></html>"
        val repo = createRepository(currentVersion = "1.0.0")

        repo.checkForUpdatesManually()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.Error }
        } as AppUpdateState.Error

        assertTrue(state.message.contains("VPN", ignoreCase = true))
        assertFalse(state.message.contains("rate limit", ignoreCase = true))
    }

    @Test
    fun `startup check suppresses dialog when version was skipped`() = runBlocking {
        val repo = createRepository(
            currentVersion = "1.0.0",
            prefs = UserPreferences(
                checkForAppUpdatesOnStartup = true,
                skippedAppUpdateVersion = "v1.0.1"
            )
        )

        repo.checkForUpdatesOnStartupIfEnabled()

        val state = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpdateAvailable }
        } as AppUpdateState.UpdateAvailable

        assertEquals("v1.0.1", state.release.versionTag)
        assertFalse(repo.showUpdateDialog.value)
    }

    @Test
    fun `downloadAndInstall downloads APK, invokes installer, and reuses cache on retry`() = runBlocking {
        val installedPaths = mutableListOf<String>()
        val eventBus = InstallEventBus()
        val repo = createRepository(
            currentVersion = "1.0.0",
            canInstall = true,
            installEventBus = eventBus,
            installSelfUpdate = { path ->
                installedPaths += path
                Result.success(Unit)
            }
        )

        repo.checkForUpdatesManually()
        val available = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpdateAvailable }
        } as AppUpdateState.UpdateAvailable

        repo.downloadAndInstall(available.release)

        withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.Installing }
        }
        assertEquals(1, apkDownloadHits.get())
        assertEquals(1, installedPaths.size)
        val downloadedFile = File(installedPaths.first())
        assertTrue(downloadedFile.exists())
        assertEquals(apkBytes.size.toLong(), downloadedFile.length())

        // Simulate user cancelling or verification failure -> transitions to Error with release intact
        eventBus.emit(
            InstallOutcome.Failure(
                gameId = InstallResultReceiver.SELF_UPDATE_GAME_ID,
                message = "Install aborted"
            )
        )
        val errorState = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.Error }
        } as AppUpdateState.Error
        assertEquals("Install aborted", errorState.message)
        assertEquals("v1.0.1", errorState.release?.versionTag)

        // Retry should reuse cached APK without hitting the network a second time
        repo.downloadAndInstall(errorState.release!!)
        withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.Installing }
        }
        assertEquals(1, apkDownloadHits.get())
        assertEquals(2, installedPaths.size)
    }

    @Test
    fun `downloadAndInstall stops at ReadyToInstall when install permission is missing`() = runBlocking {
        val repo = createRepository(
            currentVersion = "1.0.0",
            canInstall = false
        )

        repo.checkForUpdatesManually()
        val available = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.UpdateAvailable }
        } as AppUpdateState.UpdateAvailable

        repo.downloadAndInstall(available.release)

        val ready = withTimeout(5.seconds) {
            repo.state.first { it is AppUpdateState.ReadyToInstall }
        } as AppUpdateState.ReadyToInstall

        assertTrue(File(ready.apkPath).exists())
        assertEquals(1, apkDownloadHits.get())
    }

    @Test
    fun `cleanupStaleUpdateFiles deletes part files and installed APKs but keeps newer pending APK`() = runBlocking {
        val updatesDir = File(tempCacheDir, "app_updates").apply { mkdirs() }
        val partFile = File(updatesDir, "kitsch-1.0.2.apk.part").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val oldApk = File(updatesDir, "kitsch-1.0.0.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val sameApk = File(updatesDir, "kitsch-1.0.1.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val emptyNewApk = File(updatesDir, "kitsch-1.0.3.apk").apply { writeBytes(byteArrayOf()) }
        val newerApk = File(updatesDir, "kitsch-1.0.2.apk").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }

        val repo = createRepository(currentVersion = "1.0.1")
        repo.cleanupStaleUpdateFiles()

        assertFalse(partFile.exists())
        assertFalse(oldApk.exists())
        assertFalse(sameApk.exists())
        assertFalse(emptyNewApk.exists())
        assertTrue(newerApk.exists())
    }

    private fun createRepository(
        currentVersion: String,
        canInstall: Boolean = true,
        prefs: UserPreferences = UserPreferences(),
        installEventBus: InstallEventBus = InstallEventBus(),
        installSelfUpdate: suspend (String) -> Result<Unit> = { Result.success(Unit) }
    ): AppUpdateRepository = AppUpdateRepository(
        cacheDirProvider = { tempCacheDir },
        okHttpClient = okHttpClient,
        json = json,
        canRequestPackageInstallsProvider = { canInstall },
        installSelfUpdate = installSelfUpdate,
        installEventBus = installEventBus,
        currentPreferencesProvider = { prefs },
        setSkippedVersion = {},
        apiBaseUrl = "https://mock.github.test",
        githubRepo = "TestOwner/Kitsch",
        currentVersionProvider = { currentVersion }
    )

    private fun buildReleaseJson(apkUrl: String, apkSize: Long): String = """
        {
          "tag_name": "v1.0.1",
          "name": "Kitsch v1.0.1",
          "body": "Release notes",
          "html_url": "https://github.com/TestOwner/Kitsch/releases/tag/v1.0.1",
          "published_at": "2026-12-18T00:00:00Z",
          "draft": false,
          "prerelease": false,
          "assets": [
            {
              "name": "kitsch-1.0.1.apk",
              "browser_download_url": "$apkUrl",
              "size": $apkSize,
              "content_type": "application/vnd.android.package-archive"
            }
          ]
        }
    """.trimIndent()
}
