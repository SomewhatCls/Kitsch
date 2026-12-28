package de.nextinternet.kitsch.core.installer

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import dagger.hilt.android.qualifiers.ApplicationContext
import de.nextinternet.kitsch.core.notifications.AppForegroundTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
    val versionName: String?,
    val longVersionCode: Long = 0L
)

private data class PendingInstallRequest(
    val apkFilePath: String,
    val gameId: Long,
    val gameUrl: String,
    val title: String,
    val coverUrl: String?,
    val uploadId: Long,
    val buildId: Long?,
    val channelName: String?,
    val isSelfUpdate: Boolean = false
)

@Singleton
class ApkInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val appForegroundTracker: AppForegroundTracker,
    private val installEventBus: InstallEventBus
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queueMutex = Mutex()

    private var activeSessionId: Int? = null
    private var activeApkPath: String? = null
    private var isStartingSession: Boolean = false
    private var pendingConfirmationSessionId: Int? = null
    private var pendingConfirmationGameId: Long = 0L
    private var pendingConfirmationIntent: Intent? = null
    private val pendingQueue = ArrayDeque<PendingInstallRequest>()

    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) = Unit
        override fun onBadgingChanged(sessionId: Int) = Unit
        override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
        override fun onProgressChanged(sessionId: Int, progress: Float) = Unit
        override fun onFinished(sessionId: Int, success: Boolean) {
            onSessionFinished(sessionId)
        }
    }

    init {
        runCatching {
            context.packageManager.packageInstaller.registerSessionCallback(
                sessionCallback,
                mainHandler
            )
        }
        appForegroundTracker.addOnResumeListener { activity ->
            onHostActivityResumed(activity)
        }
    }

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
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return ApkArchiveMetadata(
            packageName = info.packageName,
            versionName = info.versionName,
            longVersionCode = versionCode
        )
    }

    /**
     * Returns true if the package represented by [apkFile] is already installed on the device
     * at the same or newer version code.
     */
    fun isApkAlreadyInstalled(apkFile: File): Boolean {
        val metadata = extractArchiveMetadata(apkFile) ?: return false
        val installedInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    metadata.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(metadata.packageName, 0)
            }
        }.getOrNull() ?: return false
        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            installedInfo.versionCode.toLong()
        }
        return installedCode >= metadata.longVersionCode
    }

    /**
     * Abandons any dangling PackageInstaller sessions left over from a previous process crash
     * or force-stop so Android frees staged APK copies and never surfaces stale prompts.
     */
    fun abandonOrphanedSessionsOnStartup() {
        runCatching {
            abandonOrphanedSessions(context.packageManager.packageInstaller)
        }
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
    ): Result<Unit> = enqueueOrStart(
        PendingInstallRequest(
            apkFilePath = apkFilePath,
            gameId = gameId,
            gameUrl = gameUrl,
            title = title,
            coverUrl = coverUrl,
            uploadId = uploadId,
            buildId = buildId,
            channelName = channelName,
            isSelfUpdate = false
        )
    )

    suspend fun installSelfUpdateApk(apkFilePath: String): Result<Unit> = enqueueOrStart(
        PendingInstallRequest(
            apkFilePath = apkFilePath,
            gameId = InstallResultReceiver.SELF_UPDATE_GAME_ID,
            gameUrl = "",
            title = "Kitsch",
            coverUrl = null,
            uploadId = 0L,
            buildId = null,
            channelName = null,
            isSelfUpdate = true
        )
    )

    private suspend fun enqueueOrStart(request: PendingInstallRequest): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                validateRequest(request)

                val shouldStartNow = queueMutex.withLock {
                    pruneDeadActiveSessionLocked()
                    if (activeSessionId != null || isStartingSession) {
                        val alreadyTracked = activeApkPath == request.apkFilePath ||
                            pendingQueue.any { it.apkFilePath == request.apkFilePath }
                        if (!alreadyTracked) {
                            pendingQueue.addLast(request)
                        }
                        false
                    } else {
                        isStartingSession = true
                        activeApkPath = request.apkFilePath
                        true
                    }
                }

                if (shouldStartNow) {
                    try {
                        startSession(request)
                    } catch (e: Exception) {
                        val nextQueued = queueMutex.withLock {
                            isStartingSession = false
                            if (activeApkPath == request.apkFilePath && activeSessionId == null) {
                                activeApkPath = null
                            }
                            if (activeSessionId == null) pendingQueue.removeFirstOrNull() else null
                        }
                        if (nextQueued != null) {
                            scope.launch { startQueuedInstall(nextQueued) }
                        }
                        throw e
                    }
                }
            }
        }

    private fun validateRequest(request: PendingInstallRequest) {
        if (!canRequestPackageInstalls()) {
            error("Permission to install unknown apps is required.")
        }
        val apkFile = File(request.apkFilePath)
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            error(
                if (request.isSelfUpdate) "Downloaded update APK not found."
                else "Downloaded APK file not found."
            )
        }
        if (request.isSelfUpdate) {
            val metadata = extractArchiveMetadata(apkFile)
                ?: error("Downloaded file is not a valid Android package.")
            if (metadata.packageName != context.packageName) {
                error("Update package (${metadata.packageName}) does not match Kitsch.")
            }
        }
    }

    private suspend fun startSession(request: PendingInstallRequest) {
        val apkFile = File(request.apkFilePath)
        val metadata = extractArchiveMetadata(apkFile)
        val packageInstaller = context.packageManager.packageInstaller

        // Abandon any orphaned sessions from previous runs so Android's PackageInstaller
        // never surfaces a stale confirmation prompt from an earlier game.
        abandonOrphanedSessions(packageInstaller)

        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            if (request.isSelfUpdate) {
                setAppPackageName(context.packageName)
            } else {
                metadata?.packageName?.let { setAppPackageName(it) }
            }
            setSize(apkFile.length())
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = packageInstaller.createSession(params)
        queueMutex.withLock {
            activeSessionId = sessionId
            activeApkPath = request.apkFilePath
            isStartingSession = false
        }

        val session = packageInstaller.openSession(sessionId)
        try {
            val entryName = if (request.isSelfUpdate) {
                "kitsch_self_update_$sessionId.apk"
            } else {
                "kitsch_install_$sessionId.apk"
            }
            apkFile.inputStream().use { input ->
                session.openWrite(entryName, 0, apkFile.length()).use { output ->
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
                putExtra(InstallResultReceiver.EXTRA_SESSION_ID, sessionId)
                putExtra(InstallResultReceiver.EXTRA_IS_SELF_UPDATE, request.isSelfUpdate)
                putExtra(InstallResultReceiver.EXTRA_GAME_ID, request.gameId)
                putExtra(InstallResultReceiver.EXTRA_APK_PATH, request.apkFilePath)
                putExtra(InstallResultReceiver.EXTRA_PACKAGE_NAME, metadata?.packageName)
                putExtra(InstallResultReceiver.EXTRA_VERSION_NAME, metadata?.versionName)
                if (!request.isSelfUpdate) {
                    putExtra(InstallResultReceiver.EXTRA_GAME_URL, request.gameUrl)
                    putExtra(InstallResultReceiver.EXTRA_TITLE, request.title)
                    putExtra(InstallResultReceiver.EXTRA_COVER_URL, request.coverUrl)
                    putExtra(InstallResultReceiver.EXTRA_UPLOAD_ID, request.uploadId)
                    if (request.buildId != null) {
                        putExtra(InstallResultReceiver.EXTRA_BUILD_ID, request.buildId)
                    }
                    putExtra(InstallResultReceiver.EXTRA_CHANNEL_NAME, request.channelName)
                }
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
            runCatching { session.abandon() }
            queueMutex.withLock {
                if (activeSessionId == sessionId) {
                    activeSessionId = null
                    activeApkPath = null
                }
            }
            throw e
        } finally {
            session.close()
        }
    }

    fun onPendingUserAction(
        sessionId: Int,
        gameId: Long,
        confirmationIntent: Intent
    ) {
        val resumedActivity = appForegroundTracker.currentResumedActivity
        if (resumedActivity != null) {
            launchConfirmationOnMainThread(
                activity = resumedActivity,
                sessionId = sessionId,
                gameId = gameId,
                confirmationIntent = confirmationIntent
            )
            return
        }

        // App is currently paused/backgrounded (e.g. user left briefly). Hold the prompt
        // instead of firing a background startActivity() that Android 10+ may drop or queue.
        scope.launch {
            queueMutex.withLock {
                pendingConfirmationSessionId = sessionId
                pendingConfirmationGameId = gameId
                pendingConfirmationIntent = confirmationIntent
            }
        }
    }

    fun onSessionFinished(sessionId: Int) {
        scope.launch {
            val nextRequest: PendingInstallRequest? = queueMutex.withLock {
                if (pendingConfirmationSessionId == sessionId) {
                    pendingConfirmationSessionId = null
                    pendingConfirmationGameId = 0L
                    pendingConfirmationIntent = null
                }
                if (activeSessionId == sessionId ||
                    (activeSessionId != null && !isSessionAlive(activeSessionId!!))
                ) {
                    activeSessionId = null
                    activeApkPath = null
                    val next = pendingQueue.removeFirstOrNull()
                    if (next != null) {
                        isStartingSession = true
                        activeApkPath = next.apkFilePath
                    }
                    next
                } else {
                    null
                }
            }
            if (nextRequest != null) {
                startQueuedInstall(nextRequest)
            }
        }
    }

    private fun onHostActivityResumed(activity: Activity) {
        scope.launch {
            var confirmationToLaunch: Triple<Int, Long, Intent>? = null
            var nextRequest: PendingInstallRequest? = null

            queueMutex.withLock {
                val pendingIntent = pendingConfirmationIntent
                val pendingSid = pendingConfirmationSessionId
                if (pendingIntent != null && pendingSid != null) {
                    pendingConfirmationIntent = null
                    pendingConfirmationSessionId = null
                    val pendingGid = pendingConfirmationGameId
                    pendingConfirmationGameId = 0L
                    if (isSessionAlive(pendingSid)) {
                        confirmationToLaunch = Triple(pendingSid, pendingGid, pendingIntent)
                    } else if (activeSessionId == pendingSid) {
                        activeSessionId = null
                        activeApkPath = null
                        val next = pendingQueue.removeFirstOrNull()
                        if (next != null) {
                            isStartingSession = true
                            activeApkPath = next.apkFilePath
                        }
                        nextRequest = next
                    }
                } else if (!isStartingSession) {
                    pruneDeadActiveSessionLocked()
                    if (activeSessionId == null) {
                        val next = pendingQueue.removeFirstOrNull()
                        if (next != null) {
                            isStartingSession = true
                            activeApkPath = next.apkFilePath
                        }
                        nextRequest = next
                    }
                }
            }

            confirmationToLaunch?.let { (sid, gid, intent) ->
                launchConfirmationOnMainThread(
                    activity = activity,
                    sessionId = sid,
                    gameId = gid,
                    confirmationIntent = intent
                )
            }
            nextRequest?.let { startQueuedInstall(it) }
        }
    }

    private suspend fun startQueuedInstall(initial: PendingInstallRequest) {
        var current: PendingInstallRequest? = initial
        while (current != null) {
            val request = current
            current = try {
                validateRequest(request)
                startSession(request)
                null
            } catch (e: Exception) {
                installEventBus.emit(
                    InstallOutcome.Failure(
                        gameId = request.gameId,
                        message = e.message ?: "Unable to start installation"
                    )
                )
                queueMutex.withLock {
                    isStartingSession = false
                    activeSessionId = null
                    activeApkPath = null
                    val next = pendingQueue.removeFirstOrNull()
                    if (next != null) {
                        isStartingSession = true
                        activeApkPath = next.apkFilePath
                    }
                    next
                }
            }
        }
    }

    private fun launchConfirmationOnMainThread(
        activity: Activity,
        sessionId: Int,
        gameId: Long,
        confirmationIntent: Intent
    ) {
        mainHandler.post {
            val result = runCatching {
                // Launch directly from the resumed Activity without FLAG_ACTIVITY_NEW_TASK
                // so the system installer stays in Kitsch's task and never resurfaces a stale task.
                activity.startActivity(confirmationIntent)
            }
            if (result.isFailure) {
                runCatching {
                    if (sessionId >= 0) {
                        context.packageManager.packageInstaller.abandonSession(sessionId)
                    }
                }
                installEventBus.emit(
                    InstallOutcome.Failure(
                        gameId = gameId,
                        message = result.exceptionOrNull()?.message ?: "Unable to open system installer"
                    )
                )
                onSessionFinished(sessionId)
            }
        }
    }

    private fun pruneDeadActiveSessionLocked() {
        val sid = activeSessionId ?: return
        if (!isSessionAlive(sid)) {
            activeSessionId = null
            activeApkPath = null
            if (pendingConfirmationSessionId == sid) {
                pendingConfirmationSessionId = null
                pendingConfirmationGameId = 0L
                pendingConfirmationIntent = null
            }
        }
    }

    private fun isSessionAlive(sessionId: Int): Boolean {
        return runCatching {
            context.packageManager.packageInstaller.getSessionInfo(sessionId) != null
        }.getOrDefault(false)
    }

    private fun abandonOrphanedSessions(packageInstaller: PackageInstaller) {
        runCatching {
            for (info in packageInstaller.mySessions) {
                runCatching { packageInstaller.abandonSession(info.sessionId) }
            }
        }
    }
}
