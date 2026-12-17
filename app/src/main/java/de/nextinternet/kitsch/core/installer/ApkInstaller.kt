package de.nextinternet.kitsch.core.installer

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

sealed interface InstallOutcome {
    data class Success(
        val gameId: Long,
        val packageName: String,
        val isUpdate: Boolean = false
    ) : InstallOutcome
    data class Failure(val gameId: Long, val message: String) : InstallOutcome
}

@Singleton
class InstallEventBus @Inject constructor() {
    private val _events = MutableSharedFlow<InstallOutcome>(extraBufferCapacity = 8)
    val events: SharedFlow<InstallOutcome> = _events.asSharedFlow()

    fun emit(outcome: InstallOutcome) {
        _events.tryEmit(outcome)
    }
}

data class ApkArchiveMetadata(
    val packageName: String,
    val versionName: String?
)

@Singleton
class ApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun extractArchiveMetadata(apkFile: File): ApkArchiveMetadata? {
        if (!apkFile.exists()) return null
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.PackageInfoFlags.of(0)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } ?: return null
        return ApkArchiveMetadata(
            packageName = info.packageName,
            versionName = info.versionName
        )
    }

    suspend fun installApk(
        apkFilePath: String,
        gameId: Long,
        gameUrl: String,
        title: String,
        coverUrl: String?,
        uploadId: Long,
        buildId: Long?,
        channelName: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!canRequestPackageInstalls()) {
                error("Permission to install unknown apps is required.")
            }
            val apkFile = File(apkFilePath)
            if (!apkFile.exists() || apkFile.length() <= 0L) {
                error("Downloaded APK file not found.")
            }

            val metadata = extractArchiveMetadata(apkFile)
            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                metadata?.packageName?.let { setAppPackageName(it) }
                setSize(apkFile.length())
            }
            val sessionId = packageInstaller.createSession(params)
            val session = packageInstaller.openSession(sessionId)

            try {
                apkFile.inputStream().use { input ->
                    session.openWrite("kitsch_install_$sessionId.apk", 0, apkFile.length()).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
                }

                val receiverIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = InstallResultReceiver.ACTION_INSTALL_RESULT
                    putExtra(InstallResultReceiver.EXTRA_GAME_ID, gameId)
                    putExtra(InstallResultReceiver.EXTRA_GAME_URL, gameUrl)
                    putExtra(InstallResultReceiver.EXTRA_TITLE, title)
                    putExtra(InstallResultReceiver.EXTRA_COVER_URL, coverUrl)
                    putExtra(InstallResultReceiver.EXTRA_UPLOAD_ID, uploadId)
                    if (buildId != null) putExtra(InstallResultReceiver.EXTRA_BUILD_ID, buildId)
                    putExtra(InstallResultReceiver.EXTRA_CHANNEL_NAME, channelName)
                    putExtra(InstallResultReceiver.EXTRA_APK_PATH, apkFilePath)
                    putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, metadata?.packageName)
                    putExtra(InstallResultReceiver.EXTRA_VERSION_NAME, metadata?.versionName)
                }

                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    receiverIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            } catch (e: Exception) {
                session.abandon()
                throw e
            } finally {
                session.close()
            }
        }
    }

    suspend fun installSelfUpdateApk(apkFilePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!canRequestPackageInstalls()) {
                error("Permission to install unknown apps is required.")
            }
            val apkFile = File(apkFilePath)
            if (!apkFile.exists() || apkFile.length() <= 0L) {
                error("Downloaded update APK not found.")
            }

            val metadata = extractArchiveMetadata(apkFile)
                ?: error("Downloaded file is not a valid Android package.")
            if (metadata.packageName != context.packageName) {
                error("Update package (${metadata.packageName}) does not match Kitsch.")
            }

            val packageInstaller = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
            }
            val sessionId = packageInstaller.createSession(params)
            val session = packageInstaller.openSession(sessionId)

            try {
                apkFile.inputStream().use { input ->
                    session.openWrite("kitsch_self_update_$sessionId.apk", 0, apkFile.length()).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        session.fsync(output)
                    }
                }

                val receiverIntent = Intent(context, InstallResultReceiver::class.java).apply {
                    action = InstallResultReceiver.ACTION_INSTALL_RESULT
                    putExtra(InstallResultReceiver.EXTRA_IS_SELF_UPDATE, true)
                    putExtra(InstallResultReceiver.EXTRA_GAME_ID, InstallResultReceiver.SELF_UPDATE_GAME_ID)
                    putExtra(InstallResultReceiver.EXTRA_APK_PATH, apkFilePath)
                    putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, metadata.packageName)
                    putExtra(InstallResultReceiver.EXTRA_VERSION_NAME, metadata.versionName)
                }

                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

                val pendingIntent = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    receiverIntent,
                    flags
                )
                session.commit(pendingIntent.intentSender)
            } catch (e: Exception) {
                session.abandon()
                throw e
            } finally {
                session.close()
            }
        }
    }
}
