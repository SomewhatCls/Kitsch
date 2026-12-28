package de.nextinternet.kitsch

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.size.Precision
import de.nextinternet.kitsch.core.installer.ApkInstaller
import de.nextinternet.kitsch.core.notifications.AppForegroundTracker
import de.nextinternet.kitsch.core.notifications.DownloadNotificationManager
import de.nextinternet.kitsch.data.repository.DownloadRepository
import de.nextinternet.kitsch.data.update.AppUpdateRepository
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject

@HiltAndroidApp
class KitschApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var appForegroundTracker: AppForegroundTracker

    @Inject
    lateinit var downloadNotificationManager: DownloadNotificationManager

    @Inject
    lateinit var okHttpClient: OkHttpClient

    @Inject
    lateinit var downloadRepository: DownloadRepository

    @Inject
    lateinit var apkInstaller: ApkInstaller

    @Inject
    lateinit var appUpdateRepository: AppUpdateRepository

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(appForegroundTracker)
        downloadNotificationManager.ensureChannels()
        downloadRepository.registerNetworkMonitor(appScope)
        appForegroundTracker.addOnResumeListener {
            appScope.launch {
                runCatching { downloadRepository.recoverStalledOrPausedDownloads() }
            }
        }
        appScope.launch {
            runCatching { apkInstaller.abandonOrphanedSessionsOnStartup() }
            runCatching { downloadRepository.reconcileInterruptedDownloads() }
            runCatching { appUpdateRepository.cleanupStaleUpdateFiles() }
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, percent = 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .precision(Precision.INEXACT)
            .crossfade(true)
            .build()
}
