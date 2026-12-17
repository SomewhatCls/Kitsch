package com.example.kitsch

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.example.kitsch.core.notifications.AppForegroundTracker
import com.example.kitsch.core.notifications.DownloadNotificationManager
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class KitschApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var appForegroundTracker: AppForegroundTracker

    @Inject
    lateinit var downloadNotificationManager: DownloadNotificationManager

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(appForegroundTracker)
        downloadNotificationManager.ensureChannels()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
}
